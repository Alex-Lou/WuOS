package app.wuos.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The Dictaphone's recording, shared by its screen and its notification: it goes
 * on with the screen off or WuOS left (a foreground service, « Enregistrement en
 * cours » with Pause and Arrêter). Saved in Recordings/Dictaphone (Music/Dictaphone
 * before Android 12), where Fold-Up and Lumo see it too. Android 10 and up.
 */
object Voice {
    enum class State { IDLE, RECORDING, PAUSED }

    var state by mutableStateOf(State.IDLE)
        internal set
    /** The last levels heard (0..1), newest last: the wave on screen. */
    val levels = mutableStateListOf<Float>()
    /** Time recorded before the current stretch (pauses do not count). */
    internal var before = 0L
    internal var since = 0L
    /** Bumped when a recording is saved: the list reloads. */
    var saved by mutableStateOf(0)
        internal set

    /** Only in notifications posted by an older WuOS (to the home): theirs now open the Dictaphone's window. */
    const val EXTRA_OPEN = "wuos.voice.open"
    const val WAVE = 64

    fun elapsed(): Long = before + if (state == State.RECORDING) SystemClock.elapsedRealtime() - since else 0L

    val supported get() = Build.VERSION.SDK_INT >= 29

    fun start(context: Context) = send(context, START)
    fun pause(context: Context) = send(context, PAUSE)
    fun resume(context: Context) = send(context, RESUME)
    fun stop(context: Context) = send(context, STOP)

    private fun send(context: Context, action: String) {
        val i = Intent(context, RecordService::class.java).setAction(action)
        runCatching { if (action == START) context.startForegroundService(i) else context.startService(i) }
    }

    /** Where the recordings go, as MediaStore writes it. */
    val folder: String
        get() = (if (Build.VERSION.SDK_INT >= 31) Environment.DIRECTORY_RECORDINGS else Environment.DIRECTORY_MUSIC) + "/Dictaphone/"

    /** « 0:42 », « 12:05 », « 1:02:10 ». */
    fun clock(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    internal const val START = "app.wuos.voice.START"
    internal const val PAUSE = "app.wuos.voice.PAUSE"
    internal const val RESUME = "app.wuos.voice.RESUME"
    internal const val STOP = "app.wuos.voice.STOP"
}

/** Quality and screen, the Dictaphone's only two settings. */
class VoicePrefs(context: Context) {
    private val p = context.getSharedPreferences("voice", Context.MODE_PRIVATE)
    var high: Boolean
        get() = p.getBoolean("high", false)
        set(v) = p.edit().putBoolean("high", v).apply()
    var screenOn: Boolean
        get() = p.getBoolean("screenOn", false)
        set(v) = p.edit().putBoolean("screenOn", v).apply()
}

class RecordService : Service() {
    private var recorder: MediaRecorder? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private val handler = Handler(Looper.getMainLooper())
    private val listen = object : Runnable {
        override fun run() {
            val r = recorder ?: return
            if (Voice.state == Voice.State.RECORDING) {
                val level = runCatching { r.maxAmplitude }.getOrDefault(0) / 32767f
                Voice.levels.add(Math.sqrt(level.toDouble()).toFloat().coerceIn(0.03f, 1f))
                while (Voice.levels.size > Voice.WAVE) Voice.levels.removeAt(0)
            }
            handler.postDelayed(this, 90)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            Voice.START -> if (recorder == null) begin() else Unit
            Voice.PAUSE -> if (Voice.state == Voice.State.RECORDING) runCatching {
                recorder?.pause()
                Voice.before += SystemClock.elapsedRealtime() - Voice.since
                Voice.state = Voice.State.PAUSED
                notifyState()
            }
            Voice.RESUME -> if (Voice.state == Voice.State.PAUSED) runCatching {
                recorder?.resume()
                Voice.since = SystemClock.elapsedRealtime()
                Voice.state = Voice.State.RECORDING
                notifyState()
            }
            Voice.STOP -> finish()
        }
        if (recorder == null) stopSelf()
        return START_NOT_STICKY
    }

    private fun begin() {
        // The notification first: Android wants it within seconds of the start.
        val n = notification()
        val shown = runCatching {
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(NOTE, n)
        }.isSuccess
        if (!shown || !Voice.supported || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { close(); return }
        val high = VoicePrefs(this).high
        val name = "Dictaphone " + SimpleDateFormat("yyyy-MM-dd HH'h'mm ss", Locale.FRANCE).format(Date()) + ".m4a"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Voice.folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        try {
            val u = contentResolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("no uri")
            uri = u
            val fd = contentResolver.openFileDescriptor(u, "w") ?: error("no file")
            file = fd
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(if (high) 48_000 else 44_100)
            r.setAudioEncodingBitRate(if (high) 192_000 else 96_000)
            r.setAudioChannels(1)
            r.setOutputFile(fd.fileDescriptor)
            r.prepare()
            r.start()
            recorder = r
            Voice.levels.clear()
            Voice.before = 0
            Voice.since = SystemClock.elapsedRealtime()
            Voice.state = Voice.State.RECORDING
            notifyState()
            handler.post(listen)
        } catch (e: Exception) {
            uri?.let { runCatching { contentResolver.delete(it, null, null) } }
            uri = null
            close()
        }
    }

    /** Stops and keeps it; a recording too short to be read is thrown away. */
    private fun finish() {
        val r = recorder ?: return close()
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        recorder = null
        runCatching { file?.close() }
        file = null
        uri?.let { u ->
            if (ok) runCatching { contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
            else runCatching { contentResolver.delete(u, null, null) }
        }
        uri = null
        Voice.saved++
        close()
    }

    private fun close() {
        handler.removeCallbacks(listen)
        Voice.state = Voice.State.IDLE
        Voice.before = 0
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        // Killed while recording: what was recorded is kept.
        if (recorder != null) finish()
        super.onDestroy()
    }

    private fun notifyState() {
        getSystemService(NotificationManager::class.java)?.notify(NOTE, notification())
    }

    private fun notification(): Notification {
        val m = getSystemService(NotificationManager::class.java)
        // Discreet on Android's side (no icon at the top, nothing on the lock screen): WuOS's panel shows it.
        if (m?.getNotificationChannel(CHANNEL) == null) {
            m?.deleteNotificationChannel("voice")
            m?.createNotificationChannel(NotificationChannel(CHANNEL, "Dictaphone", NotificationManager.IMPORTANCE_MIN).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
            })
        }
        // The Dictaphone's own window (its entry in the recent apps).
        val open = PendingIntent.getActivity(this, 1, app.wuos.OwnAppActivity.intent(this, app.wuos.apps.OwnApp.VOICE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun act(label: String, action: String, code: Int) = Notification.Action.Builder(null, label,
            PendingIntent.getService(this, code, Intent(this, RecordService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)).build()
        val paused = Voice.state == Voice.State.PAUSED
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(if (paused) "Enregistrement en pause" else "Enregistrement en cours")
            .setContentText("Dictaphone")
            .setOngoing(true)
            .setContentIntent(open)
            .apply {
                if (!paused) setUsesChronometer(true).setWhen(System.currentTimeMillis() - Voice.elapsed())
                else setShowWhen(false)
            }
            .addAction(if (paused) act("Reprendre", Voice.RESUME, 11) else act("Pause", Voice.PAUSE, 12))
            .addAction(act("Arrêter", Voice.STOP, 13))
            .build()
    }

    internal companion object {
        const val NOTE = 7401
        const val CHANNEL = "voice_wuos"
    }
}
