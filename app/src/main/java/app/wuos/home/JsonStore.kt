package app.wuos.home

import android.content.Context
import android.util.Log
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Saves one value as JSON in the app's private folder (layout.json, prefs.json). Nothing leaves the phone. */
class JsonStore<T>(context: Context, name: String, private val serializer: KSerializer<T>) {
    private val file = File(context.filesDir, name)

    /** The saved value, or null the first time (or if the file is unreadable). */
    fun load(): T? {
        if (!file.exists()) return null
        return try {
            json.decodeFromString(serializer, file.readText())
        } catch (e: Exception) {
            Log.w("WuOS", "${file.name} unreadable, starting afresh", e)
            null
        }
    }

    /** Writes to a temporary file first, so a crash mid-write never leaves half a file. */
    fun save(value: T) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, value))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private companion object {
        /** One for every store: making a Json is costly, and the keyboard opens one at each field. */
        val json = Json { ignoreUnknownKeys = true }
    }
}
