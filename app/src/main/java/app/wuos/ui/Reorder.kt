package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt

/**
 * Tiles you can put in another order: tap opens, a long press opens the
 * menu at once (the finger still down), and sliding on from there closes
 * it and moves the tile (the others make room).
 *
 * One gesture handler for the whole group, not one per tile: while you
 * drag, tiles change rows, and a per-tile handler would be dropped with
 * its old place. The dragged tile is drawn on top, under the finger; its
 * place stays empty where it would land.
 *
 * [arrange] lays out the cells (a grid, the dock's row); [face] draws one
 * tile (no gestures). [onReorder] gets the new order of keys when the
 * finger lifts after a slide; null: this group keeps its order.
 *
 * [onCarry]: when the finger slides out of the group (at once if it cannot
 * be reordered), the tile is handed over to be carried elsewhere
 * ([Carry]), with the finger's place in the window and where it holds the
 * tile. It returns false for a tile that cannot leave. [register] gets
 * each tile's place, for the drops.
 */
@Composable
fun <T> ReorderTiles(
    items: List<T>,
    key: (T) -> String,
    label: (T) -> String,
    onOpen: (T) -> Unit,
    onMenu: (T) -> Unit,
    onReorder: ((List<String>) -> Unit)?,
    modifier: Modifier = Modifier,
    onCarry: ((T, Offset, Offset) -> Boolean)? = null,
    register: MutableMap<String, LayoutCoordinates>? = null,
    arrange: @Composable (List<T>, @Composable (T) -> Unit) -> Unit,
    face: @Composable (T) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val slides = LocalCarry.current
    val state = remember { DragState() }
    val current by rememberUpdatedState(items)
    val open by rememberUpdatedState(onOpen)
    val menu by rememberUpdatedState(onMenu)
    val reorder by rememberUpdatedState(onReorder)
    val carry by rememberUpdatedState(onCarry)

    val byKey = items.associateBy(key)
    val shown = state.order?.mapNotNull { byKey[it] } ?: items

    Box(
        modifier
            .onGloballyPositioned { state.area = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val hit = state.keyAt(down.position) ?: return@awaitEachGesture
                    state.pressed = hit
                    // Up before the long-press delay: a tap. Null: a scroll took the finger.
                    var cancelled = false
                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        waitForUpOrCancellation().also { if (it == null) cancelled = true }
                    }
                    if (up != null || cancelled) {
                        state.pressed = null
                        if (up != null) {
                            up.consume()
                            current.firstOrNull { key(it) == hit }?.let(open)
                        }
                        return@awaitEachGesture
                    }

                    // Long press: from now on the finger is ours (no scroll, no swipe).
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    // The menu opens at once, the finger still down; sliding on closes it ([Carry.slides]) and moves the app.
                    current.firstOrNull { key(it) == hit }?.let(menu)
                    val start = state.rectOf(hit) ?: return@awaitEachGesture
                    state.order = current.map(key)
                    state.dragged = hit
                    state.grab = down.position - start.topLeft
                    state.pointer = down.position
                    var moved = false
                    var handedOver = false
                    val margin = 8.dp.toPx()
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        state.pointer = change.position
                        if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            if (reorder != null || carry != null) slides.slid()
                        }
                        if (!moved) continue
                        val area = state.area?.takeIf { it.isAttached }
                        val outside = area != null && !Rect(Offset.Zero, area.size.toSize()).inflate(margin).contains(change.position)
                        val handOver = carry
                        if (handOver != null && area != null && (reorder == null || outside)) {
                            val item = current.firstOrNull { key(it) == hit }
                            if (item != null && handOver(item, area.localToRoot(change.position), state.grab)) {
                                handedOver = true
                                break
                            }
                        }
                        if (reorder != null) state.moveTo(state.keyAt(change.position))
                    }
                    val order = state.order
                    state.reset()
                    // Not moved: the menu is already open (at the long press).
                    if (!handedOver && order != null && order != current.map(key)) reorder?.invoke(order)
                }
            },
    ) {
        arrange(shown) { item ->
            val k = key(item)
            val name = label(item)
            Box(
                Modifier
                    .onGloballyPositioned {
                        state.cells[k] = it
                        register?.set(k, it)
                    }
                    .alpha(if (state.dragged == k) 0f else 1f)
                    .then(if (state.pressed == k && state.dragged == null) Modifier.background(Wu.elev2, TILE_SHAPE) else Modifier)
                    // TalkBack: the same actions as the fingers, without the slide.
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        onClick(name) { open(item); true }
                        onLongClick("Options de $name") { menu(item); true }
                    },
            ) { face(item) }
        }
        // The tile under the finger, a little bigger.
        val dragged = state.dragged?.let { byKey[it] }
        if (dragged != null) {
            val at = state.pointer - state.grab
            Box(
                Modifier
                    .offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }
                    .graphicsLayer { scaleX = 1.12f; scaleY = 1.12f; shadowElevation = 16f; shape = TILE_SHAPE; clip = false },
            ) { face(dragged) }
        }
    }
}

private val TILE_SHAPE = RoundedCornerShape(12.dp)

/** Where each tile is (in the group's coordinates) and what the finger is doing. */
private class DragState {
    var area: LayoutCoordinates? = null
    val cells = mutableMapOf<String, LayoutCoordinates>()

    var pressed by mutableStateOf<String?>(null)
    var dragged by mutableStateOf<String?>(null)
    var order by mutableStateOf<List<String>?>(null)
    var pointer by mutableStateOf(Offset.Zero)
    var grab = Offset.Zero

    fun rectOf(key: String): Rect? {
        val area = area?.takeIf { it.isAttached } ?: return null
        val cell = cells[key]?.takeIf { it.isAttached } ?: return null
        return area.localBoundingBoxOf(cell, clipBounds = false)
    }

    /** The tile under [point], if any (a tile no longer shown has no rect). */
    fun keyAt(point: Offset): String? {
        val keys = order ?: cells.keys.toList()
        return keys.firstOrNull { rectOf(it)?.contains(point) == true }
    }

    /** The dragged tile takes the place of the one under the finger. */
    fun moveTo(target: String?) {
        val list = order ?: return
        val from = dragged ?: return
        if (target == null || target == from) return
        val to = list.indexOf(target)
        if (to < 0) return
        order = list.toMutableList().apply { remove(from); add(to, from) }
    }

    fun reset() {
        pressed = null
        dragged = null
        order = null
    }
}
