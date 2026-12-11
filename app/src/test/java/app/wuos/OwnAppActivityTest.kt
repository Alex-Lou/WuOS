package app.wuos

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.wuos.apps.OwnApp
import app.wuos.gallery.GalleryOpen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class OwnAppActivityTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun itsWindowIsADocumentOfItsOwn() {
        val i = OwnAppActivity.intent(app, OwnApp.MAIL)
        assertEquals("wuos://app/mail", i.dataString)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test
    fun theCameraHasAWindowOfItsOwn() {
        // In its own process (the manifest's « :camera »), still a document of its own.
        val i = OwnAppActivity.intent(app, OwnApp.CAMERA)
        assertEquals(CameraActivity::class.java.name, i.component?.className)
        assertEquals("wuos://app/camera", i.dataString)
        assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
    }

    @Test
    fun theGalleryIsToldWhichPhotoToShow() {
        GalleryOpen.pending = null
        val intent = OwnAppActivity.intent(app, OwnApp.GALLERY).putExtra("app.wuos.media", 42L).putExtra("app.wuos.media.video", true)
        val window = Robolectric.buildActivity(OwnAppActivity::class.java, intent).create()
        assertEquals(GalleryOpen.Target(42L, true), GalleryOpen.pending)
        GalleryOpen.pending = null
        window.destroy()
    }

    @Test
    fun theCalculatorOpensInItsWindow() {
        val window = Robolectric.buildActivity(OwnAppActivity::class.java, OwnAppActivity.intent(app, OwnApp.CALC)).setup()
        assertFalse(window.get().isFinishing)
        // Closed again: the Watchdog it started stops (else it would trip later in this test run).
        window.pause().stop().destroy()
    }

    @Test
    fun anAddressNotOursClosesAtOnce() {
        val intent = Intent(app, OwnAppActivity::class.java).setData(Uri.parse("wuos://app/phone"))
        val activity = Robolectric.buildActivity(OwnAppActivity::class.java, intent).setup().get()
        assertTrue(activity.isFinishing)
    }
}
