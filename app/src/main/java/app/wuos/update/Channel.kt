package app.wuos.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.OffsetDateTime

/**
 * Our server's channel files, in plain Kotlin (tested), read by WuOS and by
 * WuPad (shared with it at build time). Only CI writes them
 * (.github/scripts/apps-server.sh):
 *  - « famille »: the app's latest.json, what Anya's WuPad reads; it only
 *    changes when the owner sends a build (promote.yml);
 *  - « test »: channels/test.json, the newest build, for the owner's phones.
 * A channel file is a build's file ({ version, build, apk, sha256, size, date,
 * commit, notes, rollbackOf? }) plus, optionally, notBefore (not offered before
 * then) and mode (« silencieux » or « notifié »). builds/index.json is a list of
 * build files.
 */
object Channel {
    const val FAMILLE = "latest.json"
    const val TEST = "channels/test.json"
    const val INDEX = "builds/index.json"

    /** How a phone gets a build: as before (a notification, a touch), or quietly. */
    enum class Mode { NOTIFIED, SILENT }

    data class Info(
        val build: Int,
        val version: String?,
        /** The APK's file name, in the app's folder (never a path). */
        val apk: String,
        val sha256: String,
        val size: Long,
        val date: String? = null,
        val commit: String? = null,
        /** What the build brings: its commit's title. */
        val notes: String? = null,
        /** Epoch millis before which phones neither offer nor install it; null: at once. */
        val notBefore: Long? = null,
        val mode: Mode = Mode.NOTIFIED,
        /** A rollback: the build it brings back. */
        val rollbackOf: Int? = null,
        /** « Tour de contrôle »: the build's short plain name (the owner's once renamed), and what it brings. */
        val title: String? = null,
        val changes: List<String> = emptyList(),
    )

    private val json = Json { ignoreUnknownKeys = true }
    /** An APK (WuLink's builds, read by « Tour de contrôle » only: its .exe). */
    private val APK = Regex("^[A-Za-z0-9._-]+\\.(apk|exe)$")
    private val SHA = Regex("^[0-9a-f]{64}$")

    /** A channel or build file, or null when it isn't one (an APK that could not be checked is never taken). */
    fun parse(text: String): Info? = runCatching { of(json.parseToJsonElement(text).jsonObject) }.getOrNull()

    /** builds/index.json: the builds it holds, newest first; the broken lines left out. Empty when unreadable. */
    fun parseList(text: String): List<Info> =
        runCatching { (json.parseToJsonElement(text) as JsonArray).mapNotNull { (it as? JsonObject)?.let(::of) } }
            .getOrDefault(emptyList()).sortedByDescending { it.build }

    private fun of(o: JsonObject): Info? {
        fun text(key: String) = runCatching { o[key]?.jsonPrimitive?.contentOrNull }.getOrNull()?.takeIf { it.isNotBlank() }
        val build = text("build")?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val apk = text("apk")?.takeIf { APK.matches(it) && ".." !in it } ?: return null
        val sha = text("sha256")?.lowercase()?.takeIf { SHA.matches(it) } ?: return null
        val size = text("size")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return Info(
            build = build, version = text("version"), apk = apk, sha256 = sha, size = size,
            date = text("date"), commit = text("commit"), notes = text("notes"),
            notBefore = time(text("notBefore")), mode = modeOf(text("mode")),
            rollbackOf = text("rollbackOf")?.toIntOrNull(),
            title = text("title"),
            changes = runCatching { (o["changes"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank) } }.getOrDefault(emptyList()),
        )
    }

    /** « silencieux » (any case, with or without accents) is quiet; anything else is as before. */
    fun modeOf(word: String?): Mode =
        if (word?.trim()?.lowercase() == "silencieux") Mode.SILENT else Mode.NOTIFIED

    /** An ISO time (« 2026-12-08T20:00:00Z » or with an offset) in epoch millis; null when it is not one. */
    fun time(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
    }

    /** May [info] be offered (or installed) at [now]? */
    fun isDue(info: Info, now: Long): Boolean = info.notBefore == null || now >= info.notBefore
}
