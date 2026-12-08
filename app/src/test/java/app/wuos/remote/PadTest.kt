package app.wuos.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class PadStoreTest {
    @Test fun roundTripKeepsEverything() {
        val setup = PadSetup(
            buttons = listOf(
                PadButton("a", "Tir", PadAction.mouse(0), PadMode.HOLD.id, 0.8f, 0.6f, 90f),
                PadButton("b", "Arme", PadAction.wheel(false), PadMode.TAP.id, 0.5f, 0.2f, 50f),
                PadButton("c", "Lampe", GameKeys.named("Ctrl droite")!!.action, PadMode.TOGGLE.id, 0.1f, 0.9f, 44f),
            ),
            stick = StickKeys(up = GameKeys.named("↑")!!.action, sprintOn = false),
            camera = CameraSetup(sensitivity = 0.35f, invertY = true, acceleration = true),
            fill = true,
        )
        assertEquals(setup, PadStore.decode(PadStore.encode(setup)))
        assertEquals(PadSetup.DEFAULT, PadStore.decode(PadStore.encode(PadSetup.DEFAULT)))
    }

    @Test fun nothingOrRubbishGivesTheDefaults() {
        for (bad in listOf(null, "", "   ", "{", "nope", "[]", "42", """{"buttons":"many"}""", """{"camera":{"sensitivity":"fast"}}""")) {
            assertEquals(bad, PadSetup.DEFAULT, PadStore.decode(bad))
        }
    }

    @Test fun unknownFieldsAreIgnoredAndMissingOnesDefault() {
        val s = PadStore.decode("""{"version":7,"theme":"rose","camera":{"sensitivity":2,"vibrate":true}}""")
        assertEquals(2f, s.camera.sensitivity)
        assertEquals(PadSetup.DEFAULT_BUTTONS, s.buttons)
        assertEquals(StickKeys(), s.stick)
        assertEquals(PadSetup.VERSION, s.version)
    }

    @Test fun oddValuesAreMendedAndSenselessButtonsDropped() {
        val s = PadStore.decode(
            """{"buttons":[
                {"id":"x","label":"  ","action":{"kind":"key","code":19},"mode":"spin","x":4,"y":-1,"size":500},
                {"id":"x","label":"Deux","action":{"kind":"mouse","code":1}},
                {"id":"y","label":"Rien","action":{"kind":"key","code":999}},
                {"id":"z","label":"Quoi","action":{"kind":"laser","code":1}}
              ],
              "stick":{"up":{"kind":"wheel","code":1},"sprint":{"kind":"key","code":0}},
              "camera":{"sensitivity":99}}""",
        )
        assertEquals(2, s.buttons.size)
        val first = s.buttons[0]
        assertEquals("R", first.label) // a blank name takes the key's
        assertEquals(PadMode.HOLD, first.padMode)
        assertEquals(1f, first.x); assertEquals(0f, first.y)
        assertEquals(PadSetup.MAX_SIZE, first.size)
        assertTrue(s.buttons[1].id != "x") // ids stay unique
        assertEquals(StickKeys().up, s.stick.up) // the wheel cannot be held
        assertEquals(StickKeys().sprint, s.stick.sprint)
        assertEquals(Camera.FASTEST, s.camera.sensitivity)
    }

    @Test fun newIdsAreFree() {
        assertEquals("b1", PadStore.newId(emptyList()))
        assertEquals("b3", PadStore.newId(listOf("b1", "b2", "tir")))
    }
}

class PadGeometryTest {
    @Test fun sharesToPixelsAndBack() {
        assertEquals(400f, PadGeometry.toPx(0.5f, 800f))
        assertEquals(800f, PadGeometry.toPx(2f, 800f))
        assertEquals(0.25f, PadGeometry.toShare(200f, 800f))
        assertEquals(0f, PadGeometry.toShare(-50f, 800f))
        assertEquals(1f, PadGeometry.toShare(900f, 800f))
        assertEquals(0.5f, PadGeometry.toShare(10f, 0f))
        // The same share on another screen: the same place, in proportion (a turn, another phone).
        assertEquals(PadGeometry.toPx(0.8f, 2400f) / 2400f, PadGeometry.toPx(0.8f, 800f) / 800f, 1e-6f)
    }

    @Test fun aButtonStaysWholeOnTheScreen() {
        assertEquals(30f, PadGeometry.inside(0f, 30f, 800f))
        assertEquals(770f, PadGeometry.inside(800f, 30f, 800f))
        assertEquals(400f, PadGeometry.inside(400f, 30f, 800f))
        assertEquals(25f, PadGeometry.inside(10f, 30f, 50f)) // too small a screen: centred
    }

    @Test fun defaultButtonsAreApartAndOutOfTheJoystick() {
        // A usual phone on its side, in dp.
        for ((w, h) in listOf(780f to 360f, 900f to 400f, 700f to 330f)) {
            val placed = PadSetup.DEFAULT_BUTTONS.map { b ->
                val r = b.size / 2
                Triple(PadGeometry.inside(PadGeometry.toPx(b.x, w), r, w), PadGeometry.inside(PadGeometry.toPx(b.y, h), r, h), r)
            }
            placed.forEachIndexed { i, (x, _, r) ->
                assertTrue("${PadSetup.DEFAULT_BUTTONS[i].id} in the joystick", x - r >= 0.4f * w)
            }
            for (i in placed.indices) for (j in i + 1 until placed.size) {
                val (x1, y1, r1) = placed[i]
                val (x2, y2, r2) = placed[j]
                assertTrue("${PadSetup.DEFAULT_BUTTONS[i].id} / ${PadSetup.DEFAULT_BUTTONS[j].id} at $w×$h", hypot(x1 - x2, y1 - y2) > r1 + r2)
            }
        }
    }

    @Test fun defaultsAreTheAskedOnes() {
        val by = PadSetup.DEFAULT_BUTTONS.associateBy { it.id }
        assertEquals(PadAction.mouse(0), by.getValue("tir").action)
        assertEquals(PadMode.HOLD, by.getValue("tir").padMode)
        assertEquals(PadAction.mouse(1), by.getValue("viser").action)
        assertEquals(PadAction.key(0x39), by.getValue("saut").action)
        assertEquals(PadAction.key(0x13), by.getValue("recharger").action)
        assertEquals(PadAction.key(0x12), by.getValue("interagir").action)
        assertEquals(PadAction.key(0x2E), by.getValue("accroupi").action)
        assertEquals(PadAction.key(0x01), by.getValue("echap").action)
        assertFalse(CameraSetup().acceleration)
    }
}
