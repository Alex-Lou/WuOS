package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.wuos.R
import app.wuos.home.Prefs

/** A soft halo of light on the background: [x], [y] as fractions of the width/height, [radius] of the width. */
data class Glow(val color: Color, val x: Float, val y: Float, val radius: Float)

/**
 * One theme's colours. [accent] and [accent2] are the theme's two lit
 * colours (turquoise and cyan in CybWu); [line] the hairline around cards;
 * [light]: dark text on a light page (the status bar icons follow).
 */
data class Palette(
    val bg: Color, val elev1: Color, val elev2: Color, val elev3: Color, val surface: Color,
    val text: Color, val text2: Color, val muted: Color,
    val accent: Color, val accent2: Color, val onAccent: Color, val danger: Color,
    val line: Color, val handle: Color, val light: Boolean,
    val drawers: List<Color>, val glows: List<Glow>,
    /** The background's gradient: from [bg] (top left) to this (bottom right); null: plain. */
    val bg2: Color? = null,
)

/** The four themes, as validated on the mock-ups. */
object Palettes {
    val braise = Palette(
        bg = Color(0xFF140E15), elev1 = Color(0xFF18111A), elev2 = Color(0xFF241A28), elev3 = Color(0xFF33263A), surface = Color(0xFF1C1420),
        text = Color(0xFFF7EDE7), text2 = Color(0xFFC2B0BB), muted = Color(0xFF8A7584),
        accent = Color(0xFFFF7D96), accent2 = Color(0xFFF6B566), onAccent = Color(0xFF2B0F18), danger = Color(0xFFFF5C6C),
        line = Color(0x12FFDCE6), handle = Color(0xFF3D2E42), light = false,
        drawers = listOf(Color(0xFFFF7D96), Color(0xFFF6B566), Color(0xFFC98BE0), Color(0xFF7FC9B4), Color(0xFFF08A5D), Color(0xFF9FB4FF), Color(0xFFE9C46A), Color(0xFFC2B0BB)),
        glows = listOf(Glow(Color(0x40FF708C), 0.04f, -0.10f, 0.73f), Glow(Color(0x26F6AA5C), 1.12f, 0.64f, 0.63f), Glow(Color(0x21B060DC), 0.22f, 1.12f, 0.57f)),
    )
    val nebula = Palette(
        bg = Color(0xFF0D0B1A), elev1 = Color(0xFF110E25), elev2 = Color(0xFF1C1742), elev3 = Color(0xFF2B2462), surface = Color(0xFF161232),
        text = Color(0xFFEEEDFF), text2 = Color(0xFFA39DD0), muted = Color(0xFF6E68A6),
        accent = Color(0xFFFF5BAA), accent2 = Color(0xFFA86BFA), onAccent = Color(0xFF1A0614), danger = Color(0xFFFF5D73),
        line = Color(0x12DCD7FF), handle = Color(0xFF342C70), light = false,
        drawers = listOf(Color(0xFFFF5BAA), Color(0xFFA86BFA), Color(0xFF22D3EE), Color(0xFFF5B83D), Color(0xFF3FBF7F), Color(0xFFFF5D73), Color(0xFF9A94C8), Color(0xFFA39DD0)),
        glows = listOf(Glow(Color(0x4DA855F7), 0.06f, -0.12f, 0.70f), Glow(Color(0x2122D3EE), 1.14f, 0.14f, 0.55f), Glow(Color(0x33FF3D9A), 0.50f, 1.20f, 0.64f)),
    )
    val paper = Palette(
        // A touch of rose in the paper, and cards never white: it does not glare.
        bg = Color(0xFFE2CDC3), elev1 = Color(0xFFE6D4CB), elev2 = Color(0xFFE9DAD2), elev3 = Color(0xFFD3B9A9), surface = Color(0xFFE8D8CF),
        text = Color(0xFF3C332A), text2 = Color(0xFF7F705D), muted = Color(0xFFA69782),
        accent = Color(0xFFC65B7C), accent2 = Color(0xFFD98B53), onAccent = Color(0xFFFFFDF9), danger = Color(0xFFC0473A),
        line = Color(0x143C332A), handle = Color(0xFFD3B9A9), light = true,
        drawers = listOf(Color(0xFFC65B7C), Color(0xFFD98B53), Color(0xFF6F9A76), Color(0xFF9B7BB8), Color(0xFF4F9A9F), Color(0xFFD4A73A), Color(0xFFB5838D), Color(0xFF7F705D)),
        glows = listOf(Glow(Color(0x33D98B53), -0.04f, -0.06f, 0.70f), Glow(Color(0x21C65B7C), 1.06f, 0.24f, 0.64f), Glow(Color(0x1F6F9A76), 0.40f, 1.18f, 0.61f)),
    )
    val cybwu = Palette(
        bg = Color(0xFF0A0E14), elev1 = Color(0xFF0F141C), elev2 = Color(0xFF161D28), elev3 = Color(0xFF222C3A), surface = Color(0xFF131A24),
        text = Color(0xFFE8EDF4), text2 = Color(0xFF93A1B5), muted = Color(0xFF5E6B7E),
        accent = Color(0xFF2DE2C0), accent2 = Color(0xFF36C7FF), onAccent = Color(0xFF04130F), danger = Color(0xFFFF5C6C),
        line = Color(0x0FDCF0FF), handle = Color(0xFF26303D), light = false,
        drawers = listOf(Color(0xFF2DE2C0), Color(0xFF36C7FF), Color(0xFFF5B65C), Color(0xFFFF3D9A), Color(0xFFA855F7), Color(0xFF3DDC84), Color(0xFFFF5C6C), Color(0xFF93A1B5)),
        glows = listOf(Glow(Color(0x292DE2C0), 0.50f, -0.08f, 0.69f), Glow(Color(0x1736C7FF), 1.08f, 0.70f, 0.54f)),
    )

