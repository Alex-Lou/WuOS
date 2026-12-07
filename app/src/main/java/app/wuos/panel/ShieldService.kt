package app.wuos.panel

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FileDescriptor
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * « Bouclier »: blocks ads and trackers for the whole phone by DNS. A local
 * VPN whose only route is a fake DNS server (10.111.222.2, and fd00:7775:6f73::2):
 * only DNS questions enter the tunnel, all other traffic goes its usual way
 * and never touches WuOS. A blocked name gets « no such name »; any other is
 * asked of Quad9 and its answer handed back.
 *
 * The first rule: never cut the phone's internet. Whatever goes wrong (the
 * reader dies, an unexpected error, Android revokes it), the tunnel is closed
 * at once, so Android goes back to its normal DNS, and the panel says why.
 * No list: everything is forwarded. Quad9 silent: SERVFAIL, and the app asks
 * again. No name is ever written to disk or to the logs.
 *
 * No foreground notification: once the tunnel is up, Android binds to this
 * service itself (the VPN key in the status bar shows it), which keeps WuOS alive.
 */
class ShieldService : VpnService() {
    private val main = Handler(Looper.getMainLooper())
    /** The tunnel now (touched on the main thread only). */
    private var tunnel: Tunnel? = null
    @Volatile private var pool: ThreadPoolExecutor? = null

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val p = ShieldState.prefs(this)
            when {
                // Android's « VPN permanent » starts it by itself: on, as if switched on here.
                intent?.action == SERVICE_INTERFACE -> if (!p.enabled) {
                    ShieldState.savePrefs(this, p.copy(enabled = true))
                    ShieldListJob.schedule(this)
                }
                // Brought back by Android after WuOS was stopped: only if it was on.
                intent == null && !p.enabled -> { shutdown(null); return START_NOT_STICKY }
            }
            open()
        } catch (e: Throwable) {
            shutdown(if (ShieldState.consent(this) != null) "Android n'a pas donné son accord au bouclier : rallume-le pour qu'il le redemande." else BROKE)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    /** The tunnel (again, with the exceptions as they are now: the new one replaces the old). */
    private fun open() {
        val p = ShieldState.prefs(this)
        val b = Builder()
            .setSession("Bouclier WuOS")
            .addAddress(V4_ADDRESS, 32)
            .addDnsServer(V4_DNS)
            .addRoute(V4_DNS, 32)
            // Non-blocking, waited on with poll(): a read blocked on a tunnel is not woken when it is
            // closed, which could leave a dead tunnel holding the phone's DNS. poll() sleeps all the same.
            .setBlocking(false)
            .setMtu(1500)
        // A phone without IPv6 still gets the IPv4 half.
        runCatching { b.addAddress(V6_ADDRESS, 128); b.addDnsServer(V6_DNS); b.addRoute(V6_DNS, 128) }
        // Traffic of a family the tunnel does not route goes the usual way, never blocked.
        runCatching { b.allowFamily(OsConstants.AF_INET) }
        runCatching { b.allowFamily(OsConstants.AF_INET6) }
        if (Build.VERSION.SDK_INT >= 29) runCatching { b.setMetered(false) }
        // WuOS itself is always outside: its updates and downloads never depend on the Bouclier.
        b.addDisallowedApplication(packageName)
        for (pkg in p.excluded) if (pkg != packageName) {
            try { b.addDisallowedApplication(pkg) } catch (e: PackageManager.NameNotFoundException) { /* uninstalled since */ }
        }
        runCatching {
            b.setConfigureIntent(PendingIntent.getActivity(this, 0, Intent(this, app.wuos.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        }
        val fd = b.establish() ?: throw IllegalStateException("no consent")
        ShieldState.refreshCut(this)
        if (pool == null) pool = ThreadPoolExecutor(WORKERS, WORKERS, 30, TimeUnit.SECONDS, ArrayBlockingQueue(QUEUE)).apply {
            // No thread stays alive between questions (battery).
            allowCoreThreadTimeOut(true)
        }
        val first = tunnel == null
        val old = tunnel
        // A tunnel without its reader would hold the phone's DNS: closed at once if the reader can't start.
        tunnel = try {
            Tunnel(fd).also { it.start() }
        } catch (e: Throwable) {
            runCatching { fd.close() }
            throw e
        }
        old?.stop()
        if (first) {
            ShieldState.up(this)
            loadList()
        }
    }

    /** The list into memory, off the main thread: downloaded first if there is none or it is a week old. */
    private fun loadList() = Thread {
        runCatching {
            if (ShieldListJob.stale(this)) ShieldListJob.download(this)
            takeList(ShieldListJob.load(this))
        }
    }.start()

    private fun takeList(list: ShieldList?) = main.post { if (tunnel != null && list != null) ShieldState.list = list }

    /** Everything closed and let go: the tunnel first (Android's own DNS is back at once), then the rest. */
    private fun shutdown(error: String?) {
        val t = tunnel
        tunnel = null
        runCatching { t?.stop() }
        runCatching { pool?.shutdownNow() }
        pool = null
        if (t != null || error != null) ShieldState.down(this, error)
        if (running === this) running = null
        runCatching { stopSelf() }
    }

    override fun onRevoke() {
        // Another VPN took over, or the person withdrew it in Android's settings.
        shutdown("Un autre VPN a pris la place du bouclier.")
    }

    override fun onDestroy() {
        shutdown(null)
        super.onDestroy()
    }

    /** One question from the tunnel (on the reader thread: nothing here waits). */
    private fun handle(t: Tunnel, packet: ByteArray, length: Int) {
        val q = ShieldPackets.parse(packet, length) ?: return
        val question = ShieldDns.question(q.dns)
        // « Internet coupé »: asked of Android only when some app is cut, so nothing is added otherwise.
        val cut = ShieldState.cutUids
        if (cut.isNotEmpty() && ShieldCut.blocks(ownerUid(q), cut)) {
            if (question != null) t.write(ShieldPackets.reply(q, ShieldDns.refuse(q.dns, question, ShieldDns.NXDOMAIN)))
            return
        }
        if (question != null) {
            if (ShieldState.list?.blocks(question.name) == true) {
                ShieldState.blocked(question.name)
                t.write(ShieldPackets.reply(q, ShieldDns.refuse(q.dns, question, ShieldDns.NXDOMAIN)))
                return
            }
            ShieldState.cache.get(question, q.dns)?.let { t.write(ShieldPackets.reply(q, it)); return }
        }
        val workers = pool ?: return
        try {
            workers.execute { forward(t, q, question) }
        } catch (e: RejectedExecutionException) {
            // Too many at once: « try again » now rather than a reader that waits.
            if (question != null) t.write(ShieldPackets.reply(q, ShieldDns.refuse(q.dns, question, ShieldDns.SERVFAIL)))
        }
    }

    private val connectivity by lazy { runCatching { getSystemService(ConnectivityManager::class.java) }.getOrNull() }

    /**
     * The uid of the app that sent [q] (Android's resolver gives the query's
     * socket to the asking app), or -1 when Android can't tell: before Android 10,
     * or on any error. Not cached: resolver ports change on every question, so a
     * cache would almost never hit, and a reused port could hand one app's fate to another.
     */
    private fun ownerUid(q: ShieldPackets.Query): Int {
        if (Build.VERSION.SDK_INT < 29) return -1
        return try {
            val cm = connectivity ?: return -1
            cm.getConnectionOwnerUid(
                OsConstants.IPPROTO_UDP,
                InetSocketAddress(InetAddress.getByAddress(q.src), q.srcPort),
                InetSocketAddress(InetAddress.getByAddress(q.dst), q.dstPort),
            )
        } catch (e: Exception) {
            -1
        }
    }

    /** Asked of Quad9 (its second server if the first is silent), answered back; SERVFAIL if none answers. */
    private fun forward(t: Tunnel, q: ShieldPackets.Query, question: ShieldDns.Question?) {
        try {
            val answer = ask(q.dns)
            if (answer == null) {
                if (question != null) t.write(ShieldPackets.reply(q, ShieldDns.refuse(q.dns, question, ShieldDns.SERVFAIL)))
                return
            }
            if (question != null) ShieldState.cache.put(question, answer)
            t.write(ShieldPackets.reply(q, answer))
        } catch (e: Throwable) {
            runCatching { if (question != null) t.write(ShieldPackets.reply(q, ShieldDns.refuse(q.dns, question, ShieldDns.SERVFAIL))) }
        }
    }

    private fun ask(dns: ByteArray): ByteArray? {
        for (server in upstream) runCatching { askOne(server, dns) }.getOrNull()?.let { return it }
        return null
    }

    /** One server, 2 s at most (a timeout throws). */
    private fun askOne(server: InetAddress, dns: ByteArray): ByteArray? = DatagramSocket().use { s ->
        // Outside the tunnel (WuOS is excluded anyway: a second belt).
        protect(s)
        s.soTimeout = 2000
        s.send(DatagramPacket(dns, dns.size, server, 53))
        val buf = ByteArray(8192)
        val until = System.currentTimeMillis() + 2000
        while (System.currentTimeMillis() < until) {
            val r = DatagramPacket(buf, buf.size)
            s.receive(r)
            // Only the answer to this question (same ID).
            if (r.length >= 12 && ShieldDns.id(buf) == ShieldDns.id(dns)) return buf.copyOf(r.length)
        }
        null
    }

    /**
     * One tunnel and its reader thread. The thread sleeps in poll() until a
     * question comes (no timer, no spinning), or until [stop] wakes it through
     * its pipe. However it ends, it closes the tunnel; if nobody asked it to
     * end, the whole Bouclier stops with a message.
     */
    private inner class Tunnel(private val pfd: ParcelFileDescriptor) {
        private val wake: Array<FileDescriptor> = Os.pipe()
        /** Asked to end (by [stop]): then no message. */
        @Volatile private var stopping = false
        /** Its tunnel is closed: nothing more is written. */
        private var closed = false
        private val thread = Thread({ run() }, "WuOS-bouclier")
        private val writing = Any()

        fun start() = thread.start()

        fun write(packet: ByteArray) {
            synchronized(writing) {
                if (closed) return
                // Full (EAGAIN) or closed: this answer is lost, the app asks again.
                try { Os.write(pfd.fileDescriptor, packet, 0, packet.size) } catch (e: Exception) { }
            }
        }

        fun stop() {
            stopping = true
            runCatching { Os.write(wake[1], byteArrayOf(1), 0, 1) }
            // The reader closes it on waking; closed here too in case it is already gone.
            thread.join(500)
            if (thread.isAlive) closeAll()
        }

        private fun run() {
            try {
                loop()
            } catch (e: Throwable) {
                // Ends below.
            } finally {
                closeAll()
                if (!stopping) main.post { if (tunnel === this) shutdown(BROKE) }
            }
        }

        private fun loop() {
            val fd = pfd.fileDescriptor
            val buf = ByteArray(32767)
            val tun = StructPollfd().apply { this.fd = fd; events = OsConstants.POLLIN.toShort() }
            val waker = StructPollfd().apply { this.fd = wake[0]; events = OsConstants.POLLIN.toShort() }
            val both = arrayOf(tun, waker)
            var empty = 0
            while (!stopping) {
                tun.revents = 0
                waker.revents = 0
                try {
                    Os.poll(both, -1)
                } catch (e: ErrnoException) {
                    if (e.errno == OsConstants.EINTR) continue
                    throw e
                }
                if (stopping || waker.revents.toInt() != 0) return
                val ev = tun.revents.toInt()
                if (ev and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL) != 0) throw IllegalStateException("tunnel gone")
                if (ev and OsConstants.POLLIN == 0) continue
                val n = try {
                    Os.read(fd, buf, 0, buf.size)
                } catch (e: ErrnoException) {
                    if (e.errno == OsConstants.EAGAIN || e.errno == OsConstants.EINTR) continue
                    throw e
                }
                if (n <= 0) {
                    // A tunnel that keeps saying « readable » with nothing in it is a dead one.
                    if (++empty > 100) throw IllegalStateException("tunnel empty")
                    continue
                }
                empty = 0
                try {
                    handle(this, buf, n)
                } catch (e: Exception) {
                    // One odd packet: dropped, the others go on.
                }
            }
        }

        private fun closeAll() {
            synchronized(writing) { closed = true }
            runCatching { pfd.close() }
            runCatching { Os.close(wake[0]) }
            runCatching { Os.close(wake[1]) }
        }
    }

    companion object {
        private const val V4_ADDRESS = "10.111.222.1"
        private const val V4_DNS = "10.111.222.2"
        private const val V6_ADDRESS = "fd00:7775:6f73::1"
        private const val V6_DNS = "fd00:7775:6f73::2"
        private const val WORKERS = 6
        private const val QUEUE = 64
        private const val BROKE = "Le bouclier s'est arrêté après une erreur ; Internet marche normalement. Tu peux le rallumer."

        /** Quad9, then its second server, then its IPv6 one (literal addresses: no lookup). */
        private val upstream by lazy {
            listOf("9.9.9.9", "149.112.112.112", "2620:fe::fe").mapNotNull { runCatching { InetAddress.getByName(it) }.getOrNull() }
        }

        /** The service while it runs. */
        @Volatile private var running: ShieldService? = null

        /** Switched off: closed on the main thread. */
        fun stop() {
            val s = running ?: return
            s.main.post { s.shutdown(null) }
        }

        /** A new list was downloaded: read into memory and used at once, if the Bouclier runs (blocking: off the main thread). */
        fun reloadList(context: Context) {
            val s = running ?: return
            s.takeList(ShieldListJob.load(context.applicationContext))
        }
    }
}
