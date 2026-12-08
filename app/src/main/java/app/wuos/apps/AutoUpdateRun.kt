package app.wuos.apps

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
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.pm.PackageInfoCompat
import app.wuos.dash.Journal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext

/**
 * « Mises à jour automatiques », the work: once a day, when Android finds the
 * phone on Wi-Fi, charging, battery not low and at rest (in practice, the
 * night), each of our installed apps with a newer build is downloaded,
 * checked (fingerprint, our signature: [InstallRun]) and installed with no
 * question ([Installer.quiet]). The choices are in [AutoUpdate].
 *
 * WuOS itself never does it here: the job runs inside WuOS, and replacing the
 * home kills it mid-way, unattended; a bad build would leave the phone without
 * its home until morning. WuOS keeps its own path (its notification, the home's pill).
 * The same for Wu Store on its own: it updates itself only when asked, from its page.
 * What differs between the two apps is asked of their [StoreHost].
 */
object AutoUpdateRun {
    private const val JOB = 4310
    private const val NOTE = 4311
    const val CHANNEL = "wuos-autoupdate"
    private const val DAY_MS = 24 * 60 * 60 * 1000L
    private const val FLEX_MS = 8 * 60 * 60 * 1000L
    private const val ANSWER_MS = 3 * 60 * 1000L

    /** One routine at a time (the night's, or « Mettre à jour maintenant »). */
    private val running = AtomicBoolean(false)

    private fun prefs(context: Context) = context.getSharedPreferences("autoupdate", Context.MODE_PRIVATE)

    /** On by default. */
    fun isOn(context: Context) = prefs(context).getBoolean("on", true)

