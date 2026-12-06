package app.wuos.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.wuos.home.DOCK_MAX
import app.wuos.home.dropOnDock
import app.wuos.home.dropOnFavorites
import app.wuos.home.dropOnFree
import app.wuos.home.forgetUse
import app.wuos.home.moveApp
import app.wuos.home.offHome
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The places of the home an app can be dropped on: the favourites, the
 * dock, the free zone (a cell of it), the categories at the bottom (one
 * of them: put away there), and the two pockets shown while carrying
 * (« Ranger », back to a drawer; « Retirer », off the home). [FREQUENT] is
 * only where an app can be taken from (« Souvent utilisées »).
 */
enum class Zone { FAVORITES, DOCK, STORE, REMOVE, FREQUENT, FREE, SHELF }

/**
 * An app carried from one place to another: out of a drawer, the
 * favourites or the dock, onto the favourites or the dock. A row's own
 * tiles start it when the finger leaves the row (inside it, they only
 * reorder); from then on the whole screen follows the finger ([carryHost]).
 * Positions are in the window's (root) coordinates.
 */
class Carry {
    var pkg by mutableStateOf<String?>(null)
        private set
    var label by mutableStateOf("")
        private set
    var pointer by mutableStateOf(Offset.Zero)

    /** Where the finger holds the tile, from its top left corner. */
    var grab = Offset.Zero
        private set

    /** Where it comes from: a zone of the home, or null for a drawer. */
    var from: Zone? = null
        private set

    /** The zones and their tiles, as laid out on screen (set by the home). */
    val zones = mutableMapOf<Zone, LayoutCoordinates>()
    val cells = mutableMapOf<Zone, MutableMap<String, LayoutCoordinates>>()

    /** The free zone's cells, empty ones too, by their index. */
    val freeCells = mutableMapOf<Int, LayoutCoordinates>()

    /** The categories' cards at the bottom of the home, by drawer id. */
    val shelves = mutableMapOf<String, LayoutCoordinates>()

    val active get() = pkg != null

    /**
     * Counts the tiles that started sliding after a long press: the app's
     * menu opened under the finger then closes (the app follows the finger
     * instead).
     */
    var slides by mutableStateOf(0)
        private set

    fun slid() { slides++ }

    fun start(pkg: String, label: String, pointer: Offset, grab: Offset, from: Zone?) {
        this.label = label
        this.pointer = pointer
        this.grab = grab
        this.from = from
        this.pkg = pkg
    }

    fun end() {
        pkg = null
        frozen.clear()
    }

    private fun rectOf(c: LayoutCoordinates?): Rect? = c?.takeIf { it.isAttached }?.boundsInRoot()

    /** The zone under [at] (a little margin around each, fingers are wide). */
    fun zoneAt(at: Offset): Zone? = Zone.entries.firstOrNull { z -> rectOf(zones[z])?.inflate(12f)?.contains(at) == true }

    /**
     * Where the tiles of each zone were before a place opened among them
     * (from the zone's corner, so a scroll moves them too): the place shown
     * under the finger pushes the tiles, and reading where to drop from the
     * pushed ones would make it jump back and forth.
     */
    private val frozen = mutableMapOf<Zone, Map<String, Rect>>()

    /** The tiles of [zone] in [order] as laid out now, the carried app left out; null while one is not on screen. */
    private fun live(zone: Zone, order: List<String>): List<Pair<String, Rect>>? {
        val known = cells[zone] ?: return null
        val keys = order.filter { it != pkg }
        val rects = keys.mapNotNull { k -> rectOf(known[k])?.let { k to it } }
        return rects.takeIf { it.size == keys.size }
    }

    /** The tiles of [zone] in [order], with where they are; the carried app left out. */
    private fun placed(zone: Zone, order: List<String>): List<Pair<String, Rect>> {
        val origin = rectOf(zones[zone])?.topLeft
        val kept = frozen[zone]
        if (origin != null && kept != null) return order.filter { it != pkg }.mapNotNull { k -> kept[k]?.let { k to it.translate(origin) } }
        val now = live(zone, order) ?: return cells[zone]?.let { known -> order.filter { it != pkg }.mapNotNull { k -> rectOf(known[k])?.let { k to it } } }.orEmpty()
        if (origin != null) frozen[zone] = now.associate { (k, r) -> k to r.translate(-origin) }
        return now
    }

    /**
     * Where a place opens under the finger in [zone] ([order] its apps), or
     * null: not over it, or its tiles not known yet as they were (no place
     * opened before that, so they are read untouched).
     */
    fun gapIndex(zone: Zone, order: List<String>): Int? {
        if (!active || zoneAt(pointer) != zone) return null
        if (frozen[zone] == null) placed(zone, order)
        if (frozen[zone] == null) return null
        return insertIndex(zone, order, pointer)
    }

    /** Where in [order] the app would go if dropped at [at]: before the first tile it is before (reading order). */
    fun insertIndex(zone: Zone, order: List<String>, at: Offset): Int {
        val tiles = placed(zone, order)
        val i = tiles.indexOfFirst { (_, r) -> at.y < r.top || (at.y < r.bottom && at.x < r.center.x) }
        return if (i < 0) tiles.size else i
    }

