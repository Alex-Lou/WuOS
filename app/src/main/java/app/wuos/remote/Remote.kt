package app.wuos.remote

import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket

/**
 * The remote for the PC, through KDE Connect (installed on the PC; nothing
 * of ours there). Open only while its screen is: [start] looks for PCs on
 * the Wi-Fi (and calls the known ones), [stop] closes everything.
 *
 * How a link is made (KDE Connect's way): one side says who it is (UDP to
 * port 1716, or straight by TCP); the side that opened the TCP connection
 * is the TLS server. Then both are known by their certificate: a PC is
 * paired once both said yes, and kept by its fingerprint.
 * Everything seen by the screen changes on the main thread.
 */
class Remote(context: Context, private val scope: CoroutineScope) {
    private val keys = RemoteKeys(context)
    private val prefs = context.applicationContext.getSharedPreferences("remote", Context.MODE_PRIVATE)
    private val myName = phoneName()

    /** A paired PC, kept: its id, name, certificate fingerprint and last address. */
    @Serializable
    data class Known(val id: String, val name: String, val fingerprint: String, val host: String? = null)

    var known by mutableStateOf(loadKnown()); private set

    /** A PC linked now (paired or not). */
    class Link internal constructor(private val socket: SSLSocket, val host: String, val fingerprint: String, id: String, name: String) {
        var id by mutableStateOf(id); internal set
        var name by mutableStateOf(name); internal set
        var paired by mutableStateOf(false); internal set
        /** We asked to pair: waiting for a yes on the PC. */
        var asked by mutableStateOf(false); internal set
        /** The PC asks to pair: waiting for our yes. */
        var asking by mutableStateOf(false); internal set
        var players by mutableStateOf<List<String>>(emptyList()); internal set
        var player by mutableStateOf<String?>(null); internal set
        var playing by mutableStateOf<Kde.Playing?>(null); internal set
        /** The PC's commands (key, name); null: not heard yet. */
        var commands by mutableStateOf<List<Pair<String, String>>?>(null); internal set
        /** WuLink's answer to « show me the screen » (null: not yet, or not WuLink). */
        var screen by mutableStateOf<Kde.ScreenOffer?>(null); internal set
        /** WuLink's answer to « send me the sound » (null: not yet, or an older WuLink). */
        var audio by mutableStateOf<Kde.AudioOffer?>(null); internal set
        /** WuLink on (true) or off (false); null: not WuLink (KDE Connect), no switch. */
        var on by mutableStateOf<Boolean?>(null); internal set
        /** A text field is focused on the PC (WuLink says so): the phone's keyboard comes up. */
        var textFocus by mutableStateOf(false); internal set
        /** Where the phone keeps the PC's pointer (0 to 1), moved like a trackpad's; kept while linked. */
        var cursor by mutableStateOf(Trackpad.CENTRE)
        /** The PC's answer to « plug the Xbox controller in » (null: none yet, or not plugged). */
        var padReady by mutableStateOf<Kde.PadReady?>(null); internal set
        /** We asked the PC for an Xbox controller and did not take it out yet. */
        internal var padPlugged = false

        internal val out = Channel<String>(Channel.UNLIMITED)
        internal fun send(line: String) { out.trySend(line) }
        internal fun close() { out.close(); runCatching { socket.close() } }
    }

