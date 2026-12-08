package app.wuos.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The words and the rules behind the Tower's foldable groups. Pure: no screen,
 * no storage, so they can be tested. The groups are the big sections of the
 * screen; the « card keys » are the small foldable cards inside them.
 */
object TowerFold {
    /** The big sections, in the order the owner reads them. */
    enum class Group(val key: String, val title: String) {
        TOKEN("g.token", "Jeton GitHub"),
        RUNNING("g.running", "En cours"),
        ALERTS("g.alerts", "Alertes"),
        APPS("g.apps", "Apps du téléphone"),
        PC("g.pc", "PC"),
        URGENCE("g.urgence", "Urgence"),
    }

    /** Foldable cards of the Urgence page, and how many GitHub steps it lists. */
    val URGENCE_CARDS = listOf("urg.keys", "urg.file", "urg.devices", "urg.github")
    const val GH_STEPS = 6
    fun ghKey(i: Int) = "urg.gh.$i"
    fun appKey(app: String) = "app.$app"
    const val MIRRORS = "pc.mirrors"

    /** Every key there is, for « Tout plier / Tout déplier ». */
    fun allKeys(apps: List<String>): List<String> =
        Group.entries.map { it.key } + apps.map(TowerFold::appKey) + MIRRORS + URGENCE_CARDS + (0 until GH_STEPS).map(TowerFold::ghKey)

    /**
     * Open or folded when the owner has not chosen yet: what is running and what
     * is wrong open themselves; the token only while it is missing.
     */
    fun defaultOpen(group: Group, running: Int, alerts: Int, hasToken: Boolean): Boolean = when (group) {
        Group.RUNNING -> running > 0
        Group.ALERTS -> alerts > 0
        Group.APPS -> true
        Group.PC -> false
        Group.URGENCE -> false
        Group.TOKEN -> !hasToken
    }

    /** An app card opens itself only when one of its builds is « à réparer ». */
    fun appDefaultOpen(toFix: Int): Boolean = toFix > 0

    /** The owner's saved choice if there is one, else the default. */
    fun resolve(saved: Boolean?, default: Boolean): Boolean = saved ?: default

    // ---- The words ----

    private fun plural(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

    fun runningSummary(active: Int, finished: Int, recentRuns: Int): String {
        val parts = listOfNotNull(
            if (active > 0) plural(active, "action en cours", "actions en cours") else null,
            if (finished > 0) plural(finished, "terminée", "terminées") else null,
            if (recentRuns > 0) plural(recentRuns, "lancement récent", "lancements récents") else null,
        )
        return if (parts.isEmpty()) "Rien en cours" else parts.joinToString(" · ")
    }

    fun alertsSummary(failed: Int, toFix: Int, error: Boolean): String {
        val parts = listOfNotNull(
            if (failed > 0) plural(failed, "échec", "échecs") else null,
            if (toFix > 0) "$toFix à réparer" else null,
            if (error) "1 erreur" else null,
        )
        return if (parts.isEmpty()) "Rien à signaler" else parts.joinToString(" · ")
    }

    fun appsSummary(controlled: Int, free: Int, toFix: Int): String {
        val parts = listOfNotNull(
            if (controlled > 0) plural(controlled, "app sous contrôle", "apps sous contrôle") else null,
            if (free > 0) plural(free, "libre", "libres") else null,
            if (toFix > 0) "$toFix à réparer" else null,
        )
        return if (parts.isEmpty()) "Lecture du serveur…" else parts.joinToString(" · ")
    }

    /** [controlled]: null when the server does not answer. */
    fun pcSummary(label: String, controlled: Boolean?, toFix: Int): String {
        val state = when (controlled) {
            null -> "$label : pas de réponse"
            true -> "$label sous contrôle"
            false -> "$label libre"
        }
        return if (toFix > 0) "$state · $toFix à réparer" else state
    }

    /** One app folded to one line: « WuPad · chez Anya: build 311 · test: 318 ». */
    fun appLine(label: String, who: String, answered: Boolean, family: Int?, test: Int?): String =
        if (!answered) "$label · pas de réponse du serveur"
        else "$label · $who: ${family?.let { "build $it" } ?: "rien"} · test: ${test ?: "rien"}"

    const val URGENCE_SUMMARY = "Propriétaires, fichier de contrôle, appareils, liste GitHub"

    fun keysLine(phone: Boolean, paper: Boolean, pc: Boolean): String {
        fun m(b: Boolean) = if (b) "✓" else "✗"
        return "Propriétaires · téléphone ${m(phone)} · papier ${m(paper)} · PC ${m(pc)}"
    }

    /** [seq]: the order number of the published file; null when none is known. */
    fun fileLine(seq: Long?, state: String): String =
        if (seq != null) "Fichier de contrôle · ordre n° $seq" else "Fichier de contrôle · $state"

    fun devicesLine(total: Int, restricted: Int, quarantined: Int): String {
        if (total == 0) return "Appareils · aucun"
        val parts = listOfNotNull(
            plural(total, "appareil", "appareils"),
            if (restricted > 0) plural(restricted, "restreint", "restreints") else null,
            if (quarantined > 0) plural(quarantined, "en quarantaine", "en quarantaine") else null,
        )
        return "Appareils · " + parts.joinToString(" · ")
    }

    /** Only booleans under our prefix survive; anything else in the file is ignored (corrupt → defaults). */
    fun clean(all: Map<String, *>?): Map<String, Boolean> {
        if (all == null) return emptyMap()
        val out = HashMap<String, Boolean>()
        for ((k, v) in all) if (k.startsWith(PREFIX) && v is Boolean) out[k.removePrefix(PREFIX)] = v
        return out
    }

    const val PREFIX = "f."
}

/**
 * What the owner folded or unfolded, remembered (one tiny boolean per key). One
 * shared copy for the whole app, so the Tower and its Urgence page agree. It
 * never throws: if the storage fails, the defaults are used.
 */
class FoldState private constructor(private val prefs: SharedPreferences?) {
    private val saved = mutableStateMapOf<String, Boolean>()

