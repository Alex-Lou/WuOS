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
        AppInfo("com.google.android.gm", "Gmail", Category.SOCIAL),
        AppInfo("ch.protonmail.android", "Proton Mail"),
        AppInfo("com.bbva.bbvacontigo", "BBVA"),
        AppInfo("es.bancosantander.apps", "Santander"),
        AppInfo("com.revolut.revolut", "Revolut"),
        AppInfo("com.spotify.music", "Spotify", Category.AUDIO),
        AppInfo("com.supercell.clash", "Clash", Category.GAME),
        AppInfo("com.valvesoftware.android.steam.community", "Steam"),
        AppInfo("org.example.thing", "Truc"),
    )

    private fun seed() = placeNew(Layout(), installed, ours, 4)
    private fun Layout.named(name: String) = drawers.first { it.name == name }

    @Test fun firstRunSortsBanksMailsAndTheRest() {
        val layout = seed()
        assertEquals(listOf("com.google.android.dialer", "com.whatsapp"), layout.named("Appels & messages").apps)
        assertEquals(listOf("com.google.android.gm", "ch.protonmail.android"), layout.named("Mails").apps)
        assertEquals(listOf("com.bbva.bbvacontigo", "com.revolut.revolut", "es.bancosantander.apps"), layout.named("Argent").apps)
        assertEquals(listOf("com.spotify.music"), layout.named("Photo & musique").apps)
        assertEquals(listOf("com.supercell.clash", "com.valvesoftware.android.steam.community"), layout.named("Jeux").apps)
        assertEquals(listOf("Truc"), rest(layout, installed, ours).map { it.label })
    }

    @Test fun firstRunSkipsOurAppsAndEmptySuggestionsAndFillsTheDock() {
        val layout = seed()
        assertTrue(layout.drawers.none { d -> d.apps.any { it in ours } })
        assertTrue(layout.drawers.none { it.name == "Infos & cartes" })
        assertEquals(ours, layout.dock)
        assertEquals(installed.map { it.pkg }.toSet(), layout.seen)
    }

    @Test fun aNewAppLandsInItsDrawerEvenRenamedAndAMissingOneIsMade() {
        var layout = seed()
        val argent = layout.named("Argent")
        layout = editDrawer(layout, argent.id, "Banques", 2)
        val more = installed + AppInfo("es.caixabank.imagin", "imagin") + AppInfo("com.weather.app", "Météo")
        layout = placeNew(layout, more, ours, 4)
        assertEquals("es.caixabank.imagin", layout.named("Banques").apps.last())
        assertEquals(listOf("com.weather.app"), layout.named("Infos & cartes").apps)
    }

    @Test fun anAppYouMovedIsNeverSortedAgain() {
        var layout = seed()
        layout = moveApp(layout, "com.revolut.revolut", null)
        layout = placeNew(layout, installed, ours, 4)
        assertNull(drawerOf(layout, "com.revolut.revolut"))
        assertEquals(listOf("Revolut", "Truc"), rest(layout, installed, ours).map { it.label })
    }

    @Test fun anOlderLayoutKeepsItsDrawersByName() {
        val old = Layout(listOf(Drawer("d1", "Argent", 2, listOf("com.bbva.bbvacontigo"))))
        val layout = placeNew(old, installed, ours, 4)
        assertEquals(1, layout.drawers.count { it.name == "Argent" })
        assertEquals("money", layout.named("Argent").auto)
        assertEquals(listOf("com.bbva.bbvacontigo", "com.revolut.revolut", "es.bancosantander.apps"), layout.named("Argent").apps)
    }

    @Test fun resortRebuildsDrawersButKeepsDockHiddenAndUses() {
        var layout = seed()
        layout = addDrawer(layout, "Perso", 0)
        layout = moveApp(layout, "com.whatsapp", layout.named("Perso").id)
        layout = toggleHidden(recordLaunch(toggleDock(layout, "com.whatsapp", 4), "com.whatsapp"), "org.example.thing")
        val again = resort(layout, installed, ours, 4)
        assertTrue(again.drawers.none { it.name == "Perso" })
        assertEquals("Appels & messages", drawerOf(again, "com.whatsapp")?.name)
        assertEquals(layout.dock, again.dock)
        assertEquals(layout.hidden, again.hidden)
        assertEquals(layout.uses, again.uses)
    }

    @Test fun shelvesKeepYourOrderAndHideWhatIsGoneOrHidden() {
        var layout = Layout(listOf(Drawer("d0", "Mix", 0, listOf("b", "gone", "a", "c"))))
        layout = toggleHidden(layout, "c")
        val apps = listOf(AppInfo("a", "Zèbre"), AppInfo("b", "Écran"), AppInfo("c", "Caché"))
        assertEquals(listOf("Écran", "Zèbre"), shelves(layout, apps).single().apps.map { it.label })
        assertTrue(rest(layout, apps, emptyList()).isEmpty())
    }

    @Test fun reorderKeepsUnshownAppsAtTheEnd() {
        val layout = Layout(listOf(Drawer("d0", "Mix", 0, listOf("a", "gone", "b", "c"))), dock = listOf("x", "y", "z"))
        assertEquals(listOf("c", "a", "b", "gone"), reorderDrawer(layout, "d0", listOf("c", "a", "b")).drawers[0].apps)
        assertEquals(listOf("z", "x", "y"), reorderDock(layout, listOf("z", "x", "y")).dock)
    }

    @Test fun frequentIsMostOpenedFirstWithoutHiddenOrUnused() {
        var layout = Layout()
        repeat(3) { layout = recordLaunch(layout, "b") }
        layout = recordLaunch(recordLaunch(layout, "a"), "c")
        layout = toggleHidden(layout, "c")
        val apps = listOf(AppInfo("a", "Alpha"), AppInfo("b", "Bravo"), AppInfo("c", "Charlie"), AppInfo("d", "Delta"))
        assertEquals(listOf("Bravo", "Alpha"), frequent(layout, apps, 8).map { it.label })
        assertTrue(frequent(forgetUses(layout), apps, 8).isEmpty())
    }

    @Test fun frequentLeavesOutWhatIsAlreadyOnTheHome() {
        var layout = Layout(dock = listOf("a"), favorites = listOf("b"))
        listOf("a", "b", "c").forEach { layout = recordLaunch(layout, it) }
        val apps = listOf(AppInfo("a", "Alpha"), AppInfo("b", "Bravo"), AppInfo("c", "Charlie"))
        assertEquals(listOf("Charlie"), frequent(layout, apps, 8).map { it.label })
    }

    @Test fun favoritesPinUnpinReorderAndStopAtEight() {
        var layout = Layout()
        (1..8).forEach { layout = toggleFavorite(layout, "p$it") }
        assertSame(layout, toggleFavorite(layout, "p9"))
        layout = toggleFavorite(layout, "p1")
        assertEquals((2..8).map { "p$it" }, layout.favorites)
        layout = reorderFavorites(layout, listOf("p8", "p2"))
        assertEquals(listOf("p8", "p2", "p3", "p4", "p5", "p6", "p7"), layout.favorites)
        val apps = listOf(AppInfo("p2", "Deux"), AppInfo("p8", "Huit"))
        assertEquals(listOf("Huit", "Deux"), favorites(layout, apps).map { it.label })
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
        layout = toggleDock(layout, "d", 4)
        assertEquals(listOf("a", "b", "c", "d"), layout.dock)
        assertSame(layout, toggleDock(layout, "e", 4))
        assertEquals(listOf("a", "b", "c", "d", "e"), toggleDock(layout, "e", 5).dock)
        assertEquals(listOf("a", "c", "d"), toggleDock(layout, "b", 4).dock)
    }

    @Test fun searchIgnoresAccentsAndPutsPrefixMatchesFirst() {
        val apps = listOf(AppInfo("1", "Ma Banque"), AppInfo("2", "Banque Pop"), AppInfo("3", "Météo"))
        assertEquals(listOf("Banque Pop", "Ma Banque"), search(apps, "banq").map { it.label })
        assertEquals(listOf("Météo"), search(apps, "METEO").map { it.label })
        assertTrue(search(apps, "  ").isEmpty())
    }

    @Test fun firstDockTakesTheCallAndSmsAppsThenOurs() {
        val layout = placeNew(Layout(), installed, ours, 4, listOf("com.google.android.dialer", "absent.sms", "com.memocat.app") + ours)
        assertEquals(listOf("com.google.android.dialer", "com.memocat.app", "app.kitnnote.notes"), layout.dock)
    }

    @Test fun theCameraIsAFavouriteOnTheFirstRunOnly() {
        val camera = installed.first { it.pkg !in ours }.pkg
        val first = placeNew(Layout(), installed, ours, 4, ours, listOf(camera, "absent.camera"))
        assertEquals(listOf(camera), first.favorites)
        // Taken out of the favourites later: it stays out.
        val later = placeNew(first.copy(favorites = emptyList()), installed, ours, 4, ours, listOf(camera))
        assertTrue(later.favorites.isEmpty())
    }

    @Test fun appsInstalledAfterTheFirstRunAreFresh() {
        val first = seed()
        assertTrue(first.fresh.isEmpty())
        val more = installed + AppInfo("com.new.game", "Nouveau", Category.GAME)
        val layout = placeNew(first, more, ours, 4)
        assertEquals(listOf("com.new.game"), layout.fresh)
        assertTrue(dismissFresh(layout, "com.new.game").fresh.isEmpty())
        // Uninstalled before being looked at: forgotten.
        assertTrue(placeNew(layout, installed, ours, 4).fresh.isEmpty())
    }

    @Test fun dropOnFavoritesInsertsMovesAndTakesItOutOfTheDock() {
        var layout = Layout(dock = listOf("d1", "x"), favorites = listOf("a", "b", "c"))
        layout = dropOnFavorites(layout, "x", 1)
        assertEquals(listOf("a", "x", "b", "c"), layout.favorites)
        assertEquals(listOf("d1"), layout.dock)
        assertEquals(listOf("x", "b", "c", "a"), dropOnFavorites(layout, "a", 9).favorites)
        val full = Layout(favorites = (1..FAVORITES_MAX).map { "f$it" })
        assertSame(full, dropOnFavorites(full, "new", 0))
    }

    @Test fun dropOnDockFillsThenSwapsWithTheFavourite() {
        var layout = Layout(dock = listOf("phone", "sms", "chat"), favorites = listOf("nyx", "fold"))
        layout = dropOnDock(layout, "nyx", 1, 4)
        assertEquals(listOf("phone", "nyx", "sms", "chat"), layout.dock)
        assertEquals(listOf("fold"), layout.favorites)
        // Full: Fold-Up takes MemoCat's place, which goes where Fold-Up was.
        layout = Layout(dock = listOf("phone", "sms", "chat", "cat"), favorites = listOf("nyx", "fold", "note"))
        layout = dropOnDock(layout, "fold", 3, 4)
        assertEquals(listOf("phone", "sms", "chat", "fold"), layout.dock)
        assertEquals(listOf("nyx", "cat", "note"), layout.favorites)
        // From a drawer: the replaced app goes at the end of the favourites.
        layout = dropOnDock(layout, "steam", 0, 4)
        assertEquals(listOf("steam", "sms", "chat", "fold"), layout.dock)
        assertEquals(listOf("nyx", "cat", "note", "phone"), layout.favorites)
        // Already in the dock: it only moves.
        assertEquals(listOf("sms", "chat", "steam", "fold"), dropOnDock(layout, "steam", 2, 4).dock)
    }

    @Test fun theCameraJoinsTheDockOnce() {
        val four = Layout(dock = listOf("a", "b", "c", "d"), favorites = listOf("cam", "x"), free = listOf(null, "cam"))
        val l1 = dockCamera(four, "cam")
        assertEquals(listOf("a", "b", "c", "d", "cam"), l1.dock)
        assertEquals(listOf("x"), l1.favorites)
        assertEquals(emptyList<String?>(), l1.free)
        assertSame(l1, dockCamera(l1, "cam"))
        val full = Layout(dock = (1..DOCK_MAX).map { "d$it" })
        assertSame(full, dockCamera(full, "cam"))
    }

    @Test fun wuCameraTakesTheMakersPlace() {
        val docked = Layout(dock = listOf("a", "cam", "b"), favorites = listOf("wu"))
        val l = useWuCamera(docked, "cam", "wu")
        assertEquals(listOf("a", "wu", "b"), l.dock)
        assertEquals(emptyList<String>(), l.favorites)
        assertSame(l, useWuCamera(l, "cam", "wu"))
        // No maker camera in the dock (or none on the phone): WuOS's joins it at the end.
        assertEquals(listOf("a", "b", "wu"), useWuCamera(Layout(dock = listOf("a", "b")), null, "wu").dock)
    }

    @Test fun freeZoneKeepsTheHoles() {
        // Into an empty cell: there; past the end: grows, empty cells kept between.
        var l = dropOnFree(Layout(), "a", 2)
        assertEquals(listOf(null, null, "a"), l.free)
        l = dropOnFree(l, "b", null)
        assertEquals(listOf("b", null, "a"), l.free)
        // No further than one row past the last cell.
        assertEquals(listOf("b", null, "a", null, null, null, "c"), dropOnFree(l, "c", 99).free)
        // Moved inside: its old cell empties; onto another app: they swap.
        assertEquals(listOf(null, null, "a", null, "b"), dropOnFree(l, "b", 4).free)
        assertEquals(listOf("a", null, "b"), dropOnFree(l, "b", 2).free)
        // Empty cells at the end are not kept.
        assertEquals(listOf("b"), offHome(l, "a").free)
    }

    @Test fun theMenuTogglesTheFreeZone() {
        val l = Layout(favorites = listOf("x"), free = listOf("b", null, "a"))
        // In: the first empty cell, out of the favourites.
        val inside = toggleFree(l, "x")
        assertEquals(listOf("b", "x", "a"), inside.free)
        assertEquals(emptyList<String>(), inside.favorites)
        // Out: its cell empties, the favourites are left alone.
        assertEquals(listOf("b", null, "a"), toggleFree(inside, "x").free)
        assertEquals(listOf("b"), toggleFree(l, "a").free)
    }

    @Test fun freeZoneTakesFromTheRestOfTheHome() {
        val l = Layout(favorites = listOf("f", "g"), dock = listOf("d"), free = listOf("x"))
        val fromFav = dropOnFree(l, "f", 1)
        assertEquals(listOf("g"), fromFav.favorites)
        assertEquals(listOf("x", "f"), fromFav.free)
        // From the dock onto an app: that app goes to the first empty cell.
        val fromDock = dropOnFree(l, "d", 0)
        assertEquals(emptyList<String>(), fromDock.dock)
        assertEquals(listOf("d", "x"), fromDock.free)
        // Back to the favourites or the dock: out of the free zone.
        assertEquals(emptyList<String?>(), dropOnFavorites(l, "x", 0).free)
        assertEquals(emptyList<String?>(), dropOnDock(l, "x", 0, DOCK_MAX).free)
        assertEquals(emptyList<String?>(), toggleFavorite(l, "x").free)
    }

    @Test fun aFullDockSwapsWithTheFreeZone() {
        val dock = (1..DOCK_MAX).map { "d$it" }
        // From the free zone: the replaced app takes its cell.
        val l = dropOnDock(Layout(dock = dock, free = listOf(null, "x")), "x", 0, DOCK_MAX)
        assertEquals(listOf("x") + dock.drop(1), l.dock)
        assertEquals(listOf(null, "d1"), l.free)
        // From a drawer, favourites full: the replaced app goes in the free zone, never off the home.
        val full = Layout(dock = dock, favorites = (1..FAVORITES_MAX).map { "f$it" })
        assertEquals(listOf("d2"), dropOnDock(full, "new", 1, DOCK_MAX).free)
    }

    @Test fun freeAppsAreNotSuggestedAsFrequent() {
        val apps = listOf(AppInfo("a", "A"), AppInfo("b", "B"))
        val l = Layout(uses = mapOf("a" to 3, "b" to 2), free = listOf("a"))
        assertEquals(listOf("b"), frequent(l, apps, 8).map { it.pkg })
    }

    @Test fun offTheHomeAnAppLeavesFavouritesAndDockOnly() {
        val l = Layout(favorites = listOf("a", "b"), dock = listOf("b", "c"), uses = mapOf("b" to 5))
        val off = offHome(l, "b")
        assertEquals(listOf("a"), off.favorites)
        assertEquals(listOf("c"), off.dock)
        assertEquals(mapOf("b" to 5), off.uses)
    }

    @Test fun anAppNotSuggestedAnyMoreStartsFromZero() {
        val l = Layout(uses = mapOf("a" to 9, "b" to 2))
        assertEquals(mapOf("b" to 2), forgetUse(l, "a").uses)
    }

    @Test fun everythingIsEveryVisibleAppByNameWhateverItsDrawer() {
        val l = Layout(listOf(Drawer("d0", "A", 0, listOf("z"))), hidden = setOf("h"))
        val apps = listOf(AppInfo("z", "Zèbre"), AppInfo("h", "Caché"), AppInfo("a", "abeille"))
        assertEquals(listOf("a", "z"), everything(l, apps).map { it.pkg })
    }
}
