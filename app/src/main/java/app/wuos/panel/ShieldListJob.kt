package app.wuos.panel

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The Bouclier's list: downloaded from OISD when first switched on, then at
 * most once a week by Android's job scheduler (the same way as WuOS's other
 * periodic looks, UpdateWatch: no extra library), only while the Bouclier is
 * on, with a network and the battery not low. Kept in WuOS's private folder.
 */
object ShieldListJob {
    /**
     * OISD « small », plain names, one per line, each blocking itself and its
     * subdomains (« domainswild2 »: the wildcard form without « *. »). Checked
     * on 2026-12-07: text/plain, about 65 000 names, 1.3 MB. « domainswild »
     * (with « *. ») and « rpz » (a DNS zone, three times bigger) say the same.
     */
    const val URL_LIST = "https://small.oisd.nl/domainswild2"
    private const val JOB = 7410
    private const val WEEK_MS = 7 * 24 * 60 * 60 * 1000L
    /** Fewer names than this: not a real list (an error page), the old one is kept. */
    private const val FEWEST = 1000
    private const val MOST_BYTES = 30L * 1024 * 1024

    fun file(context: Context) = File(context.filesDir, "shield-list.txt")

    fun schedule(context: Context) = runCatching {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return@runCatching
        if (jobs.getPendingJob(JOB) != null) return@runCatching
        jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, ShieldListUpdate::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPeriodic(WEEK_MS)
                .build(),
        )
    }

    fun cancel(context: Context) = runCatching { context.getSystemService(JobScheduler::class.java)?.cancel(JOB) }

    /** No list yet, or one older than [maxAge] (a week; the weekly job says six days, as it may run a little early). */
    fun stale(context: Context, maxAge: Long = WEEK_MS): Boolean =
        !file(context).exists() || System.currentTimeMillis() - ShieldState.prefs(context).listUpdatedAt > maxAge

    /** Downloads the list (blocking: never on the main thread). True when a new one was saved. */
    fun download(context: Context): Boolean = runCatching {
        // WuOS itself is outside the tunnel: this never depends on the Bouclier.
        val c = URL(URL_LIST).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        try {
            if (c.responseCode != 200) return@runCatching false
            val dest = file(context)
            val tmp = File(dest.parentFile, dest.name + ".tmp")
            c.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    var n = 0L
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        n += r
                        if (n > MOST_BYTES) return@runCatching false.also { tmp.delete() }
                        out.write(buf, 0, r)
                    }
                }
            }
            if (read(tmp).size < FEWEST) return@runCatching false.also { tmp.delete() }
            if (!tmp.renameTo(dest)) { dest.delete(); tmp.renameTo(dest) }
            ShieldState.savePrefs(context, ShieldState.prefs(context).copy(listUpdatedAt = System.currentTimeMillis()))
            true
        } finally {
            c.disconnect()
        }
    }.getOrDefault(false)

    /** The saved list, read into memory (blocking), or null if there is none or it is unreadable. */
    fun load(context: Context): ShieldList? = runCatching {
        val f = file(context)
        if (!f.exists()) null else ShieldList(read(f)).takeIf { it.size > 0 }
    }.getOrNull()

    private fun read(f: File) = f.bufferedReader().useLines { ShieldList.parse(it) }

    /** « Mettre à jour la liste »: on a thread of its own; the Bouclier, if it runs, takes the new list at once. */
    fun updateNow(context: Context) {
        val app = context.applicationContext
        if (ShieldState.updating) return
        ShieldState.updating = true
        Thread {
            val ok = download(app)
            if (ok) ShieldService.reloadList(app)
            ShieldState.updating = false
            if (!ok) ShieldState.message = "La liste n'a pas pu être téléchargée. Le bouclier garde l'ancienne (ou laisse tout passer sans liste)."
            ShieldState.changed(app)
        }.start()
    }
}

/** What Android runs once a week while the Bouclier is on: a new list if the last is a week old. */
class ShieldListUpdate : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        if (!ShieldState.prefs(app).enabled) {
            ShieldListJob.cancel(app)
            return false
        }
        if (!ShieldListJob.stale(app, maxAge = 6 * 24 * 60 * 60 * 1000L)) return false
        Thread {
            if (ShieldListJob.download(app)) ShieldService.reloadList(app)
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
