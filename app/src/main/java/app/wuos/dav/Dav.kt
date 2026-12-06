package app.wuos.dav

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Talks CardDAV with our own server (Stalwart on mail.memocat.fr), with the
 * WuMail login. Only what the sync needs: find the address book, list its
 * cards (href → etag), fetch some, put one, delete one.
 */
class Dav(server: String, email: String, password: String) {
    private val base = server.trimEnd('/').toHttpUrl()
    private val auth = Credentials.basic(email, password)

    class Refused(val code: Int) : IOException("Le serveur a répondu $code")

    /** The card on the server changed since WuOS last read it. */
    class Changed : IOException("Changée sur le serveur entre-temps")

    /** One answer of a multistatus: the href and its properties found (by local name). */
    data class Item(val href: String, val props: Map<String, Element>)

    /** The user's address book (its full URL): « default » when there are several. */
    fun addressBook(): String {
        val principal = propfind(base.resolve("/.well-known/carddav")!!, 0, "<d:current-user-principal/>")
            .firstNotNullOfOrNull { it.props["current-user-principal"]?.let(::hrefIn) }
            ?: throw IOException("Pas de compte contacts sur le serveur")
        val home = propfind(at(principal), 0, "<c:addressbook-home-set/>")
            .firstNotNullOfOrNull { it.props["addressbook-home-set"]?.let(::hrefIn) }
            ?: throw IOException("Pas de carnet sur le serveur")
        val books = propfind(at(home), 1, "<d:resourcetype/><d:displayname/>")
            .filter { i -> i.props["resourcetype"]?.getElementsByTagNameNS(CARDDAV, "addressbook")?.length ?: 0 > 0 }
            .map { it.href }
        val book = books.firstOrNull { it.trimEnd('/').endsWith("/default") } ?: books.firstOrNull()
            ?: throw IOException("Pas de carnet sur le serveur")
        return at(book).toString()
    }

    /** Every card in [book]: href → etag. */
    fun list(book: String): Map<String, String> {
        val self = book.toHttpUrl().encodedPath.trimEnd('/')
        return propfind(book.toHttpUrl(), 1, "<d:getetag/><d:resourcetype/>")
            .filter { at(it.href).encodedPath.trimEnd('/') != self }
            .filter { (it.props["resourcetype"]?.childElements() ?: 0) == 0 } // not a folder
            .associate { it.href to (it.props["getetag"]?.textContent?.trim() ?: "") }
    }

    /** The cards at [hrefs] (at most ~50 a time): href → (etag, vCard). */
    fun fetch(book: String, hrefs: List<String>): Map<String, Pair<String, String>> {
        if (hrefs.isEmpty()) return emptyMap()
        val body = """<?xml version="1.0" encoding="utf-8"?>
            |<c:addressbook-multiget xmlns:d="DAV:" xmlns:c="$CARDDAV">
            |<d:prop><d:getetag/><c:address-data/></d:prop>
            |${hrefs.joinToString("") { "<d:href>" + xml(it) + "</d:href>" }}
            |</c:addressbook-multiget>""".trimMargin()
        return send("REPORT", book.toHttpUrl(), body, 1).mapNotNull { i ->
            val data = i.props["address-data"]?.textContent ?: return@mapNotNull null
            i.href to ((i.props["getetag"]?.textContent?.trim() ?: "") to data)
        }.toMap()
    }

    /** Puts [vcard] at [href]: over [etag] (null: a new card). Gives back its new etag, if the server said it. */
    fun put(href: String, vcard: String, etag: String?): String? {
        val r = Request.Builder().url(at(href)).header("Authorization", auth)
            .apply { if (etag.isNullOrEmpty()) header("If-None-Match", "*") else header("If-Match", etag) }
            .put(vcard.toRequestBody("text/vcard; charset=utf-8".toMediaType())).build()
        http.newCall(r).execute().use { res ->
            if (res.code == 412) throw Changed()
            if (!res.isSuccessful) throw Refused(res.code)
            return res.header("ETag")
        }
    }

    /** Deletes the card at [href] (already gone: fine). */
    fun delete(href: String, etag: String?) {
        val r = Request.Builder().url(at(href)).header("Authorization", auth)
            .apply { if (!etag.isNullOrEmpty()) header("If-Match", etag) }.delete().build()
        http.newCall(r).execute().use { res ->
            if (res.code == 412) throw Changed()
            if (!res.isSuccessful && res.code != 404) throw Refused(res.code)
        }
    }

    /** A new card's place in [book]. */
    fun hrefFor(book: String, uid: String): String = book.toHttpUrl().newBuilder().addPathSegment("$uid.vcf").build().encodedPath

    private fun at(href: String): HttpUrl = base.resolve(href) ?: throw IOException("Adresse illisible : $href")

    private fun propfind(url: HttpUrl, depth: Int, props: String) = send(
        "PROPFIND", url,
        """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:c="$CARDDAV"><d:prop>$props</d:prop></d:propfind>""",
        depth,
    )

    private fun send(method: String, url: HttpUrl, body: String, depth: Int, hops: Int = 0): List<Item> {
        val r = Request.Builder().url(url).header("Authorization", auth).header("Depth", depth.toString())
            .method(method, body.toRequestBody("application/xml; charset=utf-8".toMediaType())).build()
        http.newCall(r).execute().use { res ->
            // « .well-known » answers 307: followed by hand (OkHttp does not for PROPFIND), on our server only.
            if (res.code in 301..308 && hops < 3) {
                val to = res.header("Location")?.let { url.resolve(it) }
                if (to != null && to.host == base.host) return send(method, to, body, depth, hops + 1)
            }
            if (res.code != 207) throw Refused(res.code)
            val text = res.body?.string() ?: throw IOException("Réponse vide")
            if (text.length > MAX_ANSWER) throw IOException("Réponse trop grande")
            return multistatus(text)
        }
    }

    companion object {
        const val CARDDAV = "urn:ietf:params:xml:ns:carddav"
        private const val MAX_ANSWER = 40_000_000

        private val http = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
            .build()

        /** The answers of a WebDAV multistatus, with only the properties found (« 200 »). */
        fun multistatus(text: String): List<Item> {
            val f = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                isExpandEntityReferences = false
            }
            val doc = f.newDocumentBuilder().parse(text.byteInputStream())
            val responses = doc.getElementsByTagNameNS("DAV:", "response")
            return (0 until responses.length).mapNotNull { i ->
                val r = responses.item(i) as Element
                val href = r.childrenNamed("href").firstOrNull()?.textContent?.trim() ?: return@mapNotNull null
                val props = mutableMapOf<String, Element>()
                r.childrenNamed("propstat").forEach { ps ->
                    val ok = ps.childrenNamed("status").firstOrNull()?.textContent?.contains(" 200") ?: true
                    if (ok) ps.childrenNamed("prop").forEach { p -> p.children().forEach { props[it.localName] = it } }
                }
                Item(href, props)
            }
        }

        private fun hrefIn(e: Element): String? =
            e.getElementsByTagNameNS("DAV:", "href").item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }

        private fun Element.children(): List<Element> =
            (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

        private fun Element.childrenNamed(name: String) = children().filter { it.namespaceURI == "DAV:" && it.localName == name }

        private fun Element.childElements() = children().size

        private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    }
}
