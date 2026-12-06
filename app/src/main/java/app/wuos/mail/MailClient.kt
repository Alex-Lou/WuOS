package app.wuos.mail

import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * WuMail on the network: logs in (the JMAP session) and sends requests, over
 * HTTPS only, the password in each request's header (Basic), never written
 * elsewhere. Blocking: called from Dispatchers.IO.
 */
class MailClient(private val login: MailAccount.Login) {
    private val auth = Credentials.basic(login.email, login.password)
    private var session: Session? = null

    init {
        require(login.server.startsWith("https://")) { "https only" }
    }

    /** The session, asked once. Throws [MailError] « unauthorized » for a wrong password. */
    fun session(): Session = session ?: run {
        val body = get(login.server.trimEnd('/') + "/.well-known/jmap")
        (Jmap.session(body, login.server) ?: throw MailError("noMail", "Ce serveur n'a pas de boîte mail pour ce compte")).also { session = it }
    }

    /** Sends the method calls, gives back the answers by tag. */
    fun call(vararg calls: Triple<String, JsonObject, String>): Map<String, JsonObject> =
        Jmap.answers(post(session().apiUrl, Jmap.request(*calls)))

    /**
     * Listens to the server's changes (JMAP push): [onChange] at each one, until the link
     * breaks, [stop] says so, or the call is cancelled ([Call] given to [onOpen]). Blocking.
     */
    fun listen(onOpen: (Call) -> Unit, stop: () -> Boolean, onChange: () -> Unit) {
        val url = session().eventSourceUrl.ifEmpty { throw IOException("no push") }
        val call = push.newCall(Request.Builder().url(Jmap.pushUrl(url)).header("Authorization", auth).header("Accept", "text/event-stream").build())
        onOpen(call)
        call.execute().use { r ->
            if (r.code == 401 || r.code == 403) throw MailError("unauthorized", "Adresse ou mot de passe refusé")
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val source = r.body?.source() ?: throw IOException("empty")
            while (!stop()) {
                val line = source.readUtf8Line() ?: break
                if (Jmap.isChange(line)) onChange()
            }
        }
    }

    private fun get(url: String) = run(Request.Builder().url(url).header("Authorization", auth).build())

    private fun post(url: String, body: String) =
        run(Request.Builder().url(url).header("Authorization", auth).post(body.toRequestBody("application/json".toMediaType())).build())

    private fun run(request: Request, hops: Int = 0): String = http.newCall(request).execute().use { r ->
        // A redirect on the same server (« /.well-known/jmap » → « /jmap/session »): followed; never elsewhere.
        val next = r.header("Location")?.let { request.url.resolve(it) }
        if (r.isRedirect && next != null && hops < 3) {
            if (next.host != request.url.host || next.scheme != "https") throw IOException("redirect elsewhere")
            return@use run(request.newBuilder().url(next).build(), hops + 1)
        }
        when {
            r.code == 401 || r.code == 403 -> throw MailError("unauthorized", "Adresse ou mot de passe refusé")
            !r.isSuccessful -> throw IOException("HTTP ${r.code}")
            else -> r.body?.string() ?: throw IOException("empty")
        }
    }

    companion object {
        private val http = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false) // never send the password elsewhere
            .build()

        /** The push link: kept open, a ping each minute, so silence past two minutes means it broke. */
        private val push = http.newBuilder().readTimeout(150, TimeUnit.SECONDS).build()
    }
}
