package app.wuos.panel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import app.wuos.R

/**
 * Keeps the panel's tools going with the panel closed or the screen off (a
 * torch mode, Écran nuit, Son boosté): on only while one of them is, with its
 * quiet notification and « Tout arrêter ». The work itself is done by [Torch],
 * [NightScreen] and [SoundBoost]; this only keeps WuOS alive (and the CPU awake
 * for a blinking torch). If Android refuses it, the tools still work while
 * WuOS runs, and the panel says why they may stop.
 */
class ToolsService : Service() {
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Foreground first, every time: Android stops WuOS if a foreground start is not answered.
        val shown = runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTE, notification())
        }
        shown.exceptionOrNull()?.let { ToolsState.message = REFUSED }
        if (intent?.action == STOP_ALL) ToolsState.stopAll(this)
        refresh()
        return START_NOT_STICKY
    }

    /** The notification's text, the wake lock, or the end when nothing is on any more. */
    fun refresh() {
        if (!ToolsState.anyOn) {
            close()
            return
        }
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTE, notification()) }
        // Handler delays stand still while the CPU sleeps: a blinking torch needs it awake (4 h at most).
        if (Torch.playing != null) {
            if (wake == null) wake = runCatching {
                getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WuOS:torch")?.apply {
                    setReferenceCounted(false)
                    acquire(4 * 60 * 60 * 1000L)
                }
            }.getOrNull()
        } else releaseWake()
    }

    private fun close() {
        // Forgotten at once: a tool switched on again meanwhile starts a fresh service.
        if (running === this) running = null
        releaseWake()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun releaseWake() {
        runCatching { wake?.takeIf { it.isHeld }?.release() }
        wake = null
    }

    override fun onDestroy() {
        releaseWake()
        if (running === this) running = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val m = getSystemService(NotificationManager::class.java)
        if (m?.getNotificationChannel(CHANNEL) == null) runCatching {
            m?.createNotificationChannel(NotificationChannel(CHANNEL, "Outils WuOS", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            })
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, app.wuos.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, ToolsService::class.java).setAction(STOP_ALL), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tool_torch)
            .setContentTitle("Outils WuOS")
            .setContentText(ToolsState.summary().ifEmpty { "Actifs" })
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Tout arrêter", stop).build())
            .build()
    }

    companion object {
        private const val NOTE = 7402
        private const val CHANNEL = "tools_wuos"
        private const val STOP_ALL = "app.wuos.tools.STOP_ALL"
        private const val REFUSED = "Android n'a pas permis de garder les outils en arrière-plan : ils s'arrêteront peut-être écran éteint."

        /** The service while it runs: told directly, so it is started (in the foreground) only once. */
        private var running: ToolsService? = null

        /** On while a tool needs it, off as soon as none does. Never throws. */
        fun sync(context: Context) {
            val s = running
            if (s != null) {
                s.refresh()
                return
            }
            if (!ToolsState.anyOn) return
            try {
                context.startForegroundService(Intent(context, ToolsService::class.java))
            } catch (e: Exception) {
                // ForegroundServiceStartNotAllowedException (WuOS in the background, Android 12+) and the like.
                ToolsState.message = REFUSED
            }
        }
    }
}
