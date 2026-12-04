package app.wuos.call

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import app.wuos.MainActivity
import app.wuos.apps.Installed
import app.wuos.system.Device

/**
 * « Compose this number » from another app (a tel: link, a « Call » button), once
 * WuOS is the phone app: WuOS's keypad opens with the number, nothing is called
 * without a touch. A small passage: WuOS itself opens as it always does.
 */
class DialActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Dial.pending = intent?.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
        val wuos = if (Device.isHome(this)) Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName)
        else Intent(this, MainActivity::class.java)
        Installed.start(applicationContext, wuos.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

/** The number asked to be composed, taken once by WuOS's main screen. */
object Dial {
    @Volatile var pending: String? = null
    fun take(): String? = pending.also { pending = null }
}
