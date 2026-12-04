package app.wuos.apps

/**
 * Android's permissions said in plain words, grouped as a person thinks of
 * them (« Caméra », « Position »…). Only those Android asks the person
 * about; the technical ones (internet, vibrate…) are left out. Plain
 * Kotlin, tested (PermissionsTest).
 */
object Permissions {
    /** One group, and whether the app may use it now. */
    data class Group(val label: String, val granted: Boolean)

    private const val A = "android.permission."

    private val groups: Map<String, String> = buildMap {
        put("${A}CAMERA", "Caméra")
        put("${A}RECORD_AUDIO", "Micro")
        listOf("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION").forEach { put(A + it, "Position") }
        listOf("READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS").forEach { put(A + it, "Contacts") }
        listOf("READ_CALENDAR", "WRITE_CALENDAR").forEach { put(A + it, "Agenda") }
        listOf("SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH").forEach { put(A + it, "SMS") }
        listOf("READ_PHONE_STATE", "READ_PHONE_NUMBERS", "CALL_PHONE", "ANSWER_PHONE_CALLS", "ADD_VOICEMAIL", "USE_SIP").forEach { put(A + it, "Téléphone") }
        listOf("READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS").forEach { put(A + it, "Journal d'appels") }
        listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_VISUAL_USER_SELECTED").forEach { put(A + it, "Photos et vidéos") }
        put("${A}READ_MEDIA_AUDIO", "Musique et sons")
        put("${A}POST_NOTIFICATIONS", "Notifications")
        listOf("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES", "UWB_RANGING").forEach { put(A + it, "Appareils à proximité") }
        put("${A}ACTIVITY_RECOGNITION", "Activité physique")
        listOf("BODY_SENSORS", "BODY_SENSORS_BACKGROUND").forEach { put(A + it, "Capteurs corporels") }
    }

    /**
     * The groups asked by the app ([asked]: its permissions, [granted]: for
     * each, given or not), each once: given if one of its permissions is.
     * Given first, then by name.
     */
    fun of(asked: List<String>, granted: List<Boolean>): List<Group> {
        val byLabel = LinkedHashMap<String, Boolean>()
        asked.forEachIndexed { i, p ->
            val label = groups[p] ?: return@forEachIndexed
            byLabel[label] = (byLabel[label] ?: false) || granted.getOrElse(i) { false }
        }
        return byLabel.map { Group(it.key, it.value) }.sortedWith(compareBy({ !it.granted }, { it.label }))
    }
}
