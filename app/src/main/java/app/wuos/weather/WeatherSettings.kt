package app.wuos.weather

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.ui.Fonts
import app.wuos.ui.SearchField
import app.wuos.ui.Wu

/**
 * Personnaliser › Widgets › Météo, once switched on: the town (typed, then chosen among Open-Meteo's
 * answers: only its name leaves the phone, to find it), land or island (guessed from the town, or
 * chosen), pixel art.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun WeatherSettings(prefs: WeatherPrefs, onChange: (WeatherPrefs) -> Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Town>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    // The towns found: brought into sight above the keyboard
    val list = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(found) { if (found.isNotEmpty()) { kotlinx.coroutines.delay(120); runCatching { list.bringIntoView() } } }
    LaunchedEffect(query) {
        if (query.trim().length < 2) { found = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(450) // she's still typing
        searching = true; found = Forecasts.search(query); searching = false
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        val town = prefs.town
        Text(if (town == null) "Ta ville" else "Ville : " + town.name + (town.region.takeIf { it.isNotEmpty() }?.let { " · $it" } ?: ""),
            color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        SearchField(query, { query = it }, if (town == null) "Cherche ta ville (ex. Santa Cruz de Tenerife)" else "Changer de ville")
        when {
            searching -> Note("Je cherche…")
            query.trim().length >= 2 && found.isEmpty() -> Note("Aucune ville trouvée (ou pas de réseau).")
        }
        Column(Modifier.fillMaxWidth().bringIntoViewRequester(list)) { for (t in found) {
            Column(
                Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(Wu.surface).border(1.dp, Wu.line, RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { onChange(prefs.copy(town = t)); query = ""; found = emptyList() }.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(t.name, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(listOf(t.region, t.country).filter { it.isNotEmpty() }.joinToString(" · "), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            }
        } }
        Text("Paysage", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 6.dp))
        val guess = if (Weather.isIsland(town, Landscape.AUTO)) "une île" else "une terre"
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((l, name) in listOf(Landscape.AUTO to "Auto ($guess)", Landscape.ISLAND to "Île", Landscape.LAND to "Terre")) {
                val on = prefs.landscape == l
                Text(name, color = if (on) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(20.dp)).border(if (on) 2.dp else 1.dp, if (on) Wu.teal else Wu.line, RoundedCornerShape(20.dp))
                        .clickable(role = Role.RadioButton) { onChange(prefs.copy(landscape = l)) }.padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
        Note("Une île : un petit rocher dans l'océan. Une terre : un îlot dans le ciel.")
        app.wuos.ui.Toggle("Style pixel art", prefs.pixel) { onChange(prefs.copy(pixel = it)) }
        Note("La météo vient d'Open-Meteo (gratuit, sans compte) : seule la position de ta ville est envoyée, au plus une fois par heure, et seulement quand l'accueil est affiché.")
    }
}

@Composable
private fun Note(text: String) = Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 8.dp))
