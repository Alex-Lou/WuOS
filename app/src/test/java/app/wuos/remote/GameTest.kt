package app.wuos.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val Z = PadAction.key(0x11)
private val Q = PadAction.key(0x1E)
private val S = PadAction.key(0x1F)
private val D = PadAction.key(0x20)
private val SHIFT = PadAction.key(0x2A)

class StickTest {
    private val r = 100f
    private val zqsd = StickKeys()
    private val walk = StickKeys(sprintOn = false)

    @Test fun restingThumbHoldsNothing() {
        assertEquals(emptySet<PadAction>(), Stick.keys(0f, 0f, r, zqsd))
        assertEquals(emptySet<PadAction>(), Stick.keys(20f, -10f, r, zqsd))
        assertEquals(emptySet<PadAction>(), Stick.keys(50f, 0f, 0f, zqsd))
    }

    @Test fun fourWaysAndDiagonalsAreZqsdByDefault() {
        assertEquals(setOf(Z), Stick.keys(0f, -60f, r, walk))
        assertEquals(setOf(S), Stick.keys(0f, 60f, r, walk))
        assertEquals(setOf(Q), Stick.keys(-60f, 0f, r, walk))
        assertEquals(setOf(D), Stick.keys(60f, 0f, r, walk))
        assertEquals(setOf(Z, D), Stick.keys(45f, -45f, r, walk))
        assertEquals(setOf(Z, Q), Stick.keys(-45f, -45f, r, walk))
        assertEquals(setOf(S, Q), Stick.keys(-45f, 45f, r, walk))
        assertEquals(setOf(S, D), Stick.keys(45f, 45f, r, walk))
        // A little off straight up is still straight up.
        assertEquals(setOf(Z), Stick.keys(15f, -60f, r, walk))
    }

    @Test fun sprintsOnlyAtTheEdgeAndWhenWanted() {
        assertEquals(setOf(Z), Stick.keys(0f, -80f, r, zqsd))
        assertEquals(setOf(Z, SHIFT), Stick.keys(0f, -95f, r, zqsd))
        assertEquals(setOf(Z, SHIFT), Stick.keys(0f, -300f, r, zqsd))
        assertEquals(setOf(Z), Stick.keys(0f, -300f, r, walk))
    }

    @Test fun keysAreTheOwnersOwn() {
        val arrows = StickKeys(up = GameKeys.named("↑")!!.action, sprint = GameKeys.named("Ctrl gauche")!!.action)
        assertEquals(setOf(PadAction.key(0x48, true), PadAction.key(0x1D)), Stick.keys(0f, -300f, r, arrows))
    }
}

class GamePadTest {
    private fun button(mode: PadMode, action: PadAction = PadAction.key(0x39), id: String = "b") = PadButton(id, "B", action, mode.id)
    private fun key(scan: Int, down: Boolean) = GameInput.Key(scan, down)

    @Test fun stickSendsOnlyWhatChanges() {
        val pad = GamePad()
        assertEquals(listOf(key(0x11, true)), pad.stick(setOf(Z)))
        assertEquals(emptyList<GameInput>(), pad.stick(setOf(Z)))
        assertEquals(listOf(key(0x20, true)), pad.stick(setOf(Z, D)))
        assertEquals(listOf(key(0x11, false), key(0x20, false)), pad.stick(emptySet()))
        assertFalse(pad.holding)
    }

    @Test fun holdIsDownWhileTheFingerIs() {
        val pad = GamePad()
        val b = button(PadMode.HOLD)
        assertEquals(listOf(key(0x39, true)), pad.touch(b))
        assertTrue(pad.holding && "b" in pad.on)
        assertEquals(listOf(key(0x39, false)), pad.lift(b))
        assertFalse(pad.holding)
        assertEquals(emptyList<GameInput>(), pad.tapEnd(b))
    }

