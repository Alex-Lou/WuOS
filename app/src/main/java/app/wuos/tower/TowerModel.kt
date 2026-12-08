package app.wuos.tower

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What « Tour de contrôle » shows, kept while its screen is open: each app's
 * channels and builds (our server), the « à réparer » marks and the runs
 * (GitHub, with the token). Every action asks GitHub, then the screen follows
 * the run it started (see [refreshRuns]). Nothing here throws.
 */
class TowerModel(context: Context, private val scope: CoroutineScope) {
    private val context = context.applicationContext

    var hasToken by mutableStateOf(TowerToken.kept(this.context))
        private set
    var servers by mutableStateOf<Map<Tower.App, GitHub.Companion.Server?>>(emptyMap())
        private set
    var marks by mutableStateOf<List<Tower.Mark>>(emptyList())
        private set
    var runs by mutableStateOf<List<Tower.Run>>(emptyList())
        private set
    /** What went wrong last, in plain words; null when all is well. */
    var error by mutableStateOf<String?>(null)
    /** What was just asked (« Envoi demandé… »), until the next action. */
    var notice by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set

    private var token: String? = null

    /** GitHub with the kept token; null (and [hasToken] false) when there is none or it no longer opens. */
    private suspend fun github(): GitHub? {
        val t = token ?: withContext(Dispatchers.IO) { TowerToken.load(context) }
        token = t
        if (t == null) hasToken = false
        return t?.let(::GitHub)
    }

    fun marksOf(app: Tower.App, build: Int) = marks.filter { it.app == app && it.build == build }

    /** Everything again: our server (no token needed), then the marks and runs. */
    suspend fun refreshAll() {
        val read = Tower.App.entries.associateWith { GitHub.server(it) }
        servers = read
        if (read.values.all { it == null }) error = "Le serveur apps.memocat.fr ne répond pas. Vérifie la connexion."
        val gh = github() ?: return
        try {
            marks = gh.marks()
            runs = gh.runs()
            if (read.values.any { it != null }) error = null
        } catch (f: GitHub.Failure) {
            error = f.words
        }
    }

    /** The runs again. True when one that was running has finished since (then the rest is worth reading again). */
    suspend fun refreshRuns(): Boolean {
        val gh = github() ?: return false
        val before = runs.filter { !it.done }.map { it.id }.toSet()
        return try {
            val now = gh.runs()
            runs = now
            now.any { it.id in before && it.done }
        } catch (f: GitHub.Failure) {
            error = f.words
            false
        }
    }

    /** The pasted token: checked with GitHub, then kept encrypted. Said plainly when it can't be. */
    fun saveToken(pasted: String) = scope.launch {
        val clean = Tower.cleanToken(pasted)
        if (clean == null) { error = "Ce n'est pas un jeton GitHub (il commence par github_pat_)."; return@launch }
        if (!TowerToken.secure(context)) { error = "Il faut un verrouillage d'écran (code, schéma ou empreinte) pour garder le jeton chiffré."; return@launch }
        busy = true
        try {
            GitHub(clean).check()
            if (!withContext(Dispatchers.IO) { TowerToken.save(context, clean) }) {
                error = "Android n'a pas pu chiffrer le jeton. Réessaie."
                return@launch
            }
            token = clean
            hasToken = true
            error = null
            refreshAll()
        } catch (f: GitHub.Failure) {
            error = f.words
        } finally {
            busy = false
        }
    }

    fun forgetToken() {
        token = null
        hasToken = false
        marks = emptyList()
        runs = emptyList()
        notice = null
        scope.launch(Dispatchers.IO) { TowerToken.forget(context) }
    }

    /** One action on GitHub: [done] said once it is asked; the runs and marks read again. */
    fun act(done: String, block: suspend (GitHub) -> Unit) = scope.launch {
        if (busy) return@launch
        val gh = github() ?: return@launch
        busy = true
        notice = null
        try {
            block(gh)
            error = null
            notice = done
            refreshAll()
        } catch (f: GitHub.Failure) {
            error = f.words
        } finally {
            busy = false
        }
    }
}
