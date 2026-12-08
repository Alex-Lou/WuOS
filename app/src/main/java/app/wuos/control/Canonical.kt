package app.wuos.control

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The canonical form of the emergency control file (docs/controle-urgence.md):
 * keys sorted, no spaces (« , » and « : »), UTF-8, with only integers, strings,
 * booleans, arrays and objects. Byte for byte what CI writes
 * (control_validate.py: json.dumps sort_keys, ensure_ascii=False) and the PC.
 * Pure Kotlin, tested.
 */
object Canonical {
    /** Not a document of the allowed kinds; [message] says why. */
    class Refused(message: String) : Exception(message)

    private val json = Json

    /** The JSON text as an object of the allowed kinds; [Refused] otherwise. */
    fun parse(text: String): JsonObject {
        val element = try { json.parseToJsonElement(text) } catch (e: Exception) { throw Refused("pas du JSON") }
        check(element)
        return element as? JsonObject ?: throw Refused("le document n'est pas un objet")
    }

    /** Throws [Refused] on anything but integers, strings, booleans, arrays and objects. */
    fun check(element: JsonElement) {
        when (element) {
            is JsonNull -> throw Refused("null n'est pas permis")
            is JsonObject -> element.values.forEach(::check)
            is JsonArray -> element.forEach(::check)
            is JsonPrimitive -> when {
                element.isString -> if (hasLoneSurrogate(element.content)) throw Refused("caractère cassé")
                element.content == "true" || element.content == "false" -> {}
                isInteger(element.content) -> {}
                else -> throw Refused("nombre « ${element.content} » pas entier")
            }
        }
    }

    /** « -12 », « 0 », « 7 »; not « 1.0 », « 1e3 », « 01 » nor « -0 » (Python would write them otherwise). */
    fun isInteger(text: String): Boolean = Regex("-?(0|[1-9][0-9]*)").matches(text) && text != "-0"

    /** The canonical text of [element]. */
    fun text(element: JsonElement): String = StringBuilder().also { write(element, it) }.toString()

    fun bytes(element: JsonElement): ByteArray = text(element).toByteArray(Charsets.UTF_8)

    private fun write(element: JsonElement, out: StringBuilder) {
        when (element) {
            is JsonObject -> {
                out.append('{')
                element.keys.sortedWith(::byCodePoint).forEachIndexed { i, key ->
                    if (i > 0) out.append(',')
                    string(key, out)
                    out.append(':')
                    write(element.getValue(key), out)
                }
                out.append('}')
            }
            is JsonArray -> {
                out.append('[')
                element.forEachIndexed { i, e -> if (i > 0) out.append(','); write(e, out) }
                out.append(']')
            }
            is JsonNull -> throw Refused("null n'est pas permis")
            is JsonPrimitive -> if (element.isString) string(element.content, out) else out.append(element.content)
        }
    }

    /** As Python's json.dumps(ensure_ascii=False): only « " », « \ » and the control characters escaped. */
    private fun string(s: String, out: StringBuilder) {
        out.append('"')
        for (c in s) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> if (c < ' ') out.append("\\u").append(String.format("%04x", c.code)) else out.append(c)
            }
        }
        out.append('"')
    }

    /** Python sorts keys by code point (Kotlin's compareTo sorts by UTF-16 unit: they differ past U+FFFF). */
    private fun byCodePoint(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val x = a.codePointAt(i)
            val y = b.codePointAt(j)
            if (x != y) return x.compareTo(y)
            i += Character.charCount(x)
            j += Character.charCount(y)
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private fun hasLoneSurrogate(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= s.length || !Character.isLowSurrogate(s[i + 1])) return true
                i += 2
                continue
            }
            if (Character.isLowSurrogate(c)) return true
            i++
        }
        return false
    }
}