    @Test fun tapLetsGoByItselfNotWithTheFinger() {
        val pad = GamePad()
        val b = button(PadMode.TAP)
        assertEquals(listOf(key(0x39, true)), pad.touch(b))
        assertEquals(emptyList<GameInput>(), pad.lift(b)) // the finger leaves: nothing yet
        assertTrue(pad.holding)
        assertEquals(listOf(key(0x39, false)), pad.tapEnd(b))
        assertEquals(emptyList<GameInput>(), pad.tapEnd(b))
        assertFalse(pad.holding)
    }

    @Test fun toggleHoldsAtOneTouchAndLetsGoAtTheNext() {
        val pad = GamePad()
        val aim = button(PadMode.TOGGLE, PadAction.mouse(1), "viser")
        assertEquals(listOf(GameInput.Button("right", true)), pad.touch(aim))
        assertEquals(emptyList<GameInput>(), pad.lift(aim))
        assertEquals(setOf("viser"), pad.on)
        assertEquals(listOf(GameInput.Button("right", false)), pad.touch(aim))
        assertEquals(emptyList<GameInput>(), pad.lift(aim))
        assertFalse(pad.holding)
    }

    @Test fun theWheelTurnsANotchEachTouchWhateverTheMode() {
        val pad = GamePad()
        for (mode in PadMode.entries) {
            val b = button(mode, PadAction.wheel(true))
            assertEquals(listOf(GameInput.Wheel(true)), pad.touch(b))
            assertEquals(emptyList<GameInput>(), pad.lift(b))
            assertEquals(emptyList<GameInput>(), pad.tapEnd(b))
            assertFalse(pad.holding)
        }
    }

    @Test fun aKeyHeldTwiceGoesUpOnlyWhenNoneHoldsIt() {
        val pad = GamePad()
        val sprint = button(PadMode.HOLD, SHIFT, "courir")
        pad.stick(setOf(Z, SHIFT))
        assertEquals(emptyList<GameInput>(), pad.touch(sprint))
        assertEquals(listOf(key(0x11, false)), pad.stick(emptySet())) // Shift still held by the button
        assertEquals(listOf(key(0x2A, false)), pad.lift(sprint))
    }

    @Test fun extendedKeysSaySo() {
        val pad = GamePad()
        val b = button(PadMode.HOLD, GameKeys.named("Ctrl droite")!!.action)
        assertEquals(listOf(GameInput.Key(0x1D, true, extended = true)), pad.touch(b))
    }

    @Test fun releaseLetsGoOfAllAndNoStrayUpFollows() {
        val pad = GamePad()
        val e = button(PadMode.HOLD, PadAction.key(0x12), "e")
        val aim = button(PadMode.TOGGLE, PadAction.mouse(1), "viser")
        pad.stick(setOf(Z, SHIFT)); pad.touch(e); pad.touch(aim)
        assertEquals(listOf(GameInput.Release), pad.release())
        assertFalse(pad.holding)
        // The fingers lifted afterwards say nothing more.
        assertEquals(emptyList<GameInput>(), pad.lift(e))
        assertEquals(emptyList<GameInput>(), pad.stick(emptySet()))
        // Aim starts again from « not held ».
        assertEquals(listOf(GameInput.Button("right", true)), pad.touch(aim))
    }

    @Test fun packetsAreWhatWuLinkReads() {
        fun body(s: String) = Json.parseToJsonElement(s).jsonObject
        val key = Kde.parse(Kde.game(GameInput.Key(0x11, true)))!!
        assertEquals("wulink.key", key.type)
        assertEquals(body("""{"scan":17,"down":true}"""), key.body)
        val arrow = Kde.parse(Kde.game(GameInput.Key(0x48, false, extended = true)))!!
        assertEquals(body("""{"scan":72,"down":false,"extended":true}"""), arrow.body)
        val button = Kde.parse(Kde.game(GameInput.Button("left", false)))!!
        assertEquals("wulink.button", button.type)
        assertEquals(body("""{"button":"left","down":false}"""), button.body)
        // The wheel: KDE Connect's scroll, ∓4 (× -30 on WuLink = ±120, one notch).
        val up = Kde.parse(Kde.game(GameInput.Wheel(true)))!!
        assertEquals("kdeconnect.mousepad.request", up.type)
        assertEquals(body("""{"scroll":true,"dx":0,"dy":-4}"""), up.body)
        assertEquals(body("""{"scroll":true,"dx":0,"dy":4}"""), Kde.parse(Kde.game(GameInput.Wheel(false)))!!.body)
        val release = Kde.parse(Kde.game(GameInput.Release))!!
        assertEquals("wulink.release", release.type)
        assertTrue(release.body.isEmpty())
        val held = Kde.parse(Kde.packet(Kde.GAME_HELD))!!
        assertEquals("wulink.held", held.type)
        assertTrue(held.body.isEmpty())
    }
}

