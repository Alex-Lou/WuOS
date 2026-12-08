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
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

    fun done(pkg: String, ok: Boolean) {
        flights.release(pkg)
        onDone.toList().forEach { it(pkg, ok) }
    }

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

    /** How a download ended: the file is there, the phone has no room for it, or it failed. */
    sealed interface Fetch {
        data object Done : Fetch
        data class NoSpace(val needed: Long) : Fetch
        data object Failed : Fetch
    }

    /**
     * Downloads [url] to [file], telling the progress (0..100, -1 if unknown),
     * and [onBytes] (bytes so far, whole size or -1) a few times a second. False if it failed.
     */
    suspend fun download(url: String, file: File, onBytes: ((Long, Long) -> Unit)? = null, onProgress: (Int) -> Unit): Boolean =
        fetch(url, file, null, onBytes, onProgress) == Fetch.Done

    /**
     * [download], saying why it failed. Sturdy ([InstallNet]): the bytes go to
     * « file.part » first and the file appears only whole; a network error is
     * tried again a few times, waiting more each time, going on from the bytes
     * already there (HTTP Range) when the server allows it; the phone's free
     * room is checked first ([size]: the announced size, when known).
     */
    suspend fun fetch(
        url: String, file: File, size: Long?,
        onBytes: ((Long, Long) -> Unit)? = null, onProgress: (Int) -> Unit = {},
    ): Fetch = withContext(Dispatchers.IO) {
        val part = File(file.path + ".part")
        val from = File(file.path + ".url")
        runCatching { file.parentFile?.mkdirs(); file.delete() }
        for (attempt in 0 until InstallNet.TRIES) {
            if (!isActive) break // stopped (the night's conditions lost): no more bytes
            if (attempt > 0) delay(InstallNet.backoffMs(attempt))
            val sameUrl = runCatching { from.readText() == url }.getOrDefault(false)
            val start = InstallNet.resumeFrom(if (part.exists()) part.length() else 0L, sameUrl, size)
            if (start == 0L) runCatching { part.delete(); from.writeText(url) }
            val free = runCatching { StatFs(file.parentFile!!.path).availableBytes }.getOrDefault(-1L)
            if (!InstallNet.enoughSpace(free, size, start)) return@withContext Fetch.NoSpace(InstallNet.spaceNeeded(free, size, start))
            when (runCatching { once(url, part, start, onBytes, onProgress) }.getOrElse { Step.RETRY }) {
                Step.DONE -> {
                    val moved = runCatching { part.renameTo(file) }.getOrDefault(false)
                    runCatching { from.delete() }
                    return@withContext if (moved) Fetch.Done else Fetch.Failed
                }
                Step.START_OVER -> runCatching { part.delete(); from.delete() }
                Step.RETRY -> Unit
                Step.FAIL -> return@withContext Fetch.Failed
            }
        }
        Fetch.Failed
    }

    private enum class Step { DONE, START_OVER, RETRY, FAIL }

    /** One try: from [start] bytes on (0: the whole file). Throws on a network error (tried again). */
    private suspend fun once(url: String, part: File, start: Long, onBytes: ((Long, Long) -> Unit)?, onProgress: (Int) -> Unit): Step {
        val c = URL(url).openConnection() as HttpURLConnection // GitHub redirects (https to https: followed)
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        if (start > 0) c.setRequestProperty("Range", "bytes=$start-")
        try {
            val code = c.responseCode
            val append = when (InstallNet.answer(code, start, InstallNet.rangeStart(c.getHeaderField("Content-Range")))) {
                InstallNet.Answer.APPEND -> true
                InstallNet.Answer.FROM_START -> false
                InstallNet.Answer.START_OVER -> return Step.START_OVER
                InstallNet.Answer.RETRY -> return Step.RETRY
                InstallNet.Answer.FAIL -> return Step.FAIL
            }
            val first = if (append) start else 0L
            val length = c.contentLengthLong
            val total = if (length > 0) first + length else -1L
            var done = first
            var shown = -2
            var toldAt = 0L
            c.inputStream.use { input ->
                java.io.FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (!kotlin.coroutines.coroutineContext.isActive) return Step.FAIL // stopped: the bytes stay for next time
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
            // Cut before the end (the connection lost without an error): the rest on the next try.
            return if (total > 0 && done < total) Step.RETRY else Step.DONE
        } finally {
            c.disconnect()
        }
    }

    /** Partial or old downloads (an install cut, a file never handed over) of more than a day: their room given back. */
    fun cleanCache(context: Context) {
        runCatching {
            val old = System.currentTimeMillis() - 24 * 60 * 60_000L
            File(context.cacheDir, "apk").listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        }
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
        Sessions.put(context, pkg, InstallNet.Record(id, android.os.Process.myPid(), committed = false))
        try {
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
        } catch (e: Exception) {
            // Not handed over (no room, Android said no): the half-written session is dropped, its room given back.
            runCatching { installer.abandonSession(id) }
            Sessions.remove(context, pkg)
            throw e
        }
        Sessions.put(context, pkg, InstallNet.Record(id, android.os.Process.myPid(), committed = true))
        apk.delete() // the session holds its own copy
    }

    const val EXTRA_PKG = "app.wuos.PKG"

    /** One install per app at a time, whoever asks ([InstallRun]); let go once Android has answered. */
    val flights = InstallNet.SingleFlight()

    /**
     * Android's last word on an install, in plain French (null: cancelled,
     * nothing to explain). [message]: Android's own, for anything else.
     */
    fun failureText(status: Int, message: String?): String? = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> null
        PackageInstaller.STATUS_FAILURE_CONFLICT ->
            "Pas installé : la version du téléphone est signée avec une autre clé : désinstalle l'ancienne d'abord, puis réessaie."
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
            "Pas installé : cette version n'est pas compatible avec ce téléphone (sa version d'Android ou son processeur)."
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Pas installé : pas assez de place sur le téléphone. Libère de l'espace, puis réessaie."
        PackageInstaller.STATUS_FAILURE_INVALID -> "Pas installé : le fichier est abîmé ou incomplet. Réessaie : il sera téléchargé à nouveau."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Pas installé : Android a bloqué l'installation (protection du téléphone)."
        STATUS_FAILURE_TIMEOUT -> "Pas installé : Android n'a pas répondu à temps. Réessaie."
        else -> "Pas installé. ${message.orEmpty()}".trim()
    }

    /** PackageInstaller.STATUS_FAILURE_TIMEOUT (Android 14's name; the number is the same on every Android). */
    private const val STATUS_FAILURE_TIMEOUT = 8

    /**
     * Once per start: the installs written down by an earlier start of the app
     * ([InstallNet.recovery]) are dropped or forgotten, and the old downloads
     * cleared. Never throws.
     */
    fun recover(context: Context) {
        if (!recovered.compareAndSet(false, true)) return
        runCatching {
            val installer = context.packageManager.packageInstaller
            val me = android.os.Process.myPid()
            Sessions.all(context).forEach { (pkg, r) ->
                val there = runCatching { installer.getSessionInfo(r.session) != null }.getOrDefault(false)
                when (InstallNet.recovery(r, me, there)) {
                    InstallNet.Recovery.KEEP -> Unit
                    InstallNet.Recovery.FORGET -> Sessions.remove(context, pkg)
                    InstallNet.Recovery.ABANDON -> {
                        runCatching { installer.abandonSession(r.session) }
                        Sessions.remove(context, pkg)
                    }
                }
            }
        }
        cleanCache(context)
    }

    private val recovered = java.util.concurrent.atomic.AtomicBoolean(false)

    /** The installs handed to Android, by package (a small file of the app's own). */
    internal object Sessions {
        private fun prefs(context: Context) = context.getSharedPreferences("install-sessions", Context.MODE_PRIVATE)

        fun put(context: Context, pkg: String, r: InstallNet.Record) {
            runCatching { prefs(context).edit().putString(pkg, r.encode()).apply() }
        }

        fun remove(context: Context, pkg: String) {
            runCatching { prefs(context).edit().remove(pkg).apply() }
        }

        fun all(context: Context): Map<String, InstallNet.Record> =
            runCatching { prefs(context).all.mapNotNull { (k, v) -> InstallNet.Record.decode(v as? String)?.let { k to it } }.toMap() }.getOrDefault(emptyMap())
    }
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
                    Installer.Sessions.remove(context, pkg)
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
                Installer.Sessions.remove(context, pkg)
                Installer.done(pkg, true)
                say(context, pkg, done(context, pkg), Toast.LENGTH_SHORT)
            }
            else -> {
                Installer.Sessions.remove(context, pkg)
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                val why = Installer.failureText(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                if (why != null) Installer.reasons[pkg] = why
                Installer.done(pkg, false)
                if (why != null) say(context, pkg, why, Toast.LENGTH_LONG)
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
