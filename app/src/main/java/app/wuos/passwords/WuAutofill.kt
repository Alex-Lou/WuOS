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
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * WuOS as Android's password filler (in place of Google), once chosen in
 * Android's settings. In a process of its own (« :autofill »): if it fails,
 * only it stops, never WuOS's home. Its work runs on a thread of its own and
 * waits at most 2 s for the vault: never an « application not responding ».
 *
 * On a login form: the accounts kept for that app (or that page, in a real
 * browser) are offered by name and site only; touching one asks for the
 * fingerprint ([UnlockActivity]) before anything is filled. After a sign-in
 * Android asks « Enregistrer dans WuOS ? ».
 */
class WuAutofill : AutofillService() {
    private lateinit var worker: ExecutorService

    override fun onCreate() {
        super.onCreate()
        worker = Executors.newSingleThreadExecutor()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onFillRequest(request: FillRequest, cancellationSignal: CancellationSignal, callback: FillCallback) {
        worker.execute {
            val response = try {
                respond(request)
            } catch (e: Exception) {
                runCatching { Journal.error(this, "Mots de passe", "Saisie : " + e.javaClass.simpleName) }
                null
            }
            if (!cancellationSignal.isCanceled) runCatching { callback.onSuccess(response) }
        }
    }

    private fun respond(request: FillRequest): FillResponse? {
        val form = Fields.parse(request.fillContexts.last().structure)
        if (form.pkg == packageName) return null
        val ids = listOfNotNull(form.user, form.pass)
        if (ids.isEmpty()) return null
        val keychain = Keychain(this)
        if (!keychain.deviceSecure()) return null
        val domain = Sites.trustedDomain(this, form)
        val found = runCatching { keychain.logins(WAIT_MS) }.getOrDefault(emptyList())
            .filter { Sites.matches(it.site, it.app, form.pkg, domain) }
            .take(MAX)
        // Where it went wrong, if it does: who asked, whether the page was believed, how many offered (never the site).
        runCatching {
            Journal.info(this, "Mots de passe", "Saisie : ${form.pkg} · " +
                (if (form.pkg in Sites.browsers) (if (domain != null) "page reconnue" else if (form.webDomain.isNullOrBlank()) "page sans adresse" else "page non crue") else "appli") +
                " · ${found.size} proposé(s)")
        }

        val builder = FillResponse.Builder()
        found.forEach { login ->
            val where = login.site.ifEmpty { "cette appli" }
            val view = row(login.username.ifEmpty { login.title }, "WuOS · $where · touchez pour déverrouiller")
            val unlock = Intent(this, UnlockActivity::class.java)
                .putExtra(UnlockActivity.EXTRA_LOGIN, login.id)
                .putExtra(UnlockActivity.EXTRA_USER, form.user)
                .putExtra(UnlockActivity.EXTRA_PASS, form.pass)
            // One request code per login and form: each row keeps its own, never another window's fields.
            val sender = PendingIntent.getActivity(this, listOf(login.id, form.user, form.pass).hashCode(), unlock, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender
            @Suppress("DEPRECATION")
            val ds = Dataset.Builder(view)
            ids.forEach { ds.setValue(it, null) }
            ds.setAuthentication(sender)
            builder.addDataset(ds.build())
        }
        // « Enregistrer dans WuOS ? » once a password was typed.
        if (form.pass != null) {
            val type = SaveInfo.SAVE_DATA_TYPE_PASSWORD or (if (form.user != null) SaveInfo.SAVE_DATA_TYPE_USERNAME else 0)
            builder.setSaveInfo(SaveInfo.Builder(type, arrayOf<AutofillId>(form.pass)).apply { form.user?.let { setOptionalIds(arrayOf(it)) } }.build())
        }
        return if (found.isEmpty() && form.pass == null) null else builder.build()
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        worker.execute {
            try {
                // The name may have been typed on a page before the password's (two-step sign-ins).
                val forms = request.fillContexts.map { Fields.parse(it.structure) }
                val last = forms.last()
                val password = forms.lastOrNull { !it.passText.isNullOrEmpty() }?.passText
                val user = forms.lastOrNull { !it.userText.isNullOrBlank() }?.userText.orEmpty()
                if (!password.isNullOrEmpty() && last.pkg != packageName) {
                    val domain = Sites.trustedDomain(this, last)
                    val plain = when {
                        domain != null -> Plain(title = Sites.host(domain), site = domain, username = user, password = password)
                        last.pkg in Sites.browsers -> null // a page whose address isn't believed: nothing kept under a wrong name
                        else -> Plain(title = label(last.pkg), app = last.pkg, username = user, password = password)
                    }
                    if (plain != null) Keychain(this).put(plain, waitMs = WAIT_MS)
                }
                runCatching { callback.onSuccess() }
            } catch (e: Exception) {
                runCatching { Journal.error(this, "Mots de passe", "Enregistrement : " + e.javaClass.simpleName) }
                runCatching { callback.onFailure("WuOS n'a pas pu enregistrer ce mot de passe : ajoutez-le dans Mots de passe.") }
            }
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
        const val WAIT_MS = 2_000L
    }
}
