package app.wuos.tower

import app.wuos.update.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * What « Tour de contrôle » asks over the network: GitHub (with the owner's
 * token: start workflows, read their runs, open and close issues) and our
 * server's channel files (public, no token). Every failure is a [Failure]
 * whose words come from [Tower.explain]; nothing here ever throws anything else.
 */
class GitHub(private val token: String) {
    /** [code]: GitHub's HTTP answer; null when it could not be reached. */
    class Failure(val code: Int?) : Exception("GitHub $code") {
        val words get() = Tower.explain(code)
    }

    private val api = "https://api.github.com/repos/${Tower.REPO}"

    /** Is the token one GitHub knows, and does it see the repository? Throws [Failure] otherwise. */
    suspend fun check() { call("GET", "") }

    suspend fun runs(): List<Tower.Run> = Tower.runs(call("GET", "/actions/runs?per_page=20"))

    /** How long [workflow]'s last successful runs took (millis), for « encore ~12 min ». */
    suspend fun durations(workflow: String): List<Long> =
        Tower.runs(call("GET", "/actions/workflows/$workflow/runs?status=success&per_page=10")).map { it.updatedAt - it.startedAt }.filter { it > 0 }

    /** The step a run is at now (its first job's step in progress), or null. */
    suspend fun stepOf(runId: Long): String? = Progress.currentStep(call("GET", "/actions/runs/$runId/jobs"))

    suspend fun marks(): List<Tower.Mark> = Tower.marks(call("GET", "/issues?state=open&labels=${Tower.BAD}&per_page=100"))

    /** Starts [workflow] (its file name) on main with [inputs]. */
    suspend fun dispatch(workflow: String, inputs: Map<String, String> = emptyMap()) {
        val body = buildJsonObject {
            put("ref", Tower.BRANCH)
            if (inputs.isNotEmpty()) put("inputs", JsonObject(inputs.mapValues { JsonPrimitive(it.value) }))
        }
        call("POST", "/actions/workflows/$workflow/dispatches", body)
    }

    /** « Signaler »: the labels made if missing, then the issue. */
    suspend fun report(app: Tower.App, build: Int, version: String?, areas: Collection<String>, note: String) {
        val labels = Tower.issueLabels(app, build, areas)
        for (name in labels) {
            // 422: it exists already. Anything else wrong shows when the issue is made.
            runCatching { call("POST", "/labels", buildJsonObject { put("name", name); put("color", if (name == Tower.BAD) "d73a4a" else "c5def5") }) }
        }
        call("POST", "/issues", buildJsonObject {
            put("title", Tower.issueTitle(app, build, areas))
            put("body", Tower.issueBody(app, build, version, note))
            put("labels", JsonArray(labels.map(::JsonPrimitive)))
        })
    }

    /** « Marquer réparé »: the issue closed. */
    suspend fun close(number: Int) {
        call("PATCH", "/issues/$number", buildJsonObject { put("state", "closed"); put("state_reason", "completed") })
    }

    private suspend fun call(method: String, path: String, body: JsonObject? = null): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(api + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .method(method, body?.toString()?.toRequestBody(JSON))
            .build()
        val response = try { client.newCall(request).execute() } catch (e: IOException) { throw Failure(null) }
        response.use {
            val text = try { it.body?.string().orEmpty() } catch (e: IOException) { throw Failure(null) }
            if (!it.isSuccessful) throw Failure(it.code)
            text
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

        /** What one app's channels hold on our server now. */
        data class Server(val family: Channel.Info?, val test: Channel.Info?, val builds: List<Channel.Info>, val controlled: Boolean = false)

        /** [app]'s channels and kept builds on our server; null when it does not answer at all. */
        suspend fun server(app: Tower.App): Server? = withContext(Dispatchers.IO) {
            val base = "https://apps.memocat.fr/${app.key}/"
            fun read(file: String): String? = runCatching {
                client.newCall(Request.Builder().url(base + file).header("Cache-Control", "no-cache").build()).execute().use {
                    if (it.isSuccessful) it.body?.string() else if (it.code == 404) "" else null
                }
            }.getOrNull()
            val family = read(Channel.FAMILLE) ?: return@withContext null
            val test = read(Channel.TEST).orEmpty()
            val index = read(Channel.INDEX).orEmpty()
            val builds = Channel.parseList(index)
            // WuLink's latest.json is the PCs' signed file (no APK in it): its build, as recorded.
            val fam = Channel.parse(family) ?: Tower.buildOf(family)?.let { b -> builds.firstOrNull { it.build == b } }
            val controlled = app.always || !read("channels/controlled").isNullOrEmpty()
            Server(fam, Channel.parse(test), builds, controlled)
        }
    }
}
