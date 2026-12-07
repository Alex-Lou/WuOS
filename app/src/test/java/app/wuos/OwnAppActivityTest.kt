package app.wuos

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.wuos.apps.OwnApp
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
