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
import android.provider.Settings
import android.widget.Toast
import app.wuos.BuildConfig
import app.wuos.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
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
 */
object Updater {
    private const val SERVER = "https://apps.memocat.fr/wupad/"
    private const val CHANNEL = "wupad_updates"
    private const val JOB = 4301
    private const val NOTE = 4302
    const val EXTRA_UPDATE = "app.wupad.UPDATE"

    data class Latest(val build: Int, val apk: String, val sha256: String, val size: Long) {
        val url get() = SERVER + apk
    }

    /** The newer WuPad on our server; null if none, no network, or a local build. */
    suspend fun newer(): Latest? = withContext(Dispatchers.IO) {
        if (!BuildConfig.FROM_CI) return@withContext null
        runCatching {
            val c = URL(SERVER + "latest.json").openConnection() as HttpURLConnection
            c.connectTimeout = 5000; c.readTimeout = 5000
            try {
                if (c.responseCode != 200) return@runCatching null
                val o = Json.parseToJsonElement(c.inputStream.bufferedReader().readText()).jsonObject
                val build = o["build"]?.jsonPrimitive?.int ?: return@runCatching null
                val apk = o["apk"]?.jsonPrimitive?.contentOrNull?.takeIf { Regex("^[A-Za-z0-9._-]+\\.apk$").matches(it) } ?: return@runCatching null
                val sha = o["sha256"]?.jsonPrimitive?.contentOrNull?.lowercase()?.takeIf { Regex("^[0-9a-f]{64}$").matches(it) } ?: return@runCatching null
                val size = o["size"]?.jsonPrimitive?.long?.takeIf { it > 0 } ?: return@runCatching null
                if (build > BuildConfig.BUILD_NUMBER) Latest(build, apk, sha, size) else null
            } finally { c.disconnect() }
        }.getOrNull()
    }

    // ── In one touch ──

    fun allowed(context: Context) = context.packageManager.canRequestPackageInstalls()

    /** Android's page « Installer des applis inconnues » for WuPad (asked once). */
    fun askAllow(context: Context) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Downloads [latest], checks it, hands it to Android. [onProgress] 0..100. False when it failed (said why). */
    suspend fun install(context: Context, latest: Latest, onProgress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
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
            withContext(Dispatchers.Main) { Toast.makeText(context, "Téléchargement raté ou fichier abîmé : rien d'installé. Réessaie plus tard.", Toast.LENGTH_LONG).show() }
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
                session.commit(PendingIntent.getBroadcast(context, 1, Intent(context, UpdateResult::class.java), flags).intentSender)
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

    /** « Nouvelle version de WuPad », once per version; a touch opens WuPad and installs it. */
    fun notify(context: Context, latest: Latest) = runCatching {
        val prefs = context.getSharedPreferences("wupad", Context.MODE_PRIVATE)
        if (prefs.getInt("told", 0) >= latest.build) return@runCatching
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
        prefs.edit().putInt("told", latest.build).apply()
    }
}

class UpdateJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            Updater.newer()?.let { Updater.notify(applicationContext, it) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

/** Android's answer: asks the person when it must (the « Installer » window), else says how it went. */
class UpdateResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Toast.makeText(context, "WuPad est à jour", Toast.LENGTH_SHORT).show()
            PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> Toast.makeText(context, "Mise à jour pas installée. Réessaie depuis WuPad.", Toast.LENGTH_LONG).show()
        }
    }
}
