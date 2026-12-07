package app.wuos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * A category of the home opened as a drop of water: touched, its card swells from where it is
 * into a big bubble in the middle of the screen, its apps in full size; a touch beside it, ← or
 * ✕ and it shrinks back into its card. Drawn in the home's own window (not a dialog), so the
 * app's menu (long press) comes over it, and an app carried away closes it to be put down.
 */
class ShelfDrop {
    /** The category open ([id]) and where its card is ([from], in the root's coordinates). */
    data class Opened(val id: String, val from: Rect)

    var opened by mutableStateOf<Opened?>(null)
        private set
    /** Asked to close: the drop shrinks back, then [opened] goes. */
    var closing by mutableStateOf(false)
        private set

    fun open(id: String, from: Rect) { closing = false; opened = Opened(id, from) }
    fun close() { if (opened != null) closing = true }
    /** At once, without shrinking (an app carried away, the home left). */
    fun gone() { closing = false; opened = null }
}

val LocalShelfDrop = staticCompositionLocalOf { ShelfDrop() }

/** Over the whole home: the drop of the category open, if one is. [body] draws its apps. */
@Composable
internal fun ShelfDropLayer(
    drop: ShelfDrop,
    front: (String) -> Front?,
    body: @Composable (Front) -> Unit,
) {
    val opened = drop.opened ?: return
    val f = front(opened.id) ?: run { LaunchedEffect(Unit) { drop.gone() }; return }
    val carry = LocalCarry.current
    // An app carried out of it: the drop goes, so it can be put down on the home.
    LaunchedEffect(carry.active) { if (carry.active) drop.gone() }
    // An app opened from it (the home left): closed for the return.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { drop.gone() }
    BackHandler { drop.close() }

    val grow = remember(opened) { Animatable(0f) }
    LaunchedEffect(opened, drop.closing) {
        if (drop.closing) {
            grow.animateTo(0f, tween(200))
            drop.gone()
        } else {
            // A little past full size and back: the wobble of a drop.
            grow.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 420f))
        }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val p = grow.value
    val shown = ((p - 0.55f) / 0.45f).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft }) {
        // The veil: the home behind darkens; a touch on it closes the drop.
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f * p.coerceIn(0f, 1f)))
                .clickable(onClickLabel = "Fermer ${f.name}", role = Role.Button, indication = null, interactionSource = remember { MutableInteractionSource() }) { drop.close() },
        )
        val corner = (18f + 10f * p.coerceIn(0f, 1f)).dp
        val shape = RoundedCornerShape(corner)
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth.toFloat()
                    val h = constraints.maxHeight.toFloat()
                    val margin = 16.dp.toPx()
                    val tw = w - 2 * margin
                    val th = h * 0.66f
                    val to = Rect(margin, (h - th) / 2f, margin + tw, (h + th) / 2f)
                    val from = opened.from.translate(-origin.x, -origin.y)
                    fun mix(a: Float, b: Float) = a + (b - a) * p
                    val left = mix(from.left, to.left)
                    val top = mix(from.top, to.top)
                    val width = mix(from.width, to.width).coerceAtLeast(1f)
                    val height = mix(from.height, to.height).coerceAtLeast(1f)
                    val placeable = measurable.measure(Constraints.fixed(width.toInt(), height.toInt()))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(left.toInt(), top.toInt()) }
                }
                .clip(shape)
                .background(Wu.front)
                // A glint of water at its top, as on a drop.
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.Transparent)))
                .border(1.5.dp, f.color.copy(alpha = 0.6f), shape)
                // Touches inside the drop never reach the veil (which would close it).
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(Modifier.fillMaxSize().alpha(shown).padding(14.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(f.color))
                    Text(f.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    Text(f.count.toString(), color = Wu.muted, fontFamily = Fonts.digits, fontSize = 13.sp, modifier = Modifier.padding(end = 6.dp))
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Fermer", role = Role.Button) { drop.close() },
                        contentAlignment = Alignment.Center,
                    ) { Text("✕", color = Wu.text2, fontSize = 16.sp) }
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Top) {
                    body(f)
                }
            }
        }
    }
}
