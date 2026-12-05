package app.wuos.apps

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallerTest {
    @Test
    fun aWindowClosedWithoutAnswerLeavesTheSessionWhereItWas() {
        assertTrue(Installer.looksDismissed(0.8f, 0.8f))
        assertTrue(Installer.looksDismissed(0.8f, 0.805f))
    }

    @Test
    fun anAnsweredWindowMovesTheSessionOn() {
        assertFalse(Installer.looksDismissed(0.8f, 0.9f))
        assertFalse(Installer.looksDismissed(0f, 0.5f))
    }
}