    /** The tile of [zone] nearest to [at], left to right (the dock is one row). */
    fun nearest(zone: Zone, order: List<String>, at: Offset): String? =
        placed(zone, order).minByOrNull { (_, r) -> abs(r.center.x - at.x) }?.first

    /** The free zone's cell under [at], else the nearest one. */
    fun freeCellAt(at: Offset): Int? {
        val shown = freeCells.mapNotNull { (i, c) -> rectOf(c)?.let { i to it } }
        return (shown.firstOrNull { (_, r) -> r.contains(at) } ?: shown.minByOrNull { (_, r) -> (r.center - at).getDistanceSquared() })?.first
    }

    /** The category card under [at] (a little margin). */
    fun shelfAt(at: Offset): String? =
        shelves.entries.firstOrNull { (_, c) -> rectOf(c)?.inflate(6f)?.contains(at) == true }?.key
}

val LocalCarry = staticCompositionLocalOf { Carry() }

/**
 * Follows the finger while an app is carried, whatever screen is under it,
 * and drops it when the finger lifts. Sees the touches before the screens
 * do ([PointerEventPass.Initial]) and keeps them while carrying.
 */
fun Modifier.carryHost(carry: Carry, onDrop: (pkg: String, at: Offset) -> Unit): Modifier = pointerInput(carry) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pkg = carry.pkg ?: continue
            val change = event.changes.firstOrNull() ?: continue
            change.consume()
            if (change.pressed) {
                carry.pointer = change.position
            } else {
                val at = carry.pointer
                carry.end()
                onDrop(pkg, at)
            }
        }
    }
}

/**
 * The carried app [pkg] is let go at [at]: on the favourites, before the
 * tile it is dropped before; on the dock, in its place (a full dock
 * swaps); in the free zone, in the cell under the finger. On a category:
 * off the home, put away in it. On « Ranger »: off the home, then
 * [onStore] asks which drawer. On « Retirer »: off the home, or for one of
 * « Souvent utilisées », not suggested there any more. Anywhere else on
 * the home: at the end of the favourites (one taken from the home and let
 * go elsewhere stays where it was). Full favourites never refuse it: it
 * goes in the free zone. Gives what to tell, if anything.
 */
fun drop(model: WuModel, carry: Carry, pkg: String, at: Offset, onStore: (String) -> Unit = {}): String? {
    val layout = model.layout
    // Favourites full: in the free zone instead (an app let go always lands).
    fun favoritesOrFree(index: Int): String? {
        val next = dropOnFavorites(layout, pkg, index)
        if (next !== layout || pkg in layout.favorites) { model.update(next); return null }
        model.update(dropOnFree(layout, pkg, null))
        return "Favoris pleins : posée dans la zone libre"
    }
    when (carry.zoneAt(at)) {
        Zone.FAVORITES -> return favoritesOrFree(carry.insertIndex(Zone.FAVORITES, layout.favorites, at))
        Zone.DOCK -> {
            val size = DOCK_MAX
            val full = layout.dock.size >= size && pkg !in layout.dock
            val index = if (full) {
                layout.dock.indexOf(carry.nearest(Zone.DOCK, layout.dock, at)).coerceAtLeast(0)
            } else {
                carry.insertIndex(Zone.DOCK, layout.dock, at)
            }
            model.update(dropOnDock(layout, pkg, index, size))
        }
        Zone.STORE -> {
            model.update(forgetUse(offHome(layout, pkg), pkg))
            onStore(pkg)
        }
        Zone.REMOVE -> model.update(if (carry.from == Zone.FREQUENT) forgetUse(layout, pkg) else offHome(layout, pkg))
        Zone.FREQUENT -> {} // Never a place to drop on.
        Zone.FREE -> model.update(dropOnFree(layout, pkg, carry.freeCellAt(at)))
        Zone.SHELF -> {
            val id = carry.shelfAt(at) ?: return null
            // Ours have their own drawer (« Applications »): never put in another one.
            if (pkg in model.ourPackages) return "Nos apps restent dans Applications"
            val drawer = layout.drawers.firstOrNull { it.id == id }
            model.update(moveApp(forgetUse(offHome(layout, pkg), pkg), pkg, drawer?.id))
            return "Rangée dans " + (drawer?.name ?: "Tout le reste")
        }
        null -> {
            if (carry.from == Zone.FAVORITES || carry.from == Zone.FREQUENT || carry.from == Zone.FREE) return null
            return favoritesOrFree(layout.favorites.size)
        }
    }
    return null
}

/** The carried tile, under the finger, a little bigger. */
@Composable
fun CarriedTile(carry: Carry) {
    val pkg = carry.pkg ?: return
    val at = carry.pointer - carry.grab
    Box(
        Modifier
            .offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }
            .graphicsLayer { scaleX = 1.14f; scaleY = 1.14f; shadowElevation = 18f; shape = RoundedCornerShape(12.dp); clip = false },
    ) { TileFace(carry.label) { AppIcon(pkg) } }
}
