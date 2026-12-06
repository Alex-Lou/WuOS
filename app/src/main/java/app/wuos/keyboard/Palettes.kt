package app.wuos.keyboard

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** A palette of « Les miennes »: its background (one or two colours), its keys, its particles (one or two), ARGB. */
data class KeyPalette(val name: String, val dark: Boolean, val bg: List<Long>, val keys: Long, val particles: List<Long>)

/**
 * The keyboard's ready palettes, and what keeps « Les miennes » readable:
 * the contrast of the keys on their background, and its correction. Pure
 * (no Android): tested (PalettesTest).
 */
object KeyPalettes {
    val all = listOf(
        KeyPalette("Minuit", true, listOf(0xFF0E1424, 0xFF1B1538), 0xFF303850, listOf(0xFF8FA8FF, 0xFFE6EEFF)),
        KeyPalette("Orage", true, listOf(0xFF120F24, 0xFF0B1E2E), 0xFF35344C, listOf(0xFFB48CFF, 0xFF5CE1FF)),
        KeyPalette("Néon Tokyo", true, listOf(0xFF06060A), 0xFF352933, listOf(0xFFFF3EA5, 0xFF00E5FF)),
        KeyPalette("Braise", true, listOf(0xFF1C0E0A, 0xFF2B1208), 0xFF473027, listOf(0xFFFF7A1A, 0xFFFFD166)),
        KeyPalette("Lagon", true, listOf(0xFF06222A, 0xFF0A3A3F), 0xFF31525B, listOf(0xFF59D2C3, 0xFFB8FFF4)),
        KeyPalette("Forêt", true, listOf(0xFF0C1A12), 0xFF293A2F, listOf(0xFF8BE3A6)),
        KeyPalette("Sakura", false, listOf(0xFFF5CFDA, 0xFFF8CFDB), 0xFFFFFFFF, listOf(0xFFF2A7BD, 0xFFD9708F)),
        KeyPalette("Papier", false, listOf(0xFFE3D6C5), 0xFFFFFDF8, listOf(0xFFC98A4B)),
        KeyPalette("Menthe", false, listOf(0xFFBBE2D6, 0xFFB9E2D9), 0xFFFFFFFF, listOf(0xFF2FB890, 0xFF7FD8F0)),
        KeyPalette("Lavande", false, listOf(0xFFDDD6EE, 0xFFDDD6F0), 0xFFFFFFFF, listOf(0xFF9C7BE0, 0xFFE68AA6)),
        KeyPalette("Sable", false, listOf(0xFFE5D1BA), 0xFFFFF8EE, listOf(0xFFE0A458, 0xFFC8553D)),
        KeyPalette("Glacier", false, listOf(0xFFC9DCE9, 0xFFC8DCEA), 0xFFFFFFFF, listOf(0xFF5AA9E6, 0xFF2E7BC0)),
    )

    /** The colours to pick from, by family. */
    val DARK = listOf(0xFF06060A, 0xFF0E1424, 0xFF120F24, 0xFF1C0E0A, 0xFF06222A, 0xFF0C1A12, 0xFF2A1433, 0xFF1B1B1F, 0xFF232B45, 0xFF33190F)
    val SOFT = listOf(0xFFFFFFFF, 0xFFFFF1F4, 0xFFF4EEE3, 0xFFE6F7F0, 0xFFF1EEF8, 0xFFEAF3F8, 0xFFF6EBDD, 0xFFDCE3EA, 0xFFFFE4EC, 0xFFD9F2EE)
    val VIVID = listOf(0xFFFF3EA5, 0xFF00E5FF, 0xFFB48CFF, 0xFFFF7A1A, 0xFFFFD166, 0xFF59D2C3, 0xFF8BE3A6, 0xFF5AA9E6, 0xFFE8452C, 0xFFF5E663, 0xFFFF6B9A, 0xFF7C5CFF)

    /** [own] with [p]'s colours: background, keys, particles (the rest kept). */
    fun applied(own: OwnColours, p: KeyPalette) = own.copy(
        backdrop = if (p.bg.size > 1) Backdrop.GRADIENT else Backdrop.SOLID,
        bg1 = p.bg[0], bg2 = p.bg.getOrElse(1) { p.bg[0] }, way = GradientWay.DOWN,
        keys = p.keys, particles = p.particles[0], particles2 = p.particles.getOrNull(1),
    )

    /** The palette [own] is wearing now, if it is one (untouched since). */
    fun wearing(own: OwnColours): KeyPalette? = all.firstOrNull { applied(own, it).copy(mix = own.mix) == own }

    /** How light [argb] looks (WCAG's relative luminance, 0 to 1). */
    fun luminance(argb: Long): Double {
        fun ch(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    /** WCAG's contrast between two colours, 1 (none) to 21. */
    fun contrast(a: Long, b: Long): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /** The background colours the keys sit on, when « Les miennes » chose them (else the style's: unknown here). */
    fun backgrounds(own: OwnColours): List<Long> = when (own.backdrop) {
        Backdrop.STYLE -> emptyList()
        Backdrop.SOLID -> listOf(own.bg1)
        Backdrop.GRADIENT -> listOf(own.bg1, own.bg2)
    }

    /** The keys are seen on their background (true when either is the style's own). */
    fun keysShow(own: OwnColours): Boolean {
        val keys = own.keys ?: return true
        return backgrounds(own).all { contrast(keys, it) >= SHOW }
    }

    /** [own]'s keys made lighter on a dark background (darker on a light one), just enough to be seen. */
    fun fixed(own: OwnColours): OwnColours {
        val keys = own.keys ?: return own
        val bgs = backgrounds(own)
        if (bgs.isEmpty()) return own
        val towards = if (bgs.map(::luminance).average() < 0.35) 0xFFFFFFFF else 0xFF000000
        var t = 0.08
        while (t <= 0.9) {
            val k = mix(keys, towards, t)
            if (bgs.all { contrast(k, it) >= SHOW + 0.1 }) return own.copy(keys = k)
            t += 0.06
        }
        return own.copy(keys = mix(keys, towards, 0.9))
    }

    /** Between [a] and [b] (t from 0 to 1), opaque. */
    fun mix(a: Long, b: Long, t: Double): Long {
        fun ch(c: Long, s: Int) = ((c shr s) and 0xFF).toDouble()
        fun m(s: Int) = (ch(a, s) + (ch(b, s) - ch(a, s)) * t).toLong().coerceIn(0, 255) shl s
        return 0xFF000000 or m(16) or m(8) or m(0)
    }

    /** A colour of the wheel: its [hue] (0–360), its [light] (0–1), vivid. */
    fun hsl(hue: Float, light: Float, sat: Float = 0.75f): Long {
        val a = sat * min(light, 1 - light)
        fun f(n: Int): Long {
            val k = (n + hue / 30f) % 12f
            val v = light - a * max(-1f, min(min(k - 3f, 9f - k), 1f))
            return (v * 255f).toLong().coerceIn(0, 255)
        }
        return 0xFF000000 or (f(0) shl 16) or (f(8) shl 8) or f(4)
    }

    /** [argb]'s hue (0–360) and lightness (0–1), to start the free colour from it. */
    fun hueLight(argb: Long): Pair<Float, Float> {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val d = hi - lo
        val light = (hi + lo) / 2f
        if (d < 1e-4f) return 0f to light
        val hue = when (hi) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return ((hue + 360f) % 360f) to light
    }

    /** Below this, the keys melt into their background. */
    private const val SHOW = 1.25
}
