package app.wuos.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.remote.Kde
import app.wuos.remote.Remote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.nio.ByteBuffer

/**
 * The PC's sound while this is shown: asks WuLink for it, plays what comes,
 * tells it to stop when it leaves. Silent if the PC never answers (older
 * WuLink); a small hint if it breaks. The phone's volume keys go to media.
 */
@Composable
fun RemoteSound(remote: Remote, link: Remote.Link, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    DisposableEffect(link) {
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
        activity?.volumeControlStream = AudioManager.STREAM_MUSIC
        remote.watchAudio(link)
        onDispose {
            remote.stopAudio(link)
            activity?.volumeControlStream = AudioManager.USE_DEFAULT_STREAM_TYPE
        }
    }
    val offer = link.audio
    var problem by remember(offer) { mutableStateOf<String?>(null) }
    LaunchedEffect(offer) {
        if (offer != null) problem = withContext(Dispatchers.IO) { playAudio(remote, link, offer) }
    }
    problem?.let {
        Text(it, color = Color.White, fontSize = 12.sp, modifier = modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/** Reads the sound (4 bytes of length, one Opus packet), decodes it, plays it. Returns a hint if it broke, null if stopped. */
private suspend fun playAudio(remote: Remote, link: Remote.Link, offer: Kde.AudioOffer): String? {
    val socket = try { remote.openAudio(link, offer) } catch (e: Exception) {
        if (e is CancellationException) throw e
        return "Son indisponible"
    }
    var codec: MediaCodec? = null
    var track: AudioTrack? = null
    try {
        val input = DataInputStream(socket.inputStream.buffered(1 shl 14))
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_OPUS, offer.rate, offer.channels)
        format.setByteBuffer("csd-0", ByteBuffer.wrap(Kde.opusHead(offer.channels, offer.rate)))
        format.setByteBuffer("csd-1", ByteBuffer.wrap(Kde.nanos(0)))
        format.setByteBuffer("csd-2", ByteBuffer.wrap(Kde.nanos(Kde.OPUS_PRE_ROLL_NS)))
        val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_OPUS)
        codec = c
        c.configure(format, null, null, 0)
        c.start()
        val mask = if (offer.channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val frameBytes = offer.rate / 50 * offer.channels * 2 // 20 ms of 16-bit sound
        val minimum = AudioTrack.getMinBufferSize(offer.rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(offer.rate).setChannelMask(mask).build())
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minimum, frameBytes * 3))
            .build()
        track = t
        t.play()
        val info = MediaCodec.BufferInfo()
        var packet = ByteArray(4000)
        var average = 0 // the usual size of a packet (with its length), to guess how much waits
        var pts = 0L
        val ctx = currentCoroutineContext()
        while (ctx.isActive) {
            val n = input.readInt()
            if (n <= 0 || n > 100_000) return "Son indisponible"
            if (n > packet.size) packet = ByteArray(n)
            input.readFully(packet, 0, n)
            average = if (average == 0) n + 4 else (average * 7 + n + 4) / 8
            // Late by more than 100 ms: the waiting sound is dropped, to be live again.
            if (Kde.tooLate(Kde.queuedMs(input.available(), average))) {
                while (Kde.queuedMs(input.available(), average) > 40) {
                    val k = input.readInt()
                    if (k <= 0 || k > 100_000) return "Son indisponible"
                    input.skipNBytes(k.toLong())
                }
                continue
            }
            val slot = c.dequeueInputBuffer(20_000)
            if (slot >= 0) {
                c.getInputBuffer(slot)!!.apply { clear(); put(packet, 0, n) }
                c.queueInputBuffer(slot, 0, n, pts, 0)
                pts += 20_000
            }
            while (true) {
                val out = c.dequeueOutputBuffer(info, 5_000)
                if (out >= 0) {
                    c.getOutputBuffer(out)?.let { b -> b.position(info.offset); b.limit(info.offset + info.size); t.write(b, info.size, AudioTrack.WRITE_BLOCKING) }
                    c.releaseOutputBuffer(out, false)
                } else if (out == MediaCodec.INFO_TRY_AGAIN_LATER) break
            }
        }
        return null
    } catch (e: Throwable) {
        if (e is CancellationException) throw e
        if (e is OutOfMemoryError) throw e
        return "Son indisponible"
    } finally {
        runCatching { socket.close() }
        remote.audioClosed(socket)
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { track?.stop() }
        runCatching { track?.release() }
    }
}

/** The 🔊 / 🔇 label of the button. */
fun soundLabel(on: Boolean) = if (on) "🔊" else "🔇"
