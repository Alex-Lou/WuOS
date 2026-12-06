package app.wuos.passwords

import android.app.assist.AssistStructure
import android.text.InputType
import android.view.View
import android.view.autofill.AutofillId

/** The login form Android shows WuOS: its two fields (either may be missing) and where it is. */
class Form(
    val pkg: String,
    val webDomain: String?,
    val user: AutofillId?,
    val pass: AutofillId?,
    val userText: String?,
    val passText: String?,
) {
    /** The page's address, only from a browser (see [Sites]). */
    val trustedDomain: String? get() = webDomain?.takeIf { pkg in Sites.browsers && it.isNotBlank() }
}

/** Finds the user name and password fields in what Android hands the autofill service. */
object Fields {
    private val passWords = listOf("password", "passwd", "motdepasse", "mot de passe", "mdp", "pwd")
    private val userWords = listOf("username", "user", "email", "e-mail", "mail", "login", "identifiant", "courriel", "account", "compte")

    /** Kind of one field from what it says of itself: "pass", "user" or null. Pure, for the tests. */
    fun kind(hints: List<String>, inputType: Int, htmlType: String?, words: List<String>): String? {
        val h = hints.map { it.lowercase() }
        if (h.any { "password" in it }) return "pass"
        if (h.any { it == "username" || it == "emailaddress" || it == "email" || it == View.AUTOFILL_HINT_USERNAME.lowercase() }) return "user"
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (cls == InputType.TYPE_CLASS_TEXT && variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)) return "pass"
        if (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) return "pass"
        when (htmlType?.lowercase()) {
            "password" -> return "pass"
            "email" -> return "user"
        }
        if (cls == InputType.TYPE_CLASS_TEXT && variation in setOf(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)) return "user"
        val w = words.joinToString(" ").lowercase().replace("_", "").replace("-", "")
        if (passWords.any { it.replace(" ", "") in w.replace(" ", "") }) return "pass"
        if (userWords.any { it.replace("-", "") in w }) return "user"
        return null
    }

    private class Field(val id: AutofillId, val kind: String?, val text: String?)

    fun parse(structure: AssistStructure): Form {
        val fields = mutableListOf<Field>()
        var domain: String? = null
        fun walk(n: AssistStructure.ViewNode) {
            n.webDomain?.takeIf { it.isNotBlank() }?.let { domain = it }
            val id = n.autofillId
            if (id != null && n.autofillType == View.AUTOFILL_TYPE_TEXT && n.visibility == View.VISIBLE) {
                val html = n.htmlInfo
                val htmlType = html?.attributes?.firstOrNull { it.first == "type" }?.second
                val input = html == null || html.tag.equals("input", true)
                if (input && htmlType?.lowercase() !in setOf("hidden", "submit", "button", "checkbox", "radio", "search")) {
                    val words = listOfNotNull(n.idEntry, n.hint, n.contentDescription?.toString()) +
                        (html?.attributes?.filter { it.first in setOf("name", "id", "autocomplete", "placeholder") }?.map { it.second } ?: emptyList())
                    val kind = kind(n.autofillHints?.toList() ?: emptyList(), n.inputType, htmlType, words)
                    fields.add(Field(id, kind, n.autofillValue?.takeIf { it.isText }?.textValue?.toString()))
                }
            }
            for (i in 0 until n.childCount) walk(n.getChildAt(i))
        }
        for (i in 0 until structure.windowNodeCount) walk(structure.getWindowNodeAt(i).rootViewNode)
        val pass = fields.firstOrNull { it.kind == "pass" }
        // The user name: one that says so, else the text field just before the password.
        val user = fields.firstOrNull { it.kind == "user" }
            ?: pass?.let { p -> fields.takeWhile { it !== p }.lastOrNull { it.kind == null } }
        return Form(structure.activityComponent.packageName, domain, user?.id, pass?.id, user?.text, pass?.text)
    }
}
