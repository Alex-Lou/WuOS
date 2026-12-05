package app.wuos.ui

import app.wuos.home.Prefs
import app.wuos.home.Prefs.LiveScene
import app.wuos.home.Prefs.MenuOpening
import app.wuos.home.Prefs.Theme

/** The passage the drawers take (null: a plain slide), from Personnaliser's « Menu des apps ». */
fun passageFor(p: Prefs): Passage? = when (p.menuOpening) {
    MenuOpening.THEME -> themePassage(p)
    MenuOpening.SILK -> Passage.SILK
    MenuOpening.SLIDE -> null
    MenuOpening.JELLY -> Passage.JELLY
    MenuOpening.ORIGAMI -> Passage.ORIGAMI
    MenuOpening.HOLE -> Passage.HOLE
}

/**
 * « Selon le thème » : the animated background first (jellyfish for
 * Méduses, the black hole for the solar system and the vortex), then the
 * theme (Océan, paper themes, night skies); the silk sheet for the others.
 */
fun themePassage(p: Prefs): Passage = when {
    p.liveScene == LiveScene.MEDUSES -> Passage.JELLY
    p.liveScene == LiveScene.SOLAIRE || p.liveScene == LiveScene.VORTEX -> Passage.HOLE
    p.theme == Theme.OCEAN -> Passage.JELLY
    p.theme == Theme.PAPER || p.theme == Theme.VANILLA -> Passage.ORIGAMI
    p.theme == Theme.GALAXY || p.theme == Theme.STARRY || p.theme == Theme.NEBULA -> Passage.HOLE
    else -> Passage.SILK
}

/** Their names in Personnaliser. */
val passageNames = mapOf(
    Passage.SILK to "Drap de soie",
    Passage.JELLY to "Méduse",
    Passage.ORIGAMI to "Origami",
    Passage.HOLE to "Trou noir",
)

val passagePaceNames = listOf(
    Prefs.PassagePace.BRISK to "Vif",
    Prefs.PassagePace.CALM to "Posé",
    Prefs.PassagePace.SLOW to "Contemplatif",
)

val menuOpeningNames = listOf(
    MenuOpening.THEME to "Selon le thème",
    MenuOpening.SILK to "Drap de soie",
    MenuOpening.SLIDE to "Glissé simple",
    MenuOpening.JELLY to "Méduse",
    MenuOpening.ORIGAMI to "Origami",
    MenuOpening.HOLE to "Trou noir",
)
