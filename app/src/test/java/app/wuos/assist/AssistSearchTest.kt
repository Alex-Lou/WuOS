package app.wuos.assist

import app.wuos.apps.Family
import app.wuos.home.AppInfo
import app.wuos.phone.Number
import app.wuos.phone.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistSearchTest {
    private val installed = listOf(
        AppInfo("org.cal", "Calendrier"),
        AppInfo("com.maps", "Maps"),
        AppInfo("fr.ecran", "Écran"),
        AppInfo("com.ex.mailer", "Gmail"),
    )

    @Test fun emptyFieldFindsNothing() {
        val all = AssistSearch.everyApp(installed)
        assertTrue(AssistSearch.apps(all, "  ").isEmpty())
        assertTrue(AssistSearch.contacts(listOf(Person(1, "Élodie", listOf(Number("0612345678")))), " ").isEmpty())
    }

    @Test fun wuosOwnAppsAreFoundWithTheInstalledOnesOnce() {
        val all = AssistSearch.everyApp(installed + AppInfo(Family.MAIL, "Mail"))
        assertEquals(1, all.count { it.pkg == Family.MAIL })
        // « Mail » starts with it, « Gmail » only holds it: Mail first.
        assertEquals(listOf(Family.MAIL, "com.ex.mailer"), AssistSearch.apps(all, "mail").map { it.pkg })
        // The home's folding: no accents, no capitals.
        assertEquals(listOf("fr.ecran"), AssistSearch.apps(all, "ECRAN").map { it.pkg })
        assertTrue(AssistSearch.apps(all, "cal").map { it.pkg }.containsAll(listOf(Family.CALC, "org.cal")))
    }

    @Test fun appsAreCapped() {
        val many = (1..20).map { AppInfo("p$it", "Appli $it") }
        assertEquals(3, AssistSearch.apps(many, "appli", max = 3).size)
        assertEquals(AssistSearch.MAX_APPS, AssistSearch.apps(many, "appli").size)
    }

    @Test fun contactsStartingWithItComeFirst() {
        val people = listOf(
            Person(1, "Anne-Marie Dupont", listOf(Number("0611111111"))),
            Person(2, "Marie Curie", listOf(Number("0622222222"))),
            Person(3, "Rosemarie", listOf(Number("0633333333"))),
            Person(4, "Paul", listOf(Number("0644444444"))),
        )
        assertEquals(listOf(2L, 1L, 3L), AssistSearch.contacts(people, "marie").map { it.id })
        assertEquals(listOf(2L), AssistSearch.contacts(people, "CURIE").map { it.id })
        // Digits: by number.
        assertEquals(listOf(4L), AssistSearch.contacts(people, "0644").map { it.id })
        assertEquals(1, AssistSearch.contacts(people, "marie", max = 1).size)
    }

    @Test fun accentsAsideForContacts() {
        val people = listOf(Person(1, "Élodie", listOf(Number("0612345678"))))
        assertEquals(listOf(1L), AssistSearch.contacts(people, "elo").map { it.id })
    }

    @Test fun eachAppOpensItsOwnWay() {
        assertEquals(AssistSearch.Opening.OWN_WINDOW, AssistSearch.opening(Family.MAIL))
        assertEquals(AssistSearch.Opening.IN_HOME, AssistSearch.opening(Family.PHONE))
        assertEquals(AssistSearch.Opening.IN_HOME, AssistSearch.opening(Family.CONTACTS))
        assertEquals(AssistSearch.Opening.INSTALLED, AssistSearch.opening("com.maps"))
    }
}
