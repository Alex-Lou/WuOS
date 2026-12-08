package app.wuos.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesTest {
    private val mine = PadSetup(
        buttons = listOf(PadButton("tir", "Feu", PadAction.mouse(0), PadMode.HOLD.id, 0.7f, 0.6f, 90f)),
        camera = CameraSetup(sensitivity = 0.4f, invertY = true),
        fill = true,
    )

    @Test fun theOldGamepadBecomesTheFirstProfile() {
        val loaded = ProfileStore.load(null, PadStore.encode(mine))
        assertFalse(loaded.corrupt)
        val p = loaded.profiles
        assertEquals(mine, p.current.pad)
        assertEquals(PadType.KEYS, p.current.padType)
        assertEquals(PadType.XBOX, p.list[1].padType)
        assertTrue(p.current.fill)
        // Never had one: the defaults.
        assertEquals(PadSetup.DEFAULT, ProfileStore.load("", null).profiles.current.pad)
    }

    @Test fun roundTripKeepsEverything() {
        var p = ProfileStore.fresh(PadStore.encode(mine))
        p = ProfileStore.rename(p, "p1", "Once Human")
        p = ProfileStore.update(p, p.list[1].copy(xbox = XboxSetup(right = XboxSetup.CAMERA, sensitivity = 2f, invertY = true, triggerDrag = true, fill = true,
            buttons = listOf(Xbox.control(Xbox.A, 0.1f, 0.2f, 70f)))))
        p = ProfileStore.choose(p, "p2")
        val back = ProfileStore.load(ProfileStore.encode(p), null)
        assertFalse(back.corrupt)
        assertEquals(p, back.profiles)
        assertEquals("p2", back.profiles.current.id)
        assertTrue(back.profiles.current.xbox.camera)
    }

    @Test fun corruptTextIsSaidAndFallsBackToTheOldGamepad() {
        for (bad in listOf("{", "nope", "[]", """{"list":[]}""", """{"list":"x"}""", """{"list":[{"name":"no id"}]}""")) {
            val l = ProfileStore.load(bad, PadStore.encode(mine))
            assertTrue(bad, l.corrupt)
            assertEquals(bad, mine, l.profiles.current.pad)
        }
    }

    @Test fun oddProfilesAreMended() {
        val text = """{"version":9,"chosen":"gone","list":[
            {"id":"a","name":"  ","type":"spaceship","pad":{"camera":{"sensitivity":99}}},
            {"id":"a","name":"Xbox","type":"xbox","xbox":{"right":"tail","sensitivity":-4,"buttons":[
                {"id":"q","label":"Zz","action":{"kind":"xbox","code":4096},"x":5,"y":0.5,"size":10},
                {"id":"r","label":"dup","action":{"kind":"xbox","code":4096}},
                {"id":"s","label":"key","action":{"kind":"key","code":17}}]}}]}"""
        val p = ProfileStore.load(text, null).profiles
        assertEquals(2, p.list.size)
        assertEquals("a", p.chosen) // the one chosen is gone: the first
        assertEquals("Manette", p.list[0].name)
        assertEquals(PadType.KEYS, p.list[0].padType)
        assertEquals(Camera.FASTEST, p.list[0].pad.camera.sensitivity)
        assertTrue(p.list[1].id != "a") // ids unique
        val x = p.list[1].xbox
        assertEquals(XboxSetup.STICK, x.right)
        assertEquals(Xbox.SENS_MIN, x.sensitivity)
        assertEquals(listOf("a"), x.buttons.map { it.id }) // one A, named as it is; keys dropped
        assertEquals("A", x.buttons[0].label)
        assertEquals(1f, x.buttons[0].x)
        assertEquals(PadSetup.MIN_SIZE, x.buttons[0].size)
        assertEquals(ProfileStore.VERSION, p.version)
    }

    @Test fun keyboardProfilesTakeNoXboxButtons() {
        val s = PadStore.sane(PadSetup(buttons = listOf(Xbox.control(Xbox.A, 0.5f, 0.5f, 60f))))
        assertTrue(s.buttons.isEmpty())
    }

    @Test fun duplicateRenameAddDelete() {
        var p = ProfileStore.fresh(null)
        p = ProfileStore.duplicate(p, "p1")
        assertEquals(3, p.list.size)
        assertEquals("Ma manette (copie)", p.current.name)
        assertEquals(p.list[1].id, p.chosen) // right after it, chosen
        assertEquals(p.list[0].pad, p.list[1].pad)

        p = ProfileStore.add(p, PadType.XBOX)
        assertEquals(PadType.XBOX, p.current.padType)
        assertEquals("Manette Xbox", p.current.name)
        assertEquals(4, p.list.map { it.id }.toSet().size)

        p = ProfileStore.rename(p, p.chosen, "  Bureau-jeu une très longue appellation  ")
        assertEquals(ProfileStore.NAME_MAX, p.current.name.length)
        assertEquals("Manette", ProfileStore.rename(p, p.chosen, "   ").current.name)

        val last = p.chosen
        p = ProfileStore.delete(p, last)
        assertEquals(3, p.list.size)
        assertTrue(p.list.none { it.id == last })
        assertEquals(p.list.last().id, p.chosen) // its neighbour

        var one = ProfileStore.fresh(null)
        one = ProfileStore.delete(one, "p2")
        assertEquals(one, ProfileStore.delete(one, "p1")) // never the last one
        assertEquals(one, ProfileStore.choose(one, "nope"))
    }

    @Test fun neverMoreThanMax() {
        var p = ProfileStore.fresh(null)
        repeat(30) { p = ProfileStore.add(p, PadType.KEYS) }
        assertEquals(ProfileStore.MAX, p.list.size)
        assertEquals(p, ProfileStore.duplicate(p, p.chosen))
    }
}
