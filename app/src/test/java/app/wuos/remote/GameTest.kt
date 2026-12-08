package app.wuos.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StickTest {
    private val r = 100f

    @Test fun restingThumbHoldsNothing() {
        assertEquals(emptySet<Int>(), Stick.keys(0f, 0f, r, sprint = true))
        assertEquals(emptySet<Int>(), Stick.keys(20f, -10f, r, sprint = true))
        assertEquals(emptySet<Int>(), Stick.keys(50f, 0f, 0f, sprint = true))
    }

    @Test fun fourWaysAndDiagonals() {
        assertEquals(setOf(Scan.W), Stick.keys(0f, -60f, r, sprint = false))
        assertEquals(setOf(Scan.S), Stick.keys(0f, 60f, r, sprint = false))
        assertEquals(setOf(Scan.A), Stick.keys(-60f, 0f, r, sprint = false))
        assertEquals(setOf(Scan.D), Stick.keys(60f, 0f, r, sprint = false))
        assertEquals(setOf(Scan.W, Scan.D), Stick.keys(45f, -45f, r, sprint = false))
        assertEquals(setOf(Scan.W, Scan.A), Stick.keys(-45f, -45f, r, sprint = false))
        assertEquals(setOf(Scan.S, Scan.A), Stick.keys(-45f, 45f, r, sprint = false))
        assertEquals(setOf(Scan.S, Scan.D), Stick.keys(45f, 45f, r, sprint = false))
        // A little off straight up is still straight up.
        assertEquals(setOf(Scan.W), Stick.keys(15f, -60f, r, sprint = false))
    }

    @Test fun sprintsOnlyAtTheEdgeAndWhenWanted() {
        assertEquals(setOf(Scan.W), Stick.keys(0f, -80f, r, sprint = true))
        assertEquals(setOf(Scan.W, Scan.SHIFT), Stick.keys(0f, -95f, r, sprint = true))
        assertEquals(setOf(Scan.W, Scan.SHIFT), Stick.keys(0f, -300f, r, sprint = true))
        assertEquals(setOf(Scan.W), Stick.keys(0f, -300f, r, sprint = false))
    }
}

class GamePadTest {
    @Test fun stickSendsOnlyWhatChanges() {
        val pad = GamePad()
        assertEquals(listOf(GameInput.Key(Scan.W, true)), pad.stick(setOf(Scan.W)))
        assertEquals(emptyList<GameInput>(), pad.stick(setOf(Scan.W)))
        assertEquals(listOf(GameInput.Key(Scan.D, true)), pad.stick(setOf(Scan.W, Scan.D)))
        assertEquals(listOf(GameInput.Key(Scan.W, false), GameInput.Key(Scan.D, false)), pad.stick(emptySet()))
        assertFalse(pad.holding)
    }

    @Test fun aKeyTapIsDownThenUp() {
        val pad = GamePad()
        assertEquals(listOf(GameInput.Key(Scan.SPACE, true)), pad.press(Scan.SPACE))
        assertTrue(pad.holding)
        assertEquals(listOf(GameInput.Key(Scan.SPACE, false)), pad.lift(Scan.SPACE))
        assertFalse(pad.holding)
    }

    @Test fun fireHoldsTheLeftButton() {
        val pad = GamePad()
        assertEquals(listOf(GameInput.Button("left", true)), pad.fire(true))
        assertEquals(emptyList<GameInput>(), pad.fire(true))
        assertEquals(listOf(GameInput.Button("left", false)), pad.fire(false))
        assertEquals(emptyList<GameInput>(), pad.fire(false))
    }

    @Test fun aimToggles() {
        val pad = GamePad()
        assertEquals(listOf(GameInput.Button("right", true)), pad.aim())
        assertTrue(pad.aiming && pad.holding)
        assertEquals(listOf(GameInput.Button("right", false)), pad.aim())
        assertFalse(pad.aiming || pad.holding)
    }

