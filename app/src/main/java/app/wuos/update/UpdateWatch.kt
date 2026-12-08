package app.wuos.update

import app.wuos.control.ControlDevice
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import app.wuos.BuildConfig
import app.wuos.R
import kotlinx.coroutines.runBlocking

/**
 * A new WuOS, seen without being asked: Android looks every 15 minutes (even
 * WuOS closed), and says it with a notification « Mise à jour de WuOS » whose
 * touch updates at once. Once per build; gone when that build is installed.
 */
object UpdateWatch {
    private const val JOB = 4300
    private const val NOTE = 4301
    const val CHANNEL = "wuos-update"
    const val EXTRA_INSTALL = "wuos.update.install"

    /** A touch on the notification asked for the update: MainActivity starts it once shown. */
    @Volatile var installAsked = false

    /** Asked once WuOS starts. Nothing for a local build (it doesn't look for updates). */
    fun schedule(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        if (!BuildConfig.FROM_CI) { jobs.cancel(JOB); return }
        // This build is in: the notification of an older « new » one goes.
        context.getSystemService(NotificationManager::class.java)?.let { m ->
            val told = prefs(context).getInt("told", 0)
            if (told in 1..BuildConfig.BUILD_NUMBER) runCatching { m.cancel(NOTE) }
        }
        if (jobs.getPendingJob(JOB) != null) return
        // Refused by Android (a permission, a limit): no look-ups, never a crash.
        runCatching { jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, UpdateJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .build(),
        ) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("update", Context.MODE_PRIVATE)

    /** One look: a newer build than installed, not told yet → the notification. */
    fun check(context: Context) {
        // The owner's Tower (only once this phone joined it): at most once an hour; no « new version » while restricted.
        runBlocking { ControlDevice.refresh(context) }
        if (!ControlDevice.updatesAllowed(context)) return
        if (!BuildConfig.FROM_CI) return
        val release = runBlocking { UpdateCheck.latest(context) } ?: return
        if (!UpdateCheck.isNewer(release)) return
        val build = UpdateCheck.buildOfTag(release.tag) ?: return
        if (prefs(context).getInt("told", 0) >= build) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val m = context.getSystemService(NotificationManager::class.java) ?: return
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Mises à jour de WuOS", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, NOTE,
            Intent(context, app.wuos.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_INSTALL, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Mise à jour de WuOS disponible")
            .setContentText("WuOS ${UpdateCheck.versionOfTag(release.tag) ?: build} · touchez pour mettre à jour")
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Mettre à jour", open).build())
            .build()
        runCatching { m.notify(NOTE, n) }
        prefs(context).edit().putInt("told", build).apply()
    }
}

/** What Android runs every 15 minutes: one look, on a thread of its own. */
class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            runCatching { UpdateWatch.check(applicationContext) }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