    init {
        runCatching { saved.putAll(TowerFold.clean(prefs?.all)) }
    }

    fun isOpen(key: String, default: Boolean): Boolean = TowerFold.resolve(saved[key], default)

    fun set(key: String, open: Boolean) = setAll(listOf(key), open)

    fun setAll(keys: List<String>, open: Boolean) {
        keys.forEach { saved[it] = open }
        runCatching {
            prefs?.edit()?.also { e -> keys.forEach { e.putBoolean(TowerFold.PREFIX + it, open) } }?.apply()
        }
    }

    companion object {
        @Volatile private var one: FoldState? = null

        fun of(context: Context): FoldState = one ?: synchronized(this) {
            one ?: FoldState(runCatching { context.applicationContext.getSharedPreferences("tower_fold", Context.MODE_PRIVATE) }.getOrNull())
                .also { one = it }
        }
    }
}

/** The little arrow of a foldable header: points right when folded, down when open. */
@Composable
private fun Chevron(open: Boolean) {
    val turn = animateFloatAsState(if (open) 90f else 0f, label = "chevron")
    Text("›", color = Wu.teal, fontSize = 22.sp, modifier = Modifier.padding(start = 8.dp).graphicsLayer { rotationZ = turn.value })
}

/**
 * A big section of the Tower: a header (title, count badge, short summary while
 * folded, arrow) over its content. [onPlaced] tells the screen where it sits, so
 * the top chips can scroll to it.
 */
@Composable
internal fun FoldSection(
    fold: FoldState,
    group: TowerFold.Group,
    summary: String,
    badge: Int,
    default: Boolean,
    onPlaced: (String, Int) -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = fold.isOpen(group.key, default)
    Column(
        Modifier.fillMaxWidth().onPlaced { onPlaced(group.key, it.positionInParent().y.toInt()) }.animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev1).border(1.dp, Wu.line, RoundedCornerShape(14.dp))
                .clickable(role = Role.Button, onClickLabel = if (open) "Plier" else "Déplier") { fold.set(group.key, !open) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(group.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (badge > 0) Text(
                        "$badge", color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        modifier = Modifier.padding(start = 8.dp).clip(CircleShape).background(if (group == TowerFold.Group.ALERTS) Wu.danger else Wu.teal)
                            .padding(horizontal = 8.dp, vertical = 1.dp),
                    )
                }
                if (!open) Text(summary, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Chevron(open)
        }
        if (open) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

/**
 * A card that folds to one line ([foldedLine]); open, it shows [header] then
 * [content]. The remembered state is per [key].
 */
@Composable
internal fun FoldCard(
    fold: FoldState,
    key: String,
    default: Boolean,
    foldedLine: String,
    gap: androidx.compose.ui.unit.Dp = 8.dp,
    header: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = fold.isOpen(key, default)
    WuCard(Modifier.fillMaxWidth().animateContentSize()) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClickLabel = if (open) "Plier" else "Déplier") { fold.set(key, !open) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    if (open) header()
                    else Text(foldedLine, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Chevron(open)
            }
            if (open) content()
        }
    }
}
