package app.wuos.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** An answer of MemoCat's server, read for the console. */
sealed interface Reply<out T> {
    data class Ok<T>(val value: T) : Reply<T>
    /** 401: no token or too old: sign in again. */
    data object SignedOut : Reply<Nothing>
    /** 403: not the console's account, or this address is banned. */
    data object NotAllowed : Reply<Nothing>
    /** 429: too many tries. */
    data object TooMany : Reply<Nothing>
    data class Failed(val message: String) : Reply<Nothing>
}

/** MemoCat's security API (HTTPS, a Bearer token on each call). */
class SecurityApi(val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()) {

    suspend fun login(body: LoginRequest): Reply<LoginAnswer> =
        call(Request.Builder().url("$BASE/api/auth/login").post(SecurityJson.encodeToString(body).toRequestBody(JSON)).build(), LoginAnswer.serializer())

    /** A device waiting for a yes asks whether it came (its secret, from [login]'s 202). */
    suspend fun waitForYes(secret: String): Reply<WaitAnswer> =
        call(Request.Builder().url("$BASE/api/auth/device-requests/wait").post(SecurityJson.encodeToString(WaitAsk(secret)).toRequestBody(JSON)).build(), WaitAnswer.serializer())

    suspend fun overview(token: String) = call(get("/api/security/overview", token), Overview.serializer())

    suspend fun events(token: String, before: Long? = null, severity: String? = null, limit: Int = 50): Reply<EventsPage> {
        val query = buildList {
            add("limit=$limit")
            before?.let { add("before=$it") }
            severity?.let { add("severity=$it") }
        }.joinToString("&")
        return call(get("/api/security/events?$query", token), EventsPage.serializer())
    }

    /** [period]: 1h, 24h or 7d. */
    suspend fun stops(token: String, period: String) = call(get("/api/security/stops?period=$period", token), Stops.serializer())

    /** The « rapport » for [period] (24h or 7d), the console account only. */
    suspend fun report(token: String, period: String) = call(get("/api/security/report?period=$period", token), Report.serializer())

    suspend fun bans(token: String) = call(get("/api/security/bans", token), ListSerializer(Ban.serializer()))

    /** Lift a ban (404, it was no longer on: as good). */
    suspend fun unban(token: String, ip: String): Reply<Unit> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$BASE/api/security/bans/" + URLEncoder.encode(ip, "UTF-8")).delete().header("Authorization", "Bearer $token").build()
        runCatching {
            client.newCall(request).execute().use { r ->
                when (r.code) {
                    204, 200, 404 -> Reply.Ok(Unit)
                    else -> failure(r.code, r.body?.string())
                }
            }
        }.getOrElse { Reply.Failed(OFFLINE) }
    }

    /** The devices and the entry requests waiting (the guardian only). */
    suspend fun devices(token: String) = call(get("/api/devices", token), DevicesView.serializer())

    /** Lets the request [id] in (any time, no number). */
    suspend fun approve(token: String, id: Long) = post("/api/devices/requests/$id/approve", token, "{}")

    /** Refuses the request [id]: its address is banned 7 days. */
    suspend fun refuse(token: String, id: Long) = post("/api/devices/requests/$id/refuse", token, "")

    private suspend fun post(path: String, token: String, body: String): Reply<Unit> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(BASE + path).post(body.toRequestBody(JSON)).header("Authorization", "Bearer $token").build()
        runCatching {
            client.newCall(request).execute().use { r -> if (r.isSuccessful) Reply.Ok(Unit) else failure(r.code, r.body?.string()) }
        }.getOrElse { Reply.Failed(OFFLINE) }
    }

    private fun get(path: String, token: String) = Request.Builder().url(BASE + path).header("Authorization", "Bearer $token").build()

    private suspend fun <T> call(request: Request, serializer: KSerializer<T>): Reply<T> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(request).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (r.isSuccessful) runCatching { Reply.Ok(SecurityJson.decodeFromString(serializer, text)) }.getOrElse { Reply.Failed("Réponse illisible du serveur") }
                else failure(r.code, text)
            }
        }.getOrElse { Reply.Failed(OFFLINE) }
    }

    private fun failure(code: Int, text: String?): Reply<Nothing> = when (code) {
        401 -> Reply.SignedOut
        403 -> Reply.NotAllowed
        429 -> Reply.TooMany
        else -> Reply.Failed(text?.let { runCatching { SecurityJson.decodeFromString(ApiError.serializer(), it).message }.getOrNull() }?.takeIf { it.isNotBlank() } ?: "Erreur du serveur ($code)")
    }

    companion object {
        const val HOST = "memocat.fr"
        const val BASE = "https://$HOST"
        const val SOCKET = "wss://$HOST/ws"
        const val QUEUE = "/user/queue/security"
        /** `{ "type": "changed" }` when an entry request comes or is decided: read /api/devices again. */
        const val DEVICES_QUEUE = "/user/queue/devices"
        const val OFFLINE = "Pas de réseau, ou MemoCat ne répond pas"
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
