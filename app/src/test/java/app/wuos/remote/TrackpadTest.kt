package app.wuos.remote

import app.wuos.remote.Trackpad.Box
import app.wuos.remote.Trackpad.Pt
import app.wuos.remote.Trackpad.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackpadTest {
    private fun near(a: Float, b: Float, eps: Float = 1e-3f) = assertEquals(a, b, eps)
    private fun near(a: Pt, b: Pt, eps: Float = 1e-3f) { near(a.x, b.x, eps); near(a.y, b.y, eps) }

    @Test fun aSlideIsInThePcsUnitsAtTheZoom() {
        // A picture 1000 × 500 pixels: 100 pixels is a tenth of its width, a fifth of its height.
        near(Pt(0.1f, 0.2f), Trackpad.toPc(100f, 100f, 1000f, 500f, 1f))
        // Zoomed 2×: the same slide is half as far on the PC (the cursor stays under the finger's move).
        near(Pt(0.05f, 0.1f), Trackpad.toPc(100f, 100f, 1000f, 500f, 2f))
        near(Trackpad.ZERO, Trackpad.toPc(100f, 100f, 0f, 500f, 1f))
    }

    @Test fun slowMovesAreOneToOneFastOnesGoFurther() {
        near(1f, Trackpad.accel(0f))
        near(1f, Trackpad.accel(0.2f))
        assertTrue(Trackpad.accel(1f) in 1.01f..1.49f)
        near(1.5f, Trackpad.accel(10f))
        // Never slower when faster.
        var last = 0f
        for (i in 0..50) { val a = Trackpad.accel(i / 10f); assertTrue(a >= last); last = a }
    }

    @Test fun theCursorMovesByTheGainAndStaysOnScreen() {
        // Slow (10 px in 100 ms): gain only.
        val c = Trackpad.move(Trackpad.CENTRE, 10f, 0f, 100, 1000f, 500f, 1f, 1.2f)
        near(Pt(0.5f + 0.012f, 0.5f), c)
        near(Pt(1f, 0f), Trackpad.move(Pt(0.99f, 0.01f), 500f, -500f, 10, 1000f, 500f, 1f, 3f))
        // The gain is kept in 0.2–4.
        near(0.2f, Trackpad.clampGain(0.1f)); near(4f, Trackpad.clampGain(9f)); near(Trackpad.GAIN, Trackpad.clampGain(Float.NaN))
        near(Trackpad.GAIN, Trackpad.clampGain(Float.POSITIVE_INFINITY))
    }

    @Test fun theSpeedUpFollowsItsStrength() {
        near(1f, Trackpad.accel(10f, 0f)) // off
        near(2f, Trackpad.accel(10f, 1f))
        near(1f, Trackpad.accel(0f, 1f)) // slow moves never sped up
        near(1f, Trackpad.accel(10f, -3f)) // never slowed down
        // No speed-up: a fast slide goes as far as a slow one of the same length.
        val slow = Trackpad.move(Trackpad.CENTRE, 100f, 0f, 1000, 1000f, 500f, 1f, 1f, 0f)
        val fast = Trackpad.move(Trackpad.CENTRE, 100f, 0f, 1, 1000f, 500f, 1f, 1f, 0f)
        near(slow, fast)
    }

    @Test fun zoomIsKeptInItsRangeAroundTheFingers() {
        near(1f, Trackpad.clampZoom(0.5f)); near(5f, Trackpad.clampZoom(8f))
        val w = 1000f; val h = 500f
        val box = Box(0f, 0f, w, h)
        val focus = Pt(800f, 100f)
        // What is under the fingers before the pinch.
        val under = Pt(0.8f, 0.2f)
        val v = Trackpad.zoomAround(View(), 2f, focus, w, h)
        near(2f, v.zoom)
        near(focus, Trackpad.toScreen(under, box, v, w, h))
        // Past 5×: stays at 5×, the pan kept within the picture.
        val far = Trackpad.zoomAround(v, 10f, focus, w, h)
        near(5f, far.zoom)
        assertTrue(kotlin.math.abs(far.pan.x) <= w * 2 + 1e-3f)
        // Back to 1×: no pan left.
        near(Trackpad.ZERO, Trackpad.zoomAround(v, 0.1f, focus, w, h).pan)
    }

    @Test fun panStaysWithinThePicture() {
        near(Pt(500f, -250f), Trackpad.clampPan(Pt(9000f, -9000f), 2f, 1000f, 500f))
        near(Trackpad.ZERO, Trackpad.clampPan(Pt(30f, 30f), 1f, 1000f, 500f))
        near(Pt(500f, 0f), Trackpad.panBy(View(2f, Pt(490f, 0f)), Pt(20f, 0f), 1000f, 500f).pan)
    }

    @Test fun theViewFollowsTheCursorNearTheEdge() {
        val w = 1000f; val h = 500f
        val v = View(2f, Trackpad.ZERO)
        // In the middle: nothing moves.
        near(Trackpad.ZERO, Trackpad.followPan(Pt(500f, 250f), v, w, h))
        // 50 px from the right edge (the margin is 120): the picture slides left by 70.
        near(Pt(-70f, 0f), Trackpad.followPan(Pt(950f, 250f), v, w, h))
        // Near the top: it slides down.
        near(Pt(0f, 40f), Trackpad.followPan(Pt(500f, 20f), v, w, h))
        // Never past the picture's edge.
        near(Pt(-500f, 0f), Trackpad.followPan(Pt(5000f, 250f), v, w, h))
        // Not zoomed: nothing to follow.
        near(Trackpad.ZERO, Trackpad.followPan(Pt(990f, 250f), View(), w, h))
    }

    @Test fun easingGetsThereSmoothly() {
        var p = Trackpad.ZERO
        val to = Pt(-70f, 40f)
        val first = Trackpad.ease(p, to)
        assertTrue(first.x < 0f && first.x > -70f)
        repeat(60) { p = Trackpad.ease(p, to) }
        assertEquals(to, p)
    }

    @Test fun toScreenMatchesTheLayer() {
        val box = Box(100f, 0f, 800f, 500f)
        near(Pt(500f, 250f), Trackpad.toScreen(Trackpad.CENTRE, box, View(), 1000f, 500f))
        near(Pt(510f, 240f), Trackpad.toScreen(Trackpad.CENTRE, box, View(3f, Pt(10f, -10f)), 1000f, 500f))
        near(Pt(100f, 0f), Trackpad.toScreen(Trackpad.ZERO, box, View(), 1000f, 500f))
    }
}

