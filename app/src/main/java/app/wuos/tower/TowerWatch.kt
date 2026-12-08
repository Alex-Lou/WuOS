package app.wuos.tower

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Tower's actions under way ([Progress.Pending]), kept on the phone so they
 * survive leaving the screen, and followed every 10 seconds while one is not
 * finished and WuOS is running: GitHub's run (with the token, if it opens) and our
 * server. When one ends while the Tower is closed, a quiet notification says so.
 */
object TowerWatch {
    private const val PREFS = "tower"
    private const val KEY = "pending"
    private const val CHANNEL = "tower"

    var pending by mutableStateOf<List<Progress.Pending>>(emptyList())
        private set
    /** The usual duration of each workflow (millis), read once per WuOS run. */
    var medians by mutableStateOf<Map<String, Long>>(emptyMap())
        private set
    /** True while the Tower is on screen: then no notification. */
    @Volatile var screenOpen = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private var loaded = false

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The kept actions, then followed again if one is not finished. */
    fun resume(context: Context) {
        if (!loaded) { pending = Progress.decode(prefs(context).getString(KEY, null)); loaded = true }
        follow(context)
    }

    fun add(context: Context, p: Progress.Pending) {
        resume(context)
        save(context, pending.filterNot { it.finished && it.app == p.app && it.kind == p.kind } + p)
        follow(context)
    }

    fun dismiss(context: Context, id: String) = save(context, pending.filterNot { it.id == id })

    private fun save(context: Context, list: List<Progress.Pending>) {
        pending = list.takeLast(10)
        runCatching { prefs(context).edit().putString(KEY, Progress.encode(pending)).apply() }
    }

    private fun follow(context: Context) {
        if (loop?.isActive == true || pending.all { it.finished }) return
        val app = context.applicationContext
        loop = scope.launch {
            while (pending.any { !it.finished }) {
                runCatching { tick(app) }
                delay(10_000)
            }
        }
    }

    private suspend fun tick(context: Context) {
        val gh = TowerToken.load(context)?.let(::GitHub)
        val runs = gh?.let { runCatching { it.runs() }.getOrNull() }.orEmpty()
        val now = System.currentTimeMillis()
        val updated = pending.map { p ->
            if (p.finished) return@map p
            val app = p.appOf ?: return@map p
            val wf = Progress.workflowOf(p.kind)
            if (gh != null && wf !in medians) runCatching { Progress.median(gh.durations(wf)) }.getOrNull()?.let { medians = medians + (wf to it) }
            val run = Progress.runFor(p, runs)
            val seen = GitHub.server(app)?.let { Progress.Seen(it.family, it.test, it.builds, it.controlled) }
            val step = if (run != null && !run.done && gh != null) runCatching { gh.stepOf(run.id) }.getOrNull() else null
            Progress.next(p, run, seen, now).let { if (it.finished) it else it.copy(step = step) }
        }
        updated.zip(pending).forEach { (now2, before) -> if (now2.finished && !before.finished && !screenOpen) notify(context, now2) }
        save(context, updated)
    }

    private fun notify(context: Context, p: Progress.Pending) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val m = context.getSystemService(NotificationManager::class.java) ?: return
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Tour de contrôle", NotificationManager.IMPORTANCE_LOW))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.let { PendingIntent.getActivity(context, 7100, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(if (p.stage == Progress.Stage.DONE) "Vérifié en ligne" else "Échec")
            .setContentText(Progress.what(p) + (p.failure?.let { " · $it" } ?: ""))
            .setAutoCancel(true)
            .apply { open?.let(::setContentIntent) }
            .build()
        runCatching { m.notify(7100 + Math.floorMod(p.id.hashCode(), 1000), n) }
    }
}