    /** The drawers' other colours in a made theme (after its two). Before the themes made with it. */
    private val DRAWER_EXTRAS = listOf(0xFF7FC9B4, 0xFFF5B65C, 0xFF5B8DEF, 0xFFC98BE0, 0xFFFF8A65, 0xFF93A1B5)
    /** How much of its colour a light page takes, so it is not a glaring white. */
    private const val LIGHT_TINT = 0.12f

    // Made from four colours (see [made]), like the ready-made looks of MemoCat.
    val starry = made(0xFF0F1030, 0xFF2A1650, 0xFFFFD45E, 0xFF9F8CFF)
    val peach = made(0xFFFFE8D6, 0xFFFFD1DC, 0xFFE0707F, 0xFFF29E6D)
    val forest = made(0xFF16301F, 0xFF2E4A2A, 0xFF9FE0A4, 0xFFE9C46A)
    val ocean = made(0xFF0E3B53, 0xFF15607A, 0xFF7CC6E8, 0xFF5EEAD4)
    val retro = made(0xFF0D0B1A, 0xFF1A0B2E, 0xFFFF3D9A, 0xFF22D3EE)
    val lavender = made(0xFFEDE7F6, 0xFFE1D5F5, 0xFF8E6CCF, 0xFFD27BB0)
    val sakura = made(0xFFFFF0F5, 0xFFFFDDE8, 0xFFE05A8A, 0xFF6FA987)
    val amber = made(0xFF1C130B, 0xFF3A2410, 0xFFF5A524, 0xFFFF7A45)
    // Seasons, soft lights, intense nights.
    val autumn = made(0xFF2A140C, 0xFF4A2412, 0xFFF08A3C, 0xFFE8C25A)
    val winter = made(0xFFEEF4FA, 0xFFD8E6F3, 0xFF3F7FC2, 0xFF6FA8CC)
    val spring = made(0xFFF0F8EC, 0xFFFBE3EC, 0xFF4F9A66, 0xFFD9709A)
    val summer = made(0xFFFFF4E0, 0xFFD8F3EE, 0xFF17938A, 0xFFE88A3A)
    val mint = made(0xFFE8F7F1, 0xFFD5EFE6, 0xFF2F8F72, 0xFF6DB8A2)
    val cotton = made(0xFFFDEEF6, 0xFFE6EEFF, 0xFFD95C9C, 0xFF6F8FE0)
    val vanilla = made(0xFFFFF8E7, 0xFFFFEFD2, 0xFFC07A22, 0xFFB0705A)
    val sky = made(0xFFEAF4FF, 0xFFDCEBFF, 0xFF3380D0, 0xFF8070E0)
    val cherry = made(0xFF14070C, 0xFF3A0B1E, 0xFFFF3B6B, 0xFFFF9EB5)
    val aurora = made(0xFF06141C, 0xFF0F2E3A, 0xFF3DF2A6, 0xFFA78BFA)
    val volcano = made(0xFF120807, 0xFF3B0F08, 0xFFFF5A1F, 0xFFFFC53D)
    val galaxy = made(0xFF070818, 0xFF2B0F4A, 0xFFE879F9, 0xFF60A5FA)