    var links by mutableStateOf<List<Link>>(emptyList()); private set
    var searching by mutableStateOf(false); private set
    /** Something to tell (said in French), or null. */
    var problem by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)

    private var job: Job? = null
    private var server: ServerSocket? = null
    private var port: Int? = null

    /** The power button: whether the remote may be on at all (kept, like a TV left off stays off). */
    var wanted by mutableStateOf(prefs.getBoolean("on", true))
        private set
    /** Whether it is on now: listening, linked to the PCs. */
    var running by mutableStateOf(false)
        private set
    /** The PCs' screens being shown: closed at once on stop (a read waiting on them does not see a cancel). */
    private val screens = java.util.Collections.synchronizedSet(mutableSetOf<SSLSocket>())

    /** The 🔊 button: PC sound on the phone while the screen is shown (kept; on at first). */
    var sound by mutableStateOf(prefs.getBoolean("sound", true))
        private set
    private val audios = java.util.Collections.synchronizedSet(mutableSetOf<SSLSocket>())

    fun sound(on: Boolean) {
        sound = on
        prefs.edit().putBoolean("sound", on).apply()
    }

    /**
     * 🎮 « Mode jeu »: the gamepad full screen, the phone on its side. Not
     * kept: opening the remote again starts on its usual screen.
     */
    var game by mutableStateOf(false)
        private set

    fun game(on: Boolean) { game = on }

    /** « ⚙ Souris »: how the trackpad feels (kept; the old « Vitesse » carried over). */
    var mouse by mutableStateOf(
        Mouse.decode(prefs.getString("mouse", null), if (prefs.contains("gain")) runCatching { prefs.getFloat("gain", Trackpad.GAIN) }.getOrNull() else null),
    )
        private set

    /** New mouse settings: felt at once ([save] false while a slider moves), kept when [save]. */
    fun mouse(setup: MouseSetup, save: Boolean = true) {
        mouse = Mouse.sane(setup)
        if (save) prefs.edit().putString("mouse", runCatching { Mouse.encode(mouse) }.getOrNull()).apply()
    }

    /** The shortcut keys over the picture (kept; unreadable: a copy kept aside, the usual ones back). */
    var shortcuts by mutableStateOf(loadOrBackUp("shortcuts", Shortcuts::decode) ?: Shortcuts.DEFAULT)
        private set

    fun shortcuts(list: List<Shortcut>) {
        shortcuts = Shortcuts.sane(list)
        prefs.edit().putString("shortcuts", runCatching { Shortcuts.encode(shortcuts) }.getOrNull()).apply()
    }

    /** The gamepad profiles, one in use (kept; the gamepad saved before profiles is the first one). */
    var profiles by mutableStateOf(loadProfiles())
        private set

    /** The profile in use. */
    val profile get() = profiles.current

    /** The keyboard-and-mouse gamepad of the profile in use (buttons, joystick keys, camera). */
    val pad get() = profile.pad

    /** The profiles changed: in use at once ([save] false while a slider moves), kept when [save]. */
    fun profiles(p: PadProfiles, save: Boolean = true) {
        profiles = p
        if (save) prefs.edit().putString("profiles", runCatching { ProfileStore.encode(p) }.getOrNull()).apply()
    }

    /** A new keyboard-and-mouse setup for the profile in use. */
    fun pad(setup: PadSetup, save: Boolean = true) = profiles(ProfileStore.update(profiles, profile.copy(pad = setup)), save)

    /** A new Xbox controller setup for the profile in use. */
    fun xbox(setup: XboxSetup, save: Boolean = true) = profiles(ProfileStore.update(profiles, profile.copy(xbox = setup)), save)

    private fun loadProfiles(): PadProfiles {
        val text = prefs.getString("profiles", null)
        val loaded = ProfileStore.load(text, prefs.getString("pad", null))
        if (loaded.corrupt) prefs.edit().putString("profiles_backup", text).apply()
        return loaded.profiles
    }

    /** [key]'s JSON read by [decode]; unreadable (null): a copy kept under « [key]_backup ». */
    private fun <T> loadOrBackUp(key: String, decode: (String?) -> T?): T? {
        val text = prefs.getString(key, null)
        val read = runCatching { decode(text) }.getOrNull()
        if (read == null && text != null) prefs.edit().putString(key + "_backup", text).apply()
        return read
    }

    /** ⏻: on (and linked again), or off for real (nothing left open). */
    fun power(on: Boolean) {
        wanted = on
        prefs.edit().putBoolean("on", on).apply()
        if (on) start() else stop()
    }

    fun start() {
        if (job != null || !wanted) return
        running = true
        problem = null
        job = scope.launch {
            withContext(Dispatchers.IO) {
                server = (Kde.PORT..Kde.PORT_MAX).firstNotNullOfOrNull { p -> runCatching { ServerSocket(p) }.getOrNull() }
                port = server?.localPort
            }
            server?.let { s -> launch(Dispatchers.IO) { listen(s) } }
            known.mapNotNull { it.host }.distinct().forEach { h -> launch { connect(h, quiet = true) } }
            search()
        }
    }

    /**
     * Off for real: the PCs are told to stop sending their screen, then every
     * link, the screen's own and the listening port are closed.
     */
    fun stop() {
        job?.cancel()
        job = null
        running = false
        runCatching { server?.close() }
        server = null
        val old = links
        links = emptyList()
        searching = false
        old.filter { it.paired }.forEach {
            xboxUnplug(it)
            it.send(Kde.game(GameInput.Release)) // nothing left held in a game
            it.send(Kde.packet(Kde.SCREEN_REQUEST, "stop" to true))
        }
        closeScreens()
        // A moment for « stop » to leave, then nothing open.
        scope.launch(Dispatchers.IO) { delay(400); old.forEach { it.close() } }
    }

    private fun closeScreens() {
        synchronized(screens) { screens.forEach { runCatching { it.close() } }; screens.clear() }
        closeAudios()
    }

    private fun closeAudios() {
        synchronized(audios) { audios.forEach { runCatching { it.close() } }; audios.clear() }
    }

    fun audioClosed(socket: SSLSocket) { audios.remove(socket) }

    /** « Send me the sound »: the PC answers with a port (link.audio); an older one says nothing. */
    fun watchAudio(link: Link) {
        link.audio = null
        link.send(Kde.packet(Kde.AUDIO, "on" to true))
    }

    fun stopAudio(link: Link) {
        link.audio = null
        link.send(Kde.packet(Kde.AUDIO, "on" to false))
        closeAudios()
    }

    /** The screen's link is done with (ended or stopped). */
    fun screenClosed(socket: SSLSocket) { screens.remove(socket) }

    /** Says « here I am » to the whole Wi-Fi: the PCs with KDE Connect call back. */
    fun search() {
        scope.launch {
            searching = true
            val sent = withContext(Dispatchers.IO) {
                runCatching {
                    val data = Kde.identity(keys.deviceId, myName, port).toByteArray()
                    DatagramSocket().use { u ->
                        u.broadcast = true
                        broadcasts().forEach { a -> runCatching { u.send(DatagramPacket(data, data.size, a, Kde.PORT)) } }
                    }
                }.isSuccess
            }
            if (!sent) problem = "Pas de réseau : la télécommande passe par le Wi-Fi"
            delay(5000)
            searching = false
        }
    }

    /** Calls the PC at [host] (an address typed, or a known one). */
    fun call(host: String) {
        scope.launch { connect(host.trim(), quiet = false) }
    }

    fun pair(link: Link) {
        link.asked = true
        link.send(Kde.pair(true))
        note = "Accepte sur le PC (KDE Connect) : « $myName »"
        scope.launch {
            delay(30_000)
            if (link.asked && !link.paired) { link.asked = false; note = "Pas de réponse du PC" }
        }
    }

    /** The PC asked: yes or no. */
    fun answer(link: Link, yes: Boolean) {
        link.asking = false
        link.send(Kde.pair(yes))
        if (yes) paired(link)
    }

    /** Unpairs (if linked) and forgets the PC. */
    fun forget(id: String) {
        links.firstOrNull { it.id == id }?.let { it.send(Kde.pair(false)); it.paired = false }
        saveKnown(known.filter { it.id != id })
    }

    // -- What the remote sends ------------------------------------------------

    fun move(link: Link, dx: Float, dy: Float) = link.send(Kde.packet(Kde.MOUSE, "dx" to dx, "dy" to dy))
    fun scroll(link: Link, dy: Float) = link.send(Kde.packet(Kde.MOUSE, "scroll" to true, "dx" to 0, "dy" to dy))
    /** singleclick, doubleclick, rightclick or middleclick. */
    fun click(link: Link, kind: String) = link.send(Kde.packet(Kde.MOUSE, kind to true))
    fun type(link: Link, text: String) = text.forEach { link.send(Kde.packet(Kde.MOUSE, "key" to it.toString())) }
    fun key(link: Link, special: Int) = link.send(Kde.packet(Kde.MOUSE, "specialKey" to special))
    /** A letter or special key with Ctrl / Alt / Shift / Win held (Ctrl+C is « c » with ctrl). */
    fun combo(link: Link, text: String? = null, key: Int? = null, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false, win: Boolean = false) =
        link.send(Kde.packet(Kde.MOUSE, Kde.keyBody(text, key, ctrl, alt, shift, win)))
    /** The left button held down (true) or let go (false), where the pointer is. */
    fun hold(link: Link, down: Boolean) = link.send(Kde.packet(Kde.MOUSE, (if (down) "singlehold" else "singlerelease") to true))
    /** One of the shortcut keys over the picture. */
    fun shortcut(link: Link, s: Shortcut) = Shortcuts.packets(s).forEach(link::send)

    /** « Plug an Xbox controller in »: the PC answers in link.padReady. */
    fun xboxPlug(link: Link) {
        link.padReady = null
        link.padPlugged = true
        link.send(Kde.padPlug(true))
    }

    /** The Xbox controller let go (all at rest), then taken out; nothing if it was not plugged. */
    fun xboxUnplug(link: Link) {
        if (!link.padPlugged) return
        link.padPlugged = false
        link.padReady = null
        link.send(Kde.padState(XState.NEUTRAL))
        link.send(Kde.padPlug(false))
        link.send(Kde.game(GameInput.Release))
    }

    /** The Xbox controller's state, only once the PC said it is ready. */
    fun xboxState(link: Link, s: XState) {
        if (link.padPlugged && link.padReady?.ready == true) link.send(Kde.padState(s))
    }

    /** Game mode: keys, buttons, « let go of everything ». */
    fun game(link: Link, inputs: List<GameInput>) = inputs.forEach { link.send(Kde.game(it)) }
    /** « Still here »: the PC keeps holding (it lets go by itself if this stops coming). */
    fun held(link: Link) = link.send(Kde.packet(Kde.GAME_HELD))
    /** « Send a whole picture » (the video starts or went wrong); a PC that does not know it ignores it. */
    fun keyframe(link: Link) = link.send(Kde.packet(Kde.KEYFRAME))
    /** The pairing code of this phone and [link]'s PC (« 123 456 »): the same must show on the PC. */
    fun code(link: Link): String? = runCatching { PairCode.codeOfHex(keys.ownDigest().joinToString("") { "%02x".format(it) }, link.fingerprint) }.getOrNull()
    fun ping(link: Link) = link.send(Kde.packet(Kde.PING, "message" to "Coucou de $myName"))

    fun choose(link: Link, player: String) {
        link.player = player
        link.playing = null
        askPlaying(link)
    }

    /** PlayPause, Next, Previous or Stop. */
    fun media(link: Link, action: String) {
        val p = link.player ?: return
        link.send(Kde.packet(Kde.MPRIS_REQUEST, "player" to p, "action" to action))
    }

    fun volume(link: Link, volume: Int) {
        val p = link.player ?: return
        link.send(Kde.packet(Kde.MPRIS_REQUEST, "player" to p, "setVolume" to volume))
    }

    /** Turns WuLink on or off on the PC (it stays so, even after a restart of the PC). */
    fun power(link: Link, on: Boolean) {
        if (!on) link.screen = null
        link.send(Kde.packet(Kde.POWER, "on" to on))
    }

    /** Asks WuLink for its screen, [maxWidth] pixels wide at most. */
    fun watchScreen(link: Link, maxWidth: Int) {
        link.screen = null
        link.send(Kde.packet(Kde.SCREEN_REQUEST, "start" to true, "maxWidth" to maxWidth))
    }

    fun stopScreen(link: Link) {
        link.screen = null
        link.send(Kde.packet(Kde.SCREEN_REQUEST, "stop" to true))
        closeScreens()
    }

    /** The pointer to a place of the screen shown (0 to 1); move, down, up, click, doubleclick or rightclick. */
    fun pointer(link: Link, x: Float, y: Float, action: String) =
        link.send(Kde.packet(Kde.POINTER, "x" to x, "y" to y, "action" to action))

    /** The pointer to a place of the screen shown (0 to 1), nothing pressed (no action: a move). */
    fun pointerTo(link: Link, x: Float, y: Float) = link.send(Kde.packet(Kde.POINTER, "x" to x, "y" to y))

    /** The video's own link: TLS to the port WuLink gave, only to the PC paired (its certificate). */
    suspend fun openScreen(link: Link, offer: Kde.ScreenOffer): SSLSocket = openPinned(link, offer.port, screens)

    /** The sound's own link: the same, to the sound's port. */
    suspend fun openAudio(link: Link, offer: Kde.AudioOffer): SSLSocket = openPinned(link, offer.port, audios)

    private suspend fun openPinned(link: Link, port: Int, into: MutableSet<SSLSocket>): SSLSocket = withContext(Dispatchers.IO) {
        keys.openPinned(link.host, port, link.fingerprint).also { into.add(it) }
    }

    fun run(link: Link, key: String) = link.send(Kde.packet(Kde.RUN_REQUEST, "key" to key))

    fun refreshCommands(link: Link) = link.send(Kde.packet(Kde.RUN_REQUEST, "requestCommandList" to true))

    // -- The links ---------------------------------------------------------------

    /** A PC called back after our « here I am »: it says who it is, then we are TLS's client. */
    private suspend fun listen(s: ServerSocket) {
        while (true) {
            val c = runCatching { s.accept() }.getOrNull() ?: return
            scope.launch(Dispatchers.IO) {
                runCatching {
                    c.soTimeout = 10_000
                    val peer = Kde.parse(readLine(c.getInputStream()))?.let(Kde::peer) ?: return@runCatching c.close()
                    if (peer.id == keys.deviceId) return@runCatching c.close()
                    val host = c.inetAddress.hostAddress ?: ""
                    val (tls, pinned) = keys.tls(known.firstOrNull { it.id == peer.id }?.fingerprint)
                    val ssl = tls.socketFactory.createSocket(c, host, c.port, true) as SSLSocket
                    ssl.useClientMode = true
                    ssl.startHandshake()
                    linked(ssl, host, pinned.seen, peer)
                }.onFailure { runCatching { c.close() } }
            }
        }
    }

    /** We call the PC: we say who we are, then we are TLS's server. */
    private suspend fun connect(host: String, quiet: Boolean) = withContext(Dispatchers.IO) {
        if (host.isBlank() || links.any { it.host == host }) return@withContext
        val c = Socket()
        runCatching {
            c.connect(InetSocketAddress(host, Kde.PORT), 4000)
            c.soTimeout = 10_000
            c.getOutputStream().apply { write(Kde.identity(keys.deviceId, myName, port).toByteArray()); flush() }
            val (tls, pinned) = keys.tls(null)
            val ssl = tls.socketFactory.createSocket(c, host, Kde.PORT, true) as SSLSocket
            ssl.useClientMode = false
            ssl.needClientAuth = true
            ssl.startHandshake()
            linked(ssl, host, pinned.seen, null)
        }.onFailure {
            runCatching { c.close() }
            if (!quiet) withContext(Dispatchers.Main) { problem = "Le PC $host ne répond pas : même Wi-Fi ? WuLink lancé sur le PC ? Pare-feu Windows (réseau Privé) ?" }
        }
    }

    /** TLS is up: who it is, then its packets until it goes. On the IO threads. */
    private suspend fun linked(ssl: SSLSocket, host: String, cert: X509Certificate?, peer: Kde.Peer?) {
        val seen = cert ?: ssl.session.peerCertificates.firstOrNull() as? X509Certificate ?: return ssl.close()
        val fingerprint = RemoteKeys.fingerprint(seen)
        val id = peer?.id ?: RemoteKeys.nameIn(seen) ?: return ssl.close()
        val kept = known.firstOrNull { it.id == id }
        if (kept != null && kept.fingerprint != fingerprint) {
            ssl.close()
            withContext(Dispatchers.Main) {
                problem = "« ${kept.name} » ne montre plus le même certificat : refusé. Si c'est bien lui (KDE Connect réinstallé), oublie-le puis jumelle-le de nouveau."
            }
            return
        }
        // Protocol 8 (or not known yet): who we are, again, inside TLS.
        if (peer == null || peer.version >= 8) ssl.outputStream.apply { write(Kde.identity(keys.deviceId, myName, port).toByteArray()); flush() }
        ssl.soTimeout = 0
        val link = Link(ssl, host, fingerprint, id, peer?.name ?: kept?.name ?: host)
        withContext(Dispatchers.Main) {
            links.filter { it.id == id }.forEach { it.close() }
            links = links.filter { it.id != id } + link
            if (kept != null) {
                link.paired = true
                if (kept.host != host) saveKnown(known.map { if (it.id == id) it.copy(host = host) else it })
                hello(link)
            }
        }
        scope.launch(Dispatchers.IO) {
            runCatching { for (line in link.out) ssl.outputStream.apply { write(line.toByteArray()); flush() } }
            link.close()
        }
        runCatching {
            val reader = ssl.inputStream.bufferedReader(Charsets.UTF_8)
            while (true) {
                val line = reader.readLine() ?: break
                val p = Kde.parse(line) ?: continue
                withContext(Dispatchers.Main) { handle(link, p) }
            }
        }
        link.close()
        withContext(Dispatchers.Main) { links = links - link }
    }

    private fun handle(link: Link, p: Kde.Packet) {
        when (p.type) {
            Kde.IDENTITY -> Kde.peer(p)?.takeIf { it.id == link.id }?.let { link.name = it.name }
            Kde.PAIR -> {
                val yes = (p.body["pair"] as? JsonPrimitive)?.booleanOrNull == true
                when {
                    yes && link.paired -> link.send(Kde.pair(true)) // the PC forgot us, we did not: it is the same certificate
                    yes && link.asked -> paired(link)
                    yes -> link.asking = true
                    else -> {
                        if (link.asked) note = "Le PC a dit non"
                        link.asked = false
                        link.asking = false
                        if (link.paired) { link.paired = false; saveKnown(known.filter { it.id != link.id }); note = "${link.name} n'est plus jumelé" }
                    }
                }
            }
            else -> if (link.paired) when (p.type) {
                Kde.MPRIS -> {
                    Kde.players(p.body)?.let { list ->
                        link.players = list
                        if (link.player !in list) { link.player = list.firstOrNull(); link.playing = null; askPlaying(link) }
                    }
                    Kde.playing(p.body, link.playing)?.takeIf { it.player == link.player }?.let { link.playing = it }
                }
                Kde.RUN -> Kde.commands(p.body)?.let { link.commands = it }
                Kde.SCREEN -> Kde.screen(p.body)?.let { link.screen = it }
                Kde.AUDIO -> Kde.audio(p.body)?.let { link.audio = it }
                Kde.STATE -> Kde.on(p.body)?.let { link.on = it; if (!it) { link.screen = null; link.audio = null; link.textFocus = false } }
                Kde.TEXT_FOCUS -> Kde.textFocus(p)?.let { link.textFocus = it }
                Kde.PAD_STATE -> Kde.padReady(p.body)?.let { if (link.padPlugged) link.padReady = it }
                Kde.PING -> note = "${link.name} te fait coucou"
            }
        }
    }

    private fun paired(link: Link) {
        link.paired = true
        link.asked = false
        link.asking = false
        note = "Jumelé avec ${link.name}"
        saveKnown(known.filter { it.id != link.id } + Known(link.id, link.name, link.fingerprint, link.host))
        hello(link)
    }

    /** Once paired: what plays on the PC, and its commands. */
    private fun hello(link: Link) {
        link.send(Kde.packet(Kde.MPRIS_REQUEST, "requestPlayerList" to true))
        refreshCommands(link)
    }

    private fun askPlaying(link: Link) {
        val p = link.player ?: return
        link.send(Kde.packet(Kde.MPRIS_REQUEST, "player" to p, "requestNowPlaying" to true, "requestVolume" to true))
    }

    private fun loadKnown(): List<Known> = runCatching {
        Json.decodeFromString(ListSerializer(Known.serializer()), prefs.getString("known", null) ?: "[]")
    }.getOrDefault(emptyList())

    private fun saveKnown(list: List<Known>) {
        known = list
        prefs.edit().putString("known", Json.encodeToString(ListSerializer(Known.serializer()), list)).apply()
    }

    companion object {
        /** This phone's name for the PCs (the same everywhere: WuLink files the backups under it). */
        fun phoneName() = "WuOS · " + Build.MODEL

        /** The paired PCs, as kept by the remote (read without opening it). */
        fun known(context: Context): List<Known> = runCatching {
            val text = context.applicationContext.getSharedPreferences("remote", Context.MODE_PRIVATE).getString("known", null) ?: "[]"
            Json.decodeFromString(ListSerializer(Known.serializer()), text)
        }.getOrDefault(emptyList())

        /** One line, read byte by byte: nothing after it is taken (TLS starts right after). */
        private fun readLine(input: InputStream): String {
            val bytes = java.io.ByteArrayOutputStream()
            while (bytes.size() < 64_000) {
                val b = input.read()
                if (b < 0 || b == '\n'.code) break
                bytes.write(b)
            }
            return bytes.toString(Charsets.UTF_8.name())
        }

        /** Where « here I am » goes: everyone, and each network's own broadcast address. */
        private fun broadcasts(): List<InetAddress> {
            val own = runCatching {
                NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                    .flatMap { it.interfaceAddresses }.mapNotNull { it.broadcast }
            }.getOrDefault(emptyList())
            return (listOf(InetAddress.getByName("255.255.255.255")) + own).distinct()
        }
    }
}
