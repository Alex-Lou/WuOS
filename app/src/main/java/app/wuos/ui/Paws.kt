package app.wuos.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * The paws that say « wait a little » everywhere in WuOS. Nothing shows the
 * first second (most waits are shorter); then little paws walk across and a
 * sentence changes every 2.5 s. Still paws when animations are off or the
 * battery is saving.
 */
object PawWords {
    const val FIRST = "Chargement en cours…"
    val more = listOf(
        "Patiente encore un tout petit peu, merci",
        "Pardon pour la moustache de dérangement",
        "Les patounes arrivent…",
        "On range les croquettes, presque fini",
        "Un dernier coup de patte…",
        "Ça ronronne, ça vient",
        "Petit étirement, et on y est",
        "On lisse les moustaches…",
    )

    /** The n-th sentence shown: always the same first one, then the others, shuffled once per wait. */
    fun line(n: Int, order: List<Int>): String = if (n == 0) FIRST else more[order[(n - 1) % order.size]]
}

private const val WALK_MS = 2400
private const val WORDS_MS = 2500L
private const val PAWS = 6

/** A full place (page or list) waiting: paws walking, a sentence below. */
@Composable
fun PawWait(modifier: Modifier = Modifier, after: Long = 1000, ink: Color = Wu.text2) {
    var shown by remember { mutableStateOf(after <= 0) }
    LaunchedEffect(Unit) { if (!shown) { delay(after); shown = true } }
    Box(modifier.fillMaxWidth().padding(24.dp).semantics { contentDescription = PawWords.FIRST }, contentAlignment = Alignment.Center) {
        if (!shown) return@Box
        val lively = rememberLively()
        var n by remember { mutableIntStateOf(0) }
        val order = remember { PawWords.more.indices.shuffled() }
        LaunchedEffect(lively) { if (lively) while (true) { delay(WORDS_MS); n++ } }
        val step = if (lively) {
            rememberInfiniteTransition(label = "walk")
                .animateFloat(0f, 1f, infiniteRepeatable(tween(WALK_MS, easing = LinearEasing), RepeatMode.Restart), label = "walk").value
        } else -1f
        val paw = Wu.teal
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Canvas(Modifier.width(180.dp).height(56.dp)) { walk(step, paw) }
            Crossfade(PawWords.line(n, order), label = "words") {
                Text(it, color = ink, fontFamily = Fonts.body, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** A small paw turning, for a button or a corner that waits. */
@Composable
fun PawSpinner(size: Dp = 16.dp, color: Color = Wu.teal, after: Long = 600) {
    var shown by remember { mutableStateOf(after <= 0) }
    LaunchedEffect(Unit) { if (!shown) { delay(after); shown = true } }
    Box(Modifier.size(size)) {
        if (!shown) return@Box
        val turn = if (rememberLively()) {
            rememberInfiniteTransition(label = "spin")
                .animateFloat(0f, 360f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "spin").value
        } else 0f
        Canvas(Modifier.size(size)) { drawPaw(center, this.size.minDimension, color, turn) }
    }
}

/** Six paws, left and right in turn, lit one after the other; still and all lit when [step] < 0. */
private fun DrawScope.walk(step: Float, color: Color) {
    val stride = size.width / PAWS
    val pawSize = minOf(stride * 0.95f, size.height * 0.55f)
    for (i in 0 until PAWS) {
        val x = stride * (i + 0.5f)
        val y = if (i % 2 == 0) size.height * 0.68f else size.height * 0.32f
        val alpha = if (step < 0) 0.8f else {
            // Each paw appears in its turn, stays a moment, then fades.
            val t = ((step - i * 0.12f) % 1f + 1f) % 1f
            when {
                t < 0.12f -> t / 0.12f
                t < 0.55f -> 1f
                t < 0.85f -> 1f - (t - 0.55f) / 0.30f
                else -> 0f
            }
        }
        if (alpha > 0f) drawPaw(Offset(x, y), pawSize, color.copy(alpha = color.alpha * alpha), 90f + (if (i % 2 == 0) 8f else -8f))
    }
}

/** A paw (four toes over a big pad) of [s] wide at [c], turned by [angle] degrees (0 = toes up). */
fun DrawScope.drawPaw(c: Offset, s: Float, color: Color, angle: Float = 0f) {
    rotate(angle, c) {
        val u = s / 64f
        fun oval(cx: Float, cy: Float, rx: Float, ry: Float) =
            drawOval(color, Offset(c.x + (cx - 32) * u - rx * u, c.y + (cy - 32) * u - ry * u), Size(2 * rx * u, 2 * ry * u))
        oval(32f, 43f, 14f, 12f)
        oval(13f, 26f, 6f, 8f)
        oval(24.5f, 15f, 6f, 8.5f)
        oval(39.5f, 15f, 6f, 8.5f)
        oval(51f, 26f, 6f, 8f)
    }
}

/** Animations on in Android, and no battery saving. */
@Composable
internal fun rememberLively(): Boolean {
    val context = LocalContext.current
    return remember { lively(context) }
}

private fun lively(context: Context): Boolean {
    val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val saving = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
    return scale > 0f && !saving
}