    fun setOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("on", on).apply()
        schedule(context)
    }

    /** The last results, newest first ([AutoUpdate.KEEP] at most). */
    fun log(context: Context): List<AutoUpdate.Line> = AutoUpdate.decode(prefs(context).getString("log", null))

    @Synchronized
    private fun remember(context: Context, run: List<AutoUpdate.Line>) {
        if (run.isEmpty()) return
        prefs(context).edit().putString("log", AutoUpdate.encode(AutoUpdate.keep(log(context), run))).apply()
    }

    /**
     * Asked once WuOS starts (as [app.wuos.update.UpdateWatch]), and when the
     * switch moves. Kept across restarts by Android. Refused by Android (a
     * permission, a limit): no night updates, never a crash.
     */
    fun schedule(context: Context) {
        runCatching {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            if (!isOn(context)) { jobs.cancel(JOB); return }
            if (jobs.getPendingJob(JOB) != null) return
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(context, AutoUpdateJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setRequiresCharging(true)
                    .setRequiresBatteryNotLow(true)
                    .setRequiresDeviceIdle(true)
                    .setPersisted(true)
                    .setPeriodic(DAY_MS, FLEX_MS)
                    .build(),
            )
        }
    }

    /** The night's run, from [AutoUpdateJob]: the routine, then the morning's quiet notification. */
    suspend fun night(context: Context) {
        if (!isOn(context)) return
        val host = StoreHost.of(context) ?: return
        val run = run(context, host, night = true) ?: return
        tell(context, host, run)
    }

    /**
     * The routine itself. [night]: the phone playing sound counts as « in use »
     * too. [show]: each install as the install card shows it, and Android's step
     * (« Mettre à jour maintenant »). Null when a routine already goes on.
     * One app failing never stops the others; stopped (the conditions lost),
     * what was done is kept and the rest waits for the next time.
     */
    suspend fun run(context: Context, host: StoreHost, night: Boolean, show: ((InstallFlow, String) -> Unit)? = null): List<AutoUpdate.Line>? {
        // The owner's Tower (only once this phone joined it): a look, then nothing while it is restricted.
        ControlDevice.refresh(context)
        if (!ControlDevice.updatesAllowed(context) || !ControlDevice.installsAllowed(context)) return emptyList()
        if (!running.compareAndSet(false, true)) return null
        val done = mutableListOf<AutoUpdate.Line>()
        try {
            for (target in targets(context, host)) {
                coroutineContext.ensureActive()
                try {
                    one(context, host, target, night, show)?.let { done += it }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    done += AutoUpdate.Line(System.currentTimeMillis(), target.pkg, target.name, AutoUpdate.Outcome.FAILED, why = "Erreur inattendue.")
                }
            }
        } finally {
            remember(context, done)
            if (done.isNotEmpty()) Journal.info(context, "Mises à jour auto", done.joinToString(" | ") { AutoUpdate.lineText(it) })
            running.set(false)
            // Android's last answers (and their toasts) are past: the next installs speak again.
            CoroutineScope(Dispatchers.Default).launch { delay(5_000); Installer.quiet.clear() }
        }
        return done
    }

    /** One app the store knows: its name, package, and how to find its newest build. */
    private class Target(val name: String, val pkg: String, val latest: suspend () -> Release?)

    /** Our apps (the online list when it answers), those only on our server (WuPad), then this app: only those on the phone. */
    private suspend fun targets(context: Context, host: StoreHost): List<Target> {
        val ours = Catalog.fetch(context)?.let { Catalog.merge(Family.apps, it) } ?: Family.apps
        val others = ours.map { a -> Target(a.name, a.pkg) { a.tag?.let { Catalog.latestRelease(context, a.name, a.repo, it, a.asset) } } } +
            host.serverOnly.map { a -> Target(a.name, a.pkg) { Catalog.latestFromVps(Catalog.folderOf(a.name)) } }
        // This app last, as itself, even when the online list names it too (Wu Store is one of our apps).
        val self = Target(host.selfName, context.packageName) { host.selfLatest(context) }
        return (others.filter { it.pkg != self.pkg }.distinctBy { it.pkg } + self).filter { installed(context, it.pkg) }
    }

    private fun installed(context: Context, pkg: String) = runCatching { context.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /** One app: decided, then updated if it may be. Null: nothing to say (already up to date, or no answer). */
    private suspend fun one(context: Context, host: StoreHost, t: Target, night: Boolean, show: ((InstallFlow, String) -> Unit)?): AutoUpdate.Line? {
        val pm = context.packageManager
        val info = pm.getPackageInfo(t.pkg, 0)
        val release = runCatching { t.latest() }.getOrNull() ?: return null
        val self = t.pkg == context.packageName
        val newer = if (self) host.selfIsNewer(release)
        else Catalog.isNewer(release, info.lastUpdateTime, PackageInfoCompat.getLongVersionCode(info))
        val facts = withContext(Dispatchers.IO) { facts(context, t.pkg, newer, self, night) }
        val me = host.selfName
        val from = info.versionName
        val to = InstallFlow.version(release.tag)
        fun line(o: AutoUpdate.Outcome, why: String? = null) = AutoUpdate.Line(System.currentTimeMillis(), t.pkg, t.name, o, from, to, why)
        return when (AutoUpdate.verdict(facts)) {
            AutoUpdate.Verdict.CURRENT -> null
            AutoUpdate.Verdict.MANUAL -> line(AutoUpdate.Outcome.MANUAL, if (self) host.selfNightWhy else AutoUpdate.why(facts, me))
            AutoUpdate.Verdict.LATER -> line(AutoUpdate.Outcome.LATER, AutoUpdate.why(facts, me))
            AutoUpdate.Verdict.UPDATE -> {
                val (ok, why) = install(context, t, release, from, to, show)
                when {
                    ok -> line(AutoUpdate.Outcome.UPDATED)
                    AutoUpdate.isManual(why) -> line(AutoUpdate.Outcome.MANUAL, why)
                    else -> line(AutoUpdate.Outcome.FAILED, why)
                }
            }
        }
    }

    /** What decides for [pkg]: who installed it, its signature, whether it is in use. Off the main thread. */
    private fun facts(context: Context, pkg: String, newer: Boolean, self: Boolean, night: Boolean) = AutoUpdate.Facts(
        newer = newer,
        self = self,
        ourInstall = installerOf(context, pkg) == context.packageName,
        ownedByOther = updateOwnerOf(context, pkg).let { it != null && it != context.packageName },
        sdk = Build.VERSION.SDK_INT,
        trusted = FamilyTrust.isFamilyOrUnpinned(context, pkg) || pkg == Store.WUPAD,
        inFront = inUse(context, pkg, night),
        canInstall = Installer.allowed(context),
    )

    /** Download, checks, Android: installed or not, and why not. */
    private suspend fun install(
        context: Context, t: Target, release: Release, from: String?, to: String?,
        show: ((InstallFlow, String) -> Unit)?,
    ): Pair<Boolean, String?> {
        Installer.quiet += t.pkg
        val answer = CompletableDeferred<Boolean>()
        val listener: (String, Boolean) -> Unit = { p, ok -> if (p == t.pkg) answer.complete(ok) }
        Installer.onDone += listener
        try {
            var flow = InstallFlow(t.pkg, t.name, from, to, total = release.size ?: -1)
            var step = ""
            show?.invoke(flow, step)
            val handed = coroutineScope {
                InstallRun.run(
                    context, this, t.pkg, release, File(context.cacheDir, "apk/auto-${t.pkg}.apk"),
                    change = { edit -> flow = edit(flow); show?.invoke(flow, step) },
                    onHandOff = { step = "Android installe la mise à jour…"; show?.invoke(flow, step) },
                    check = { apk -> AutoUpdate.OLD_TARGET.takeUnless { targetOk(context, apk) } },
                )
            }
            if (!handed) return false to (flow.error ?: "Téléchargement interrompu.")
            val ok = withTimeoutOrNull(ANSWER_MS) { answer.await() }
            val why = Installer.reasons.remove(t.pkg)
            flow = when (ok) {
                null -> flow.fail("Android n'a pas répondu.")
                else -> flow.finished(ok, why)
            }
            show?.invoke(flow, step)
            return when (ok) {
                true -> true to null
                null -> false to "Android n'a pas répondu."
                false -> false to (why ?: "Refusée par Android.")
            }
        } finally {
            Installer.onDone -= listener
        }
    }

    /** The new APK's target SDK lets Android install it without a question (unknown: let Android decide). */
    private fun targetOk(context: Context, apk: File): Boolean {
        val target = runCatching { context.packageManager.getPackageArchiveInfo(apk.path, 0)?.applicationInfo?.targetSdkVersion }.getOrNull()
            ?: return true
        return AutoUpdate.targetOk(Build.VERSION.SDK_INT, target)
    }

    private fun installerOf(context: Context, pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) context.packageManager.getInstallSourceInfo(pkg).installingPackageName
        else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(pkg)
    }.getOrNull()

    /** Android 14+: the store that owns the app's updates, if any. */
    private fun updateOwnerOf(context: Context, pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 34) context.packageManager.getInstallSourceInfo(pkg).updateOwnerPackageName else null
    }.getOrNull()

    /**
     * [pkg] in use: on screen, the screen on (Android's usage events, once
     * « accès aux données d'utilisation » is given; else it can't be on screen
     * with the screen off). At [night], any sound playing too (music, a podcast).
     */
    private fun inUse(context: Context, pkg: String, night: Boolean): Boolean {
        if (night && context.getSystemService(AudioManager::class.java)?.isMusicActive == true) return true
        val screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        return screenOn && frontPackage(context) == pkg
    }

    @Suppress("DEPRECATION")
    private fun frontPackage(context: Context): String? = runCatching {
        val usage = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val now = System.currentTimeMillis()
        val events = usage.queryEvents(now - 60 * 60 * 1000L, now)
        val e = UsageEvents.Event()
        val seen = mutableListOf<Pair<String, Boolean>>()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> seen += e.packageName to true
                UsageEvents.Event.MOVE_TO_BACKGROUND -> seen += e.packageName to false
            }
        }
        AutoUpdate.front(seen)
    }.getOrNull()

    /** The morning's quiet notification: what changed, what failed. Its touch opens Wu Store. */
    private fun tell(context: Context, host: StoreHost, run: List<AutoUpdate.Line>) {
        if (!AutoUpdate.worthTelling(run)) return
        val title = AutoUpdate.title(run, Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) ?: return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val m = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            if (m.getNotificationChannel(CHANNEL) == null) {
                m.createNotificationChannel(NotificationChannel(CHANNEL, "Mises à jour automatiques", NotificationManager.IMPORTANCE_LOW))
            }
            val open = PendingIntent.getActivity(
                context, NOTE, host.storeIntent(context),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val text = AutoUpdate.text(run)
            val n = Notification.Builder(context, CHANNEL)
                .setSmallIcon(host.notificationIcon)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(run.joinToString("\n") { AutoUpdate.lineText(it) }))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            m.notify(NOTE, n)
        }
    }
}

/**
 * What Android runs once a day, conditions met (Wi-Fi, charging, at rest): the
 * routine on a thread of its own. Conditions lost: the downloads stop, Android
 * tries again later.
 */
class AutoUpdateJob : JobService() {
    @Volatile private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.Default + SupervisorJob()).launch {
            runCatching { AutoUpdateRun.night(applicationContext) }
            if (isActive) jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }
}
