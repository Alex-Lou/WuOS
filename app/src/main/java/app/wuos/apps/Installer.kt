package app.wuos.apps

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Installs or updates one of our apps from its APK on GitHub, through
 * Android's own installer. Android asks to confirm a first install (and,
 * once, to allow WuOS to install apps). An update of an app WuOS installed
 * itself may go through without a question (Android 12+); otherwise
 * Android asks too.
 */
object Installer {
    /** Told when Android has finished: installed (true) or not (the home's list, the update card…). */
    // Safe to add to from any thread (the night's updates listen from their own).
    val onDone: MutableSet<(pkg: String, ok: Boolean) -> Unit> = java.util.concurrent.CopyOnWriteArraySet()

    /**
     * The installs of « Mises à jour automatiques » ([AutoUpdateRun]): never a
     * window of Android's (one that asks is dropped, left to the hand), never a toast.
     */
    val quiet: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun done(pkg: String, ok: Boolean) = onDone.toList().forEach { it(pkg, ok) }

    /**
     * WuOS's queue opens Android's window itself, once WuOS is in front, alone
     * ([app.wuos.ui.WuModel]): true if it takes it; else it opens at once.
     */
    @Volatile var asker: ((pkg: String, session: Int, ask: Intent) -> Boolean)? = null

    /**
     * Android's window closed and the session never went further than when it
     * opened ([was] → [now], 0..1): nobody answered it.
     */
    fun looksDismissed(was: Float, now: Float): Boolean = now <= was + 0.01f

    fun allowed(context: Context) = context.packageManager.canRequestPackageInstalls()

    /** Android's page "Installer des applis inconnues" for WuOS. */
    fun allowIntent(context: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    /**
     * The app whose install screen is in front ([app.wuos.ui.InstallScreen]): its
     * answers are said there, not in a toast too.
     */
    @Volatile var onScreen: String? = null

    /** Why Android refused an install, kept for the install screen (read once, by package). */
    val reasons = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * Downloads [url] to [file], telling the progress (0..100, -1 if unknown),
     * and [onBytes] (bytes so far, whole size or -1) a few times a second. False if it failed.
     */
    suspend fun download(url: String, file: File, onBytes: ((Long, Long) -> Unit)? = null, onProgress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            val c = URL(url).openConnection() as HttpURLConnection // GitHub redirects (https to https: followed)
            c.connectTimeout = 10_000; c.readTimeout = 20_000
            try {
                if (c.responseCode != 200) return@runCatching false
                val total = c.contentLengthLong
                var done = 0L
                var shown = -2
                var toldAt = 0L
                c.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (!isActive) return@runCatching false // stopped (the night's conditions lost): no more bytes
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val p = if (total > 0) (done * 100 / total).toInt() else -1
                            if (p != shown) { shown = p; onProgress(p) }
                            val now = System.currentTimeMillis()
                            if (onBytes != null && now - toldAt >= 250) { toldAt = now; onBytes(done, total) }
                        }
                    }
                }
                onBytes?.invoke(done, total)
                true
            } finally {
                c.disconnect()
            }
        }.getOrDefault(false)
    }

    /**
     * Is [file] the APK announced, with this [size] and SHA-256 [sha256]
     * (our server's latest.json)? Nothing announced (GitHub): yes.
     */
    fun matches(file: File, sha256: String?, size: Long?): Boolean {
        if (size != null && file.length() != size) return false
        if (sha256 == null) return true
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == sha256.lowercase()
    }

    /** Hands [apk] to Android's installer; the answer comes to [InstallResult]. */
    suspend fun install(context: Context, pkg: String, apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            // Android 14+: WuOS asks to be the app's update owner. Once granted (Android
            // asks once, the first update through WuOS), its later updates install with no
            // confirmation. Only for our own apps, only from their repository.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) setRequestUpdateOwnership(true)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val result = Intent(context, InstallResult::class.java).putExtra(EXTRA_PKG, pkg)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, pkg.hashCode(), result, flags).intentSender)
        }
        apk.delete() // the session holds its own copy
    }

    const val EXTRA_PKG = "app.wuos.PKG"
}

/** Android's answer about an install: ask the user if needed, then say how it went. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.getStringExtra(Installer.EXTRA_PKG) ?: return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // A night's update: no window opens over the sleeping phone. The session is dropped, the app left to the hand.
                if (pkg in Installer.quiet) {
                    val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    runCatching { context.packageManager.packageInstaller.abandonSession(id) }
                    Installer.reasons[pkg] = AutoUpdate.ASKS
                    Installer.done(pkg, false)
                    return
                }
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                val session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                if (Installer.asker?.invoke(pkg, session, ask) != true) Installed.start(context, ask)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Installer.done(pkg, true)
                say(context, pkg, done(context, pkg), Toast.LENGTH_SHORT)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> Installer.done(pkg, false)
            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                val why = "Pas installé : la version du téléphone n'est pas signée pareil. Désinstalle-la d'abord, puis réessaie."
                Installer.reasons[pkg] = why
                Installer.done(pkg, false)
                say(context, pkg, why, Toast.LENGTH_LONG)
            }
            else -> {
                val why = "Pas installé. ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()}".trim()
                Installer.reasons[pkg] = why
                Installer.done(pkg, false)
                say(context, pkg, why, Toast.LENGTH_LONG)
            }
        }
    }

    /** A toast, unless the install screen of [pkg] is in front (it says it there). */
    private fun say(context: Context, pkg: String, text: String, length: Int) {
        if (Installer.onScreen != pkg && pkg !in Installer.quiet) Toast.makeText(context, text, length).show()
    }

    /** "Fold-Up mis à jour", or "Fold-Up est installé" the first time. */
    private fun done(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        val info = pm.getPackageInfo(pkg, 0)
        val name = info.applicationInfo?.loadLabel(pm)?.toString() ?: pkg
        if (info.firstInstallTime == info.lastUpdateTime) "$name est installé" else "$name mis à jour"
    }.getOrDefault("C'est installé !")
}
