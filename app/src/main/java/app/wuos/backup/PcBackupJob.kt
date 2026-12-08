package app.wuos.backup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import app.wuos.remote.Remote
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

/**
 * « Sauvegarde vers le PC », on the phone: the PC chosen, the « automatique »
 * switch, the last result, and the backup itself (WuOS's state → [BackupFile],
 * sealed with the person's password → sent to WuLink through [PcLink]).
 * Never on the main thread. Nothing logged of what a backup holds, nor any password.
 */
object PcBackupRun {
    private const val JOB = 7520
    private const val PREFS = "pcbackup"
    private val running = AtomicBoolean(false)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The PC chosen, if it is still paired. */
    fun pc(context: Context): Remote.Known? {
        val id = prefs(context).getString("pc", null) ?: return null
        return Remote.known(context).firstOrNull { it.id == id }
    }

    fun choose(context: Context, id: String) = prefs(context).edit().putString("pc", id).apply()

    fun auto(context: Context) = prefs(context).getBoolean("auto", false)

    /** On: the password must have been kept ([PcPassword.save]) just before. Off: it is deleted. */
    fun setAuto(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("auto", on).apply()
        if (!on) PcPassword.forget(context)
        schedule(context)
    }

    /** The last backup tried: when, whether it went through, what to say. */
    data class Last(val at: Long, val ok: Boolean, val text: String)

    fun last(context: Context): Last? {
        val p = prefs(context)
        val at = p.getLong("lastAt", 0)
        return if (at == 0L) null else Last(at, p.getBoolean("lastOkFlag", false), p.getString("lastText", "") ?: "")
    }

    private fun record(context: Context, ok: Boolean, text: String) {
        val now = System.currentTimeMillis()
        prefs(context).edit().putLong("lastAt", now).putBoolean("lastOkFlag", ok).putString("lastText", text)
            .apply { if (ok) putLong("lastOk", now) }.apply()
    }

    /** The apps' names here, so a backup brought to a new phone tells the missing ones by name. */
    private fun labels(context: Context): Map<String, String> = runCatching {
        val pm = context.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .associate { it.activityInfo.packageName to it.loadLabel(pm).toString() }
    }.getOrDefault(emptyMap())

    /**
     * One backup to [pc], sealed with [password] (wiped here, whatever happens), without the
     * vault's passwords (it may be locked; those go with « Exporter »). Returns what to say;
     * throws nothing.
     */
    fun backup(context: Context, pc: Remote.Known, password: CharArray, labels: Map<String, String>? = null): Last {
        if (!running.compareAndSet(false, true)) {
            password.fill(' ')
            return Last(System.currentTimeMillis(), false, "Une sauvegarde est déjà en cours.")
        }
        try {
            val sealed = try {
                val plain = BackupFile.encode(Transfer.collect(context, null, labels ?: labels(context)))
                try { BackupFile.seal(plain, password) } finally { plain.fill(0) }
            } finally {
                password.fill(' ')
            }
            val name = PcBackup.fileName(android.os.Build.MODEL ?: "", System.currentTimeMillis())
            val text = try {
                PcLink.open(context, pc).use { it.put(name, sealed) }
                record(context, true, "Envoyée à « ${pc.name} »")
                null
            } catch (e: PcLink.Failed) {
                e.message ?: "Échec."
            } catch (e: Exception) {
                "La liaison avec le PC s'est coupée."
            }
            if (text != null) record(context, false, text)
            return last(context) ?: Last(System.currentTimeMillis(), text == null, text ?: "")
        } catch (e: Exception) {
            val text = "La sauvegarde n'a pas pu être préparée."
            record(context, false, text)
            return last(context) ?: Last(System.currentTimeMillis(), false, text)
        } finally {
            running.set(false)
        }
    }

    /** This phone's backups on [pc], newest first. Throws [PcLink.Failed] (said in French). */
    fun list(context: Context, pc: Remote.Known): List<PcBackup.PcFile> = PcLink.open(context, pc).use { it.list() }

    /** One backup brought back from [pc], checked. Throws [PcLink.Failed]. */
    fun fetch(context: Context, pc: Remote.Known, name: String): ByteArray = PcLink.open(context, pc).use { it.get(name) }

    /**
     * The nightly job, asked for the next night at [PcBackup.NIGHT_HOUR]: Android runs it once the
     * phone charges on an unmetered Wi-Fi. Not persisted (WuOS has no boot receiver): asked again
     * each time WuOS starts and after each run. Refused by Android: no nightly backup, never a crash.
     */
    fun schedule(context: Context) {
        runCatching {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (!auto(context)) { jobs.cancel(JOB); return }
            if (jobs.getPendingJob(JOB) != null) return
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(context, PcBackupJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setRequiresCharging(true)
                    .setMinimumLatency(PcBackup.untilNight(System.currentTimeMillis()))
                    .build(),
            )
        }
    }

    /** The job's run: [PcBackup.decide], then the backup (a PC away: tried again the next night). */
    fun night(context: Context) {
        val password = PcPassword.load(context)
        try {
            val now = System.currentTimeMillis()
            val decision = PcBackup.decide(
                auto = auto(context), pcChosen = pc(context) != null, passwordReady = password != null,
                hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY), now = now, lastOk = prefs(context).getLong("lastOk", 0),
            )
            when (decision) {
                PcBackup.Decision.Run -> backup(context, pc(context) ?: return, password ?: return)
                is PcBackup.Decision.Later -> {}
                is PcBackup.Decision.Stop -> if (auto(context)) {
                    // Said in Réglages; the switch goes off until the person gives the password again.
                    record(context, false, decision.why)
                    prefs(context).edit().putBoolean("auto", false).apply()
                }
            }
        } finally {
            password?.fill(' ')
        }
    }
}

/** What Android runs at night: one try, on a thread of its own, then the next night is asked for. */
class PcBackupJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            runCatching { PcBackupRun.night(applicationContext) }
            jobFinished(params, false)
            // The job is done (not pending any more): the next night is asked for.
            Thread { runCatching { Thread.sleep(500); PcBackupRun.schedule(applicationContext) } }.start()
        }.start()
        return true
    }

    /** Stopped (the charger or the Wi-Fi gone): no retry now, the next night is asked for. */
    override fun onStopJob(params: JobParameters): Boolean {
        Thread { runCatching { Thread.sleep(500); PcBackupRun.schedule(applicationContext) } }.start()
        return false
    }
}
