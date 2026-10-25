package net.moesli.scan7.camera

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState

/**
 * The volume-down key ("leiser") as a second shutter while a scan camera is shown, like the system
 * camera. Android has no Compose API for hardware keys outside the focused node, so MainActivity
 * hands its key presses (onKeyDown / onKeyUp) to [dispatch]; the camera registers with [VolumeKeyShutter].
 */
object VolumeKeyShutter {
    private var handler: (() -> Unit)? = null

    /** MainActivity.onKeyDown / onKeyUp: `true` = used (the volume stays as it is). */
    fun dispatch(event: KeyEvent): Boolean {
        val shoot = handler ?: return false
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        // Fire once per press (no repeats while held); the up event is swallowed too.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) shoot()
        return true
    }

    internal fun register(onPress: () -> Unit): () -> Unit {
        handler = onPress
        return { if (handler === onPress) handler = null }
    }
}

/** While this is in the composition and [enabled], volume down presses [onPress] (the shutter). */
@Composable
fun VolumeKeyShutterEffect(enabled: Boolean, onPress: () -> Unit) {
    val current = rememberUpdatedState(onPress)
    DisposableEffect(enabled) {
        val unregister = if (enabled) VolumeKeyShutter.register { current.value() } else ({})
        onDispose { unregister() }
    }
}
