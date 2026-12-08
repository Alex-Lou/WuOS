package app.wuos.apps

import android.content.Context
import android.content.Intent
import android.widget.Toast
import app.wuos.BuildConfig
import app.wuos.MainActivity
import app.wuos.OwnAppActivity
import app.wuos.R
import app.wuos.update.UpdateCheck
import app.wuos.update.UpdateWatch

/**
 * Wu Store inside WuOS ([StoreHost]): WuOS is the store's own card, updated
 * through the home (as from its notification); WuPad is only on our server.
 */
object WuOsStore : StoreHost {
    override val selfName = "WuOS"
    override val selfDesc = "L'écran d'accueil du téléphone, et toutes ses applis maison."

    override val serverOnly = listOf(StoreHost.WUPAD_CARD)

    override suspend fun selfLatest(context: Context): Release? = UpdateCheck.latest(context)

    /** Only a build from CI looks for a newer WuOS (as everywhere). */
    override fun selfIsNewer(release: Release): Boolean = BuildConfig.FROM_CI && UpdateCheck.isNewer(release)

    /** WuOS updates through the home, as from its notification: the home's pill shows how far. */
    override fun updateSelf(context: Context): Boolean {
        val home = Intent(context, MainActivity::class.java).putExtra(UpdateWatch.EXTRA_INSTALL, true)
        if (!Installed.start(context, home)) {
            Toast.makeText(context, "Impossible d'ouvrir l'accueil de WuOS pour sa mise à jour.", Toast.LENGTH_LONG).show()
        }
        return true
    }

    override val selfNightWhy = AutoUpdate.WUOS_SELF

    /** The owner's share and save tools are WuOS's. */
    override val ownerTools = true

    override fun storeIntent(context: Context): Intent = OwnAppActivity.intent(context, OwnApp.STORE)

    override val notificationIcon = R.drawable.ic_launcher_monochrome
}
