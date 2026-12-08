package app.wuos.apps

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings

/**
 * What WuOS can know of an installed app, read on the phone (nothing sent):
 * its version, dates, where it came from, its permissions, and, once Android's
 * « accès aux données d'utilisation » is given, its size and how much it is used.
 * Read off the main thread.
 */
object AppDetails {
    data class Info(
        val pkg: String,
        val version: String,
        val installedAt: Long,
        val updatedAt: Long,
        /** Who installed it: « Play Store », « WuOS », « Autre source »… */
        val source: String,
        /** Part of the phone itself: cannot be uninstalled. */
        val system: Boolean,
        /** Kept running by Android itself (the phone's core): never stopped from WuOS. */
        val persistent: Boolean,
        val permissions: List<Permissions.Group>,
    )

    /** Its size: the app, its data, its cache (bytes). */
    data class Size(val app: Long, val data: Long, val cache: Long) {
        val total get() = app + data + cache
    }

    /** How much it was used in the last 7 days, and when last. */
    data class Use(val weekMs: Long, val lastAt: Long)

    fun info(context: Context, pkg: String): Info? = runCatching {
        val pm = context.packageManager
        val p: PackageInfo = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            @Suppress("DEPRECATION") pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        }
        val asked = p.requestedPermissions?.toList().orEmpty()
        val flags = p.requestedPermissionsFlags
        val granted = asked.indices.map { i -> flags != null && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0 }
        val app = p.applicationInfo
        Info(
            pkg = pkg,
            version = p.versionName ?: "",
            installedAt = p.firstInstallTime,
            updatedAt = p.lastUpdateTime,
            source = sourceName(context, installer(context, pkg)),
            system = app != null && (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
            persistent = app != null && (app.flags and ApplicationInfo.FLAG_PERSISTENT) != 0,
            permissions = Permissions.of(asked, granted),
        )
    }.getOrNull()

    private fun installer(context: Context, pkg: String): String? = runCatching {
        if (Build.VERSION.SDK_INT >= 30) context.packageManager.getInstallSourceInfo(pkg).installingPackageName
        else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(pkg)
    }.getOrNull()

    private fun sourceName(context: Context, installer: String?): String = when (installer) {
        null -> "Inconnue (fichier APK, ou du téléphone)"
        "com.android.vending" -> "Play Store"
        context.packageName -> "WuOS"
        "com.android.packageinstaller", "com.google.android.packageinstaller" -> "Fichier APK"
        else -> runCatching {
            context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(installer, 0)).toString()
        }.getOrDefault(installer)
    }

    /** Android's « accès aux données d'utilisation » is given to WuOS (sizes and use). */
    fun canSeeUse(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Android's page to give WuOS that access (WuOS is then ticked there). */
    fun askUse(context: Context) = Installed.start(
        context,
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(android.net.Uri.parse("package:${context.packageName}")),
    ) || Installed.start(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))

    fun size(context: Context, pkg: String): Size? = runCatching {
        val stats = context.getSystemService(StorageStatsManager::class.java)
            .queryStatsForPackage(StorageManager.UUID_DEFAULT, pkg, Process.myUserHandle())
        Size(stats.appBytes, (stats.dataBytes - stats.cacheBytes).coerceAtLeast(0), stats.cacheBytes)
    }.getOrNull()

    /** The use of every app in the last 7 days (one question to Android for all). */
    fun uses(context: Context): Map<String, Use> = runCatching {
        val now = System.currentTimeMillis()
        context.getSystemService(UsageStatsManager::class.java)
            .queryAndAggregateUsageStats(now - 7L * 24 * 3600 * 1000, now)
            .mapValues { (_, s) -> Use(s.totalTimeInForeground, s.lastTimeUsed) }
    }.getOrDefault(emptyMap())
}
