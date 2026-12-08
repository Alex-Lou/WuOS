package app.wuos.remote

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutsTest {
    private fun key(label: String) = GameKeys.named(label)!!.action
    private fun one(s: Shortcut) = Shortcuts.packets(s, now = 1).single().let { Kde.parse(it)!! }

    @Test fun ctrlCGoesExactlyAsBefore() {
        val p = Shortcuts.packets(Shortcut(key("C"), ctrl = true), now = 7).single()
        assertEquals(Kde.packet(Kde.MOUSE, Kde.keyBody(text = "c", ctrl = true), 7), p)
        assertEquals(Kde.packet(Kde.MOUSE, Kde.keyBody(key = Kde.Key.ESCAPE), 7), Shortcuts.packets(Shortcut(key("Échap")), now = 7).single())
        assertEquals(Kde.packet(Kde.MOUSE, Kde.keyBody(key = Kde.Key.TAB), 7), Shortcuts.packets(Shortcut(key("Tab")), now = 7).single())
    }

    @Test fun theDefaultsAreTheOldBar() {
        assertEquals(listOf("Clic droit", "Échap", "Ctrl+C", "Ctrl+V", "Ctrl+Z", "Tab"), Shortcuts.DEFAULT.map { it.label })
        assertEquals("true", one(Shortcuts.DEFAULT[0]).body["rightclick"].toString())
    }

    @Test fun modifiersAreFlagsAndNamedInOrder() {
        val s = Shortcut(key("T"), ctrl = true, alt = true, shift = true, win = true)
        assertEquals("Ctrl+Alt+Maj+Win+T", s.label)
        val b = one(s).body
        assertEquals("t", (b["key"] as JsonPrimitive).content)
        for (f in listOf("ctrl", "alt", "shift", "super")) assertEquals(f, true, (b[f] as JsonPrimitive).booleanOrNull)
        assertEquals("F5", Shortcut(key("F5")).label)
    }

    @Test fun specialKeysAndFunctionKeys() {
        assertEquals(21, Shortcuts.special(0x3B, false)) // F1
        assertEquals(30, Shortcuts.special(0x44, false)) // F10
        assertEquals(31, Shortcuts.special(0x57, false)) // F11
        assertEquals(32, Shortcuts.special(0x58, false)) // F12
        assertEquals(Kde.Key.DELETE, Shortcuts.special(0x53, true))
        assertNull(Shortcuts.special(0x53, false)) // the keypad's « . », not Suppr
        assertEquals(Kde.Key.LEFT, (one(Shortcut(key("←"), alt = true)).body["specialKey"] as JsonPrimitive).intOrNull)
        assertEquals(" ", Shortcuts.text(0x39, false))
        assertEquals("a", Shortcuts.text(0x10, false)) // AZERTY's A
        assertEquals("7", Shortcuts.text(0x08, false))
    }

    @Test fun keysTheMousepadCannotNameGoByTheirPlace() {
        val s = Shortcut(key("Inser"), ctrl = true, shift = true)
        val keys = Shortcuts.places(s)
        assertEquals(
            listOf(
                GameInput.Key(0x1D, true), GameInput.Key(0x2A, true), GameInput.Key(0x52, true, true),
                GameInput.Key(0x52, false, true), GameInput.Key(0x2A, false), GameInput.Key(0x1D, false),
            ),
            keys,
        )
        fun bodies(l: List<String>) = l.map { Kde.parse(it)!!.let { p -> p.type to p.body } }
        assertEquals(bodies(keys.map(Kde::game)), bodies(Shortcuts.packets(s)))
        // Win is E0 5B.
        assertEquals(GameInput.Key(0x5B, true, true), Shortcuts.places(Shortcut(key("²"), win = true)).first())
    }

    @Test fun mouseActions() {
        assertEquals(true, (one(Shortcut(PadAction.mouse(0))).body["singleclick"] as JsonPrimitive).booleanOrNull)
        assertEquals(true, (one(Shortcut(PadAction.mouse(2))).body["middleclick"] as JsonPrimitive).booleanOrNull)
        val wheel = Kde.parse(Shortcuts.packets(Shortcut(PadAction.wheel(true))).single())!!
        assertEquals(Kde.MOUSE, wheel.type)
        assertEquals(-Kde.WHEEL_NOTCH, (wheel.body["dy"] as JsonPrimitive).intOrNull)
        assertEquals("Clic droit", Shortcut(PadAction.mouse(1), ctrl = true).label) // modifiers are for keys only
    }

    @Test fun moveAddRemove() {
        val l = Shortcuts.DEFAULT
        assertEquals(listOf("Échap", "Clic droit"), Shortcuts.move(l, 0, 1).take(2).map { it.label })
        assertEquals("Clic droit", Shortcuts.move(l, 0, l.lastIndex).last().label)
        assertEquals(l, Shortcuts.move(l, 0, 99))
        assertEquals(l, Shortcuts.move(l, -1, 0))
    }

    @Test fun keptReadBackAndRubbishIsNull() {
        val l = listOf(Shortcut(key("F")), Shortcut(PadAction.wheel(false)), Shortcut(key("Z"), ctrl = true, shift = true))
        assertEquals(l, Shortcuts.decode(Shortcuts.encode(l)))
        assertEquals(Shortcuts.DEFAULT, Shortcuts.decode(null))
        assertEquals(emptyList<Shortcut>(), Shortcuts.decode(Shortcuts.encode(emptyList())))
        assertNull(Shortcuts.decode("{nope"))
        assertNull(Shortcuts.decode("""{"items":"many"}"""))
        // Senseless ones dropped, modifiers dropped from mouse actions, at most MAX.
        val odd = Shortcuts.sane(listOf(Shortcut(PadAction("key", 999)), Shortcut(PadAction.mouse(1), ctrl = true), Shortcut(PadAction.xbox(Xbox.A))))
        assertEquals(listOf(Shortcut(PadAction.mouse(1))), odd)
        assertTrue(Shortcuts.sane(List(50) { Shortcut(key("A")) }).size == Shortcuts.MAX)
    }
}
