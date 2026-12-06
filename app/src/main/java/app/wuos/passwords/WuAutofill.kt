package app.wuos.passwords

import android.app.PendingIntent
import android.content.Intent
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.widget.RemoteViews
import app.wuos.R
import app.wuos.dash.Journal

/**
 * WuOS as Android's password filler (in place of Google), once chosen in
 * Android's settings. In a process of its own (« :autofill »): if it fails,
 * only it stops, never WuOS's home.
 *
 * On a login form: the accounts kept for that app (or that page, in a
 * browser) are offered by name only; touching one asks for the fingerprint
 * ([UnlockActivity]) before anything is filled. After a sign-in Android
 * asks « Enregistrer dans WuOS ? ».
 */
class WuAutofill : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        val response = runCatching { respond(request) }
            .onFailure { runCatching { Journal.error(this, "Mots de passe", "Saisie : " + it.javaClass.simpleName) } }
            .getOrNull()
        callback.onSuccess(response)
    }

    private fun respond(request: FillRequest): FillResponse? {
        val form = Fields.parse(request.fillContexts.last().structure)
        if (form.pkg == packageName) return null
        val ids = listOfNotNull(form.user, form.pass)
        if (ids.isEmpty()) return null
        val keychain = Keychain(this)
        val found = if (keychain.deviceSecure()) runCatching { keychain.logins() }.getOrDefault(emptyList())
            .filter { Sites.matches(it.site, it.app, form.pkg, form.trustedDomain) }
            .take(MAX) else emptyList()

        val builder = FillResponse.Builder()
        found.forEachIndexed { i, login ->
            val view = row(login.username.ifEmpty { login.title }, "WuOS · touchez pour déverrouiller")
            val unlock = Intent(this, UnlockActivity::class.java)
                .putExtra(UnlockActivity.EXTRA_LOGIN, login.id)
                .putExtra(UnlockActivity.EXTRA_USER, form.user)
                .putExtra(UnlockActivity.EXTRA_PASS, form.pass)
            val sender = PendingIntent.getActivity(this, REQUEST + i, unlock, PendingIntent.FLAG_CANCEL_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender
            @Suppress("DEPRECATION")
            val ds = Dataset.Builder(view)
            ids.forEach { ds.setValue(it, null) }
            ds.setAuthentication(sender)
            builder.addDataset(ds.build())
        }
        // « Enregistrer dans WuOS ? » once a password was typed (only with a lock screen: else nothing can be kept).
        if (form.pass != null && keychain.deviceSecure()) {
            val type = SaveInfo.SAVE_DATA_TYPE_PASSWORD or (if (form.user != null) SaveInfo.SAVE_DATA_TYPE_USERNAME else 0)
            builder.setSaveInfo(SaveInfo.Builder(type, arrayOf<AutofillId>(form.pass)).apply { form.user?.let { setOptionalIds(arrayOf(it)) } }.build())
        }
        return if (found.isEmpty() && form.pass == null) null else builder.build()
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        try {
            // The name may have been typed on a page before the password's (two-step sign-ins).
            val forms = request.fillContexts.map { Fields.parse(it.structure) }
            val last = forms.last()
            val password = forms.lastOrNull { !it.passText.isNullOrEmpty() }?.passText
            val user = forms.lastOrNull { !it.userText.isNullOrBlank() }?.userText.orEmpty()
            if (password.isNullOrEmpty()) { callback.onSuccess(); return }
            val domain = last.trustedDomain
            val plain = if (domain != null) Plain(title = Sites.host(domain), site = domain, username = user, password = password)
            else Plain(title = label(last.pkg), app = last.pkg, username = user, password = password)
            Keychain(this).put(plain)
            callback.onSuccess()
        } catch (e: Exception) {
            runCatching { Journal.error(this, "Mots de passe", "Enregistrement : " + e.javaClass.simpleName) }
            callback.onFailure("WuOS n'a pas pu enregistrer ce mot de passe.")
        }
    }

    private fun label(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun row(title: String, sub: String) = RemoteViews(packageName, R.layout.autofill_item).apply {
        setTextViewText(R.id.autofill_title, title)
        setTextViewText(R.id.autofill_sub, sub)
    }

    private companion object {
        const val MAX = 5
        const val REQUEST = 4100
    }
}
