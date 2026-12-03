package app.wuos.home

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.Json
import java.io.File

/** Saves the layout in the app's private folder, as JSON. Nothing leaves the phone. */
class LayoutStore(context: Context) {
    private val file = File(context.filesDir, "layout.json")
    private val json = Json { ignoreUnknownKeys = true }

    /** The saved layout, or null the first time (or if the file is unreadable). */
    fun load(): Layout? {
        if (!file.exists()) return null
        return try {
            json.decodeFromString(Layout.serializer(), file.readText())
        } catch (e: Exception) {
            Log.w("WuOS", "layout.json unreadable, starting afresh", e)
            null
        }
    }

    /** Writes to a temporary file first, so a crash mid-write never leaves half a layout. */
    fun save(layout: Layout) {
        val tmp = File(file.parentFile, "layout.json.tmp")
        tmp.writeText(json.encodeToString(Layout.serializer(), layout))
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}