    @Test fun releaseLetsGoOfAllAndNoStrayUpFollows() {
        val pad = GamePad()
        pad.stick(setOf(Scan.W, Scan.SHIFT)); pad.press(Scan.E); pad.fire(true); pad.aim()
        assertEquals(listOf(GameInput.Release), pad.release())
        assertFalse(pad.holding || pad.aiming || pad.firing)
        // The fingers lifted afterwards say nothing more.
        assertEquals(emptyList<GameInput>(), pad.lift(Scan.E))
        assertEquals(emptyList<GameInput>(), pad.fire(false))
        assertEquals(emptyList<GameInput>(), pad.stick(emptySet()))
        // Aim starts again from « not held ».
        assertEquals(listOf(GameInput.Button("right", true)), pad.aim())
    }

    @Test fun packetsAreWhatWuLinkReads() {
        fun body(s: String) = Json.parseToJsonElement(s).jsonObject
        val key = Kde.parse(Kde.game(GameInput.Key(0x11, true)))!!
        assertEquals("wulink.key", key.type)
        assertEquals(body("""{"scan":17,"down":true}"""), key.body)
        val button = Kde.parse(Kde.game(GameInput.Button("left", false)))!!
        assertEquals("wulink.button", button.type)
        assertEquals(body("""{"button":"left","down":false}"""), button.body)
        val release = Kde.parse(Kde.game(GameInput.Release))!!
        assertEquals("wulink.release", release.type)
        assertTrue(release.body.isEmpty())
        val held = Kde.parse(Kde.packet(Kde.GAME_HELD))!!
        assertEquals("wulink.held", held.type)
        assertTrue(held.body.isEmpty())
    }
}

class CameraTest {
    @Test fun gainGrowsWithSpeedUpToItsLimit() {
        assertEquals(1f, Camera.gain(1f, 0f), 1e-6f)
        assertEquals(1.5f, Camera.gain(1f, 1f), 1e-6f)
        assertEquals(3f, Camera.gain(1f, 100f), 1e-6f)
        assertEquals(0.4f, Camera.gain(0.4f, 0f), 1e-6f)
        // Out of the slider's range: kept inside.
        assertEquals(Camera.SLOWEST, Camera.gain(0f, 0f), 1e-6f)
        assertEquals(Camera.FASTEST, Camera.gain(10f, 0f), 1e-6f)
    }

    @Test fun aTapOrAJitterMovesNothing() {
        val c = Camera()
        c.down(100f, 100f)
        c.move(101f, 100.5f, 8)
        c.move(100f, 101f, 8)
        assertNull(c.take(1000))
    }

    @Test fun movesPastTheDeadZoneWithoutAJump() {
        val c = Camera()
        c.down(0f, 0f)
        c.move(3f, 0f, 8) // leaves the dead-zone: counts from here
        assertNull(c.take(1000))
        c.move(13f, 0f, 1000) // 10 dp slowly: about 10 × COUNTS
        assertEquals((10 * Camera.COUNTS).toInt() to 0, c.take(2000))
    }

    @Test fun keepsWhatIsTooSmallToSend() {
        val c = Camera(sensitivity = 0.2f)
        c.down(0f, 0f)
        c.move(0f, 5f, 1000)
        var y = 5f
        var sent = 0
        var now = 0L
        // 100 slow steps of 0.5 dp at 0.2×: 0.15 counts each, 15 in all.
        repeat(100) {
            y += 0.5f
            c.move(0f, y, 1000)
            now += 100
            c.take(now)?.let { sent += it.second }
        }
        assertEquals(15, sent)
    }

    @Test fun sendsAtMostEvery8ms() {
        val c = Camera()
        c.down(0f, 0f)
        c.move(5f, 0f, 1000)
        c.move(15f, 0f, 1000)
        assertTrue(c.take(100) != null)
        c.move(25f, 0f, 1000)
        assertNull(c.take(100 + Camera.EVERY - 1)) // too soon: kept…
        c.move(35f, 0f, 1000)
        // …and sent together: both moves in one.
        assertEquals((20 * Camera.COUNTS).toInt() to 0, c.take(100 + Camera.EVERY))
    }

    @Test fun fastSwipesGoFurther() {
        fun counts(ms: Long): Int {
            val c = Camera()
            c.down(0f, 0f)
            c.move(5f, 0f, 8)
            c.move(45f, 0f, ms)
            return c.take(1000)!!.first
        }
        assertTrue(counts(10) > counts(1000))
    }
}
