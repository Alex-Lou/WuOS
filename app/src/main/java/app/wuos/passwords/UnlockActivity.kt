package app.wuos.passwords

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.service.autofill.Dataset
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import app.wuos.R
import app.wuos.dash.Journal

/**
 * Android's fingerprint window (or the phone's code), then:
 *  - from the autofill service: the chosen login handed back to Android, which fills the form;
 *  - from WuOS's « Mots de passe »: just « unlocked » (RESULT_OK).
 * The Keystore itself then opens the passwords for 5 minutes ([Keychain]).
 * In the autofill process: nothing here can stop WuOS's home.
 */
class UnlockActivity : Activity() {
    private var cancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val keychain = Keychain(this)
        if (!keychain.deviceSecure()) { finishWith(RESULT_CANCELED, null); return }
        val already = runCatching { keychain.isUnlocked() }.getOrDefault(false)
        if (already) done() else ask()
    }

    private fun ask() {
        val login = intent.getStringExtra(EXTRA_LOGIN)
        val title = "Déverrouiller WuOS"
        val sub = if (login != null) "Remplir votre mot de passe" else "Ouvrir vos mots de passe"
        if (Build.VERSION.SDK_INT >= 29) {
            val prompt = BiometricPrompt.Builder(this).setTitle(title).setSubtitle(sub).apply {
                if (Build.VERSION.SDK_INT >= 30) setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                else @Suppress("DEPRECATION") setDeviceCredentialAllowed(true)
            }.build()
            cancel = CancellationSignal()
            prompt.authenticate(cancel!!, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done()
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = finishWith(RESULT_CANCELED, null)
            })
        } else {
            @Suppress("DEPRECATION")
            val confirm = getSystemService(KeyguardManager::class.java)?.createConfirmDeviceCredentialIntent(title, sub)
            if (confirm == null) finishWith(RESULT_CANCELED, null) else startActivityForResult(confirm, CONFIRM)
        }
    }

    @Deprecated("Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CONFIRM) if (resultCode == RESULT_OK) done() else finishWith(RESULT_CANCELED, null)
    }

    /** Unlocked: hand back the login (autofill) or just say so (WuOS). */
    private fun done() {
        val id = intent.getStringExtra(EXTRA_LOGIN) ?: return finishWith(RESULT_OK, null)
        try {
            val keychain = Keychain(this)
            val login = keychain.logins().firstOrNull { it.id == id } ?: return finishWith(RESULT_CANCELED, null)
            val plain = keychain.reveal(login)
            @Suppress("DEPRECATION")
            val userId = intent.getParcelableExtra<AutofillId>(EXTRA_USER)
            @Suppress("DEPRECATION")
            val passId = intent.getParcelableExtra<AutofillId>(EXTRA_PASS)
            val view = RemoteViews(packageName, R.layout.autofill_item).apply {
                setTextViewText(R.id.autofill_title, login.username.ifEmpty { login.title })
                setTextViewText(R.id.autofill_sub, "WuOS")
            }
            @Suppress("DEPRECATION")
            val ds = Dataset.Builder(view)
            userId?.let { ds.setValue(it, AutofillValue.forText(plain.username)) }
            passId?.let { ds.setValue(it, AutofillValue.forText(plain.password)) }
            finishWith(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, ds.build()))
        } catch (e: Exception) {
            runCatching { Journal.error(this, "Mots de passe", "Remplissage : " + e.javaClass.simpleName) }
            finishWith(RESULT_CANCELED, null)
        }
    }

    private fun finishWith(code: Int, data: Intent?) {
        setResult(code, data)
        finish()
    }

    override fun onDestroy() {
        // Also when turned: the new one asks again.
        cancel?.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_LOGIN = "app.wuos.passwords.LOGIN"
        const val EXTRA_USER = "app.wuos.passwords.USER"
        const val EXTRA_PASS = "app.wuos.passwords.PASS"
        private const val CONFIRM = 7
    }
}
