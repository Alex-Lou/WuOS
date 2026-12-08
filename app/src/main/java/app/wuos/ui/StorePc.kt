package app.wuos.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.Catalog
import app.wuos.apps.InstallFlow
import app.wuos.apps.OwnerTools
import app.wuos.apps.Store
import app.wuos.apps.StoreModel

/** WuLink's card on the store's home: WuOS's companion on the PC (Windows). */
@Composable
internal fun PcCard(onClick: () -> Unit) {
    WuCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PcMark()
            Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("WuLink (PC)", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("Le compagnon de WuOS sur Windows : à télécharger sur le PC.", color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp)
            }
        }
    }
}

/** A small screen on a tile: WuLink has no icon on the phone. */
@Composable
private fun PcMark() {
    Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Wu.elev3), contentAlignment = Alignment.Center) {
        Text("PC", color = Wu.cyan, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp)
    }
}

/**
 * WuLink's page: nothing to install on the phone, a link to open on the PC
 * (the installer when the server has one), copied in one touch; and its
 * builds kept on our server, when there is a history.
 */
@Composable
internal fun StorePcPage(store: StoreModel, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("WuLink (PC)", onBack)
        val setup = store.wulinkUrl == Store.WULINK_SETUP
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "WuLink relie le PC au téléphone (Télécommande, fichiers). Il s'installe sur Windows : ouvre ce lien sur le PC.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 15.sp,
            )
            StoreBox {
                Text(store.wulinkUrl, color = Wu.text, fontFamily = Fonts.mono, fontSize = 13.sp)
                WideButton("Copier le lien") { copy(context, store.wulinkUrl) }
                // The owner: share or copy each file's link (the installer, and the lone .exe).
                if (store.ownerTools) {
                    if (setup) OwnerLinkRow(store, "WuLink-Setup.exe", Store.WULINK_SETUP)
                    OwnerLinkRow(store, "WuLink.exe", Store.WULINK_EXE)
                }
            }
            store.wulinkVersions?.takeIf { it.isNotEmpty() }?.let { list ->
                MonoLabel("Versions précédentes", Modifier.padding(start = 4.dp))
                StoreBox {
                    list.forEach { v ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(v.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(listOfNotNull(InstallFlow.bytes(v.size), day(v.date)).joinToString(" · "), color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
                            }
                            if (store.ownerTools) Box(Modifier.padding(end = 8.dp)) {
                                OwnerMenu(store, null, OwnerTools.forPast("WuLink", Store.WULINK_FOLDER, v))
                            }
                            Text(
                                "Copier", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                                modifier = Modifier.press { copy(context, "${Catalog.VPS}/${Store.WULINK_FOLDER}/${v.file}") }
                                    .clip(RoundedCornerShape(50)).background(Wu.elev2).padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One WuLink file: its name, and the owner's « ⋯ » (share or copy its link). */
@Composable
private fun OwnerLinkRow(store: StoreModel, file: String, url: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(file, color = Wu.text2, fontFamily = Fonts.mono, fontSize = 13.sp, modifier = Modifier.weight(1f))
        OwnerMenu(store, null, OwnerTools.Target("WuLink", if ("Setup" in file) "installeur" else "PC", url, null, null))
    }
}

private fun copy(context: Context, url: String) {
    val copied = runCatching {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("WuLink", url)) != null
    }.getOrDefault(false)
    Toast.makeText(context, if (copied) "Lien copié" else "Impossible de copier le lien", Toast.LENGTH_SHORT).show()
}
