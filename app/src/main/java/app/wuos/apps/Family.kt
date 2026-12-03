package app.wuos.apps

import androidx.annotation.DrawableRes
import app.wuos.R

/**
 * Our own apps, the "Nos apps" drawer. [pkg] is the Android identifier; null
 * while it is not known yet (the tile then only opens the releases page).
 * [icon] is a copy of the app's icon, shown while it is not installed.
 * [repo] is where its APK is published ("Installer" opens its latest release).
 */
data class FamilyApp(val name: String, val pkg: String?, @DrawableRes val icon: Int?, val repo: String)

object Family {
    val apps = listOf(
        FamilyApp("Kit-nNote", "app.kitnnote.notes", R.drawable.fam_kitnnote, "Kit-nNote"),
        FamilyApp("MemoCat", "com.memocat.app", R.drawable.fam_memocat, "Usy2"),
        FamilyApp("MemoClock", "app.memoclock", R.drawable.fam_memoclock, "MemoClock"),
        FamilyApp("Fold-Up", "app.foldup", R.drawable.fam_foldup, "Fold-Up"),
        FamilyApp("Patotube", "io.patotube.app", R.drawable.fam_patotube, "Patotube"),
        FamilyApp("RPSLS", "com.alex.rpsls", R.drawable.fam_rpsls, "RPSLS"),
        // TODO: Nyx's Android identifier, once known (from the installed APK).
        FamilyApp("Nyx", null, null, "nyx-releases"),
    )

    /** Apps still to build: shown as dashed tiles, they do nothing yet. */
    val upcoming = listOf("Téléphone", "SMS", "Contacts")

    val packages: List<String> = apps.mapNotNull { it.pkg }

    fun releasesUrl(app: FamilyApp) = "https://github.com/Alex-Lou/${app.repo}/releases/latest"

    const val NOTES = "app.kitnnote.notes"
    const val CLOCK = "app.memoclock"
    const val FILES = "app.foldup"
}
