package app.wuos.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameKeysTest {
    private fun scan(label: String) = GameKeys.named(label)!!

    @Test fun azertyLettersAreTheirPlaces() {
        // The places of a QWERTY's W, A, S, D, Z, M, Q are AZERTY's Z, Q, S, D, W, ',', A.
        assertEquals(0x11, scan("Z").scan)
        assertEquals(0x1E, scan("Q").scan)
        assertEquals(0x1F, scan("S").scan)
        assertEquals(0x20, scan("D").scan)
        assertEquals(0x10, scan("A").scan)
        assertEquals(0x2C, scan("W").scan)
        assertEquals(0x27, scan("M").scan)
        assertEquals(0x12, scan("E").scan)
        assertEquals(0x13, scan("R").scan)
        assertEquals(0x2E, scan("C").scan)
        assertEquals(0x31, scan("N").scan)
        assertEquals(26, GameKeys.letters.size)
    }

    @Test fun digitsFunctionKeysAndOthers() {
        assertEquals(0x02, scan("1").scan)
        assertEquals(0x0B, scan("0").scan)
        assertEquals(0x3B, scan("F1").scan)
        assertEquals(0x44, scan("F10").scan)
        assertEquals(0x57, scan("F11").scan)
        assertEquals(0x58, scan("F12").scan)
        assertEquals(0x39, scan("Espace").scan)
        assertEquals(0x2A, scan("Maj gauche").scan)
        assertEquals(0x1D, scan("Ctrl gauche").scan)
        assertEquals(0x38, scan("Alt").scan)
        assertEquals(0x0F, scan("Tab").scan)
        assertEquals(0x01, scan("Échap").scan)
        assertEquals(0x1C, scan("Entrée").scan)
    }

    @Test fun extendedKeysAreMarked() {
        for (k in listOf("↑", "←", "↓", "→", "Ctrl droite", "Alt Gr", "Suppr")) assertTrue(k, scan(k).extended)
        for (k in listOf("Z", "Ctrl gauche", "Alt", "Entrée", "F12")) assertFalse(k, scan(k).extended)
        assertEquals(KeyChoice("↑", 0x48, true), scan("↑"))
        assertEquals(KeyChoice("→", 0x4D, true), scan("→"))
        // Same scan code, another key.
        assertEquals("Ctrl gauche", GameKeys.label(0x1D, false))
        assertEquals("Ctrl droite", GameKeys.label(0x1D, true))
    }

    @Test fun everyKeyIsOnceAndSendable() {
        val places = GameKeys.all.map { it.scan to it.extended }
        assertEquals(places.size, places.toSet().size)
        assertEquals(GameKeys.all.size, GameKeys.all.map { it.label }.toSet().size)
        assertTrue(GameKeys.all.all { it.action.valid })
    }

    @Test fun labelsOfActions() {
        assertEquals("Z", PadAction.key(0x11).label)
        assertEquals("Touche 5C", PadAction.key(0x5C).label)
        assertEquals("Clic droit", PadAction.mouse(1).label)
        assertEquals("Molette ↑", PadAction.wheel(true).label)
        assertNull(GameKeys.named("Hyper"))
    }
}
