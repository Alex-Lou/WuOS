package app.wuos.keyboard

import android.content.Context

/** The emoji page: a chosen few hundred, by family as on Android, and the last ones used first (kept on the phone). */
object Emojis {
    /** The families, as Android shows them (their tab icons are in the keyboard's UI). */
    val families: List<Pair<String, List<String>>> = listOf(
        SMILEYS to "😀 😃 😄 😁 😆 😅 🤣 😂 🙂 🙃 😉 😊 😇 🥰 😍 🤩 😘 😗 ☺️ 😚 😙 🥲 😋 😛 😜 🤪 😝 🤗 🤭 🤫 🤔 🤐 🤨 😐 😑 😶 😏 😒 🙄 😬 😌 😔 😪 🤤 😴 😷 🤒 🤕 🥵 🥶 🥴 😵 🤯 🥳 😎 🤓 🧐 😕 😟 🙁 😮 😯 😲 😳 🥺 🥹 😦 😧 😨 😰 😥 😢 😭 😱 😖 😣 😞 😓 😩 😫 🥱 😤 😡 😠 🤬 😈 👿 💀 🤡 👻 👽 🤖 💩 😺 😸 😹 😻 😼 😽 🙀 😿 😾 " +
            "❤️ 🧡 💛 💚 💙 💜 🤎 🖤 🤍 🩷 🩵 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💟 💌 💋 💯 💢 💥 💫 💦 💨 💬 💭 💤",
        PEOPLE to "👋 🤚 🖐️ ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🫰 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 🫶 👐 🤲 🤝 🙏 💪 ✍️ 💅 " +
            "👀 👁️ 👅 👄 🦷 👂 👃 🧠 🦵 🦶 👣 " +
            "👶 🧒 👦 👧 🧑 👱 👨 👩 🧔 🧓 👴 👵 🧕 👮 👷 💂 🕵️ 👩‍⚕️ 👨‍⚕️ 👩‍🍳 👨‍🍳 👩‍🎓 👨‍🎓 👩‍💻 👨‍💻 👩‍🎨 👨‍🎨 👼 🎅 🤶 🦸 🦹 🧙 🧚 🧛 🧜 🧝 " +
            "🙇 🙋 🙆 🙅 🤷 🤦 💁 🙎 🙍 💆 💇 🚶 🏃 💃 🕺 👯 🧘 🛀 🛌 👭 👫 👬 💏 💑 👪 🗣️ 👤 👥",
        NATURE to "🐶 🐱 🐭 🐹 🐰 🦊 🐻 🐼 🐻‍❄️ 🐨 🐯 🦁 🐮 🐷 🐸 🐵 🙈 🙉 🙊 🐔 🐧 🐦 🐤 🐣 🐥 🦆 🦢 🦉 🦜 🦩 🕊️ 🦄 🐺 🦝 🐗 🦓 🦒 🐘 🦘 🐴 🐑 🐐 🦌 🐕 🐈 🐓 🐇 🐿️ 🦔 🦦 🦥 🐊 🐢 🐍 🦖 🦕 🐉 " +
            "🐝 🦋 🐌 🐞 🐜 🕷️ 🐙 🦀 🐚 🐠 🐟 🐡 🐬 🐳 🦈 🦭 🐾 " +
            "💐 🌸 🌷 🌹 🌺 🌻 🌼 🪷 🍀 🌿 🌱 🌾 🍄 🌵 🌲 🌳 🌴 🍁 🍂 " +
            "🌍 🌕 🌙 ⭐ 🌟 ✨ ☀️ 🌤️ ⛅ 🌧️ ⛈️ 🌩️ ❄️ ☃️ 🌈 🔥 💧 🌊",
        FOOD to "🍏 🍎 🍐 🍊 🍋 🍌 🍉 🍇 🍓 🫐 🍒 🍑 🥭 🍍 🥥 🥝 🍅 🥑 🍆 🥦 🥕 🌽 🌶️ 🥔 🧄 🧅 " +
            "🥐 🥖 🍞 🥨 🧀 🥚 🍳 🥞 🧇 🥓 🍗 🍖 🍔 🍟 🍕 🌭 🥪 🌮 🌯 🥙 🥗 🍝 🍜 🍲 🍛 🍣 🍱 🥟 🍤 🍚 🍙 " +
            "🍰 🎂 🧁 🥧 🍮 🍩 🍪 🍫 🍬 🍭 🍯 🍦 🍨 🍿 ☕ 🍵 🧃 🥤 🧋 🥛 🍼 🍺 🍻 🍷 🥂 🍾 🍹 🍸",
        TRAVEL to "🚗 🚕 🚙 🚌 🚎 🏎️ 🚓 🚑 🚒 🚐 🛻 🚚 🚜 🛵 🏍️ 🚲 🛴 🚂 🚆 🚇 🚊 ✈️ 🛫 🛬 🚁 🛶 ⛵ 🚤 🛳️ 🚀 🛸 ⛽ 🚦 🗺️ 🧭 " +
            "🏔️ ⛰️ 🌋 🏕️ 🏖️ 🏝️ 🏜️ 🏞️ 🏟️ 🏛️ 🏠 🏡 🏢 🏥 🏦 🏨 🏪 🏫 ⛪ 🕌 🕍 🏰 🏯 🗼 🗽 ⛲ 🎡 🎢 🎠 🌃 🏙️ 🌄 🌅 🌇 🌉",
        ACTIVITIES to "⚽ 🏀 🏈 ⚾ 🎾 🏐 🏉 🎱 🏓 🏸 🏒 ⛳ 🎣 🤿 🥊 🥋 ⛸️ 🎿 🛷 🏂 🏋️ 🤸 ⛹️ 🤺 🏇 🧗 🚴 🏊 🏄 🚣 " +
            "🏆 🥇 🥈 🥉 🏅 🎖️ 🎫 🎟️ 🎭 🎨 🎬 🎤 🎧 🎼 🎵 🎶 🎸 🎹 🥁 🎷 🎺 🎻 " +
            "🎮 🕹️ 🎲 ♟️ 🧩 🎯 🎳 🎰 🎉 🎊 🎁 🎈 🎄 🎃 🎆 🎇",
        OBJECTS to "📱 💻 🖥️ ⌨️ 🖱️ 🖨️ ⌚ 📷 📺 📻 🎙️ 🔋 🔌 💡 🔦 🕯️ " +
            "💸 💶 💰 🪙 💳 💎 🛒 🛍️ 📦 ✉️ 📝 📖 📚 📰 ✏️ 🖊️ 🖌️ 📅 📌 📎 ✂️ 📁 📊 📈 🗑️ " +
            "🔒 🔑 🔧 🔨 ⚙️ 🧲 🧰 💊 💉 🩹 🩺 🧴 🧼 🪥 🧽 🧺 🚪 🛏️ 🛋️ 🪑 🚽 🚿 🛁 🧸 🪴 🧳 ☂️ " +
            "👓 🕶️ 👔 👕 👖 👗 👙 👜 🎒 👟 👠 👢 👑 👒 🎩 🧢 💍 ⏰ ⏱️ ⌛ 🔔",
        SYMBOLS to "✅ ☑️ ✔️ ❌ ❓ ❗ ‼️ ⁉️ ⚠️ 🚫 ⛔ 🆗 🆕 🆓 🆒 🆘 🔝 🔜 🔙 " +
            "➡️ ⬅️ ⬆️ ⬇️ ↗️ ↘️ ↩️ ↪️ 🔄 🔁 🔀 ▶️ ⏸️ ⏹️ ⏭️ ⏮️ ➕ ➖ ✖️ ➗ ♾️ 〰️ ©️ ®️ ™️ " +
            "🔴 🟠 🟡 🟢 🔵 🟣 🟤 ⚫ ⚪ 🔺 🔻 🔸 🔹 🔶 🔷 ⭕ ♻️ ☮️ ☯️ ♥️ ♠️ ♣️ ♦️ " +
            "♈ ♉ ♊ ♋ ♌ ♍ ♎ ♏ ♐ ♑ ♒ ♓ #️⃣ *️⃣ 0️⃣ 1️⃣ 2️⃣ 3️⃣ 4️⃣ 5️⃣ 6️⃣ 7️⃣ 8️⃣ 9️⃣ 🔟",
        FLAGS to "🏳️ 🏴 🏁 🚩 🏳️‍🌈 🏳️‍⚧️ 🏴‍☠️ 🇫🇷 🇪🇸 🇧🇪 🇨🇭 🇱🇺 🇲🇨 🇨🇦 🇲🇽 🇦🇷 🇨🇴 🇨🇱 🇵🇪 🇻🇪 🇨🇺 🇺🇾 🇧🇴 🇪🇨 🇵🇹 🇮🇹 🇩🇪 🇬🇧 🇮🇪 🇳🇱 🇺🇸 🇧🇷 " +
            "🇲🇦 🇩🇿 🇹🇳 🇸🇳 🇨🇮 🇨🇲 🇯🇵 🇨🇳 🇰🇷 🇮🇳 🇺🇦 🇵🇱 🇬🇷 🇸🇪 🇳🇴 🇩🇰 🇫🇮 🇦🇹 🇦🇺 🇪🇺 🇺🇳",
    ).map { (name, list) -> name to list.split(" ").filter { it.isNotEmpty() } }

    const val RECENT = "Récents"
    const val SMILEYS = "Smileys et émotions"
    const val PEOPLE = "Personnes et mains"
    const val NATURE = "Animaux et nature"
    const val FOOD = "Nourriture et boissons"
    const val TRAVEL = "Voyages et lieux"
    const val ACTIVITIES = "Activités"
    const val OBJECTS = "Objets"
    const val SYMBOLS = "Symboles"
    const val FLAGS = "Drapeaux"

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
