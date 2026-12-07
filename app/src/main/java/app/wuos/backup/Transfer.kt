package app.wuos.backup

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.wuos.BuildConfig
import app.wuos.passwords.Keychain
import app.wuos.passwords.Plain
import java.io.File

/**
 * « Sauvegarde et transfert », on the phone's side: reads WuOS's files into a
 * [Bundle], writes them back, restarts WuOS. The format and the crypto are in
 * [BackupFile]. Nothing here logs what a file holds, nor any password.
 * Never on the main thread (files, PBKDF2, the Keystore).
 */
object Transfer {
    /** A backup is a few hundred KB; past this a chosen file isn't one (and is never read whole). */
    private const val MAX_BYTES = 32 * 1024 * 1024

    /** What an import did, for the last words before WuOS restarts. */
    data class Applied(val files: Int, val passwords: Int?, val passwordsTrouble: String?)

    /** WuOS's state now. [passwords]: the vault in clear (already unlocked), or null to leave them out. */
    fun collect(context: Context, passwords: List<Plain>?, labels: Map<String, String>): Bundle {
        val dir = context.filesDir
        val files = BackupFile.FILES.mapNotNull { name ->
            val f = File(dir, name)
            if (!f.isFile) return@mapNotNull null
            // A file that doesn't read (half a write, long ago) is left out rather than stopping the whole export.
            runCatching { name to BackupFile.b64(BackupFile.forExport(name, f.readBytes())) }.getOrNull()
        }.toMap()
        return Bundle(
            createdAt = System.currentTimeMillis(),
            phone = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }.distinct().joinToString(" "),
            wuos = BuildConfig.VERSION_NAME,
            files = files,
            passwords = passwords,
            labels = labels,
        )
    }

    /** Sealed with [password] and written to [uri] (the place the person chose). The password is wiped. */
    fun export(context: Context, uri: Uri, bundle: Bundle, password: CharArray) {
        val plain = BackupFile.encode(bundle)
        try {
            val sealed = BackupFile.seal(plain, password)
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sealed) } ?: error("no output")
        } finally {
            plain.fill(0)
            password.fill(' ')
        }
    }

    /** The chosen file's bytes, or null when it is too big to be a backup. */
    fun read(context: Context, uri: Uri): ByteArray? = context.contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_BYTES) return null
        }
        out.toByteArray()
    }

    /**
     * « Remplacer »: WuOS's files become the backup's, then the passwords join the vault.
     *
     * Every file is checked and written beside its place first (« name.restore »), and only once
     * all are there, each is renamed over the old one (a rename is atomic): a backup that doesn't
     * read, or a full phone, changes nothing. The passwords are merged, not replaced: the vault
     * may hold logins saved on this phone since, and wiping them would lose them for good; a
     * login of the same account (site or app, and user name) takes the backup's password.
     */
    fun apply(context: Context, bundle: Bundle): Applied {
        val dir = context.filesDir
        val incoming = BackupFile.filesOf(bundle)
        val plan = BackupFile.FILES.associateWith { name ->
            val existing = File(dir, name).takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
            BackupFile.forImport(name, incoming[name], existing)
        }
        val temps = mutableListOf<File>()
        try {
            plan.forEach { (name, bytes) ->
                if (bytes == null) return@forEach
                val tmp = File(dir, "$name.restore")
                tmp.writeBytes(bytes)
                temps += tmp
            }
        } catch (e: Exception) {
            temps.forEach { it.delete() }
            throw e
        }
        var written = 0
        plan.forEach { (name, bytes) ->
            val target = File(dir, name)
            if (bytes == null) { target.delete(); return@forEach }
            val tmp = File(dir, "$name.restore")
            if (tmp.renameTo(target) || (target.delete() && tmp.renameTo(target))) written++
        }

        val items = bundle.passwords
        if (items.isNullOrEmpty()) return Applied(written, items?.size, null)
        val keychain = Keychain(context)
        if (!keychain.deviceSecure()) {
            return Applied(written, null, "Ce téléphone n'a pas de code de verrouillage : sans lui, pas de coffre. Ajoute-en un, puis importe à nouveau la sauvegarde.")
        }
        return try {
            Applied(written, keychain.merge(items, replace = true), null)
        } catch (e: Keychain.Unreadable) {
            Applied(written, null, "Le coffre de ce téléphone est illisible : ouvre « Mots de passe » pour le récupérer, puis importe à nouveau.")
        } catch (e: Exception) {
            Applied(written, null, "Le coffre n'a pas répondu. Importe à nouveau la sauvegarde dans un moment.")
        }
    }

    /**
     * WuOS starts again, so every screen and setting reads the new files (the model, the
     * Bouclier's and the tools' state are kept in memory). The keyboard's own process ends too:
     * otherwise it could write its old words back over the new ones; Android starts it again at
     * the next text field. Then WuOS's window is asked for anew and this process ends: being the
     * home (or the app in front), Android brings it straight back.
     */
    fun restart(context: Context) {
        val app = context.applicationContext
        runCatching {
            app.getSystemService(ActivityManager::class.java)?.runningAppProcesses
                ?.filter { it.processName == app.packageName + ":keyboard" }
                ?.forEach { android.os.Process.killProcess(it.pid) }
        }
        runCatching {
            app.packageManager.getLaunchIntentForPackage(app.packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                ?.let { app.startActivity(it) }
        }
        android.os.Process.killProcess(android.os.Process.myPid())
        kotlin.system.exitProcess(0)
    }
}