class CameraTest {
    @Test fun linearByDefault() {
        assertEquals(1f, Camera.gain(1f, 0f, acceleration = false), 1e-6f)
        assertEquals(1f, Camera.gain(1f, 100f, acceleration = false), 1e-6f)
        assertEquals(0.4f, Camera.gain(0.4f, 5f, acceleration = false), 1e-6f)
        // Out of the slider's range: kept inside.
        assertEquals(Camera.SLOWEST, Camera.gain(0f, 0f, false), 1e-6f)
        assertEquals(Camera.FASTEST, Camera.gain(10f, 0f, false), 1e-6f)
    }

    @Test fun accelerationWhenAskedUpToItsLimit() {
        assertEquals(1f, Camera.gain(1f, 0f, acceleration = true), 1e-6f)
        assertEquals(1.5f, Camera.gain(1f, 1f, acceleration = true), 1e-6f)
        assertEquals(3f, Camera.gain(1f, 100f, acceleration = true), 1e-6f)
    }

    @Test fun countsAreDpTimesBaseTimesSensitivity() {
        val c = Camera(CameraSetup(sensitivity = 2f))
        c.down(0f, 0f)
        c.move(3f, 0f, 8) // leaves the dead-zone: counts from here
        assertNull(c.take(1000))
        c.move(13f, -5f, 8) // 10 dp right, 5 up, fast: the same as slowly
        assertEquals((10 * Camera.BASE * 2).toInt() to (-5 * Camera.BASE * 2).toInt(), c.take(2000))
    }

    @Test fun fastAndSlowGoAsFarWithoutAcceleration() {
        fun counts(ms: Long, accel: Boolean): Int {
            val c = Camera(CameraSetup(acceleration = accel))
            c.down(0f, 0f)
            c.move(5f, 0f, 8)
            c.move(45f, 0f, ms)
            return c.take(1000)!!.first
        }
        assertEquals(counts(1000, false), counts(10, false))
        assertTrue(counts(10, true) > counts(1000, true))
    }

    @Test fun invertTurnsTheVerticalOnly() {
        val c = Camera(CameraSetup(invertY = true))
        c.down(0f, 0f)
        c.move(3f, 3f, 8)
        c.move(13f, 13f, 8)
        val (x, y) = c.take(1000)!!
        assertEquals((10 * Camera.BASE).toInt(), x)
        assertEquals(-(10 * Camera.BASE).toInt(), y)
    }

    @Test fun aTapOrAJitterMovesNothing() {
        val c = Camera()
        c.down(100f, 100f)
        c.move(101f, 100.5f, 8)
        c.move(100f, 101f, 8)
        assertNull(c.take(1000))
    }

    @Test fun keepsWhatIsTooSmallToSend() {
        val c = Camera(CameraSetup(sensitivity = 0.25f))
        c.down(0f, 0f)
        c.move(0f, 5f, 1000)
        var y = 5f
        var sent = 0
        var now = 0L
        // 100 steps of 0.5 dp at 0.25× × 0.8: 0.1 count each, 10 in all.
        repeat(100) {
            y += 0.5f
            c.move(0f, y, 1000)
            now += 100
            c.take(now)?.let { sent += it.second }
        }
        assertEquals(10, sent)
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
        assertEquals((20 * Camera.BASE).toInt() to 0, c.take(100 + Camera.EVERY))
    }
}
