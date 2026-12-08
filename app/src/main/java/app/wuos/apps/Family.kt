package app.wuos.apps

import androidx.annotation.DrawableRes
import app.wuos.R
import app.wuos.home.AppInfo

/**
 * One of our apps, in the "Applications" drawer. [pkg] is the Android
 * identifier; [icon] a copy of its icon, shown while it is not installed.
 * Its APKs are published on GitHub in [repo]: the newest release whose tag
 * starts with [tag] and that holds an asset matching [asset]. [tag] null:
 * no APK published yet (the tile then opens the repository). [iconUrl]:
 * for an app only the online list knows ([Catalog]), where its icon is.
 */
data class FamilyApp(
    val name: String,
    val pkg: String,
    @DrawableRes val icon: Int?,
    val repo: String,
    val tag: String? = "v",
    val asset: String = """\.apk$""",
    val iconUrl: String? = null,
    /** One line saying what it is (from the online list), for Wu Store. */
    val desc: String? = null,
    /** A small word beside its name in Wu Store (« En test »), and a line said on its page. */
    val badge: String? = null,
    val note: String? = null,
)

object Family {
    /** In the order of the drawer: the messenger and the social network first. */
    val apps = listOf(
        FamilyApp("MemoChat", "com.memocat.messenger", R.drawable.fam_memochat, "Usy2", tag = "messenger-v"),
        FamilyApp("MemoCat", "com.memocat.mobile", R.drawable.fam_memocat, "Usy2", tag = "memocat-v"),
        FamilyApp("Mojilab", "com.memocat.mojilab", R.drawable.fam_mojilab, "Usy2", tag = "mojilab-v"), // Ilya's; our server first (apps.memocat.fr/mojilab/latest.json)
        FamilyApp("Kit-nNote", "app.kitnnote.notes", R.drawable.fam_kitnnote, "Kit-nNote"),
        FamilyApp("MemoClock", "app.memoclock", R.drawable.fam_memoclock, "MemoClock"),
        FamilyApp("Fold-Up", "app.foldup", R.drawable.fam_foldup, "Fold-Up"),
        FamilyApp("Lumo", "app.lumo", R.drawable.fam_lumo, "MemoPlay"),
        FamilyApp("WuShell", "app.wushell", R.drawable.fam_wushell, "WuShell"),
        FamilyApp("Patotube", "io.patotube.app", R.drawable.fam_patotube, "Patotube"),
        FamilyApp("RPSLS", "com.alex.rpsls", R.drawable.fam_rpsls, "rpsls"),
        FamilyApp("Nyx", "io.nyx.browser", R.drawable.fam_nyx, "nyx-releases", asset = """^Nyx\.apk$"""), // its APKs are published there
        // Wu Store on its own (wustore/), for a phone without WuOS: our server first (apps.memocat.fr/wustore/latest.json).
        // TODO: pin its certificate in FamilyTrust.CERTS once its first signed build is out (until then, known by its name).
        FamilyApp("Wu Store", WUSTORE, R.drawable.ic_store, "WuOS", tag = "wustore-v", desc = "La boutique de nos applis, toute seule, pour un téléphone sans WuOS."),
    )

    /** WuOS's own apps shown among ours (same name and icon as in the other drawers): a tap opens them inside WuOS. */
    val own = listOf(PHONE to "Téléphone", MESSAGES to "Messages", CONTACTS to "Contacts", AGENDA to "Agenda", DASH to "Dash", REMOTE to "Télécommande", CALC to "Calculatrice", MAIL to "Mail", VOICE to "Dictaphone", GALLERY to "Galerie", CAMERA to "Appareil photo", PASSWORDS to "Mots de passe", STORE to "Wu Store")

    val packages: List<String> = apps.map { it.pkg }

    fun releasesUrl(app: FamilyApp) =
        "https://github.com/Alex-Lou/${app.repo}" + if (app.tag != null) "/releases" else ""

    /** Not an APK: WuOS's own dashboards shown as an app ("Dash": MemoCat, MemoChat, the phone, WuOS), opened inside WuOS. */
    const val DASH = "wuos.memodash"

    /** Not an APK: WuOS's own Contacts app, opened inside WuOS (the phone's contacts). */
    const val CONTACTS = "wuos.contacts"

    /** Not an APK: WuOS's own Agenda (the phone's calendars, and « WuOS », one on the phone only). */
    const val AGENDA = "wuos.agenda"

    /** Not an APK: WuOS's own phone app (calls, recents, favourites, keypad), opened inside WuOS. */
    const val PHONE = "wuos.phone"

    /** Not an APK: WuOS's own SMS app, opened inside WuOS. */
    const val MESSAGES = "wuos.messages"

    /** Not an APK: WuOS's own remote for the PC (through KDE Connect on the PC), opened inside WuOS. */
    const val REMOTE = "wuos.remote"

    /** Not an APK: WuOS's own calculator, opened inside WuOS. */
    const val CALC = "wuos.calc"

    /** Not an APK: WuMail, WuOS's own mail (our server, memocat.fr), opened inside WuOS. */
    const val MAIL = "wuos.mail"

    /** Not an APK: WuOS's own Dictaphone, opened inside WuOS. */
    const val VOICE = "wuos.voice"

    /** Not an APK: WuOS's own gallery (photos and videos of the phone), opened inside WuOS. */
    const val GALLERY = "wuos.gallery"

    /** Not an APK: « Appareil photo », WuOS's own camera (photos, videos, QR codes and document scans). */
    const val CAMERA = "wuos.camera"

    /** Not an APK: « Dessins », the drawings' cloud (Adobe, where Fresco keeps them), opened inside WuOS. */
    const val DRAWINGS = "wuos.drawings"

    /** Not an APK: « Mots de passe », WuOS's own password vault (on the phone only, fills in place of Google). */
    const val PASSWORDS = "wuos.passwords"

    /** Not an APK: « Wu Store », the store of our apps (install, update, go back to a previous build). */
    const val STORE = "wuos.store"

    /** WuOS's own screens shown as apps: nothing to uninstall. */
    val ownScreens = setOf(DASH, CONTACTS, AGENDA, REMOTE, PHONE, MESSAGES, CALC, MAIL, VOICE, GALLERY, CAMERA, DRAWINGS, PASSWORDS, STORE)

    /** Those screens as apps, with their names: in the home's app list, and found by the assistant's search. */
    val ownScreenApps = listOf(
        AppInfo(DASH, "Dash"), AppInfo(CONTACTS, "Contacts"), AppInfo(AGENDA, "Agenda"), AppInfo(REMOTE, "Télécommande"),
        AppInfo(PHONE, "Téléphone"), AppInfo(MESSAGES, "Messages"), AppInfo(CALC, "Calculatrice"), AppInfo(MAIL, "Mail"),
        AppInfo(VOICE, "Dictaphone"), AppInfo(GALLERY, "Galerie"), AppInfo(CAMERA, "Appareil photo"), AppInfo(DRAWINGS, "Dessins"), AppInfo(PASSWORDS, "Mots de passe"),
        AppInfo(STORE, "Wu Store"),
    )

    /** Wu Store on its own (wustore/). */
    const val WUSTORE = "app.wustore"

    const val MESSENGER = "com.memocat.messenger"
    const val SOCIAL = "com.memocat.mobile"
    const val NOTES = "app.kitnnote.notes"
    const val CLOCK = "app.memoclock"
    const val FILES = "app.foldup"
    const val BROWSER = "io.nyx.browser"
}
