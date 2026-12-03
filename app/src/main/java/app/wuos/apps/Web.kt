package app.wuos.apps

import android.content.Context
import android.net.Uri

/** "Chercher sur le web": DuckDuckGo (no account, no tracking), in the phone's browser. */
object Web {
    fun search(context: Context, query: String) =
        Installed.openUrl(context, "https://duckduckgo.com/?q=" + Uri.encode(query.trim()))
}
