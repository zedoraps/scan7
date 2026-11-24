package net.moesli.scan7.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import net.moesli.scan7.BuildConfig
import net.moesli.scan7.share.Radio
import net.moesli.scan7.share.RadioSupport
import net.moesli.scan7.share.ShareRuntime

/**
 * Minimal app-wide container (no DI framework). The UI calls `AppGraph.repository(context)`;
 * tests construct [GameRepository] directly with an in-memory [Scan7Database].
 */
object AppGraph {
    @Volatile
    private var database: Scan7Database? = null

    @Volatile
    private var repository: GameRepository? = null

    /**
     * Process-wide scope for repository writes that must finish even when the screen that started
     * them leaves composition (back, stack reset). Interim fix until ViewModels (platform audit #13).
     */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun database(context: Context): Scan7Database =
        database ?: synchronized(this) {
            database ?: Scan7Database.build(context.applicationContext).also { database = it }
        }

    fun repository(context: Context): GameRepository =
        repository ?: synchronized(this) {
            repository ?: GameRepository(database(context)).also { repository = it }
        }

    @Volatile
    private var share: ShareRuntime? = null

    /**
     * Debug builds only: the multiplayer test radio (src/mptest, play debug builds: TCP instead of
     * Nearby when switched on, docs/dev/MULTI_DEVICE.md §11) sets this from its init provider, before
     * the first [share] call. Release and foss builds never set it.
     */
    @Volatile
    var radioOverride: RadioSupport? = null

    val radio: RadioSupport get() = radioOverride.takeIf { BuildConfig.DEBUG } ?: Radio

    /** Multiplayer sessions of this phone (docs/dev/MULTI_DEVICE.md; radio = the flavor's [Radio]). */
    fun share(context: Context): ShareRuntime =
        share ?: synchronized(this) {
            share ?: ShareRuntime(context, repository(context), radio, foreground = appInFront()).also {
                share = it
                followAppLifecycle(it)
            }
        }

    private fun appInFront() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    /** The share runtime pauses what idles in the background (SharePolicy), so it follows the app's lifecycle. */
    private fun followAppLifecycle(runtime: ShareRuntime) {
        // addObserver needs the main thread; [share] may be called from another one (test radio, service).
        Handler(Looper.getMainLooper()).post {
            runtime.setForeground(appInFront())
            ProcessLifecycleOwner.get().lifecycle.addObserver(
                object : DefaultLifecycleObserver {
                    override fun onStart(owner: LifecycleOwner) {
                        runtime.setForeground(true)
                    }

                    override fun onStop(owner: LifecycleOwner) {
                        runtime.setForeground(false)
                    }
                },
            )
        }
    }

    /**
     * UI tests only: every later [repository] / [database] / [share] call uses these (e.g. a fresh
     * in-memory DB per test); `null` goes back to the app's own database on the next call.
     */
    @VisibleForTesting
    fun overrideForTests(database: Scan7Database?, repository: GameRepository?) = synchronized(this) {
        this.database = database
        this.repository = repository
        share = null // its sessions write to the repository it was created with
    }
}

/**
 * Runs [block] in [scope] and waits for it: if the caller (e.g. a composition scope) is cancelled,
 * only the waiting stops; the write itself completes and its transaction commits.
 * Use with [AppGraph.appScope] for "fire, then update the UI" repository calls.
 */
suspend fun <T> outliving(scope: CoroutineScope, block: suspend CoroutineScope.() -> T): T =
    scope.async(block = block).await()

/** [outliving] on [AppGraph.appScope]. */
suspend fun <T> outlivingUi(block: suspend CoroutineScope.() -> T): T = outliving(AppGraph.appScope, block)
