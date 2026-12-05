package app.wuos.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * WuOS crashed twice in a few minutes: nothing of WuOS is loaded, only this.
 * Plain colours and Android's font on purpose: the less it needs, the surer it shows.
 */
@Composable
fun RescueScreen(onAndroidHome: () -> Unit, onHomeSettings: () -> Unit, onRestart: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color(0xFF0D1117)).safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp, androidx.compose.ui.Alignment.CenterVertically),
    ) {
        Text("WuOS en mode secours", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(
            "WuOS a planté deux fois de suite. Le téléphone reste utilisable : le bouton Accueil ouvre l'accueil d'Android " +
                "tant que WuOS est en secours. Mets WuOS à jour, puis relance-le.",
            color = Color(0xFFB8C2CC), fontSize = 16.sp, lineHeight = 22.sp,
        )
        Button("Ouvrir l'accueil d'Android", Color(0xFF2FD4B4), Color(0xFF06211C), onAndroidHome)
        Button("Choisir l'écran d'accueil", Color(0xFF1B2430), Color.White, onHomeSettings)
        Button("Relancer WuOS", Color(0xFF1B2430), Color.White, onRestart)
    }
}

@Composable
private fun Button(label: String, bg: Color, ink: Color, onClick: () -> Unit) {
    Text(
        label, color = ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg)
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 16.dp),
    )
}
