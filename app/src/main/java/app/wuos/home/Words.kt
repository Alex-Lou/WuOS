package app.wuos.home

import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.MonthDay

/**
 * The word of the day on the home: warm, kind, encouraging, said to you.
 * It follows the time of day, the day of the week, the season and a few
 * dates of the year. It stays the same for a whole part of the day (no
 * flicker each time the home comes back), then changes. All written here:
 * no network.
 */
object Words {
    enum class Moment { NIGHT, MORNING, NOON, AFTERNOON, EVENING, LATE }

    fun momentOf(hour: Int): Moment = when (hour) {
        in 5..10 -> Moment.MORNING
        in 11..13 -> Moment.NOON
        in 14..17 -> Moment.AFTERNOON
        in 18..21 -> Moment.EVENING
        in 22..23 -> Moment.LATE
        else -> Moment.NIGHT
    }

    enum class Season { WINTER, SPRING, SUMMER, AUTUMN }

    /** Northern hemisphere, by the dates of the equinoxes and solstices (near enough). */
    fun seasonOf(day: MonthDay): Season = when {
        day < MonthDay.of(3, 20) -> Season.WINTER
        day < MonthDay.of(6, 21) -> Season.SPRING
        day < MonthDay.of(9, 22) -> Season.SUMMER
        day < MonthDay.of(12, 21) -> Season.AUTUMN
        else -> Season.WINTER
    }

    private val byMoment = mapOf(
        Moment.MORNING to listOf(
            "Bonjour toi ☀️ Une belle journée t'attend.",
            "Doucement, on se réveille. Tu as tout le temps.",
            "Un café, un sourire, et c'est parti.",
            "Aujourd'hui, tu vas assurer. Comme d'habitude.",
            "Bonjour ! Le monde est plus doux quand tu es réveillé·e.",
            "Respire un grand coup : c'est une nouvelle page.",
            "Petit matin, grand cœur. Belle journée à toi.",
            "Prends soin de toi ce matin, le reste suivra.",
        ),
        Moment.NOON to listOf(
            "C'est l'heure de te poser un peu. Bon appétit !",
            "La moitié de la journée est faite. Bravo toi.",
            "Une petite pause, tu l'as bien méritée.",
            "Mange bien, bois de l'eau, souris un peu 🌿",
            "Midi pile : tu t'en sors très bien.",
            "Un bon repas et ça repart.",
        ),
        Moment.AFTERNOON to listOf(
            "Courage, l'après-midi est à toi.",
            "Tu avances, même quand ça ne se voit pas.",
            "Un petit goûter ? Ça compte comme une victoire.",
            "Encore un peu, et la soirée sera douce.",
            "Tu fais de ton mieux, et c'est déjà beaucoup.",
            "Lève les yeux deux minutes : il y a du beau autour.",
            "Une chose à la fois, tranquillement.",
        ),
        Moment.EVENING to listOf(
            "Bonsoir toi. La journée est faite, sois fier·e.",
            "Pose tout, la soirée est à toi 🌙",
            "Quelque chose de doux ce soir ? Tu le mérites.",
            "Une bonne soirée commence par un grand soupir de soulagement.",
            "Ce que tu as fait aujourd'hui compte.",
            "Le soir tombe, tout va bien.",
            "Profite du calme, il est pour toi.",
        ),
        Moment.LATE to listOf(
            "Il se fait tard… ton lit t'appelle 💤",
            "Demain sera là bien assez tôt. Repose-toi.",
            "Tu as bien mérité une bonne nuit.",
            "Lâche le téléphone, câlin, dodo.",
            "Douce nuit à toi, à demain.",
        ),
        Moment.NIGHT to listOf(
            "Encore debout ? Prends soin de toi 🌙",
            "La nuit est calme. Tout peut attendre demain.",
            "Ferme les yeux, le monde tient tout seul jusqu'au matin.",
            "Chut… c'est l'heure des rêves.",
        ),
    )

    private val byDay = mapOf(
        DayOfWeek.MONDAY to listOf("Lundi, tout recommence : tu vas y arriver.", "Un lundi en douceur, promis."),
        DayOfWeek.WEDNESDAY to listOf("Mercredi, déjà la moitié de la semaine !"),
        DayOfWeek.FRIDAY to listOf("Vendredi ! Le week-end te fait coucou 👋", "C'est vendredi, tu as tenu toute la semaine. Bravo."),
        DayOfWeek.SATURDAY to listOf("Samedi : rien d'obligatoire, tout de permis.", "Grasse mat' autorisée, c'est samedi."),
        DayOfWeek.SUNDAY to listOf("Dimanche tout doux. Recharge tes batteries.", "Un dimanche lent, c'est un dimanche réussi."),
    )

    private val bySeason = mapOf(
        Season.WINTER to listOf("Il fait froid dehors, garde le cœur au chaud ❄️", "Plaid, boisson chaude, et ça ira très bien."),
        Season.SPRING to listOf("Ça sent le printemps, ça sent les beaux jours 🌸", "Tout refleurit, toi aussi."),
        Season.SUMMER to listOf("Un peu de soleil sur la peau, un peu de joie dedans ☀️", "C'est l'été, prends le temps de flâner."),
        Season.AUTUMN to listOf("Les feuilles tombent, la douceur reste 🍂", "Automne cosy : un thé et un bon moment."),
    )

    private val byDate = mapOf(
        MonthDay.of(1, 1) to "Bonne année ! Que celle-ci te ressemble : belle ✨",
        MonthDay.of(2, 14) to "Joyeuse Saint-Valentin ❤️",
        MonthDay.of(3, 20) to "Premier jour du printemps 🌸",
        MonthDay.of(6, 21) to "C'est l'été, et c'est la fête de la musique 🎶",
        MonthDay.of(10, 31) to "Joyeux Halloween 🎃",
        MonthDay.of(12, 24) to "Douce veillée de Noël à toi 🎄",
        MonthDay.of(12, 25) to "Joyeux Noël ! 🎁",
        MonthDay.of(12, 31) to "Dernier jour de l'année : merci d'avoir été là.",
    )

    /**
     * The word for [now]. A special date wins; otherwise one among the
     * words of the moment, of the day and of the season, chosen by the
     * date and the moment (the same all through that moment).
     */
    fun of(now: LocalDateTime): String {
        val date = now.toLocalDate()
        byDate[MonthDay.from(date)]?.let { return it }
        val moment = momentOf(now.hour)
        // The day's and the season's words only by day (not in the middle of the night).
        val extra = if (moment == Moment.NIGHT || moment == Moment.LATE) emptyList()
        else byDay[date.dayOfWeek].orEmpty() + bySeason.getValue(seasonOf(MonthDay.from(date)))
        val pool = byMoment.getValue(moment) + extra
        val seed = date.toEpochDay() * 7 + moment.ordinal
        return pool[Math.floorMod(seed * 2654435761L, pool.size.toLong()).toInt()]
    }
}
