package app.wupad

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import app.wuos.BuildConfig
import app.wuos.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.wuos.update.Channel
import app.wuos.control.ControlDevice
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * WuPad's updates, as WuOS's: our server's latest.json looked at by itself
 * (about every 15 minutes, a notification when there is a newer one), and
 * installed in one touch: downloaded by WuPad, checked (size and SHA-256
 * announced), then handed to Android's installer. Android asks once to allow
 * WuPad to install its updates; from Android 12, once WuPad has updated itself
 * a first time, the next ones may go through with no question.
 *
 * Which build comes is decided by the owner from WuOS's « Tour de contrôle »
 * ([Channel]): latest.json (« famille ») only changes when he sends one, maybe
 * « not before » a time ([Channel.Info.notBefore]: not offered until then) and
 * « silencieux » (installed quietly while the screen is off, when Android lets
 * WuPad do it without a question; otherwise the usual notification). A hidden
 * switch (a long press on the version line) follows « test » instead.
 */
object Updater {
    private const val SERVER = "https://apps.memocat.fr/wupad/"
    private const val CHANNEL = "wupad_updates"
    private const val JOB = 4301
    private const val NOTE = 4302
    const val EXTRA_UPDATE = "app.wupad.UPDATE"
    internal const val EXTRA_QUIET = "app.wupad.QUIET"
    internal const val EXTRA_BUILD = "app.wupad.BUILD"

    data class Latest(val build: Int, val apk: String, val sha256: String, val size: Long, val mode: Channel.Mode = Channel.Mode.NOTIFIED) {
        val url get() = SERVER + apk
    }

    private fun prefs(context: Context) = context.getSharedPreferences("wupad", Context.MODE_PRIVATE)

    /** The hidden switch: this WuPad follows « test » (the owner's newest builds) rather than the family's. */
    fun followsTest(context: Context) = prefs(context).getBoolean("test", false)

    fun setFollowsTest(context: Context, on: Boolean) = prefs(context).edit().putBoolean("test", on).apply()

    /** The newer WuPad on our server, due now; null if none, no network, or a local build. */
    suspend fun newer(context: Context): Latest? = withContext(Dispatchers.IO) {
        // The owner's Tower (only once this phone joined it): a look at most once an hour, and no update while restricted.
        ControlDevice.refresh(context)
        if (!ControlDevice.updatesAllowed(context) || !ControlDevice.installsAllowed(context)) return@withContext null
        if (!BuildConfig.FROM_CI) return@withContext null
        // « test » when switched on, else (or when it has none yet) the family's.
        val text = (if (followsTest(context)) read(Channel.TEST) else null) ?: read(Channel.FAMILLE) ?: return@withContext null
        val info = Channel.parse(text) ?: return@withContext null
        if (info.build <= BuildConfig.BUILD_NUMBER || !Channel.isDue(info, System.currentTimeMillis())) return@withContext null
        Latest(info.build, info.apk, info.sha256, info.size, info.mode)
    }

    /** A small file of WuPad's folder on our server, or null (no answer, not 200). */
    private fun read(file: String): String? = runCatching {
        val c = URL(SERVER + file).openConnection() as HttpURLConnection
        c.connectTimeout = 5000; c.readTimeout = 5000
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally { c.disconnect() }
    }.getOrNull()

    // ── In one touch ──

    fun allowed(context: Context) = context.packageManager.canRequestPackageInstalls()

