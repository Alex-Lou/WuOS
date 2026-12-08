package app.wuos.apps

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes

/**
 * What differs between the two apps that carry Wu Store: WuOS (the store is
 * one of its windows, [WuOsStore]) and Wu Store on its own (wustore/, for a
 * phone without WuOS). Everything else of the store (its screens, the
 * catalogue, the installs, the night's updates) is the same files in both.
 *
 * Each app's Application is its host (`StoreHost by …`): the night's job,
 * started by Android with no screen, finds it there ([of]).
 */
interface StoreHost {
    /** This app's own card in the store: WuOS in WuOS, Wu Store in Wu Store. Its package is the app's own. */
    val selfName: String
    val selfDesc: String

    /** Apps only on our server (no GitHub release), shown after this app's card: WuPad… */
    val serverOnly: List<FamilyApp>

    /** This app's newest build, asked now; null when nothing answered. */
    suspend fun selfLatest(context: Context): Release?

    /** [release] is newer than this app (a local build never looks: see [newerBuild]). */
    fun selfIsNewer(release: Release): Boolean

    /**
     * Updates this app another way than the store's install card (WuOS: through
     * its home, which restarts it). False: the store's card does it, as for any app.
     */
    fun updateSelf(context: Context): Boolean

    /** Why this app is never updated at night, as the store's log says it. */
    val selfNightWhy: String

    /**
     * The owner's tools (share a build's link, save its APK in Downloads):
     * only in WuOS, never in Wu Store on its own.
     */
    val ownerTools: Boolean get() = false

    /** What the morning's notification opens: the store. */
    fun storeIntent(context: Context): Intent

    /** The notification's small icon (one colour). */
    @get:DrawableRes
    val notificationIcon: Int

    companion object {
        /** WuPad, the keyboard on its own: only on our server (apps.memocat.fr/wupad). */
        val WUPAD_CARD = FamilyApp("WuPad", Store.WUPAD, null, "WuOS", tag = null, desc = "Le clavier de WuOS, tout seul, pour n'importe quel téléphone.")

        /** The host of this app (its Application), or null when it has none (never a crash). */
        fun of(context: Context): StoreHost? = context.applicationContext as? StoreHost

        /** The cards of the store, in order: our apps (this app left out), this app, then those only on our server. */
        fun cards(ours: List<FamilyApp>, self: FamilyApp, serverOnly: List<FamilyApp>): List<Pair<FamilyApp, StoreModel.Kind>> {
            val apps = ours.filter { it.pkg != self.pkg }.map { it to StoreModel.Kind.APP }
            val server = serverOnly.filter { s -> s.pkg != self.pkg && apps.none { it.first.pkg == s.pkg } }.map { it to StoreModel.Kind.SERVER }
            return apps + (self to StoreModel.Kind.SELF) + server
        }

        /**
         * Is the release's build (« …-build.N ») above [current]? Only a build
         * made by CI ([fromCi]) ever looks: a local build would always be offered
         * a « newer » one.
         */
        fun newerBuild(tag: String?, current: Int, fromCi: Boolean): Boolean {
            if (!fromCi || tag == null) return false
            val build = Regex("""-build\.(\d+)$""").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return false
            return build > current
        }
    }
}
