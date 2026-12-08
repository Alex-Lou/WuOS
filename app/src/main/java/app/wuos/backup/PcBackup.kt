package app.wuos.backup

import app.wuos.remote.Kde
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * « Sauvegarde vers le PC », the words and the decisions (no Android: tested
 * whole in PcBackupTest). The backup file itself is [BackupFile]'s, already
 * encrypted on the phone: WuLink only keeps it, it can never read it.
 *
 * On the link to the paired PC, all on « wulink.backup »:
 *   phone { put: { name, size, sha256 } } → PC { port } or { error }; the bytes go on
 *   that port (TLS, each side pinned), then PC { done: name } or { error }.
 *   phone { list: true } → PC { files: [{ name, size, date }] }.
 *   phone { get: name } → PC { port, size, sha256 }, then the file on that port.
 */
object PcBackup {
    /** WuLink refuses more; a WuOS backup is a few hundred KB. */
    const val MAX_SIZE = 2L * 1024 * 1024 * 1024
    /** A backup brought back is opened in memory, like a chosen file (see [Transfer]). */
    const val MAX_RESTORE = 32 * 1024 * 1024
    const val EXT = ".wuosbk"

    // ---- names

    /** « Pixel-8-20261208-0130.wuosbk »: the phone's model, plain, then when. */
    fun fileName(device: String, time: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val plain = device.map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }.joinToString("")
            .replace(Regex("-+"), "-").trim('-').take(40).ifEmpty { "WuOS" }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).apply { timeZone = zone }.format(Date(time))
        return "$plain-$stamp$EXT"
    }

    /** The same rule as WuLink's: a plain file name, never a path. */
    fun nameOk(name: String): Boolean =
        name.length in (EXT.length + 1)..120 && name.endsWith(EXT) && !name.startsWith(".") && !name.startsWith(" ") &&
            !name.contains("..") && name.all { (it.isLetterOrDigit() && it.code < 128) || it in " -_." }

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    // ---- packets

    fun put(name: String, size: Long, sha256: String): String = Kde.packet(Kde.BACKUP, buildJsonObject {
        putJsonObject("put") { put("name", name); put("size", size); put("sha256", sha256) }
    })

    fun list(): String = Kde.packet(Kde.BACKUP, "list" to true)

    fun get(name: String): String = Kde.packet(Kde.BACKUP, "get" to name)

    /** A backup kept on the PC. [date]: Unix ms. */
    data class PcFile(val name: String, val size: Long, val date: Long)

    /** What the PC answered. */
    sealed interface Answer {
        /** Come to [port]; for a « get », the file's [size] and [sha256]. */
        data class Port(val port: Int, val size: Long? = null, val sha256: String? = null) : Answer
        data class Done(val name: String) : Answer
        data class Error(val code: String) : Answer
        data class Files(val files: List<PcFile>) : Answer
    }

    /** The PC's « wulink.backup » body; null if it makes no sense (then ignored, never a crash). */
    fun answer(body: JsonObject): Answer? {
        body.text("error")?.let { return Answer.Error(it) }
        body.text("done")?.let { return Answer.Done(it) }
        (body["files"] as? JsonArray)?.let { arr ->
            return Answer.Files(arr.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val name = o.text("name")?.takeIf(::nameOk) ?: return@mapNotNull null
                PcFile(name, o.long("size") ?: 0, o.long("date") ?: 0)
            }.sortedByDescending { it.date })
        }
        val port = body.long("port") ?: return null
        if (port !in 1..65535) return null
        val size = body.long("size")
        val sha = body.text("sha256")
        if (size != null && size !in 0..MAX_SIZE) return null
        if (sha != null && !(sha.length == 64 && sha.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' })) return null
        return Answer.Port(port.toInt(), size, sha?.lowercase())
    }

    /** The PC's error, said in French. */
    fun errorText(code: String): String = when (code) {
        "space" -> "Plus assez de place sur le disque du PC."
        "busy" -> "Le PC reçoit déjà une sauvegarde. Réessaie dans un moment."
        "missing" -> "Cette sauvegarde n'est plus sur le PC."
        "name", "size", "sha256" -> "Le PC a refusé cette sauvegarde."
        else -> "Le PC n'a pas pu l'enregistrer ($code)."
    }

    // ---- the bytes on the side port (no length before: the size was said in the packet)

    /** [bytes] in pieces, then flushed. */
    fun send(out: OutputStream, bytes: ByteArray, onProgress: (Long) -> Unit = {}) {
        var at = 0
        while (at < bytes.size) {
            val n = minOf(64 * 1024, bytes.size - at)
            out.write(bytes, at, n)
            at += n
            onProgress(at.toLong())
        }
        out.flush()
    }

    /** Exactly [size] bytes from [input] (never more than [max]); cut short: an IOException. */
    fun receive(input: InputStream, size: Long, max: Int = MAX_RESTORE): ByteArray {
        if (size < 0 || size > max) throw IOException("trop gros")
        val out = ByteArray(size.toInt())
        var got = 0
        while (got < out.size) {
            val n = input.read(out, got, out.size - got)
            if (n < 0) throw IOException("coupé avant la fin")
            got += n
        }
        return out
    }

    // ---- the nightly job

    /** Night: from 23:00 to 06:59. A job let run later (the phone charged in the day) waits for the next night. */
    fun isNight(hour: Int) = hour >= 23 || hour < 7

    /** The hour the job is asked for (it runs once the phone charges on an unmetered Wi-Fi, from then on). */
    const val NIGHT_HOUR = 1

    sealed interface Decision {
        /** Back up now. */
        data object Run : Decision
        /** Not now: asked again for the next night. */
        data class Later(val why: String) : Decision
        /** Stop until the person does something (the job is not asked again). */
        data class Stop(val why: String) : Decision
    }

    /**
     * What the nightly job does. [lastOk]: when the last backup went through (0: never).
     * A backup already made this night (in the last 12 h) is not made again.
     */
    fun decide(auto: Boolean, pcChosen: Boolean, passwordReady: Boolean, hour: Int, now: Long, lastOk: Long): Decision = when {
        !auto -> Decision.Stop("automatique désactivé")
        !pcChosen -> Decision.Stop("Aucun PC choisi.")
        !passwordReady -> Decision.Stop("Le mot de passe de sauvegarde n'est plus là (code de verrouillage retiré ?) : redonne-le pour reprendre l'automatique.")
        !isNight(hour) -> Decision.Later("pas la nuit")
        lastOk in (now - 12 * 3600_000L)..now -> Decision.Later("déjà faite cette nuit")
        else -> Decision.Run
    }

    /** Milliseconds from [now] to the next [NIGHT_HOUR]:00 (at least a minute). */
    fun untilNight(now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, NIGHT_HOUR); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now + 60_000) add(Calendar.DAY_OF_MONTH, 1)
        }
        return c.timeInMillis - now
    }

    private fun JsonObject.text(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.long(k: String) = (this[k] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
}
