package app.wuos.panel

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import app.wuos.apps.Installed

/**
 * The quick shortcuts. Android (no root) forbids a normal app from toggling
 * Wi-Fi, mobile data or Bluetooth itself since Android 10/13, so these open the
 * system's own panel or settings page — one tap, then the switch is right there.
 */
object Quick {
    fun wifi(context: Context) = Installed.start(
        context,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_WIFI)
        else Intent(Settings.ACTION_WIFI_SETTINGS),
    )

    /** The « internet » panel (Wi-Fi + mobile data together) on recent Android, else wireless settings. */
    fun data(context: Context) = Installed.start(
        context,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        else Intent(Settings.ACTION_WIRELESS_SETTINGS),
    )

    fun bluetooth(context: Context) = Installed.start(context, Intent(Settings.ACTION_BLUETOOTH_SETTINGS))

    fun settings(context: Context) = Installed.start(context, Intent(Settings.ACTION_SETTINGS))
}
