package app.wuos.dash

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock

/** The phone right now, for Dash (read every 2 s while its tab is on screen). Nothing is sent. */
data class DeviceState(
    val at: Long,
    val battery: Int?,
    val charging: Boolean,
    /** °C, or null. */
    val temperature: Double?,
    val storageFree: Long,
    val storageTotal: Long,
    val ramFree: Long,
    val ramTotal: Long,
    /** « Wi-Fi », « Mobile », « Ethernet », « VPN », or null (none). */
    val network: String?,
    /** Bytes received and sent since the phone started (for the rate between two readings). */
    val rx: Long,
    val tx: Long,
    val uptime: Long,
) {
    companion object {
        fun read(context: Context): DeviceState {
            val battery = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
            val level = battery?.let { b ->
                val l = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val s = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (l >= 0 && s > 0) l * 100 / s else null
            }
            val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 }
            val disk = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
            val mem = ActivityManager.MemoryInfo().also { m ->
                runCatching { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(m) }
            }
            return DeviceState(
                at = System.currentTimeMillis(),
                battery = level,
                charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL,
                temperature = temp,
                storageFree = disk?.availableBytes ?: 0,
                storageTotal = disk?.totalBytes ?: 0,
                ramFree = mem.availMem,
                ramTotal = mem.totalMem,
                network = network(context),
                rx = TrafficStats.getTotalRxBytes().coerceAtLeast(0),
                tx = TrafficStats.getTotalTxBytes().coerceAtLeast(0),
                uptime = SystemClock.elapsedRealtime(),
            )
        }

        private fun network(context: Context): String? = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Autre"
            }
        }.getOrNull()

        /** « 1,2 Go », « 340 Mo », « 12 ko ». */
        fun size(bytes: Long): String = when {
            bytes >= 1L shl 30 -> "%.1f Go".format(bytes / (1L shl 30).toDouble())
            bytes >= 1L shl 20 -> "${bytes shr 20} Mo"
            bytes >= 1L shl 10 -> "${bytes shr 10} ko"
            else -> "$bytes o"
        }.replace('.', ',')
    }
}
