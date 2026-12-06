package app.wuos.passwords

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

    private val twoPart = setOf("co.uk", "org.uk", "ac.uk", "gov.uk", "com.au", "net.au", "org.au", "co.jp", "co.nz", "com.br", "co.in", "gouv.fr", "asso.fr", "qc.ca", "com.tr", "co.za")

    /** « mail.google.com » → « google.com » (good enough for the sites we use). */
    fun base(host: String): String {
        val parts = host(host).split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return parts.joinToString(".")
        val lastTwo = parts.takeLast(2).joinToString(".")
        return if (lastTwo in twoPart) parts.takeLast(3).joinToString(".") else lastTwo
    }

    /** The same site: « accounts.memocat.fr » and « memocat.fr » are. */
    fun sameSite(a: String, b: String): Boolean {
        val x = base(a); val y = base(b)
        return x.isNotEmpty() && x == y
    }

    /** Does [login] go with this app, or this page in a browser? */
    fun matches(site: String, app: String, requestPkg: String, webDomain: String?): Boolean {
        if (requestPkg in browsers && !webDomain.isNullOrBlank()) return site.isNotBlank() && sameSite(site, webDomain)
        return app.isNotBlank() && app == requestPkg
    }
}
