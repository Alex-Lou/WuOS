package app.wuos.passwords

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Which login goes with which app or page. A page's address (webDomain) is
 * believed only from a browser: any app may claim one, and a fake app
 * claiming « memocat.fr » must not be offered MemoCat's password.
 */
object Sites {
    /** Browsers whose page address WuOS believes (Nyx first). */
    val browsers = setOf(
        "io.nyx.browser",
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "org.chromium.chrome",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus", "org.mozilla.klar",
        "com.brave.browser", "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native",
        "com.duckduckgo.mobile.android", "com.sec.android.app.sbrowser", "com.mi.globalbrowser", "com.android.browser",
        "com.vivaldi.browser", "com.kiwibrowser.browser", "app.vanadium.browser", "org.torproject.torbrowser",
        "com.ecosia.android", "org.bromite.bromite", "us.spotco.mulch",
    )

    /** « https://www.MemoCat.fr:443/login » → « memocat.fr ». */
    fun host(url: String): String {
        var h = url.trim().lowercase()
        h = h.substringAfter("://", h)
        h = h.substringBefore('/').substringBefore('?').substringBefore('#')
        h = h.substringAfterLast('@').substringBefore(':')
        return h.removePrefix("www.").trimEnd('.')
    }

    /** Google's « android://hash@com.example.app/ » → « com.example.app »; else "". */
    fun appOf(url: String): String =
        if (url.trim().startsWith("android://", ignoreCase = true)) url.trim().substringAfter("://").substringAfterLast('@').substringBefore('/').trim()
        else ""

    private fun isIp(h: String) = h.isNotEmpty() && (h.all { it.isDigit() || it == '.' } || ':' in h)

    /**
     * The registrable part of a host, by the public list of suffixes (« mail.google.com » → « google.com »,
     * « x.github.io » → itself, « bank.com.mx » → itself); an IP address stays whole.
     */
    fun base(host: String): String {
        val h = host(host)
        if (h.isEmpty() || isIp(h)) return h
        return runCatching { "https://$h/".toHttpUrlOrNull()?.topPrivateDomain() }.getOrNull() ?: h
    }

    /** The same site: « accounts.memocat.fr » and « memocat.fr » are; two IP addresses only if equal. */
    fun sameSite(a: String, b: String): Boolean {
        val x = base(a); val y = base(b)
        return x.isNotEmpty() && x == y
    }

    /**
     * Does a login go with this app, or this page? [webDomain]: only one already believed ([trustedDomain]);
     * a browser without one gets nothing (its own package is no account).
     */
    fun matches(site: String, app: String, requestPkg: String, webDomain: String?): Boolean {
        if (requestPkg in browsers) return !webDomain.isNullOrBlank() && site.isNotBlank() && sameSite(site, webDomain)
        return app.isNotBlank() && app == requestPkg
    }

    /** Stores a browser may come from (else: on the phone from the start, or Nyx signed like WuOS). */
    private val stores = setOf(
        "com.android.vending", "org.fdroid.fdroid", "org.fdroid.basic", "com.aurora.store", "com.machiav3lli.fdroid",
        "com.sec.android.app.samsungapps", "com.xiaomi.market", "com.xiaomi.mipicks", "com.huawei.appmarket", "com.amazon.venezia",
    )

    /**
     * The page address of [form], if WuOS believes it: from a browser of [browsers] that is really one (a
     * sideloaded app taking a browser's name is not), and over https when the browser says the scheme.
     */
    fun trustedDomain(context: Context, form: Form): String? {
        val domain = form.webDomain?.takeIf { it.isNotBlank() } ?: return null
        if (form.pkg !in browsers) return null
        if (form.webScheme != null && !form.webScheme.equals("https", true)) return null
        return domain.takeIf { genuine(context, form.pkg) }
    }

    /** The app really is the one its name says: on the phone from the start, signed like WuOS, or installed by WuOS or a known store. */
    fun genuine(context: Context, pkg: String): Boolean = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(pkg, 0)
        if (info.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return@runCatching true
        if (pm.checkSignatures(context.packageName, pkg) == PackageManager.SIGNATURE_MATCH) return@runCatching true
        val installer = if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName
        else @Suppress("DEPRECATION") pm.getInstallerPackageName(pkg)
        installer != null && (installer in stores || installer == context.packageName)
    }.getOrDefault(false)
}
