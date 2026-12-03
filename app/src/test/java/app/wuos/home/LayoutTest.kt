package app.wuos.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private val ours = listOf("app.kitnnote.notes", "com.memocat.app")
    private val installed = listOf(
        AppInfo("app.kitnnote.notes", "Kit-nNote", Category.PRODUCTIVITY),
        AppInfo("com.memocat.app", "MemoCat", Category.SOCIAL),
        AppInfo("com.google.android.dialer", "Téléphone"),
        AppInfo("com.whatsapp", "WhatsApp", Category.SOCIAL),
        AppInfo("fr.creditagricole.androidapp", "Ma Banque"),
        AppInfo("com.spotify.music", "Spotify", Category.AUDIO),
        AppInfo("com.supercell.clash", "Clash", Category.GAME),
        AppInfo("org.example.thing", "Truc"),
    )

    @Test fun seedSortsAppsIntoSuggestedDrawers() {
        val layout = seedLayout(installed, ours)
        val byName = layout.drawers.associate { it.name to it.apps }
        assertEquals(listOf("com.google.android.dialer", "com.whatsapp"), byName["Appels & messages"])
        assertEquals(listOf("fr.creditagricole.androidapp"), byName["Argent"])
        assertEquals(listOf("com.spotify.music"), byName["Photo & musique"])
        assertEquals(listOf("com.supercell.clash"), byName["Jeux"])
    }

    @Test fun seedKeepsOurAppsOutOfDrawersAndSkipsEmptySuggestions() {
        val layout = seedLayout(installed, ours)
        assertTrue(layout.drawers.none { d -> d.apps.any { it in ours } })
        assertTrue(layout.drawers.none { it.apps.isEmpty() })
        assertTrue(layout.drawers.none { it.name == "Infos & cartes" })
    }

    @Test fun seedDockStartsWithOurInstalledApps() {
        val layout = seedLayout(installed, ours + "app.foldup")
        assertEquals(ours, layout.dock)
    }

    @Test fun shortWordsMatchWholePartsOnly() {
        val apps = listOf(AppInfo("com.google.android.gm", "Gmail"), AppInfo("com.gmx.thing", "Autre"))
        val layout = seedLayout(apps, emptyList())
        assertEquals(listOf("com.google.android.gm"), layout.drawers.single().apps)
    }

    @Test fun restHoldsUnplacedAppsByName() {
        val layout = seedLayout(installed, ours)
        assertEquals(listOf("Truc"), rest(layout, installed, ours).map { it.label })
        val newApp = AppInfo("net.newapp", "Appli neuve")
        assertEquals(listOf("Appli neuve", "Truc"), rest(layout, installed + newApp, ours).map { it.label })
    }

    @Test fun shelvesHideUninstalledAppsAndSortByName() {
        val layout = Layout(listOf(Drawer("d0", "Mix", 0, listOf("b", "gone", "a"))))
        val apps = listOf(AppInfo("a", "Zèbre"), AppInfo("b", "Écran"))
        assertEquals(listOf("Écran", "Zèbre"), shelves(layout, apps).single().apps.map { it.label })
    }

    @Test fun moveAppTakesItOutOfItsOldDrawer() {
        val layout = Layout(listOf(Drawer("d0", "A", 0, listOf("x")), Drawer("d1", "B", 0)))
        val moved = moveApp(layout, "x", "d1")
        assertEquals(emptyList<String>(), moved.drawers[0].apps)
        assertEquals(listOf("x"), moved.drawers[1].apps)
        assertEquals("d1", drawerOf(moved, "x")?.id)
        assertNull(drawerOf(moveApp(moved, "x", null), "x"))
    }

    @Test fun drawersCanBeAddedEditedShiftedAndDeleted() {
        var layout = Layout(listOf(Drawer("d0", "A", 0), Drawer("d3", "B", 1)))
        layout = addDrawer(layout, "  Nouveau ", 2)
        assertEquals(Drawer("d4", "Nouveau", 2), layout.drawers.last())
        layout = editDrawer(layout, "d0", "Alpha", 5)
        assertEquals(Drawer("d0", "Alpha", 5), layout.drawers.first())
        layout = shiftDrawer(layout, "d4", -1)
        assertEquals(listOf("d0", "d4", "d3"), layout.drawers.map { it.id })
        assertSame(layout, shiftDrawer(layout, "d0", -1))
        layout = deleteDrawer(layout, "d4")
        assertEquals(listOf("d0", "d3"), layout.drawers.map { it.id })
    }

    @Test fun dockTogglesAndRefusesWhenFull() {
        var layout = Layout(dock = listOf("a", "b", "c"))
        layout = toggleDock(layout, "d")
        assertEquals(listOf("a", "b", "c", "d"), layout.dock)
        assertSame(layout, toggleDock(layout, "e"))
        assertEquals(listOf("a", "c", "d"), toggleDock(layout, "b").dock)
    }

    @Test fun searchIgnoresAccentsAndPutsPrefixMatchesFirst() {
        val apps = listOf(AppInfo("1", "Ma Banque"), AppInfo("2", "Banque Pop"), AppInfo("3", "Météo"))
        assertEquals(listOf("Banque Pop", "Ma Banque"), search(apps, "banq").map { it.label })
        assertEquals(listOf("Météo"), search(apps, "METEO").map { it.label })
        assertTrue(search(apps, "  ").isEmpty())
    }
}
