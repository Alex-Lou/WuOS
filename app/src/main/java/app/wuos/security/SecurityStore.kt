package app.wuos.security

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * The console's state, for the screen and the home widget: the account,
 * the overview, the journal, the bans, and the link (live, every 10 s, or
 * none). The link is open only while someone looks ([watch]): live through
 * STOMP; if that fails, a refresh every 10 s and a new try at live later.
 * Everything changes on the main thread.
 */
class SecurityStore(context: Context, private val scope: CoroutineScope) {
    enum class Link { OFF, CONNECTING, LIVE, POLLING }

    private val vault = Vault(context.applicationContext)
    private val appContext = context.applicationContext
    private val api = SecurityApi()

    var signedIn by mutableStateOf(vault.token != null); private set
    var username by mutableStateOf(vault.username); private set
    /**
     * The admin's phone: the console account already signed in here once
     * (the server lets no other account in). Elsewhere, the security stays hidden.
     */
    val admin: Boolean get() = username != null
    /** « Retenir mon mot de passe MemoCat » (also for MemoCat and MemoChat, see [VaultProvider]), and the name kept. */
    var rememberLogin by mutableStateOf(vault.remember); private set
    var savedName by mutableStateOf(vault.savedUsername); private set
    var overview by mutableStateOf<Overview?>(null); private set
    var events by mutableStateOf<List<Event>>(emptyList()); private set
    var nextBefore by mutableStateOf<Long?>(null); private set
    var bans by mutableStateOf<List<Ban>>(emptyList()); private set
    /** The journal's filter: null (all), info, warning or critical. */
    var severity by mutableStateOf<String?>(null); private set
    var link by mutableStateOf(Link.OFF); private set
    /** What went wrong last, in words (null: nothing). */
    var problem by mutableStateOf<String?>(null); private set
    var loadingMore by mutableStateOf(false); private set
    /** The newest event that came live, to show it a moment brighter. */
    var fresh by mutableStateOf<Long?>(null); private set
    /** « Où ils s'arrêtent » and its period (1h, 24h, 7d). */
    var stops by mutableStateOf<Stops?>(null); private set
    var stopsPeriod by mutableStateOf("24h"); private set
    /** The « rapport » (loaded when its screen opens) and its period (24h, 7d). */
    var report by mutableStateOf<Report?>(null); private set
    var reportPeriod by mutableStateOf("24h"); private set
    /** The last banned addresses stuck in the quicksand (live only, newest first), and the newest. */
    var stuck by mutableStateOf<List<Stuck>>(emptyList()); private set
    var freshStuck by mutableStateOf<Stuck?>(null); private set

    /** The entry requests waiting (newest first), and those « Ignorer » hid on this phone. */
    var requests by mutableStateOf<List<EntryRequest>>(emptyList()); private set
    private var ignored by mutableStateOf<Set<Long>>(emptySet())
    /** The requests to show: waiting, not ignored. */
    val waiting: List<EntryRequest> get() = requests.filter { it.id !in ignored }
    /** A yes or no being sent (its buttons wait). */
    var deciding by mutableStateOf<Long?>(null); private set

    private var watchers = 0
    private var socket: WebSocket? = null
    private var poller: Job? = null
    private var beat: Job? = null
    private var retry: Job? = null
    private var overviewAgain: Job? = null

    /** Someone looks (the console, or the widget): the link opens. Call the returned function when they stop. */
    fun watch(): () -> Unit {
        watchers++
        if (watchers == 1) start()
        var done = false
        return {
            if (!done) {
                done = true
                watchers--
                if (watchers == 0) stop()
            }
        }
    }

    /** Signing in from a device MemoCat doesn't trust yet: the number shown, and who must say yes. */
    data class AwaitingYes(val code: Int?, val approver: String?)
    var awaitingYes by mutableStateOf<AwaitingYes?>(null); private set

    suspend fun signIn(user: String, password: String): Boolean {
        problem = null
        val key = vault.deviceKey ?: run { problem = "Le coffre du téléphone ne répond pas : réessaie dans un instant"; return false }
        return when (val r = api.login(LoginRequest(user.trim(), password, key, vault.deviceName))) {
            is Reply.Ok -> {
                val a = r.value
                val token = a.token
                when {
                    token != null -> { connected(user, password, LoginReply(token, a.expiresAt)); true }
                    a.pending && a.secret != null -> awaitYes(user, password, a)
                    else -> { problem = "Réponse illisible du serveur"; false }
                }
            }
            Reply.SignedOut -> { problem = "Nom ou mot de passe incorrect"; false }
            Reply.NotAllowed -> { problem = "Accès refusé : ce compte n'a pas la console, ou cette adresse est bannie"; false }
            Reply.TooMany -> { problem = "Trop d'essais : réessaie dans un moment"; false }
            is Reply.Failed -> { problem = r.message; false }
        }
    }

