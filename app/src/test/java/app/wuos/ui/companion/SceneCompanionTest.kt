package app.wuos.ui.companion

import app.wuos.home.Prefs.LiveScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SceneCompanionTest {
    private fun part(choice: String?, scene: LiveScene) = SceneCompanion.scenePart(choice, scene)

    @Test fun offMeansNoCompanionAnywhere() {
        for (s in LiveScene.values()) assertNull(part(null, s))
    }

    @Test fun autoTakesTheScenesOwnAndNoneElsewhere() {
        assertEquals("meduses-compagnon" to null, part(SceneCompanion.AUTO, LiveScene.MEDUSES))
        assertEquals("vortex-compagnon" to null, part(SceneCompanion.AUTO, LiveScene.VORTEX))
        assertEquals("topo" to "nuage", part(SceneCompanion.AUTO, LiveScene.TOPO))
        assertEquals("solaire" to "luna", part(SceneCompanion.AUTO, LiveScene.SOLAIRE))
        assertEquals("sphere" to "mochi", part(SceneCompanion.AUTO, LiveScene.SPHERE))
        assertNull(part(SceneCompanion.AUTO, LiveScene.NONE)) // then Miko
    }

    @Test fun pipAndTheJellyOnlyInTheirScene() {
        assertEquals("vortex-compagnon" to null, part("pip", LiveScene.VORTEX))
        assertNull(part("pip", LiveScene.TOPO))
        assertEquals("meduses-compagnon" to null, part("meduse", LiveScene.MEDUSES))
        assertNull(part("meduse", LiveScene.VORTEX))
    }

    @Test fun memoChatsOnesGoOnAnyScene() {
        assertEquals("vortex" to "nuage", part("nuage", LiveScene.VORTEX))
        assertEquals("meduses" to "luna", part("luna", LiveScene.MEDUSES))
        assertEquals("flux" to "mochi", part("mochi", LiveScene.FLUX))
        assertNull(part("mochi", LiveScene.NONE)) // no scene: Miko
    }

    @Test fun mikoNeverLivesInTheScene() {
        for (s in LiveScene.values()) assertNull(part("miko", s))
    }
}