    fun of(theme: Prefs.Theme): Palette = when (theme) {
        Prefs.Theme.BRAISE -> braise
        Prefs.Theme.NEBULA -> nebula
        Prefs.Theme.PAPER -> paper
        Prefs.Theme.CYBWU -> cybwu
        Prefs.Theme.STARRY -> starry
        Prefs.Theme.PEACH -> peach
        Prefs.Theme.FOREST -> forest
        Prefs.Theme.OCEAN -> ocean
        Prefs.Theme.RETRO -> retro
        Prefs.Theme.LAVENDER -> lavender
        Prefs.Theme.SAKURA -> sakura
        Prefs.Theme.AMBER -> amber
        Prefs.Theme.AUTUMN -> autumn
        Prefs.Theme.WINTER -> winter
        Prefs.Theme.SPRING -> spring
        Prefs.Theme.SUMMER -> summer
        Prefs.Theme.MINT -> mint
        Prefs.Theme.COTTON -> cotton
        Prefs.Theme.VANILLA -> vanilla
        Prefs.Theme.SKY -> sky
        Prefs.Theme.CHERRY -> cherry
        Prefs.Theme.AURORA -> aurora
        Prefs.Theme.VOLCANO -> volcano
        Prefs.Theme.GALAXY -> galaxy
        Prefs.Theme.MINE -> mine(Prefs.Mine())
    }

    fun mine(m: Prefs.Mine) = made(m.bg, m.bg2, m.accent, m.accent2)

    /**
     * A whole theme from a background ([bg], to [bg2] in a gradient) and two
     * lit colours (ARGB): light or dark from the background, cards a step
     * away from it, text that reads on it, the drawers and the halos from
     * the two colours.
     */
    fun made(bg: Long, bg2: Long?, accent: Long, accent2: Long): Palette {
        val raw = Color(bg.toInt())
        val raw2 = bg2?.let { Color(it.toInt()) }
        val pick = Color(accent.toInt())
        val pick2 = Color(accent2.toInt())
        val light = (raw.luminance() + (raw2 ?: raw).luminance()) / 2 > 0.45f
        // Light: the page takes a touch of its colours, so no theme glares white (it stays bright).
        val b = if (light) lerp(raw, pick, LIGHT_TINT) else raw
        val b2 = raw2?.let { if (light) lerp(it, pick2, LIGHT_TINT) else it }
        val ink = if (light) Color(0xFF2E2630) else Color(0xFFF4F1F8)
        // Light: cards lighter than the page, never white; dark: a little lighter, toward the text.
        val up = if (light) Color.White else ink
        val text = lerp(ink, pick, 0.04f)
        // The two lit colours, readable on the page (see readableOn): a colour too close to the background is darkened or lightened.
        val a = readableOn(pick, b, light)
        val a2 = readableOn(pick2, b, light)
        return Palette(
            bg = b,
            elev1 = lerp(b, up, if (light) 0.22f else 0.03f),
            elev2 = lerp(b, up, if (light) 0.40f else 0.08f),
            elev3 = lerp(b, ink, if (light) 0.12f else 0.15f),
            surface = lerp(b, up, if (light) 0.32f else 0.05f),
            text = text, text2 = lerp(text, b, 0.32f), muted = lerp(text, b, 0.52f),
            accent = a, accent2 = a2, onAccent = if (a.luminance() > 0.5f) Color(0xFF14101A) else Color.White,
            danger = if (light) Color(0xFFC0473A) else Color(0xFFFF5C6C),
            line = ink.copy(alpha = if (light) 0.09f else 0.07f), handle = lerp(b, ink, 0.18f), light = light,
            drawers = listOf(a, a2) + DRAWER_EXTRAS.map { Color(it.toInt()) },
            glows = if (light) listOf(Glow(a2.copy(alpha = 0.16f), -0.04f, -0.06f, 0.70f), Glow(a.copy(alpha = 0.12f), 1.06f, 0.30f, 0.62f))
            else listOf(Glow(a.copy(alpha = 0.24f), 0.04f, -0.10f, 0.72f), Glow(a2.copy(alpha = 0.16f), 1.10f, 0.62f, 0.62f), Glow(a.copy(alpha = 0.12f), 0.30f, 1.14f, 0.56f)),
            bg2 = b2,
        )
    }

}

