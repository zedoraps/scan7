package net.moesli.scan7.ui.stats

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Sharing a story card: without a captured bitmap it fails quietly, and the software fallback draws the whole card. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class ShareCardTest {
    @get:Rule
    val compose = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val files get() = app.cacheDir.resolve("story").listFiles().orEmpty().toList()

    @Test
    fun noBitmap_isAFailure_notACrash() = runBlocking {
        assertFalse(shareCard(app, null, Color.Black, "Share"))
        assertTrue(files.isEmpty())
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun aCard_opensTheShareSheetWithAFile() = runBlocking {
        val card = Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888)
        assertTrue(shareCard(compose.activityOrApp(), card, Color.Black, "Share"))
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(app).nextStartedActivity.action)
        assertTrue(files.single().length() > 0)
    }

    /** Robolectric's activity needs no NEW_TASK flag; the application context would. */
    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.activityOrApp(): android.content.Context {
        var context: android.content.Context? = null
        setContent { context = androidx.compose.ui.platform.LocalContext.current }
        waitForIdle()
        return checkNotNull(context)
    }

    /** Children in layers of their own (avatars, animations: alpha, rotation) are drawn too, and the screen still gets its content. */
    @Test
    fun softwareCard_hasTheContentAndItsLayers_andTheScreenKeepsIts() {
        val target = SoftwareCard(IntSize(100, 140))
        compose.setContent {
            Box(
                Modifier
                    .size(100.dp)
                    .testTag("card")
                    .drawWithContent {
                        drawInto(target.image) {
                            drawRect(Color.Blue)
                            this@drawWithContent.drawContent()
                        }
                        drawContent()
                    },
            ) {
                Box(Modifier.size(20.dp).background(Color.Red))
                Box(Modifier.offset(40.dp, 40.dp).size(20.dp).graphicsLayer { rotationZ = 90f }.background(Color.Green))
                Box(Modifier.offset(80.dp, 80.dp).size(20.dp).alpha(0f).background(Color.White))
                Box(Modifier.fillMaxSize())
            }
        }
        // Capturing draws a frame (nothing else does on the JVM).
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        val image = target.image.asAndroidBitmap()
        assertEquals(Color.Red.toArgb(), image.getPixel(10, 10))
        assertEquals(Color.Green.toArgb(), image.getPixel(50, 50))
        assertEquals(Color.Blue.toArgb(), image.getPixel(90, 90))
        // The footer below the content.
        assertEquals(Color.Blue.toArgb(), image.getPixel(50, 130))
        assertEquals(Color.Red.toArgb(), screen.getPixel(10, 10))
        assertEquals(Color.Green.toArgb(), screen.getPixel(50, 50))
    }
}
