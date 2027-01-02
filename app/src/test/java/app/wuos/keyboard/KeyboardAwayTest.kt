package app.wuos.keyboard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class KeyboardAwayTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    @Test fun theKeyboardIsToldEachTimeUntilItStopsListening() {
        val asked = mutableListOf<Long>()
        val stop = KeyboardAway.listen(context) { asked += it }
        KeyboardAway.everywhere(context); idle()
        assertEquals(1, asked.size)
        assertTrue(asked[0] > 0)
        stop(); stop()
        KeyboardAway.everywhere(context); idle()
        assertEquals(1, asked.size)
    }

    @Test fun oneOpenedSinceStays() {
        assertTrue(KeyboardAway.goes(openedAt = 100, askedAt = 200))
        assertFalse(KeyboardAway.goes(openedAt = 250, askedAt = 200)) // the home's search touched right after
    }
}