/*
 * The design tokens. Screens use these names, never a raw colour; they
 * follow the theme chosen in the settings ([palette] is Compose state:
 * changing it redraws everything). [teal] and [cyan] are the theme's
 * accent colours (their CybWu names, kept so every screen reads the same).
 */
object Wu {
    var palette by mutableStateOf(Palettes.braise)

    val bg get() = palette.bg
    val elev1 get() = palette.elev1
    val elev2 get() = palette.elev2
    val elev3 get() = palette.elev3
    val surface get() = palette.surface
    val text get() = palette.text
    val text2 get() = palette.text2
    val muted get() = palette.muted
    val teal get() = palette.accent
    val cyan get() = palette.accent2
    val onTeal get() = palette.onAccent
    val danger get() = palette.danger
    val line get() = palette.line
    val handle get() = palette.handle

    /** The drawers' colours; a drawer stores an index in this list. */
    val drawerColors get() = palette.drawers

    fun drawerColor(i: Int) = drawerColors[Math.floorMod(i, drawerColors.size)]

    val tealGlow get() = Brush.linearGradient(listOf(teal, cyan))

    /** A closed drawer front: the card colour, a touch lighter at the top. */
    val front get() = Brush.verticalGradient(listOf(lerp(surface, text, 0.025f), surface))
}

object Fonts {
    private val inter = FontFamily(
        Font(R.font.inter_regular, FontWeight.Normal),
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
    )
    /** Inter one step thicker ("Épais" and more: it has no variable file here). */
    private val interThick = FontFamily(
        Font(R.font.inter_medium, FontWeight.Normal),
        Font(R.font.inter_semibold, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
    )
    private val spaceGrotesk = FontFamily(Font(R.font.space_grotesk_medium, FontWeight.Medium), Font(R.font.space_grotesk_bold, FontWeight.Bold))

    /** The text's font (titles, names, words): the one chosen in Personnaliser (Compose state). */
    var body by mutableStateOf(inter)
    /** The clock's and the numbers' font, chosen apart. */
    var digits by mutableStateOf(spaceGrotesk)
    val mono = FontFamily.Monospace

    /**
     * A variable font (one file, every weight), each weight drawn [boost]
     * thicker, up to the file's [max]: "Épais" without touching each text.
     */
    @OptIn(ExperimentalTextApi::class)
    private fun variable(res: Int, boost: Int, max: Int) = FontFamily(
        listOf(400, 500, 600, 700, 800).map { w ->
            Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight((w + boost).coerceAtMost(max))))
        },
    )

    /** [choice] for the text ([forText]: WuOS is Inter) or for the numbers (WuOS is Space Grotesk). */
    fun of(choice: Prefs.FontChoice, boost: Int = 0, forText: Boolean = false): FontFamily = when (choice) {
        Prefs.FontChoice.WUOS -> if (!forText) spaceGrotesk else if (boost > 0) interThick else inter
        Prefs.FontChoice.ROUND -> variable(R.font.nunito, boost, 1000)
        Prefs.FontChoice.SOFT -> variable(R.font.quicksand, boost, 700)
        Prefs.FontChoice.COMFY -> variable(R.font.comfortaa, boost, 700)
        Prefs.FontChoice.ELEGANT -> variable(R.font.playfairdisplay, boost, 900)
        Prefs.FontChoice.HANDWRITTEN -> variable(R.font.caveat, boost, 700)
        Prefs.FontChoice.TECHNO -> variable(R.font.orbitron, boost, 900)
        Prefs.FontChoice.FREDOKA -> variable(R.font.fredoka, boost, 700)
        Prefs.FontChoice.BALOO -> variable(R.font.baloo, boost, 800)
        Prefs.FontChoice.VARELA -> single(R.font.varelaround)
        Prefs.FontChoice.OUTFIT -> variable(R.font.outfit, boost, 900)
        Prefs.FontChoice.SORA -> variable(R.font.sora, boost, 800)
        Prefs.FontChoice.LEXEND -> variable(R.font.lexend, boost, 900)
        Prefs.FontChoice.MANROPE -> variable(R.font.manrope, boost, 800)
        Prefs.FontChoice.LORA -> variable(R.font.lora, boost, 700)
        Prefs.FontChoice.FRAUNCES -> variable(R.font.fraunces, boost, 900)
        Prefs.FontChoice.DM_SERIF -> single(R.font.dmserifdisplay)
        Prefs.FontChoice.DANCING -> variable(R.font.dancingscript, boost, 700)
        Prefs.FontChoice.PACIFICO -> single(R.font.pacifico)
        Prefs.FontChoice.RIGHTEOUS -> single(R.font.righteous)
        Prefs.FontChoice.BUNGEE -> single(R.font.bungee)
    }

    /** A font with one weight only (its bold is drawn by Android). */
    private fun single(res: Int) = FontFamily(Font(res, FontWeight.Normal))
}

