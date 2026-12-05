package app.wuos.bubble

import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * The Claude bubble's web view shown to claude.ai as the phone's Chrome:
 * claude.ai's robot check stops an app's web view (its calls fail, the page
 * stays blank). Three marks give it away, each taken off here:
 * « ; wv » and « Version/4.0 » in its user agent, « Android WebView » among
 * the brands it gives (client hints), and the app's name in a header
 * (X-Requested-With). Each step on its own: one the phone's web view cannot
 * do is left, never a crash.
 */
internal object AsChrome {
    fun apply(settings: WebSettings) {
        runCatching { settings.userAgentString = agent(settings.userAgentString) }
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
                val now = WebSettingsCompat.getUserAgentMetadata(settings)
                val brands = brands(now.brandVersionList.map { Brand(it.brand, it.majorVersion, it.fullVersion) }).map {
                    UserAgentMetadata.BrandVersion.Builder().setBrand(it.name).setMajorVersion(it.major).setFullVersion(it.full).build()
                }
                WebSettingsCompat.setUserAgentMetadata(settings, UserAgentMetadata.Builder(now).setBrandVersionList(brands).build())
            }
        }
        runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
            }
        }
    }

    /** The user agent without the web view's marks: « …; wv) … Version/4.0 Chrome/… » becomes Chrome's own. */
    fun agent(ua: String): String = ua.replace("; wv)", ")").replace("; wv", "").replace(Regex("""Version/\d+(\.\d+)* """), "")

    class Brand(val name: String, val major: String, val full: String)

    /** The brands given, « Android WebView » turned into « Google Chrome » (same version), as Chrome gives them. */
    fun brands(given: List<Brand>): List<Brand> {
        if (given.none { it.name.contains("WebView") }) return given
        val chromium = given.firstOrNull { it.name == "Chromium" } ?: given.firstOrNull { it.name.contains("WebView") }
        return given.map { if (it.name.contains("WebView")) Brand("Google Chrome", chromium!!.major, chromium.full) else it }
    }
}
