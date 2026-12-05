package app.wuos.phone

import kotlinx.serialization.Serializable

/**
 * What is chosen per conversation, kept on the phone (threads.json): the SIM
 * its messages go out with, and the conversations archived (with when: a new
 * message after that brings one back to the list). Tested (ThreadChoicesTest).
 */
@Serializable
data class ThreadChoices(
    /** The conversation's numbers ([who]) → the SIM's subscription id. */
    val sims: Map<String, Int> = emptyMap(),
    /** Thread id → when it was archived (ms). */
    val archived: Map<Long, Long> = emptyMap(),
) {
    fun isArchived(c: Conversation) = archived[c.threadId]?.let { c.at <= it } == true

    /** The list shown: the archived ones only, or all the others. */
    fun shown(list: List<Conversation>, archivedOnes: Boolean) = list.filter { isArchived(it) == archivedOnes }

    companion object {
        /** A conversation's numbers, the same whatever their order or how they are written. */
        fun who(numbers: List<String>) = numbers.map(PhoneText::key).sorted().joinToString(",")
    }
}
