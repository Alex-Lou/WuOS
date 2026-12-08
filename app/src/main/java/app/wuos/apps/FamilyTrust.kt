package app.wuos.apps

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import app.wuos.dash.Signed
import java.io.File
import java.security.MessageDigest

/**
 * The family's one registry: each of our apps with the SHA-256 of its release
 * certificate, read with apksigner on its published APK. Every link between
 * our apps checks against it (Dash's journal, the shared look, the passwords
 * from Nyx, the Kit-nNote note, the updates): an app merely taking one of our
 * names, signed by someone else, is never one of us.
 *
 * Each app keeps its own key: a key lost or leaked touches one app, not all.
 * Patotube and RPSLS share one key named « Android Debug » (the same from their first release on, so their
 * updates are safe); a real release key would be better one day (Android 9+ key rotation keeps updates).
 */
object FamilyTrust {
    val CERTS: Map<String, String> = mapOf(
        "app.wuos" to Signed.WUOS,
        // Nyx's releases (CN=Nyx, O=Cybwu).
        "io.nyx.browser" to "0D:48:46:43:1C:D8:C0:51:57:F5:83:74:AD:2F:B0:99:95:85:79:97:D0:10:80:08:0F:10:8F:F2:4B:58:16:8A",
        // MemoCat and MemoChat share their key.
        "com.memocat.mobile" to MEMOCAT,
        "com.memocat.messenger" to MEMOCAT,
        "com.memocat.mojilab" to MEMOCAT,
        "app.foldup" to "B1:95:79:A8:14:36:0E:69:DC:82:B7:49:14:9E:11:D1:DA:B0:EE:64:7E:D1:EC:8A:8A:9F:A9:9F:3D:63:AA:66",
        "app.lumo" to "9B:06:3C:2B:A9:29:C7:05:80:C2:12:9C:50:21:B2:5F:05:59:1F:B5:E9:2E:EC:41:6F:9C:41:B1:2A:84:F5:0C",
        "app.memoclock" to "A5:00:45:71:4C:BD:A7:3E:15:F1:32:34:16:9D:EA:DE:32:31:99:9F:5D:A4:E9:51:CA:9F:10:6E:CA:C2:90:1F",
        "app.wushell" to "26:E2:0E:88:49:BE:6B:BD:7F:8C:A0:5B:86:A7:D3:A0:93:45:F0:7E:7B:9F:2F:8C:1A:90:53:90:60:31:0E:C8",
        "app.kitnnote.notes" to "14:11:4B:5B:57:C5:33:EA:FF:48:5F:24:CB:14:35:51:75:62:56:20:54:FE:16:04:11:FB:2B:2A:65:03:FE:73",
        // Checked on their releases v0.1.0 to today: always this one.
        "io.patotube.app" to PATO_RPSLS,
        // WuCiné's own key (CN=WuCine, O=CybWu), checked by apksigner on its CI build.
        "app.wucine" to "5F:25:A2:EA:81:C3:50:1B:87:C4:F0:DC:02:E9:AE:77:53:0F:AB:D1:B0:1F:8C:FC:15:40:BC:E7:D9:98:D0:5C",
        // WuTorrent's own key (CN=WuTorrent), read by apksigner from its first signed release (build-3).
        "app.wutorrent" to "55:FC:B7:B3:49:F5:F9:50:EA:92:9B:FD:86:F5:46:94:EF:76:50:44:9A:F8:78:D9:BD:2C:DC:13:BA:0D:43:5D",
        // Wu Store's own key (CN=WuStore), read by apksigner from its first signed build (318).
        "app.wustore" to "C0:FB:74:F0:94:B5:BF:35:6C:F6:6A:15:6E:05:44:3A:F0:27:BD:9E:CC:B6:27:E3:8B:D6:C3:9F:81:EE:A0:E4",
        "com.alex.rpsls" to PATO_RPSLS,
    )

    private const val PATO_RPSLS = "4D:A6:47:BE:F3:13:1A:9B:09:62:F6:50:5D:BB:1E:78:4F:EE:27:70:4E:43:45:B8:96:06:7B:8C:34:C4:27:AF"

    private const val MEMOCAT = "79:9F:8C:51:1F:76:36:E5:30:A5:BD:21:DC:4A:59:D2:69:4D:AB:05:DE:5F:B2:45:3C:CA:A7:44:78:36:84:DC"

    /** [pkg] is installed and signed with its registered certificate. False for any app not in the registry. */
    fun isFamily(context: Context, pkg: String): Boolean =
        CERTS[pkg]?.let { Signed.by(context.packageManager, pkg, it) } == true

    /** For an app of [Family] whose certificate isn't known yet: its name only, as before; else its certificate. */
    fun isFamilyOrUnpinned(context: Context, pkg: String): Boolean =
        if (pkg in CERTS) isFamily(context, pkg) else pkg in Family.packages

    /**
     * A downloaded APK of [pkg] about to be installed: refused only when it is surely not ours (another
     * package inside, or signed by another key than the registered one). When Android can't tell its
     * certificate, it goes on: the server's fingerprint was checked, and Android refuses an update signed
     * by another key anyway.
     */
    fun apkAllowed(context: Context, pkg: String, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= 28) pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        else @Suppress("DEPRECATION") pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)
        if (info == null) return@runCatching true
        if (info.packageName != pkg) return@runCatching false
        val want = CERTS[pkg] ?: return@runCatching true
        val certs = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        else @Suppress("DEPRECATION") info.signatures
        if (certs.isNullOrEmpty()) return@runCatching true
        val wanted = Signed.bytes(want)
        certs.any { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).contentEquals(wanted) }
    }.getOrDefault(true)
}