    private fun connected(user: String, password: String, login: LoginReply) {
        vault.token = login.token
        vault.expiresAt = login.expiresAt
        vault.username = user.trim()
        username = user.trim()
        if (vault.saveLogin(user, password)) savedName = vault.savedUsername
        signedIn = true
        if (watchers > 0) start()
    }

    /**
     * This phone is not yet one of the account's trusted devices: MemoCat asks
     * the trusted ones (or the guardian) for a yes. Asked every 3 s, 10 min at
     * most; once let in, this phone's key is trusted for good (no more asking).
     */
    private suspend fun awaitYes(user: String, password: String, a: LoginAnswer): Boolean {
        val secret = a.secret ?: return false
        awaitingYes = AwaitingYes(a.code, a.approver)
        try {
            val until = System.currentTimeMillis() + 10 * 60_000L
            while (System.currentTimeMillis() < until) {
                kotlinx.coroutines.delay(3000)
                val w = api.waitForYes(secret)
                if (w !is Reply.Ok) continue // no network a moment: ask again
                when (w.value.status) {
                    "approved" -> {
                        val login = w.value.login ?: run { problem = "Accordé, mais la connexion n'est pas venue : reconnecte-toi"; return false }
                        connected(user, password, login)
                        return true
                    }
                    "refused" -> { problem = "Entrée refusée"; return false }
                    "expired" -> { problem = "La demande a expiré : reconnecte-toi"; return false }
                }
            }
            problem = "Personne n'a répondu : reconnecte-toi"
            return false
        } finally {
            awaitingYes = null
        }
    }

    fun setRemember(on: Boolean) {
        vault.remember = on
        rememberLogin = on
        savedName = vault.savedUsername
    }

    fun forgetLogin() {
        vault.forgetLogin()
        savedName = null
    }

    /** Read again: MemoCat or MemoChat may have kept a new one meanwhile. */
    fun refreshSaved() { savedName = vault.savedUsername }

    /** Name and password kept, to fill the sign-in (null: none, off, or the phone locked). */
    fun savedLogin(): Pair<String, String>? = vault.savedLogin()

    fun signOut() {
        stop()
        vault.token = null
        signedIn = false
        overview = null
        events = emptyList()
        bans = emptyList()
        nextBefore = null
        report = null
        requests = emptyList()
    }

    fun filter(level: String?) {
        if (level == severity) return
        severity = level
        events = emptyList()
        nextBefore = null
        scope.launch { loadEvents(fresh = true) }
    }

