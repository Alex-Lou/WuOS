package app.wuos.panel

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Process
import android.service.quicksettings.TileService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.home.JsonStore
import java.time.LocalDate
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * The Bouclier's one source of truth, for the panel, the tile and
 * [ShieldService]: whether the tunnel is up, what went wrong (in French),
 * the counts, and the settings ([ShieldPrefs], shield.json). The list and the
 * last blocked names live here in memory only while the Bouclier runs, and
 * are let go when it stops.
 */
object ShieldState {
    /** The tunnel is up right now. */
    var running by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    /** « Mettre à jour la liste » is downloading. */
    var updating by mutableStateOf(false); internal set

    /** The list in use (null: not loaded yet, or failed: then nothing is blocked, all is forwarded). */
    @Volatile var list: ShieldList? = null
    /** The uids of the « Internet coupé » apps, read by the tunnel on each question (empty: no lookup at all). */
    @Volatile var cutUids: Set<Int> = emptySet(); private set
    val cache = DnsCache()

    // Counted by the tunnel's threads, read by the panel while it shows: no Compose state on the hot path.
    private val total = AtomicLong()
    private val today = AtomicLong()
    @Volatile private var day = 0L
    private val recent = ArrayDeque<String>()

    private var prefs by mutableStateOf<ShieldPrefs?>(null)
    private var store: JsonStore<ShieldPrefs>? = null
    private val saving = Executors.newSingleThreadExecutor()

    fun prefs(context: Context): ShieldPrefs = prefs ?: synchronized(this) {
        prefs ?: run {
            val s = JsonStore(context.applicationContext, "shield.json", ShieldPrefs.serializer()).also { store = it }
            (runCatching { s.load() }.getOrNull() ?: ShieldPrefs()).also {
                prefs = it
                total.set(it.blockedTotal)
                day = it.blockedDay
                today.set(it.blockedToday)
            }
        }
    }

    fun savePrefs(context: Context, next: ShieldPrefs) {
        prefs(context)
        prefs = next
        val s = store ?: return
        saving.execute { runCatching { s.save(next) } }
    }

    /** Android's consent to a VPN (its own dialog), or null when already given. */
    fun consent(context: Context): Intent? = runCatching { VpnService.prepare(context) }.getOrNull()

    /** Switched on (consent already given): saved, the tunnel started, the weekly list look planned. */
    fun turnOn(context: Context) {
        val app = context.applicationContext
        message = null
        val p = prefs(app)
        // « Depuis l'activation »: counted afresh from this switch-on.
        if (!p.enabled) { total.set(0); savePrefs(app, p.copy(enabled = true, blockedTotal = 0)) }
        ShieldListJob.schedule(app)
        start(app)
    }

    fun turnOff(context: Context) {
        val app = context.applicationContext
        savePrefs(app, prefs(app).copy(enabled = false))
        ShieldListJob.cancel(app)
        ShieldService.stop()
        changed(app)
    }

    /**
     * WuOS opened: the Bouclier back if it was on (WuOS has no boot receiver,
     * so after a restart of the phone it comes back with WuOS; Android's
     * « VPN permanent » setting also brings it back by itself).
     */
    fun restore(context: Context) {
        val app = context.applicationContext
        if (!prefs(app).enabled || running || consent(app) != null) return
        start(app)
    }

    private fun start(app: Context) {
        try {
            app.startService(Intent(app, ShieldService::class.java))
        } catch (e: Exception) {
            // Android refuses a start from the background (the tile, WuOS closed): WuOS opened, it works.
            message = "Android n'a pas permis d'allumer le bouclier maintenant. Ouvre WuOS et réessaie."
        }
    }

    /** The exceptions changed: saved (a cut app put outside gets Internet back), and the tunnel rebuilt with them if it runs. */
    fun setExcluded(context: Context, pkg: String, out: Boolean) {
        val p = prefs(context)
        savePrefs(context, p.withExcluded(pkg, out))
        refreshCut(context)
        if (running) start(context.applicationContext)
    }

    /**
     * « Internet coupé » changed: saved, and used by the running tunnel at once
     * (no rebuild). Only when the app was outside the Bouclier is the tunnel
     * rebuilt, so its questions come in. The Bouclier off: kept for when it is on.
     */
    fun setCut(context: Context, pkg: String, on: Boolean) {
        val app = context.applicationContext
        // WuOS never cuts itself (its updates, its own downloads).
        if (pkg == app.packageName) return
        val p = prefs(app)
        val next = p.withCut(pkg, on)
        savePrefs(app, next)
        refreshCut(app)
        if (running && next.excluded != p.excluded) start(app)
    }

    /** The cut apps' uids, asked of Android again (on each tunnel start too: an app reinstalled has a new uid). */
    fun refreshCut(context: Context) {
        val app = context.applicationContext
        val pm = app.packageManager
        cutUids = runCatching { ShieldCut.uids(prefs(app).cut, Process.myUid()) { pm.getApplicationInfo(it, 0).uid } }.getOrDefault(emptySet())
    }

    /** From [ShieldService]: up, or down ([error] in French when it was not asked for). */
    internal fun up(context: Context) {
        running = true
        changed(context)
    }

    internal fun down(context: Context, error: String?) {
        running = false
        list = null
        cache.clear()
        synchronized(recent) { recent.clear() }
        val p = prefs(context)
        var next = p.copy(blockedTotal = total.get(), blockedDay = day, blockedToday = today.get())
        if (error != null) {
            message = error
            // Off for good until switched on again: never a loop of tunnels that fail.
            next = next.copy(enabled = false)
            ShieldListJob.cancel(context)
        }
        savePrefs(context, next)
        changed(context)
    }

    /** One more blocked: counted, and its name kept among the last ones (memory only, never written). */
    internal fun blocked(name: String) {
        val d = LocalDate.now().toEpochDay()
        if (d != day) { day = d; today.set(0) }
        today.incrementAndGet()
        total.incrementAndGet()
        synchronized(recent) {
            recent.remove(name)
            recent.addFirst(name)
            while (recent.size > RECENT) recent.removeLast()
        }
    }

    fun blockedToday() = if (day == LocalDate.now().toEpochDay()) today.get() else 0L
    fun blockedTotal() = total.get()
    fun recent(): List<String> = synchronized(recent) { recent.toList() }

    /**
     * Android's « DNS privé » is on: apps then ask their DNS-over-TLS server
     * directly, past the Bouclier. Read for the panel only (Android 9+).
     */
    fun privateDnsOn(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            // WuOS is outside the tunnel, so its active network is the real one (Wi-Fi, mobile data).
            cm.getLinkProperties(cm.activeNetwork)?.isPrivateDnsActive == true
        }.getOrDefault(false)
    }

    fun changed(context: Context) {
        val app = context.applicationContext
        runCatching { TileService.requestListeningState(app, ComponentName(app, ShieldTile::class.java)) }
    }

    private const val RECENT = 50
}
