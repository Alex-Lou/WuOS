package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.security.SecurityStore
import java.time.Instant
import java.time.ZoneId

/** The apps whose labyrinth we can show. Only MemoCat has a security backend today. */
private enum class LabApp(val label: String) { MEMOCAT("MemoCat"), MEMOCHAT("MemoChat"), WUOS("WuOS") }

/**
 * The dedicated full-screen « labyrinth »: the live top-down maze, big, with
 * the journal in plain words and where attempts stop. A selector picks the
 * app; only MemoCat is wired today, the others wait for their own backend.
 * Reuses the console's pieces (SecurityMaze, WhatHappens, WhereTheyStop).
 */
@Composable
fun SecurityLabyrinthScreen(store: SecurityStore, onBack: () -> Unit) {
    WatchSecurity(store)
    val now = rememberNow()
    val zone = remember { ZoneId.systemDefault() }
    var app by remember { mutableStateOf(LabApp.MEMOCAT) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("🌀 Le labyrinthe", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f).semantics { heading() })
            if (app == LabApp.MEMOCAT && store.signedIn) LinkBadge(store.link)
        }
        AppTabs(app) { app = it }
        when (app) {
            LabApp.MEMOCAT -> MemoCatLabyrinth(store, now, zone)
            else -> Soon(app)
        }
    }
}

@Composable
private fun AppTabs(selected: LabApp, onSelect: (LabApp) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (a in LabApp.entries) {
            val on = a == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) Wu.elev2 else Wu.bg)
                    .border(1.dp, if (on) Wu.teal else Wu.line, RoundedCornerShape(12.dp))
                    .clickable(role = Role.Tab) { onSelect(a) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(a.label, color = if (on) Wu.text else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MemoCatLabyrinth(store: SecurityStore, now: Instant, zone: ZoneId) {
    if (!store.signedIn) { Center("Connecte-toi à la console (Sécurité MemoCat) pour voir son labyrinthe."); return }
    val overview = store.overview
    if (overview == null) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { PawWait() }; return }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item {
            Text(
                "En direct : chaque point est quelqu'un qui essaie d'entrer. Visible par toi seul.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        item { SecurityMaze(overview, store, now) }
        item { WhatHappens(store.events, store.stuck, zone) }
        store.stops?.let { st -> item { WhereTheyStop(st, store.stopsPeriod) { store.showStops(it) } } }
        item { DbIpCredit(Modifier.padding(top = 14.dp)) }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** An app that has no security backend yet: a calm « bientôt » card. */
@Composable
private fun Soon(app: LabApp) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(56.dp))
        Text("🛡️", fontSize = 40.sp)
        Text("Pas encore de sécurité ici", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp))
        Text(
            "${app.label} aura son propre labyrinthe quand son serveur enverra les mêmes données que MemoCat. Pour l'instant, seul MemoCat est branché.",
            color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun Center(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}
