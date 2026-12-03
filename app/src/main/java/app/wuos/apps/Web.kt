package app.wuos.apps

import android.content.Context
import android.content.Intent
import android.net.Uri

/** "Chercher sur le web": DuckDuckGo (no account, no tracking), in Nyx if it is there, else the phone's browser. */
object Web {
    fun search(context: Context, query: String): Boolean {
        val url = Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(query.trim()))
        val inNyx = Intent(Intent.ACTION_VIEW, url).setPackage(Family.BROWSER)
        return Installed.start(context, inNyx) || Installed.start(context, Intent(Intent.ACTION_VIEW, url))
    }
}
