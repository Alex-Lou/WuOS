package app.wuos.apps

import androidx.annotation.DrawableRes
import app.wuos.R

/**
 * WuOS's own apps that open in a window of their own ([app.wuos.OwnAppActivity]),
 * not inside the home: each is then its own entry in Android's recent apps (the
 * square button), with its name and icon. [id] names it in its window's address
 * (wuos://app/mail), [pkg] is its tile's in the drawers ([Family]), [label] and
 * [icon] what the recent apps show (the same as its tile).
 *
 * Réglages ([SETTINGS]) is one too: it has no tile ([pkg] null), the home's
 * gear and the panel's open it. It shares the home's
 * model ([app.wuos.ui.WuModel.shared]), as both change the same settings.
 *
 * Téléphone, Messages, Contacts, Mots de passe and Dash still open inside the
 * home (they share its state); each can move here later with an entry of its own.
 */
enum class OwnApp(val id: String, val pkg: String?, val label: String, @DrawableRes val icon: Int) {
    MAIL("mail", Family.MAIL, "Mail", R.drawable.ic_mail),
    AGENDA("agenda", Family.AGENDA, "Agenda", R.drawable.ic_agenda),
    CALC("calc", Family.CALC, "Calculatrice", R.drawable.ic_calc),
    VOICE("voice", Family.VOICE, "Dictaphone", R.drawable.ic_voice),
    GALLERY("gallery", Family.GALLERY, "Galerie", R.drawable.ic_gallery),
    CAMERA("camera", Family.CAMERA, "Appareil photo", R.drawable.ic_camera),
    DRAWINGS("drawings", Family.DRAWINGS, "Dessins", R.drawable.ic_drawings),
    REMOTE("remote", Family.REMOTE, "Télécommande", R.drawable.ic_remote),
    STORE("store", Family.STORE, "Wu Store", R.drawable.ic_store),
    SETTINGS("settings", null, "Réglages", R.drawable.ic_settings);

    /** Its window's address: Android keeps one window per address, and brings it back when opened again. */
    val uri: String get() = PREFIX + id

    companion object {
        const val PREFIX = "wuos://app/"

        /** The one whose tile is [pkg], or null (an installed app, or a screen still inside the home). */
        fun ofPkg(pkg: String?): OwnApp? = if (pkg == null) null else entries.firstOrNull { it.pkg == pkg }

        /** The one a window's address names, or null (anything else: that window just closes). */
        fun ofUri(uri: String?): OwnApp? {
            if (uri == null || !uri.startsWith(PREFIX)) return null
            val id = uri.removePrefix(PREFIX).substringBefore('?').substringBefore('#').trimEnd('/')
            return entries.firstOrNull { it.id == id }
        }
    }
}
