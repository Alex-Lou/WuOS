package app.wuos.remote

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class XboxTest {
    private fun near(a: Float, b: Float) = assertEquals(a, b, 1e-3f)

    @Test fun theMaskBitsAreXusbs() {
        assertEquals(listOf(0x1, 0x2, 0x4, 0x8, 0x10, 0x20, 0x40, 0x80, 0x100, 0x200, 0x1000, 0x2000, 0x4000, 0x8000),
            listOf(Xbox.UP, Xbox.DOWN, Xbox.LEFT, Xbox.RIGHT, Xbox.START, Xbox.BACK, Xbox.LS, Xbox.RS, Xbox.LB, Xbox.RB, Xbox.A, Xbox.B, Xbox.X, Xbox.Y))
        // The triggers are not bits of the mask.
        assertEquals(0, (Xbox.LT or Xbox.RT) and 0xFFFF)
    }

    @Test fun stickAxesHaveADeadZoneAndYUp() {
        assertEquals(0f to 0f, Xbox.axes(5f, 5f, 100f)) // resting thumb
        val (x, y) = Xbox.axes(0f, -100f, 100f) // pushed up to the edge
        near(0f, x); near(1f, y)
        val (dx, dy) = Xbox.axes(-300f, 0f, 100f) // beyond the edge: still 1
        near(-1f, dx); near(0f, dy)
        // Just past the dead zone: gentle, from 0.
        val (sx, _) = Xbox.axes(16f, 0f, 100f)
        assertTrue(sx in 0.001f..0.02f)
        // Half-way after the dead zone: half.
        near(0.5f, Xbox.axes(Xbox.DEAD * 100 + (1 - Xbox.DEAD) * 50, 0f, 100f).first)
        // A diagonal never goes past the circle.
        val (ax, ay) = Xbox.axes(100f, 100f, 100f)
        near(1f, hypot(ax, ay))
        assertEquals(0f to 0f, Xbox.axes(1f, 1f, 0f))
        assertEquals(0f to 0f, Xbox.axes(Float.NaN, 1f, 10f))
    }

    @Test fun cameraDragPushesTheRightStickAsFastAsTheFinger() {
        near(0f, Xbox.cameraAxes(0f, 0f, 16, 1f, false).first)
        val (x, y) = Xbox.cameraAxes(8f, -8f, 16, 1f, false) // 0.5 dp/ms right and up
        near(0.3f, x); near(0.3f, y)
        near(-0.3f, Xbox.cameraAxes(8f, -8f, 16, 1f, true).second) // inverted
        near(0.6f, Xbox.cameraAxes(8f, 0f, 16, 2f, false).first) // sensitivity
        near(1f, Xbox.cameraAxes(1000f, 0f, 16, 1f, false).first) // never past the edge
        assertEquals(0f to 0f, Xbox.cameraAxes(5f, 5f, 0, 1f, false))
    }

    @Test fun triggersFullOrBySlide() {
        near(Xbox.TRIGGER_START, Xbox.trigger(0f))
        near(1f, Xbox.trigger(Xbox.TRIGGER_TRAVEL))
        near(0f, Xbox.trigger(-1000f))
        val pad = XboxPad()
        pad.press("rt", Xbox.RT)
        near(1f, pad.state().rt)
        pad.press("lt", Xbox.LT, Xbox.trigger(0f))
        near(0.5f, pad.state().lt)
        pad.pull("lt", 0.8f)
        near(0.8f, pad.state().lt)
        assertEquals(0, pad.state().b)
        pad.release("lt"); pad.release("rt")
        assertEquals(XState.NEUTRAL, pad.state())
    }

    @Test fun buttonsMakeTheMaskEachFingerOnItsOwn() {
        val pad = XboxPad()
        pad.press("a", Xbox.A)
        pad.press("lb", Xbox.LB)
        pad.press("stick-l", Xbox.LS)
        assertEquals(Xbox.A or Xbox.LB or Xbox.LS, pad.state().b)
        pad.release("lb")
        assertEquals(Xbox.A or Xbox.LS, pad.state().b)
        assertEquals(setOf("a", "stick-l"), pad.on)
        pad.left(0.5f, -0.25f); pad.right(2f, Float.NaN)
        val s = pad.state()
        near(0.5f, s.lx); near(-0.25f, s.ly); near(1f, s.rx); near(0f, s.ry)
        pad.neutral()
        assertEquals(XState.NEUTRAL, pad.state())
        assertTrue(pad.on.isEmpty())
    }

    @Test fun atMostOneStateEvery16msAndOnlyOnChange() {
        val send = XSender()
        val a = XState(lx = 0.5f)
        assertEquals(a, send.next(0, a))
        assertNull(send.next(30, a)) // no change
        assertNull(send.next(10, XState(lx = 0.6f))) // too soon
        assertEquals(XState(lx = 0.6f), send.next(16, XState(lx = 0.6f)))
        assertNull(send.next(40, XState(lx = 0.6001f))) // a change too small to count
        send.reset()
        assertEquals(XState(lx = 0.6f), send.next(41, XState(lx = 0.6f))) // after a new plug: sent anyway
    }

    @Test fun aStickIsClickedByATapThenATouch() {
        val c = StickClick()
        assertFalse(c.down(0)); c.up(100, 0f) // a quick tap
        assertTrue(c.down(250)) // touched again soon: clicked
        c.up(2000, 3f)
        assertFalse(c.down(2100)) // after a long slide: not a tap
        c.up(2150, 0f)
        assertFalse(c.down(2600)) // too late
        c.up(3000, 0f) // held too long: not a tap
        assertFalse(c.down(3100))
    }

    @Test fun padPackets() {
        val plug = Kde.parse(Kde.padPlug(true))!!
        assertEquals(Kde.PAD, plug.type)
        assertEquals(true, (plug.body["plug"] as JsonPrimitive).booleanOrNull)
        val st = Kde.parse(Kde.padState(XState(lx = 0.12345f, ly = -1f, rx = 0f, ry = 2f, lt = 0.5f, rt = 1f, b = Xbox.A or Xbox.START)))!!
        val o = st.body["state"] as JsonObject
        fun f(k: String) = (o[k] as JsonPrimitive).floatOrNull!!
        near(0.123f, f("lx")); near(-1f, f("ly")); near(1f, f("ry")); near(0.5f, f("lt")); near(1f, f("rt"))
        assertEquals(0x1010, (o["b"] as JsonPrimitive).intOrNull)
        assertEquals(setOf("lx", "ly", "rx", "ry", "lt", "rt", "b"), o.keys)
    }

    @Test fun thePcsAnswer() {
        assertEquals(Kde.PadReady(true), Kde.padReady(Kde.parse("""{"type":"wulink.padstate","body":{"ready":true}}""")!!.body))
        assertEquals(Kde.PadReady(false, "driver"), Kde.padReady(Kde.parse("""{"type":"wulink.padstate","body":{"ready":false,"reason":"driver"}}""")!!.body))
        assertNull(Kde.padReady(Kde.parse("""{"type":"wulink.padstate","body":{"reason":"error"}}""")!!.body))
    }

    @Test fun theDefaultLayoutIsSaneAndKnown() {
        assertEquals(Xbox.DEFAULT_BUTTONS, ProfileStore.saneXbox(XboxSetup()).buttons)
        assertTrue(Xbox.DEFAULT_BUTTONS.all { it.action.valid && it.x in 0f..1f && it.y in 0f..1f })
        assertEquals(Xbox.DEFAULT_BUTTONS.size, Xbox.DEFAULT_BUTTONS.map { it.id }.toSet().size)
        assertFalse(PadAction.xbox(0x400).valid)
        assertEquals("RT", PadAction.xbox(Xbox.RT).label)
    }
}
