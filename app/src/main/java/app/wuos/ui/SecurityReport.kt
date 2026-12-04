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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.security.Count
import app.wuos.security.Feed
import app.wuos.security.Report
import app.wuos.security.ReportSection
import app.wuos.security.SecurityStore
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.ZoneId

/**
 * The dedicated full-screen « rapport »: the morning (24 h) or week (7 j)
 * summary MemoCat's server composes (GET /api/security/report). State,
 * summary, figures and titled sections whose lines are plain text — never
 * HTML. For the console account only; a location shown carries the DB-IP
 * credit. Loaded when the screen opens and when the period changes.
 */
@Composable
fun SecurityReportScreen(store: SecurityStore, onBack: () -> Unit) {
    WatchSecurity(store)
    val now = rememberNow()
    val zone = remember { ZoneId.systemDefault() }

    LaunchedEffect(Unit) { if (store.signedIn) store.showReport(store.reportPeriod) }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour", onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
            }
            Text("📋 Rapport", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.weight(1f).semantics { heading() })
            if (store.signedIn) LinkBadge(store.link)
        }
        if (!store.signedIn) {
            ReportCenter("Connecte-toi à la console (Sécurité MemoCat) pour lire son rapport.")
            return@Column
        }
        PeriodTabs(store.reportPeriod) { store.showReport(it) }
        val report = store.report
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            store.problem?.let { p -> item { ReportBanner(p) } }
            if (report == null) {
                item { ReportCenter(if (store.problem == null) "Chargement…" else "Impossible de charger le rapport.") }
            } else {
                item { ReportBody(report, now, zone) }
                item { DbIpCredit(Modifier.padding(top = 14.dp)) }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun PeriodTabs(selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((key, label) in listOf("24h" to "24 h", "7d" to "7 jours")) {
            val on = key == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (on) Wu.elev2 else Wu.bg)
                    .border(1.dp, if (on) Wu.teal else Wu.line, RoundedCornerShape(12.dp))
                    .clickable(role = Role.Tab) { onSelect(key) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) Wu.text else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun ReportBody(r: Report, now: Instant, zone: ZoneId) {
    Column {
        if (r.title.isNotBlank()) Text(r.title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(bottom = 10.dp))
        // The state, with a dot in its colour and (if known) when the period began.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(16.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(stateTone(r.state)))
            Column(Modifier.padding(start = 10.dp)) {
                Text(Feed.stateName(r.state), color = stateTone(r.state), fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                r.since?.let { Feed.ago(it, now, zone).takeIf { a -> a.isNotBlank() }?.let { a -> Text("Depuis $a", color = Wu.text2, fontFamily = Fonts.body, fontSize = 12.sp) } }
            }
        }
        if (r.summary.isNotBlank()) Text(r.summary, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
        // The server's three headline numbers; before PR #315 they are absent, so fall back to the raw figures.
        if (r.counts.isNotEmpty()) ReportCounts(r.counts) else Figures(r.figures)
        for (s in r.sections) ReportSectionCard(s)
        if (r.footer.isNotBlank()) Text(r.footer, color = Wu.text2, fontFamily = Fonts.body, fontStyle = FontStyle.Italic, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
    }
}

private data class Figure(val label: String, val value: String, val tone: String?)

/**
 * The figures as the server shapes them: an array of {label, value, tone?} or
 * a plain map. The shape is not fixed in the contract, so anything unexpected
 * just hides the block rather than breaking the report.
 */
private fun figuresOf(figures: JsonElement?): List<Figure> {
    figures ?: return emptyList()
    return runCatching {
        when (figures) {
            is JsonArray -> figures.mapNotNull { el ->
                (el as? JsonObject)?.let { o ->
                    val label = (o["label"] ?: o["k"] ?: o["name"])?.jsonPrimitive?.contentOrNull
                    val value = (o["value"] ?: o["v"] ?: o["count"])?.jsonPrimitive?.contentOrNull
                    val tone = (o["tone"] ?: o["kind"])?.jsonPrimitive?.contentOrNull
                    if (label != null && value != null) Figure(label, value, tone) else null
                }
            }
            is JsonObject -> figures.entries.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { Figure(k, it, null) } }
            else -> emptyList()
        }
    }.getOrDefault(emptyList())
}

@Composable
private fun Figures(figures: JsonElement?) {
    val rows = remember(figures) { figuresOf(figures) }
    if (rows.isEmpty()) return
    Column(Modifier.padding(top = 14.dp)) {
        for (f in rows) Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(f.label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(f.value, color = toneColor(f.tone), fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

@Composable
private fun ReportCounts(counts: List<Count>) {
    Column(Modifier.padding(top = 14.dp)) {
        for (c in counts) Row(
            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(c.label, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(c.value.toString(), color = toneColor(c.tone), fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

@Composable
private fun ReportSectionCard(s: ReportSection) {
    if (s.title.isBlank() && s.lines.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(14.dp)).padding(13.dp)) {
        if (s.title.isNotBlank()) Text(s.title.uppercase(), color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp))
        for (line in s.lines) Text(line, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(bottom = 6.dp))
    }
}

/** The state's colour: calm (all good) is green, vigilance amber, alert red. */
private fun stateTone(state: String?): Color = when (state) {
    "alert", "critical", "off" -> Wu.danger
    "watch", "warning", "warn" -> Amber
    else -> SuccessGreen
}

/** A figure's tone to a colour (green for a success, amber refused, red blocked). */
private fun toneColor(tone: String?): Color = when (tone) {
    "ok", "success", "good" -> SuccessGreen
    "no", "refused", "warn", "warning", "watch" -> Amber
    "block", "blocked", "danger", "alert", "bad" -> Wu.danger
    else -> Wu.text
}

@Composable
private fun ReportBanner(text: String) {
    Text(
        text, color = Wu.danger, fontFamily = Fonts.body, fontSize = 14.sp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Wu.danger.copy(alpha = 0.12f)).padding(12.dp),
    )
}

@Composable
private fun ReportCenter(text: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}