    fun loadMore() {
        val before = nextBefore ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            val token = vault.token ?: return@launch signedOutNow()
            handle(api.events(token, before, severity)) { page ->
                events = Feed.merge(events, page.items)
                nextBefore = page.nextBefore
            }
            loadingMore = false
        }
    }

    /** Lift a ban (asked for and confirmed on screen). */
    suspend fun unban(ip: String): Boolean {
        val token = vault.token ?: run { signedOutNow(); return false }
        var ok = false
        handle(api.unban(token, ip)) {
            bans = Feed.withoutBan(bans, ip)
            ok = true
        }
        if (ok) refreshOverview()
        return ok
    }

    /** Oui (true) or Non (false) to the request [id]; then read again. False if the server refused. */
    suspend fun decide(id: Long, yes: Boolean): Boolean {
        val token = vault.token ?: run { signedOutNow(); return false }
        deciding = id
        var ok = false
        handle(if (yes) api.approve(token, id) else api.refuse(token, id)) { ok = true }
        deciding = null
        if (ok) app.wuos.dash.Journal.info(appContext, "Console", if (yes) "Entrée accordée (demande $id)" else "Entrée refusée (demande $id), adresse bannie 7 jours")
        loadRequests()
        refreshOverview()
        return ok
    }

    /** « Ignorer »: hidden here, nothing decided (it expires by itself). */
    fun ignore(id: Long) { ignored = ignored + id }

    /**
     * The red alert (« c'était vous ? ») answered on this phone: « C'était moi »,
     * « Ce n'était pas moi » or « Ignorer » all put it away here (the server
     * still lets it go by itself after an hour). Kept by its sentence and the
     * minute it happened, so a new alert still shows.
     */
    private val alerts = appContext.getSharedPreferences("security_alert", Context.MODE_PRIVATE)

    fun putAlertAway() {
        val o = overview ?: return
        val (text, at) = alertOf(o) ?: return
        alerts.edit().putString("seen", text + "|" + (at ?: "")).apply()
        overview = calmed(o)
    }

    /** The alert's sentence without its « il y a N min », and the minute it happened (null: no time in it). */
    private fun alertOf(o: Overview): Pair<String, Long?>? {
        if (o.state != "alert") return null
        val minutes = Regex("il y a (\\d+) min").find(o.summary)?.groupValues?.get(1)?.toLongOrNull()
        val at = if (minutes != null || "à l'instant" in o.summary) System.currentTimeMillis() / 60_000 - (minutes ?: 0) else null
        return o.summary.replace(Regex(" (il y a \\d+ min|à l'instant)"), "") to at
    }

    private fun answered(o: Overview): Boolean {
        val (text, at) = alertOf(o) ?: return false
        val kept = alerts.getString("seen", null) ?: return false
        if (kept.substringBeforeLast('|') != text) return false
        val keptAt = kept.substringAfterLast('|').toLongOrNull()
        return if (at == null || keptAt == null) at == keptAt else kotlin.math.abs(at - keptAt) <= 2
    }

    /** What the server says when there is no alert (same words). */
    private fun calmed(o: Overview): Overview {
        val n = o.last24h.refused + o.last24h.blocked
        val b = o.now.bannedIps
        fun s(x: Int) = if (x > 1) "s" else ""
        return if (n > 0) o.copy(state = "watch", summary = "$n essai${s(n)} repoussé${s(n)} en 24 h · $b adresse${s(b)} bannie${s(b)}")
        else o.copy(state = "calm", summary = "Rien à signaler en 24 h")
    }

    private suspend fun loadRequests() {
        val token = vault.token ?: return
        // An older server, or not the guardian: nothing to show.
        val r = api.devices(token)
        if (r is Reply.Ok) requests = r.value.requests.sortedByDescending { it.createdAt }
    }

    // ------------------------------------------------------------------ the link

    private fun start() {
        val token = vault.token
        if (token == null) {
            signedIn = false
            return
        }
        scope.launch { refreshAll() }
        connect(token)
    }

    private fun stop() {
        retry?.cancel()
        poller?.cancel()
        beat?.cancel()
        socket?.close(1000, null)
        socket = null
        link = Link.OFF
    }

    private suspend fun refreshAll() {
        refreshOverview()
        loadEvents(fresh = true)
        loadRequests()
        val token = vault.token ?: return
        handle(api.bans(token)) { bans = it }
    }

    private suspend fun refreshOverview() {
        val token = vault.token ?: return signedOutNow()
        handle(api.overview(token)) { overview = if (answered(it)) calmed(it) else it }
        loadStops()
    }

    /** « Où ils s'arrêtent » for [period] (1h, 24h, 7d). */
    fun showStops(period: String) {
        stopsPeriod = period
        scope.launch { loadStops() }
    }

    private suspend fun loadStops() {
        val token = vault.token ?: return
        val period = stopsPeriod
        // An older server without /stops: the card just stays hidden.
        val reply = api.stops(token, period)
        if (reply is Reply.Ok && period == stopsPeriod) stops = reply.value
    }

    /** The « rapport » for [period] (24h, 7d); loaded when its screen opens or the period changes. */
    fun showReport(period: String) {
        reportPeriod = period
        scope.launch { loadReport() }
    }

    private suspend fun loadReport() {
        val token = vault.token ?: return signedOutNow()
        val period = reportPeriod
        handle(api.report(token, period)) { if (period == reportPeriod) report = it }
    }

    /** The first page of the journal, merged into what is shown. */
    private suspend fun loadEvents(fresh: Boolean) {
        val token = vault.token ?: return signedOutNow()
        handle(api.events(token, null, severity)) { page ->
            events = if (fresh && events.isEmpty()) page.items else Feed.merge(events, page.items)
            if (nextBefore == null || fresh) nextBefore = page.nextBefore ?: nextBefore
        }
    }

    private fun connect(token: String) {
        if (watchers == 0) return
        socket?.cancel()
        link = Link.CONNECTING
        val request = Request.Builder().url(SecurityApi.SOCKET).build()
        socket = api.client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(Stomp.connect(SecurityApi.HOST, token))
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                for (frame in Stomp.parse(text)) scope.launch { onFrame(webSocket, frame) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scope.launch { if (socket === webSocket) fallBack(response?.code) }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scope.launch { if (socket === webSocket) fallBack(null) }
            }
        })
    }

    private fun onFrame(ws: WebSocket, frame: Stomp.Frame) {
        if (ws !== socket) return
        when (frame.command) {
            "CONNECTED" -> {
                ws.send(Stomp.subscribe("security", SecurityApi.QUEUE))
                ws.send(Stomp.subscribe("devices", SecurityApi.DEVICES_QUEUE))
                if (link != Link.LIVE) app.wuos.dash.Journal.info(appContext, "Console", "MemoCat en direct")
                link = Link.LIVE
                poller?.cancel()
                // Our heart-beat every 10 s, as agreed.
                beat?.cancel()
                beat = scope.launch { while (isActive) { delay(10_000); socket?.send("\n") } }
            }
            "MESSAGE" -> if (frame.headers["subscription"] == "devices") scope.launch { loadRequests() } else runCatching { SecurityJson.decodeFromString(Push.serializer(), frame.body) }.getOrNull()?.let { push ->
                when (push.type) {
                    "event" -> runCatching { SecurityJson.decodeFromJsonElement(Event.serializer(), push.data) }.getOrNull()?.let { e ->
                        if (severity == null || e.severity == severity) events = Feed.merge(events, listOf(e))
                        fresh = e.id
                    }
                    "ban" -> runCatching { SecurityJson.decodeFromJsonElement(Ban.serializer(), push.data) }.getOrNull()?.let { bans = Feed.withBan(bans, it) }
                    "stuck" -> runCatching { SecurityJson.decodeFromJsonElement(Stuck.serializer(), push.data) }.getOrNull()?.let {
                        stuck = (listOf(it) + stuck).take(6)
                        freshStuck = it
                    }
                    "unban" -> runCatching { SecurityJson.decodeFromJsonElement(Unban.serializer(), push.data) }.getOrNull()?.let { bans = Feed.withoutBan(bans, it.ip) }
                }
                // After a message, read the overview again (once, if several come together).
                overviewAgain?.cancel()
                overviewAgain = scope.launch { delay(400); refreshOverview() }
            }
            "ERROR" -> {
                val auth = frame.headers["message"].orEmpty().contains("auth", ignoreCase = true) || frame.body.contains("401")
                ws.close(1000, null)
                if (auth && vault.token != null) scope.launch { refreshOverview() } // a 401 there signs out
                fallBack(null)
            }
        }
    }

    /** Live failed: refresh every 10 s, and try live again a little later. */
    private fun fallBack(code: Int?) {
        beat?.cancel()
        socket = null
        if (watchers == 0 || !signedIn) {
            link = Link.OFF
            return
        }
        if (code == 401) return signedOutNow()
        if (link != Link.POLLING) app.wuos.dash.Journal.warn(appContext, "Console", "Direct coupé" + (code?.let { " ($it)" } ?: "") + " : lecture toutes les 10 s")
        link = Link.POLLING
        if (poller?.isActive != true) poller = scope.launch {
            while (isActive && watchers > 0) {
                delay(10_000)
                refreshOverview()
                loadEvents(fresh = false)
                loadRequests()
                vault.token?.let { t -> handle(api.bans(t)) { bans = it } }
            }
        }
        retry?.cancel()
        retry = scope.launch {
            delay(60_000)
            vault.token?.let { if (watchers > 0 && link == Link.POLLING) connect(it) }
        }
    }

    private fun signedOutNow() {
        stop()
        vault.token = null
        signedIn = false
        problem = "Session terminée : reconnecte-toi"
    }

    private inline fun <T> handle(reply: Reply<T>, onOk: (T) -> Unit) {
        when (reply) {
            is Reply.Ok -> { problem = null; onOk(reply.value) }
            Reply.SignedOut -> signedOutNow()
            Reply.NotAllowed -> problem = "Accès refusé (403) : pas le compte de la console, ou adresse bannie"
            Reply.TooMany -> problem = "Trop de demandes : un instant"
            is Reply.Failed -> problem = reply.message
        }
    }

    companion object {
        /** The admin's phone ([admin]), without a store (nor its link): for WuMail in its own window (OwnAppActivity). */
        fun isAdmin(context: Context): Boolean = Vault(context.applicationContext).username != null
    }
}
