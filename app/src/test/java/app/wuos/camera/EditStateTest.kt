package app.wuos.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditStateTest {
    @Test fun nothingChangedIsTheIdentity() {
        val s = EditState()
        assertTrue(Colors.isIdentity(s.colorMatrix()))
        assertFalse(s.hasGeometry)
        assertEquals(0f, s.sharpenWeight)
        assertEquals(0f, s.vignetteTotal)
    }

    @Test fun everyToolAtZeroIsTheIdentity() {
        var s = EditState()
        Tool.entries.forEach { s = s.with(it, 0f) }
        assertTrue(Colors.isIdentity(s.colorMatrix()))
        // A filter at no intensity changes nothing either.
        assertTrue(Colors.isIdentity(EditState(filter = "vif", amount = 0f).colorMatrix()))
    }

    @Test fun toolsAreClamped() {
        val s = EditState().with(Tool.LIGHT, 500f).with(Tool.CONTRAST, -300f)
        assertEquals(100f, s.light)
        assertEquals(-100f, s.contrast)
        assertEquals(1f, EditState().withAmount(4f).amount)
        assertEquals(0f, EditState().withAmount(-1f).amount)
        assertEquals(45f, EditState().withStraighten(90f).straighten)
        assertEquals(-45f, EditState().withStraighten(-60f).straighten)
    }

    @Test fun valuesBeyondTheRangeDrawLikeItsEnd() {
        // A state built by hand (not through with()) is clamped when drawn.
        assertArrayEquals(EditState(light = 100f).colorMatrix(), EditState(light = 900f).colorMatrix(), 1e-4f)
        assertArrayEquals(EditState(saturation = -100f).colorMatrix(), EditState(saturation = -400f).colorMatrix(), 1e-4f)
    }

    @Test fun eachToolMovesTheRightWay() {
        fun out(s: EditState, r: Float, g: Float, b: Float) = Colors.apply(s.colorMatrix(), r, g, b)
        assertTrue(out(EditState(light = 40f), 100f, 100f, 100f)[0] > 100f)
        assertTrue(out(EditState(light = -40f), 100f, 100f, 100f)[0] < 100f)
        // Contrast: darks darker, lights lighter.
        assertTrue(out(EditState(contrast = 50f), 60f, 60f, 60f)[0] < 60f)
        assertTrue(out(EditState(contrast = 50f), 200f, 200f, 200f)[0] > 200f)
        // Saturation −100: grey.
        val grey = out(EditState(saturation = -100f), 200f, 50f, 20f)
        assertEquals(grey[0], grey[2], 0.01f)
        val warm = out(EditState(warmth = 80f), 128f, 128f, 128f)
        assertTrue(warm[0] > warm[2])
    }

    @Test fun theMatrixIsTheStepsInOrder() {
        val s = EditState(levelsLo = 20f, levelsHi = 230f, light = 20f, contrast = 30f, saturation = -10f, warmth = 15f, filter = "film", amount = 0.7f)
        val byHand = Colors.chain(
            Colors.levels(20f, 230f),
            Colors.scaleOffset(1f + 0.15f * 0.2f, 60f * 0.2f),
            Colors.contrast(1f + 0.5f * 0.3f),
            Colors.saturation(0.9f),
            Colors.warmth(0.15f),
            Filters.byId("film").at(0.7f),
        )
        assertArrayEquals(byHand, s.colorMatrix(), 1e-3f)
    }

    @Test fun sharpnessAndVignette() {
        assertTrue(EditState(sharpness = 50f).sharpenWeight > 0f)
        assertTrue(EditState(sharpness = -50f).sharpenWeight < 0f)
        assertEquals(0.5f, EditState(vignette = 50f).vignetteTotal, 1e-4f)
        // The filter's own vignette adds up, at its intensity, and never past 1.
        assertEquals(0.5f + 0.25f * 0.5f, EditState(vignette = 50f, filter = "film", amount = 0.5f).vignetteTotal, 1e-4f)
        assertEquals(1f, EditState(vignette = 100f, filter = "noir").vignetteTotal, 1e-4f)
    }

    @Test fun aQuarterTurnTurnsTheCrop() {
        val s = EditState(crop = Crop(0.1f, 0.2f, 0.5f, 0.9f)).turned()
        assertEquals(1, s.quarter)
        assertEquals(0.1f, s.crop.l, 1e-5f); assertEquals(0.1f, s.crop.t, 1e-5f)
        assertEquals(0.8f, s.crop.r, 1e-5f); assertEquals(0.5f, s.crop.b, 1e-5f)
        // Four turns: back where it was.
        val back = s.turned().turned().turned()
        assertEquals(0, back.quarter)
        assertEquals(0.1f, back.crop.l, 1e-5f); assertEquals(0.2f, back.crop.t, 1e-5f)
        assertEquals(0.5f, back.crop.r, 1e-5f); assertEquals(0.9f, back.crop.b, 1e-5f)
        assertEquals(300 to 400, EditState(quarter = 1).turnedSize(400, 300))
    }
}