    /** Android's page « Installer des applis inconnues » for WuPad (asked once). */
    fun askAllow(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Downloads [latest], checks it, hands it to Android. [onProgress] 0..100. False when it failed (said why,
     * unless [quiet]: then nothing is shown, and if Android wants a touch the usual notification says so).
     */
    suspend fun install(context: Context, latest: Latest, quiet: Boolean = false, onProgress: (Int) -> Unit = {}): Boolean = withContext(Dispatchers.IO) {
        if (!ControlDevice.installsAllowed(context)) return@withContext false
        val file = File(context.cacheDir, "wupad-update.apk")
        val ok = runCatching {
            val c = URL(latest.url).openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            try {
                if (c.responseCode != 200) return@runCatching false
                var done = 0L
                var shown = -1
                c.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (done > latest.size) return@runCatching false
                            val p = (done * 100 / latest.size).toInt()
                            if (p != shown) { shown = p; withContext(Dispatchers.Main) { onProgress(p) } }
                        }
                    }
                }
                true
            } finally { c.disconnect() }
        }.getOrDefault(false)
        if (!ok || !matches(file, latest)) {
            file.delete()
            if (!quiet) withContext(Dispatchers.Main) { Toast.makeText(context, "Téléchargement raté ou fichier abîmé : rien d'installé. Réessaie plus tard.", Toast.LENGTH_LONG).show() }
            return@withContext false
        }
        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { out -> input.copyTo(out); session.fsync(out) }
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val result = Intent(context, UpdateResult::class.java).putExtra(EXTRA_QUIET, quiet).putExtra(EXTRA_BUILD, latest.build)
                session.commit(PendingIntent.getBroadcast(context, 1, result, flags).intentSender)
            }
            true
        }.getOrDefault(false).also { file.delete() }
    }

    /** The file announced: its size and its SHA-256. */
    fun matches(file: File, latest: Latest): Boolean {
        if (file.length() != latest.size) return false
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == latest.sha256
    }

    // ── By itself, in the background ──

    /** The look every ~15 minutes (Android's least), with network; kept after a restart. Once is enough (same id). */
    fun schedule(context: Context) = runCatching {
        val js = context.getSystemService(JobScheduler::class.java) ?: return@runCatching
        if (js.getPendingJob(JOB) != null) return@runCatching
        js.schedule(
            JobInfo.Builder(JOB, ComponentName(context, UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60_000L)
                .setPersisted(true)
                .build(),
        )
    }

    /**
     * Quietly, now? The owner asked for it ([Channel.Mode.SILENT]), WuPad may install (allowed once),
     * Android 12 or later (no question once WuPad updated itself), and the screen is off (nobody typing).
     */
    fun quietNow(context: Context, latest: Latest): Boolean =
        latest.mode == Channel.Mode.SILENT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && allowed(context) &&
            prefs(context).getInt("loud", 0) < latest.build &&
            context.getSystemService(PowerManager::class.java)?.isInteractive == false

    /** Android wanted a touch for this build after all: not downloaded quietly again, the notification instead. */
    fun quietRefused(context: Context, build: Int) {
        prefs(context).edit().putInt("loud", build).apply()
        notify(context, build)
    }

    /** « Nouvelle version de WuPad », once per version; a touch opens WuPad and installs it. */
    fun notify(context: Context, build: Int) = runCatching {
        val prefs = prefs(context)
        if (prefs.getInt("told", 0) >= build) return@runCatching
        val m = context.getSystemService(NotificationManager::class.java) ?: return@runCatching
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Mises à jour de WuPad", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(context, WuPadActivity::class.java).putExtra(EXTRA_UPDATE, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val tap = PendingIntent.getActivity(context, 2, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = android.app.Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.wupad_glyph)
            .setContentTitle("Nouvelle version de WuPad")
            .setContentText("Touche pour l'installer. Tes réglages sont gardés.")
            .setContentIntent(tap).setAutoCancel(true).build()
        m.notify(NOTE, n)
        prefs.edit().putInt("told", build).apply()
    }
}

class UpdateJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            runCatching {
                val latest = Updater.newer(applicationContext) ?: return@runCatching
                // Quietly when asked and possible (a failure: tried again next time); else the notification.
                if (Updater.quietNow(applicationContext, latest)) Updater.install(applicationContext, latest, quiet = true)
                else Updater.notify(applicationContext, latest.build)
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

/** Android's answer: asks the person when it must (the « Installer » window), else says how it went. */
class UpdateResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Installed quietly ([Updater.quietNow]): nothing shown; if Android wants a touch after all, the usual notification.
        val quiet = intent.getBooleanExtra(Updater.EXTRA_QUIET, false)
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (quiet) { Updater.quietRefused(context, intent.getIntExtra(Updater.EXTRA_BUILD, 0)); return }
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> if (!quiet) Toast.makeText(context, "WuPad est à jour", Toast.LENGTH_SHORT).show()
            PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> if (!quiet) Toast.makeText(context, "Mise à jour pas installée. Réessaie depuis WuPad.", Toast.LENGTH_LONG).show()
        }
    }
}
