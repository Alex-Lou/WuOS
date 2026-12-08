package app.wuos.backup

import android.content.Context
import app.wuos.remote.Kde
import app.wuos.remote.Remote
import app.wuos.remote.RemoteKeys
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket

/**
 * A short link to one paired PC (WuLink), only for the backups: made as the
 * remote makes its own (we call, we are TLS's server, the PC must show the
 * certificate it was paired with), used, closed. Blocking: never on the main
 * thread. While it lives, a remote open on the same PC is replaced by it
 * (WuLink keeps one link per phone); it comes back by itself.
 */
class PcLink private constructor(private val ssl: SSLSocket, private val keys: RemoteKeys, val pc: Remote.Known, private val host: String) : Closeable {
    private val reader = ssl.inputStream.bufferedReader(Charsets.UTF_8)

    /** Something went wrong, said in French. */
    class Failed(message: String) : IOException(message)

    companion object {
        /** Calls [pc] where it was last seen; [timeoutMs] to answer (a PC off or away: quickly given up). */
        fun open(context: Context, pc: Remote.Known, timeoutMs: Int = 3000): PcLink {
            val host = pc.host?.takeIf { it.isNotBlank() } ?: throw Failed("Adresse du PC inconnue : ouvre une fois Télécommande avec le PC allumé.")
            val keys = RemoteKeys(context)
            val c = Socket()
            try {
                c.connect(InetSocketAddress(host, Kde.PORT), timeoutMs)
                c.soTimeout = 10_000
                c.getOutputStream().apply { write(Kde.identity(keys.deviceId, Remote.phoneName(), null).toByteArray()); flush() }
                val (tls, pinned) = keys.tls(pc.fingerprint)
                val ssl = tls.socketFactory.createSocket(c, host, Kde.PORT, true) as SSLSocket
                ssl.useClientMode = false
                ssl.needClientAuth = true
                ssl.startHandshake()
                // Pinned already refused another certificate; checked once more, plainly.
                val seen = pinned.seen ?: ssl.session.peerCertificates.firstOrNull() as? X509Certificate
                if (seen == null || RemoteKeys.fingerprint(seen) != pc.fingerprint) {
                    runCatching { ssl.close() }
                    throw Failed("Ce n'est plus le PC jumelé (autre certificat) : refusé.")
                }
                // WuLink speaks protocol 8: who we are, again, inside TLS.
                ssl.outputStream.apply { write(Kde.identity(keys.deviceId, Remote.phoneName(), null).toByteArray()); flush() }
                return PcLink(ssl, keys, pc, host)
            } catch (e: Failed) {
                runCatching { c.close() }
                throw e
            } catch (e: javax.net.ssl.SSLHandshakeException) {
                runCatching { c.close() }
                throw Failed("« ${pc.name} » n'a pas montré le certificat jumelé : refusé. Si c'est bien lui, jumelle-le de nouveau (Télécommande).")
            } catch (e: Exception) {
                runCatching { c.close() }
                throw Failed("« ${pc.name} » ne répond pas (allumé ? même Wi-Fi ? WuLink lancé ?).")
            }
        }
    }

    private fun send(line: String) {
        ssl.outputStream.apply { write(line.toByteArray()); flush() }
    }

    /** The PC's next « wulink.backup », within [timeoutMs]; the other packets are let by. */
    private fun answer(timeoutMs: Long): PcBackup.Answer {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) throw Failed("Le PC n'a pas répondu. WuLink est-il à jour ?")
            ssl.soTimeout = left.toInt().coerceAtLeast(1)
            val line = try { reader.readLine() } catch (e: SocketTimeoutException) { null } ?: throw Failed("Le PC n'a pas répondu. WuLink est-il à jour ?")
            val p = Kde.parse(line) ?: continue
            when (p.type) {
                Kde.BACKUP -> PcBackup.answer(p.body)?.let { return it }
                Kde.STATE -> if (Kde.on(p.body) == false) throw Failed("WuLink est éteint sur « ${pc.name} ».")
                Kde.PAIR -> if ((p.body["pair"] as? JsonPrimitive)?.booleanOrNull == false) throw Failed("« ${pc.name} » ne connaît plus ce téléphone : jumelle-le de nouveau (Télécommande).")
            }
        }
    }

    /** Sends one backup file ([bytes], already encrypted) as [name]; returns when the PC has it, checked. */
    fun put(name: String, bytes: ByteArray, onProgress: (Long) -> Unit = {}) {
        if (bytes.size.toLong() > PcBackup.MAX_SIZE) throw Failed("Sauvegarde trop grosse.")
        send(PcBackup.put(name, bytes.size.toLong(), PcBackup.sha256(bytes)))
        val port = when (val a = answer(15_000)) {
            is PcBackup.Answer.Port -> a.port
            is PcBackup.Answer.Error -> throw Failed(PcBackup.errorText(a.code))
            else -> throw Failed("Réponse inattendue du PC.")
        }
        keys.openPinned(host, port, pc.fingerprint).use { side ->
            side.soTimeout = 30_000
            PcBackup.send(side.outputStream, bytes, onProgress)
            // The PC checks the whole file before saying « done »: a minute, plus one per 10 MB.
            when (val a = answer(60_000L + bytes.size / 10_000)) {
                is PcBackup.Answer.Done -> if (a.name != name) throw Failed("Réponse inattendue du PC.")
                is PcBackup.Answer.Error -> throw Failed(PcBackup.errorText(a.code))
                else -> throw Failed("Réponse inattendue du PC.")
            }
        }
    }

    /** This phone's backups kept on the PC, newest first. */
    fun list(): List<PcBackup.PcFile> {
        send(PcBackup.list())
        return when (val a = answer(15_000)) {
            is PcBackup.Answer.Files -> a.files
            is PcBackup.Answer.Error -> throw Failed(PcBackup.errorText(a.code))
            else -> throw Failed("Réponse inattendue du PC.")
        }
    }

    /** One backup brought back, its size and SHA-256 checked. */
    fun get(name: String): ByteArray {
        send(PcBackup.get(name))
        val offer = when (val a = answer(60_000)) {
            is PcBackup.Answer.Port -> a
            is PcBackup.Answer.Error -> throw Failed(PcBackup.errorText(a.code))
            else -> throw Failed("Réponse inattendue du PC.")
        }
        val size = offer.size ?: throw Failed("Réponse inattendue du PC.")
        if (size > PcBackup.MAX_RESTORE) throw Failed("Cette sauvegarde est trop grosse pour être une sauvegarde WuOS.")
        val bytes = keys.openPinned(host, offer.port, pc.fingerprint).use { side ->
            side.soTimeout = 30_000
            PcBackup.receive(side.inputStream, size)
        }
        if (offer.sha256 != null && PcBackup.sha256(bytes) != offer.sha256) throw Failed("La sauvegarde a été abîmée en route. Réessaie.")
        return bytes
    }

    override fun close() {
        runCatching { ssl.close() }
    }
}
