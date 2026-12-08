package app.wustore

import android.content.Context
import android.content.Intent
import app.wuos.BuildConfig
import app.wuos.R
import app.wuos.apps.Catalog
import app.wuos.apps.FamilyApp
import app.wuos.apps.Release
import app.wuos.apps.StoreHost

/**
 * Wu Store on its own ([StoreHost]): its own card updates through the store's
 * install card, asked by hand (never at night); WuOS and WuPad are offered from
 * our server, like any of our apps.
 */
object WuStoreSide : StoreHost {
    /** Its folder on our server: apps.memocat.fr/wustore/latest.json. */
    const val FOLDER = "wustore"

    override val selfName = "Wu Store"
    override val selfDesc = "La boutique de nos applis : installer, mettre à jour, revenir à une version précédente."

    /** WuOS (still in test: it replaces the phone's home screen), then WuPad. */
    val WUOS_CARD = FamilyApp(
        "WuOS", "app.wuos", R.drawable.ic_launcher_foreground, "WuOS", tag = null,
        desc = "L'écran d'accueil de WuOS, et toutes ses applis maison.",
        badge = "En test",
        note = "WuOS remplace l'écran d'accueil du téléphone ; tu pourras revenir à l'ancien dans les réglages Android.",
    )

    override val serverOnly = listOf(WUOS_CARD, StoreHost.WUPAD_CARD)

    override suspend fun selfLatest(context: Context): Release? = Catalog.latestFromVps(FOLDER)

    /** Only a build from CI looks for a newer one (a local build would always be offered one). */
    override fun selfIsNewer(release: Release): Boolean =
        StoreHost.newerBuild(release.tag, BuildConfig.BUILD_NUMBER, BuildConfig.FROM_CI)

    /** Through the store's own install card, as any app: false. */
    override fun updateSelf(context: Context): Boolean = false

    override val selfNightWhy = "Wu Store ne se remplace jamais tout seul la nuit : sa mise à jour se fait depuis sa page."

    /** No owner's tools in Wu Store on its own. */
    override val ownerTools = false

    override fun storeIntent(context: Context): Intent =
        Intent(context, WuStoreActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    override val notificationIcon = R.drawable.wustore_glyph
}
