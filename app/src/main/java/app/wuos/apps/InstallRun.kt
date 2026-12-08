package app.wuos.apps

import app.wuos.control.ControlDevice
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One install of our apps outside the home's queue (the update card
 * [UpdateActivity], Wu Store): download, verification (the fingerprint and size
 * announced, then the family's signature [FamilyTrust]), and the hand-over to
 * Android. One at a time per app ([Installer.flights]); the download goes on
 * after a network error and checks the phone's room first ([Installer.fetch]). Each step is told to [InstallFlow] through [change], on [scope]'s
 * thread (the screen's). Android's answer comes later, through [Installer.onDone].
 */
object InstallRun {
    /**
     * Runs it for [pkg] from [release] into [file]. [onHandOff]: just before
     * Android gets the file. True once Android has it; false when it stopped
     * (why: in the flow).
     */
    suspend fun run(
        context: Context,
        scope: CoroutineScope,
        pkg: String,
        release: Release,
        file: File,
        change: ((InstallFlow) -> InstallFlow) -> Unit,
        onHandOff: () -> Unit = {},
        /** A last look at the checked file before Android gets it: a reason not to install, or null. */
        check: (File) -> String? = { null },
    ): Boolean {
        // The owner's Tower restricted this phone (only once it joined): nothing installed.
        if (!ControlDevice.installsAllowed(context)) {
            change { it.fail(ControlDevice.NO_INSTALL) }
            return false
        }
        // One install of an app at a time, whoever asks: the other one is told, never doubled.
        if (!Installer.flights.claim(pkg)) {
            change { it.fail("Une installation de cette appli est déjà en cours : patiente un instant.") }
            return false
        }
        var handed = false
        try {
            handed = steps(context, scope, pkg, release, file, change, onHandOff, check)
            return handed
        } finally {
            // Handed to Android: let go at its answer ([Installer.done]); otherwise now.
            if (!handed) Installer.flights.release(pkg)
        }
    }

    private suspend fun steps(
        context: Context,
        scope: CoroutineScope,
        pkg: String,
        release: Release,
        file: File,
        change: ((InstallFlow) -> InstallFlow) -> Unit,
        onHandOff: () -> Unit,
        check: (File) -> String?,
    ): Boolean {
        Installer.reasons.remove(pkg) // an old refusal's words, never this one's
        Installer.recover(context)
        val got = Installer.fetch(
            release.apkUrl, file, release.size,
            onBytes = { done, total -> scope.launch { change { it.downloaded(done, total, System.currentTimeMillis()) } } },
        )
        if (got is Installer.Fetch.NoSpace) {
            change { it.fail("Pas assez de place sur le téléphone : libère environ ${InstallFlow.bytes(got.needed)}, puis réessaie.") }
            return false
        }
        if (got != Installer.Fetch.Done) {
            change { it.fail("Téléchargement impossible : vérifie la connexion et réessaie.") }
            return false
        }
        change { it.verifying() }
        if (!withContext(Dispatchers.IO) { runCatching { Installer.matches(file, release.sha256, release.size) }.getOrDefault(false) }) {
            file.delete()
            change { it.checked(InstallFlow.Check.BAD, InstallFlow.Check.WAITING) }
            return false
        }
        val sha = if (release.sha256 != null) InstallFlow.Check.OK else InstallFlow.Check.NONE
        if (!withContext(Dispatchers.IO) { FamilyTrust.apkAllowed(context, pkg, file) }) {
            file.delete()
            change { it.checked(sha, InstallFlow.Check.BAD) }
            return false
        }
        change { it.checked(sha, if (pkg in FamilyTrust.CERTS) InstallFlow.Check.OK else InstallFlow.Check.NONE) }
        withContext(Dispatchers.IO) { runCatching { check(file) }.getOrNull() }?.let { why ->
            file.delete()
            change { it.fail(why) }
            return false
        }
        change { it.installing() }
        onHandOff()
        return runCatching { Installer.install(context, pkg, file) }
            .onFailure { change { f -> f.fail("Installation impossible : Android n'a pas pris le fichier.") } }
            .isSuccess
    }
}
