package app.wuos.home

import kotlinx.serialization.Serializable

/**
 * What the settings screen changes. Defaults: the Braise theme, the word
 * of the day and everything but the storage shown, digital clock (24 h or 12 h as the phone), dock of 4, original icons at
 * normal size.
 */
@Serializable
data class Prefs(
    val theme: Theme = Theme.BRAISE,
    val showAlarm: Boolean = true,
    val showStorage: Boolean = false,
    /** The word of the day ([Words]) on the home. */
    val showWord: Boolean = false,
    /** The time on the home (the date stays): Android already shows it at the top. */
    val showClock: Boolean = true,
    /** MemoCat's security state on the home (signing in is asked on the console). */
    val showSecurity: Boolean = false,
    /** The phone's Téléphone and Messages icons open WuOS's own (off: the phone's apps). */
    val wuPhone: Boolean = true,
    /** The next events of the phone's agenda on the home (asks Android's permission when switched on). */
    val showAgenda: Boolean = false,
    /** The camera was put in the dock once (taken out afterwards, it stays out). */
    val cameraDocked: Boolean = false,
    /** Once: the phone maker's camera in the dock replaced by WuOS's own (taken out afterwards, it stays out). */
    val wuCameraDocked: Boolean = false,
    val showFrequent: Boolean = true,
    /** The home's sections folded on one line (their small arrow): [Folds]' keys. All open by default. */
    val folded: Set<String> = emptySet(),
    /** The companion living on the home, behind the apps (« miko »), or none. Off until she says yes. */
    val companion: String? = null,
    /** The home's flow in her order (widgets moved between sections): [HomeFlow]'s ids. Empty: as by default. */
    val homeOrder: List<String> = emptyList(),
    /** Each widget's size, snapped ([HomeFlow.Size] names): missing, its own. */
    val widgetSizes: Map<String, String> = emptyMap(),
    /** Hands instead of digits (the ⇄ button on the home). */
    val analogClock: Boolean = false,
    val bigIcons: Boolean = false,
    /** "Icônes WuOS": the app's monochrome drawing in the theme's accent, where it has one. */
    val wuIcons: Boolean = false,
    /** The screen turns off: WuOS comes back in front (not during a call), so waking up shows it. */
    val backOnWake: Boolean = true,
    /** WuOS Clavier's light French corrector (accents, cedillas, apostrophes: [app.wuos.keyboard.Corrector]). */
    val keyboardCorrect: Boolean = false,
    /**
     * WuOS Clavier's « Corrections sûres »: only the accents and apostrophes that have one way (ça, déjà, j'ai, l'heure,
     * « j'ai lancé », « à tout à l'heure »), never a word changed for another; on even with [keyboardCorrect] off.
     */
    val keyboardSafe: Boolean = true,
    /** WuOS Clavier: how tall its keys are (« Taille des touches »). */
    val keyboardKeySize: KeySize = KeySize.NORMAL,
    /** WuOS Clavier: a no-break space put before ? ! : ; typed right after a word, as French writes them ([app.wuos.keyboard.FrenchSpaces]). */
    val keyboardFrenchSpaces: Boolean = true,
    /** MemoChat's kaomoji (and Cybwuji in MemoChat and MemoCat) proposed above the keys: Ilya's phone only, off elsewhere. */
    val keyboardKaomoji: Boolean = false,
    /** Personnaliser: the font of the text (titles, names, words). */
    val font: FontChoice = FontChoice.ROUND,
    /** Personnaliser: the font of the clock and the numbers. */
    val digits: FontChoice = FontChoice.ROUND,
    /** How thick every text is. */
    val weight: Weight = Weight.BOLD,
    /** The clock with hands: its numbers, its look, and its hands' colour (ARGB, or the theme's text). */
    val dialNumbers: DialNumbers = DialNumbers.NONE,
    val dialStyle: DialStyle = DialStyle.CLASSIC,
    val dialColor: Long? = null,
    /** The clock in digits: its look (all but Sobre roll their digits, breathe and count the seconds). */
    val clockStyle: ClockStyle = ClockStyle.GLOW,
    /** A living clock in place of the digits or the dial (none: digits or dial, as chosen above). */
    val clockScene: ClockScene = ClockScene.NONE,
    /** The living clocks move a little with the phone's tilt. */
    val tilt: Boolean = true,
    /** An animated background behind the home (Nyx's scenes), or none. */
    val liveScene: LiveScene = LiveScene.NONE,
    /** How the apps' menu (the drawers) comes and goes: the theme's own way by default. */
    val menuOpening: MenuOpening = MenuOpening.THEME,
    /** How long the drawers' effect (Méduse, Origami, Trou noir) plays once launched. */
    val passagePace: PassagePace = PassagePace.CALM,
    val textSize: TextSize = TextSize.NORMAL,
    /** The theme's main colour replaced by this one (ARGB), or the theme's. */
    val accent: Long? = null,
    /** With [accent], a duo: the second colour too (ARGB); null: matched to [accent]. */
    val accent2: Long? = null,
    /** « Mon thème »'s colours (the theme [Theme.MINE]). */
    val mine: Mine = Mine(),
    /** How every app looks, unless it has its own in [bubbles]. */
    val bubble: Bubble = Bubble(),
    /** Apps given their own bubble (package → bubble). */
    val bubbles: Map<String, Bubble> = emptyMap(),
) {
    /** The bubble [pkg] is drawn in. */
    fun bubbleOf(pkg: String): Bubble = bubbles[pkg] ?: bubble

    /** The section [key] folded, or open again. */
    fun fold(key: String): Prefs = copy(folded = if (key in folded) folded - key else folded + key)

    /** The home's sections that fold (kept by these names). */
    object Folds {
        const val FAVORITES = "favorites"
        const val FREQUENT = "frequent"
        const val FREE = "free"
        const val SHELVES = "shelves"
    }


    /** Braise (warm rose and amber), Nébuleuse (Kit-nNote's night), Papier (light), CybWu (turquoise night). */
    enum class Theme { BRAISE, NEBULA, PAPER, CYBWU, STARRY, PEACH, FOREST, OCEAN, RETRO, LAVENDER, SAKURA, AMBER,
        AUTUMN, WINTER, SPRING, SUMMER, MINT, COTTON, VANILLA, SKY, CHERRY, AURORA, VOLCANO, GALAXY,
        MINE,
    }

    /**
     * « Mon thème »: the background ([bg], to [bg2] in a gradient if set) and
     * the two lit colours (ARGB). WuOS works out the rest (cards, text, lines).
     */
    @Serializable
    data class Mine(
        val bg: Long = 0xFF1A1230,
        val bg2: Long? = 0xFF3A1D4A,
        val accent: Long = 0xFFFF7D96,
        val accent2: Long = 0xFFA86BFA,
    )

    enum class FontChoice {
        WUOS, ROUND, SOFT, COMFY, ELEGANT, HANDWRITTEN, TECHNO,
        FREDOKA, BALOO, VARELA, OUTFIT, SORA, LEXEND, MANROPE, LORA, FRAUNCES, DM_SERIF, DANCING, PACIFICO, RIGHTEOUS, BUNGEE,
    }

    /** Added to every weight of the chosen fonts (variable fonts; Inter moves up one file). */
    enum class Weight(val boost: Int) { NORMAL(0), BOLD(150), EXTRA(300) }

    /** WuOS Clavier's letters: French AZERTY or Spanish QWERTY (with Ñ), from the language chosen in Android. */
    enum class KeyboardLayout { AZERTY, QWERTY_ES }

    /** Lumineux (gradient and halo), Néon (glowing outline), Empilé (hours over minutes), Verre (glass card), Sobre. */
    enum class ClockStyle { GLOW, NEON, STACKED, GLASS, PLAIN }

    /** None (marks), 12 · 3 · 6 · 9, all twelve, or XII · III · VI · IX. */
    enum class DialNumbers { NONE, FOUR, ALL, ROMAN }

    /** Night face; a soft halo of the main colour; neon ring; tinted face; nothing but the hands. */
    enum class ClockScene { NONE, SPIRAL, PLANET, HOURGLASS, GLASS3D, SWARM, HORIZON, TUBES }

    /** « Menu des apps » : as the theme (or its animated background) wants, the silk sheet, a plain slide, or one passage always. */
    enum class MenuOpening { THEME, SILK, SLIDE, JELLY, ORIGAMI, HOLE }

    /** Vif, Posé, Contemplatif: the effect's length from closed to open, in ms. */
    enum class PassagePace(val ms: Int) { BRISK(800), CALM(1200), SLOW(1800) }

    /** Nyx's animated scenes, by their Nyx id (assets/scenes/). */
    enum class LiveScene(val id: String) {
        NONE(""), VORTEX("vortex"), FLUX("flux"), SPHERE("sphere"), TESS("tess"),
        GEODE("geode"), TOPO("topo"), MEDUSES("meduses"), SOLAIRE("solaire"),
    }

    enum class DialStyle { CLASSIC, HALO, NEON, PASTEL, MINIMAL, LIQUID, ORBITS, INK, GLASS }

    enum class TextSize(val scale: Float) { SMALL(0.9f), NORMAL(1f), BIG(1.15f), HUGE(1.3f) }

    /** WuOS Clavier's keys: their height as a share of the usual (Normal: as always). */
    enum class KeySize(val scale: Float, val label: String) { SMALL(0.9f, "Petit"), NORMAL(1f, "Normal"), BIG(1.1f, "Grand"), HUGE(1.2f, "Très grand") }

    /** [NATURAL]: the app's own icon, as it is. Otherwise the shape, behind the app's drawing. */
    enum class Shape { NATURAL, ROUND, SQUARE, DROP, PAW, HEART, STAR, FLOWER, CLOUD, DUCK, HEN }

    /** An app's bubble: its [shape], and its [color] (ARGB), or the app's own colour if null. */
    @Serializable
    data class Bubble(val shape: Shape = Shape.NATURAL, val color: Long? = null)
}
