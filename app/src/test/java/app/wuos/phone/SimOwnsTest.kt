package app.wuos.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SimOwnsTest {
    private val one = Sim("SIM 1 · Orange", 3, "acc-1", setOf("3", "acc-1", "8933010012345678901"))
    private val two = Sim("SIM 2 · Free", 4, "acc-2", setOf("4", "acc-2"))

    @Test fun aCallFindsItsSimWhateverNameItCarries() {
        assertTrue(one.owns("acc-1")) // the phone account
        assertTrue(two.owns("4")) // the subscription id
        assertTrue(one.owns("8933010012345678901F")) // the ICCID, with an F
        assertTrue(one.owns("893301001234567890")) // the ICCID, without its last digit
        assertFalse(two.owns("acc-1"))
        assertFalse(one.owns(null))
        assertFalse(one.owns(""))
    }

    @Test fun theShortNameOnlyWithTwoSims() {
        assertEquals("SIM 2", app.wuos.ui.simShort(listOf(one, two), "4"))
        assertEquals(null, app.wuos.ui.simShort(listOf(one), "3"))
        assertEquals(null, app.wuos.ui.simShort(listOf(one, two), "unknown"))
    }
}
