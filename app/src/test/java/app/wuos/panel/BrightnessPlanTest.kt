package app.wuos.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrightnessPlanTest {
    private val phone = BrightnessPlan.Saved(120, auto = true)

    @Test fun noLevelChosenChangesNothing() {
        assertNull(BrightnessPlan.launch(null, phone, null))
        assertNull(BrightnessPlan.restore(null))
    }

    @Test fun remembersThePhoneOnce() {
        val first = BrightnessPlan.launch(null, phone, 30)!!
        assertEquals(phone, first.remember)
        // A second app before the home: what is read now is the first app's level, never kept.
        val second = BrightnessPlan.launch(first.remember, BrightnessPlan.Saved(first.level, auto = false), 90)!!
        assertEquals(phone, second.remember)
        assertEquals(BrightnessPlan.level(90), second.level)
    }

    @Test fun restoresOnlyWhatWasChanged() {
        assertEquals(phone, BrightnessPlan.restore(BrightnessPlan.launch(null, phone, 10)!!.remember))
        assertNull(BrightnessPlan.restore(null))
    }

    @Test fun unreadableBrightnessChangesNothing() {
        assertNull(BrightnessPlan.launch(null, null, 50))
    }

    @Test fun percentToLevel() {
        assertEquals(1, BrightnessPlan.level(0))
        assertEquals(255, BrightnessPlan.level(100))
        assertEquals(255, BrightnessPlan.level(150))
        assertEquals(128, BrightnessPlan.level(50))
    }
}