class TypingViewTest {
    private fun near(a: Float, b: Float) = org.junit.Assert.assertEquals(a, b, 1e-2f)

    @Test fun aboutFortyPercentAroundTheCursorFillsTheWidthCursorInTheMiddle() {
        // Portrait strip: 1000 × 400 left, the picture 1000 × 562 wide (fit by width, cut at top/bottom).
        val w = 1000f; val h = 400f
        val box = Trackpad.Box(0f, (h - 562f) / 2, 1000f, 562f)
        val p = Trackpad.Pt(0.5f, 0.5f)
        val v = Trackpad.typingView(p, box, w, h)
        near(2.5f, v.zoom) // 1000 / (0.4 × 1000)
        val seen = Trackpad.toScreen(p, box, v, w, h)
        near(w / 2, seen.x); near(h / 2, seen.y)
    }

    @Test fun zoomIsKeptBetween1And4AndPanInsideThePicture() {
        // Landscape strip: wide and low, the picture small: 4× at most.
        val w = 2400f; val h = 430f
        val box = Trackpad.Box((w - 765f) / 2, 0f, 765f, 430f)
        val v = Trackpad.typingView(Trackpad.Pt(0.5f, 0.5f), box, w, h)
        near(4f, v.zoom)
        // Already large: never below 1×.
        near(1f, Trackpad.typingView(Trackpad.Pt(0.5f, 0.5f), Trackpad.Box(0f, 0f, 5000f, 400f), 1000f, 400f).zoom)
        // A cursor in a corner: the pan stops at the picture's edge.
        val corner = Trackpad.typingView(Trackpad.Pt(0f, 0f), Trackpad.Box(0f, 0f, 1000f, 400f), 1000f, 400f)
        org.junit.Assert.assertEquals(corner.pan, Trackpad.clampPan(corner.pan, corner.zoom, 1000f, 400f))
        near(1000f * (corner.zoom - 1) / 2, corner.pan.x)
        org.junit.Assert.assertEquals(Trackpad.View(), Trackpad.typingView(Trackpad.CENTRE, Trackpad.Box(0f, 0f, 0f, 0f), 100f, 100f))
    }

    @Test fun blendGoesSmoothlyFromOneViewToTheOther() {
        val a = Trackpad.View(1f, Trackpad.ZERO)
        val b = Trackpad.View(3f, Trackpad.Pt(-100f, 40f))
        org.junit.Assert.assertEquals(a, Trackpad.blend(a, b, 0f))
        org.junit.Assert.assertEquals(b, Trackpad.blend(a, b, 1f))
        val mid = Trackpad.blend(a, b, 0.5f)
        near(2f, mid.zoom); near(-50f, mid.pan.x); near(20f, mid.pan.y)
        org.junit.Assert.assertEquals(b, Trackpad.blend(a, b, 7f))
    }
}
