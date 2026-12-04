package app.wuos.keyboard

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The 🎤 of the keyboard: what is said is recorded on the phone, sent to our
 * own server (memocat.fr, Whisper), and its text comes back. Not Google: the
 * sound goes only there, and the server keeps neither it nor the text.
 * One recording at a time; the file is erased as soon as it is sent.
 */
class Dictation(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    /** Android 10 and later: Opus in Ogg (small); before: AAC in MP4. */
    private val ogg = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val mime: String get() = if (ogg) "audio/ogg" else "audio/mp4"

    /** Starts recording; false if the microphone could not be opened. */
    fun start(): Boolean {
        cancel()
        val f = File(context.cacheDir, "dictee." + if (ogg) "ogg" else "m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return runCatching {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            if (ogg) {
                r.setOutputFormat(MediaRecorder.OutputFormat.OGG)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
            } else {
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            }
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(24_000)
            r.setAudioChannels(1)
            r.setMaxDuration(MAX_MS)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = f
            true
        }.getOrElse {
            runCatching { r.release() }
            f.delete()
            false
        }
    }

    /** How loud it is now (0 to 32767), to know when the person stopped talking. */
    fun loudness(): Int = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)

    /** Stops recording: the file, or null if nothing usable was recorded. */
    fun stop(): File? {
        val r = recorder ?: return null
        recorder = null
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        val f = file
        file = null
        return f?.takeIf { ok && it.length() > 0 } ?: run { f?.delete(); null }
    }

    fun cancel() {
        stop()?.delete()
    }

    /** What the server answered: the text, or why there is none (said in French, for the band). */
    sealed interface Answer {
        data class Text(val text: String) : Answer
        data class Problem(val why: String) : Answer
    }

    companion object {
        /** A minute at most (the server takes 60 s). */
        const val MAX_MS = 60_000

        private const val URL = "https://memocat.fr/api/dictee?langue=fr"

        private val client = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS) // up to 30 s in the server's queue, then up to 90 s of work
            .build()

        /** The MemoCat account's key, asked from WuOS itself (the keyboard runs in a process of its own). */
        fun token(context: Context): String? = runCatching {
            context.contentResolver.call(Uri.parse("content://app.wuos.dictation"), "token", null, null)?.getString("token")
        }.getOrNull()

        /** Sends [file] and erases it; the text said, or the problem. */
        suspend fun send(file: File, mime: String, token: String): Answer = withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(URL)
                    .header("Authorization", "Bearer $token")
                    .post(file.asRequestBody(mime.toMediaType()))
                    .build()
                client.newCall(request).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    fun field(k: String) = runCatching { Json.parseToJsonElement(body).jsonObject[k]?.jsonPrimitive?.content }.getOrNull()
                    // The server's own « message » is in French, to be shown as it is.
                    val said = field("message")?.trim()?.takeIf { it.isNotEmpty() }
                    when (r.code) {
                        200 -> Answer.Text(field("texte").orEmpty().trim())
                        401, 403 -> Answer.Problem("Connecte-toi à MemoCat dans WuOS (Dash)")
                        404 -> Answer.Problem("La dictée n'est pas encore prête sur le serveur")
                        413 -> Answer.Problem(said ?: "Trop long : une minute au plus")
                        429 -> Answer.Problem(said ?: "Trop de dictées d'un coup, attends un peu")
                        503 -> Answer.Problem(said ?: "Serveur occupé, réessaie")
                        else -> Answer.Problem(said ?: "Le serveur n'a pas pu (${r.code})")
                    }
                }
            } catch (e: java.io.IOException) {
                Answer.Problem("Pas de réseau : la dictée passe par memocat.fr")
            } finally {
                file.delete()
            }
        }
    }
}
