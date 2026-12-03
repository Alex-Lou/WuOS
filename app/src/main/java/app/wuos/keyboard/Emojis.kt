package app.wuos.keyboard

import android.content.Context

/** The emoji page: a chosen few hundred, by family, and the last ones used first (kept on the phone). */
object Emojis {
    val families: List<Pair<String, List<String>>> = listOf(
        "Sourires" to "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 ☺️ 😚 😙 🥲 😋 😛 😜 🤪 😝 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 🤤 😴 😷 🤒 🤕 🥵 🥶 🥴 😵 🤯 🥳 😎 🤓 🧐 😕 😟 🙁 😮 😯 😲 😳 🥺 🥹 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 🤡 👻 👽 🤖 💩 😺 😸 😹 😻 😼 😽 🙀 😿 😾",
        "Cœurs" to "❤️ 🧡 💛 💚 💙 💜 🤎 🖤 🤍 🩷 🩵 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 💌 💋 🫶 😘 🥰 😍",
        "Mains" to "👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 💪 ✍️ 💅",
        "Animaux" to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐻‍❄️ 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🐣 🐥 🦆 🦢 🦉 🦄 🐝 🦋 🐌 🐞 🐢 🐍 🐙 🦀 🐠 🐟 🐬 🐳 🦭 🐘 🦒 🐴 🐑 🐐 🦌 🐕 🐈 🐓 🦔 🐾 🌸 🌷 🌹 🌻 🌼 🍀 🌿 🌵 🌳 🍁 🍂 🌙 ⭐ 🌟 ✨ ☀️ 🌤️ ⛅ 🌧️ ⛈️ ❄️ ☃️ 🌈 🔥 💧 🌊",
        "Manger" to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🥑 🥦 🥕 🌽 🥔 🥐 🥖 🧀 🥚 🍳 🥞 🧇 🥓 🍗 🍔 🍟 🍕 🌭 🥪 🌮 🌯 🥗 🍝 🍜 🍣 🍱 🍚 🍰 🎂 🧁 🍩 🍪 🍫 🍬 🍭 🍦 🍿 ☕ 🍵 🧃 🥤 🧋 🍺 🍷 🥂 🍾",
        "Activités" to "⚽ 🏀 🏈 🎾 🏐 🎱 🏓 🏸 🥊 🎮 🕹️ 🎲 🧩 🎯 🎳 🎤 🎧 🎸 🎹 🥁 🎨 🎬 📸 🏖️ 🏕️ ✈️ 🚗 🚲 🚆 🏠 🏡 🎉 🎊 🎁 🎈 🎄 🎃 🏆 🥇",
        "Objets" to "📱 💻 ⌚ 📷 🔋 💡 🕯️ 💸 💶 💳 🛒 🛍️ 📦 ✉️ 📝 📅 📌 📎 ✂️ 🔒 🔑 🛏️ 🛁 🧸 🪴 ⏰ ⌛ 🔔 💤 ✅ ❌ ❓ ❗ ⚠️ 💯 🆗 🔜 ➡️ ⬅️ ⬆️ ⬇️",
    ).map { (name, list) -> name to list.split(" ") }

    private const val MAX_RECENT = 24

    fun recent(context: Context): List<String> =
        store(context).getString("recent", "").orEmpty().split("\u0001").filter { it.isNotEmpty() }

    /** [emoji] goes first among the recent ones. */
    fun used(context: Context, emoji: String) {
        val next = (listOf(emoji) + recent(context).filter { it != emoji }).take(MAX_RECENT)
        store(context).edit().putString("recent", next.joinToString("\u0001")).apply()
    }

    private fun store(context: Context) = context.getSharedPreferences("keyboard", Context.MODE_PRIVATE)
}