/** The theme, its main colour, its fonts and their thickness, as chosen: everything redraws. */
fun applyLook(prefs: Prefs) {
    Wu.palette = prefs.palette()
    Fonts.body = Fonts.of(prefs.font, prefs.weight.boost, forText = true)
    Fonts.digits = Fonts.of(prefs.digits, prefs.weight.boost)
}

/** The palette as chosen: the theme (or « Mon thème »), then the main colour or duo. */
fun Prefs.palette(): Palette =
    (if (theme == Prefs.Theme.MINE) Palettes.mine(mine) else Palettes.of(theme)).withAccent(accent, accent2)

/**
 * The palette with [accent] (ARGB) as its main colour, and [accent2] as the
 * second (a duo), or one matched to [accent]; unchanged if [accent] is null.
 */
fun Palette.withAccent(accent: Long?, accent2: Long? = null): Palette {
    if (accent == null) return this
    val c = readableOn(Color(accent.toInt()), bg, light)
    return copy(
        accent = c,
        accent2 = accent2?.let { readableOn(Color(it.toInt()), bg, light) } ?: lerp(c, if (light) Color.Black else Color.White, 0.25f),
        onAccent = if (c.luminance() > 0.5f) Color(0xFF14101A) else Color.White,
    )
}

/** WCAG contrast ratio of two colours (1 to 21). */
fun contrast(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/**
 * [c] as a chosen main colour, readable on [bg]: kept if it already is
 * (contrast 3 or more, as for titles and icons), else darkened on a light
 * theme, lightened on a dark one, step by step until it is (yellow on Papier
 * becomes a deep gold).
 */
fun readableOn(c: Color, bg: Color, light: Boolean): Color {
    val toward = if (light) Color.Black else Color.White
    var out = c
    var step = 0
    while (contrast(out, bg) < 3f && step < 24) {
        step++
        out = lerp(c, toward, step * 0.04f)
    }
    return out
}

/** The page's background: plain, or the theme's gradient. */
fun Palette.bgBrush(): Brush = Brush.linearGradient(listOf(bg, bg2 ?: bg))

@Composable
fun WuTheme(content: @Composable () -> Unit) {
    val base = if (Wu.palette.light) lightColorScheme() else darkColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = Wu.teal, onPrimary = Wu.onTeal, secondary = Wu.cyan,
            background = Wu.bg, surface = Wu.surface, onSurface = Wu.text, onBackground = Wu.text,
            surfaceVariant = Wu.elev2, onSurfaceVariant = Wu.text2, outline = Wu.elev3, error = Wu.danger,
            surfaceContainerHigh = Wu.elev2, surfaceContainerHighest = Wu.elev3, surfaceContainerLow = Wu.elev1,
            surfaceContainer = Wu.elev1,
        ),
        typography = MaterialTheme.typography.copy(
            bodyLarge = TextStyle(fontFamily = Fonts.body, fontSize = 16.sp),
            bodyMedium = TextStyle(fontFamily = Fonts.body, fontSize = 14.sp),
            labelLarge = TextStyle(fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        ),
        content = content,
    )
}

/** The theme's background and its soft halos of light (no lines). */
@Composable
fun WuBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier
            .fillMaxSize()
            .background(Wu.palette.bgBrush())
            .drawBehind {
                for (g in Wu.palette.glows) {
                    drawRect(Brush.radialGradient(listOf(g.color, Color.Transparent), Offset(size.width * g.x, size.height * g.y), size.width * g.radius))
                }
            },
        content = content,
    )
}
