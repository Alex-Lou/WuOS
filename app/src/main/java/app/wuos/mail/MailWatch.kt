package app.wuos.mail

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wuos.R

/**
 * New mail while WuMail is closed: Android looks every 15 minutes (when there
 * is a network, as it sees fit to spare the battery) and each new unread mail
 * of the inbox gets its notification: who, the subject, the start. Touched:
 * opened in WuMail. « Lu »: marked read on the server.
 */
object MailWatch {
    private const val JOB = 7301
    /** The channel of the new mails' notifications (WuMail's icon gets its dot while one is there). */
    const val CHANNEL = "mail"
    private const val READ = "app.wuos.mail.READ"
    private const val EXTRA_ID = "id"
    const val EXTRA_OPEN = "wuos.mail.open"

    /** Asked once WuOS starts and after logging in; nothing when logged out. */
    fun schedule(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        if (MailAccount(context).login == null) { jobs.cancel(JOB); return }
        if (jobs.getPendingJob(JOB) != null) return
        jobs.schedule(
            JobInfo.Builder(JOB, ComponentName(context, MailJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .build(),
        )
    }

    /** Logged out: no more looks, and what was known is forgotten (the next account starts afresh). */
    fun stop(context: Context) {
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB)
        prefs(context).edit().remove(KNOWN).apply()
    }

    // ------------------------------------------------------------ what is known

    private const val KNOWN = "known"
    private fun prefs(context: Context) = context.getSharedPreferences("mail_news", Context.MODE_PRIVATE)

    private fun known(context: Context): List<String>? =
        prefs(context).getString(KNOWN, null)?.split(',')?.filter { it.isNotEmpty() }

    private fun keep(context: Context, ids: List<String>) = prefs(context).edit().putString(KNOWN, ids.joinToString(",")).apply()

    /** Mails shown in WuMail's list: never announced afterwards; their notifications go. */
    fun saw(context: Context, ids: List<String>) {
        if (ids.isEmpty()) return
        synchronized(this) { keep(context, MailNews.learn(known(context), ids)) }
        ids.forEach { cancel(context, it) }
    }

    // ------------------------------------------------------------ the look

    /** One look at the inbox (off the main thread). */
    fun check(context: Context) {
        val login = MailAccount(context).login ?: return
        val client = MailClient(login)
        val s = client.session()
        val inbox = Jmap.readMailboxes(client.call(Jmap.mailboxes(s.accountId)).getValue("mb")).firstOrNull { it.role == "inbox" } ?: return
        val unread = Jmap.readLines(client.call(*Jmap.list(s.accountId, inbox.id, null, limit = 30, unreadOnly = true)).getValue("l"))
        val result = synchronized(this) { MailNews.sort(unread, known(context)).also { keep(context, it.known) } }
        result.fresh.take(6).forEach { show(context, it) }
    }

    // ------------------------------------------------------------ notifications

    private fun id(mail: String) = 6000 + Math.floorMod(mail.hashCode(), 50_000)

    private fun show(context: Context, line: MailLine) {
        if (app.wuos.panel.NotifMute.isOff(context, app.wuos.panel.NotifMute.MAIL)) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val m = context.getSystemService(NotificationManager::class.java) ?: return
        if (m.getNotificationChannel(CHANNEL) == null) m.createNotificationChannel(NotificationChannel(CHANNEL, "Mails", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, id(line.id), Intent(context, app.wuos.MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(EXTRA_OPEN, line.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val read = PendingIntent.getBroadcast(context, id(line.id) + 1, Intent(context, MailReadReceiver::class.java).setAction(READ)
            .putExtra(EXTRA_ID, line.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val subject = line.subject.ifBlank { "(sans objet)" }
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(line.from?.shown ?: "Nouveau mail")
            .setContentText(subject)
            .setStyle(Notification.BigTextStyle().bigText(subject + "\n" + line.preview))
            .setCategory(Notification.CATEGORY_EMAIL)
            .setGroup(CHANNEL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Lu", read).build())
            .build()
        runCatching { m.notify(id(line.id), n) }
    }

    fun cancel(context: Context, mail: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id(mail))
    }

    internal fun readFrom(intent: Intent): String? = intent.takeIf { it.action == READ }?.getStringExtra(EXTRA_ID)
}

/** What Android runs every 15 minutes: one look, on a thread of its own. */
class MailJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            runCatching { MailWatch.check(applicationContext) }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

/** « Lu » on a mail notification: marked read on the server. */
class MailReadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = MailWatch.readFrom(intent) ?: return
        MailWatch.cancel(context, id)
        val login = MailAccount(context).login ?: return
        val pending = goAsync()
        Thread {
            try {
                val c = MailClient(login)
                c.call(Jmap.update(c.session().accountId, mapOf(id to Jmap.seen(true))))
            } catch (_: Exception) {
            } finally { pending.finish() }
        }.start()
    }
}

/** A mail to open, from its notification: WuMail takes it once shown. */
object MailOpen {
    var pending by mutableStateOf<String?>(null)
    fun take(): String? = pending.also { pending = null }
}
