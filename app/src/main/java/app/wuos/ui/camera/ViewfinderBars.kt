package app.wuos.ui.camera

import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ZoomState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.camera.Delay
import app.wuos.camera.Filter
import app.wuos.camera.Filters
import app.wuos.camera.PhoneMode
import app.wuos.camera.Shape
import app.wuos.ui.Fonts
import app.wuos.ui.Wu
import java.util.Locale

/** What the camera does: the phone's own modes first (only those it offers), then Photo, Vidéo, Scanner. */
internal enum class Mode(val title: String, val phone: PhoneMode?) {
    NIGHT("Nuit", PhoneMode.NIGHT), PORTRAIT("Portrait", PhoneMode.PORTRAIT), HDR("HDR", PhoneMode.HDR), BEAUTY("Beauté", PhoneMode.BEAUTY),
    PHOTO("Photo", null), VIDEO("Vidéo", null), SCAN("Scanner", null);

    /** A still photo (with the filters, the timer and the formats). */
    val still get() = this != VIDEO && this != SCAN
}

/** The last photo or video taken here: its small picture leads to the Studio (a photo) or the Galerie. */
internal class Last(val uri: Uri, val video: Boolean, val thumb: ImageBitmap?)

private val Scrim = Color.Black.copy(alpha = 0.35f)

/** A round icon button over the picture; [label] is what TalkBack says. */
@Composable
internal fun RoundIcon(icon: CamIcon, label: String, bg: Color = Scrim, tint: Color = Color.White, size: Dp = 40.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).background(bg)
        .semantics { contentDescription = label }
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        CamGlyph(icon, tint, 20.dp)
    }
}

/** A rounded pill of words (and an icon), on the picture's scrim or [bg]. */
@Composable
internal fun PillButton(text: String, icon: CamIcon? = null, bg: Color = Scrim, fg: Color = Color.White, label: String = text, digits: Boolean = false,
                        border: Color? = null, onClick: () -> Unit) {
    Row(Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(bg)
        .let { if (border != null) it.border(1.5.dp, border, RoundedCornerShape(50)) else it }
        .semantics(mergeDescendants = true) { contentDescription = label }
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) CamGlyph(icon, fg, 18.dp)
        Text(text, color = fg, fontFamily = if (digits) Fonts.digits else Fonts.body, fontWeight = if (digits) FontWeight.Medium else FontWeight.SemiBold, fontSize = 13.sp)
    }
}

/** The bar at the top: back, then flash, timer, format, grid and settings (each only where it means something). */
@Composable
internal fun TopBar(
    mode: Mode, scanningCodes: Boolean, recordingFor: Long?, flash: Int, timer: Delay, shape: Shape, grid: Boolean,
    onBack: () -> Unit, onFlash: () -> Unit, onTimer: () -> Unit, onShape: () -> Unit, onGrid: () -> Unit, onSettings: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RoundIcon(CamIcons.back, "Retour", onClick = onBack)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (recordingFor != null) {
                val s = recordingFor / 1000
                Text("● %d:%02d".format(Locale.ROOT, s / 60, s % 60), color = Color.White, fontFamily = Fonts.digits, fontWeight = FontWeight.Medium, fontSize = 13.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFE53935)).padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
        if (mode != Mode.VIDEO && !scanningCodes) {
            val (icon, what) = when (flash) {
                ImageCapture.FLASH_MODE_AUTO -> CamIcons.flash to "auto"
                ImageCapture.FLASH_MODE_ON -> CamIcons.flash to "oui"
                else -> CamIcons.flashOff to "non"
            }
            if (flash == ImageCapture.FLASH_MODE_AUTO) PillButton("A", icon, label = "Flash : $what", onClick = onFlash)
            else RoundIcon(icon, "Flash : $what", bg = if (flash == ImageCapture.FLASH_MODE_ON) Wu.cyan else Scrim,
                tint = if (flash == ImageCapture.FLASH_MODE_ON) Color.Black else Color.White, onClick = onFlash)
        }
        if (mode.still) {
            if (timer == Delay.OFF) RoundIcon(CamIcons.timer, "Retardateur : non", onClick = onTimer)
            else PillButton(timer.label, CamIcons.timer, label = "Retardateur : ${timer.label}", digits = true, onClick = onTimer)
            PillButton(shape.label, label = "Format ${shape.label}", digits = true, onClick = onShape)
        }
        RoundIcon(CamIcons.grid, if (grid) "Grille des tiers : oui" else "Grille des tiers : non",
            bg = if (grid) Wu.teal else Scrim, tint = if (grid) Wu.onTeal else Color.White, onClick = onGrid)
        RoundIcon(CamIcons.gear, "Réglages de l'appareil photo", onClick = onSettings)
    }
}

/** « 1× », « 0,5× », « 1,4× ». */
internal fun zoomLabel(r: Float): String =
    String.format(Locale.ROOT, "%.1f", r).removeSuffix(".0").replace('.', ',') + "×"

/** 0,5× · 1× · 2×: only those the lens can do (0,5× only on a phone with a wide lens), none if just one. */
@Composable
internal fun ZoomPills(zoom: ZoomState?, modifier: Modifier = Modifier, onPick: (Float) -> Unit) {
    val z = zoom ?: return
    val options = buildList {
        if (z.minZoomRatio <= 0.6f) add(maxOf(0.5f, z.minZoomRatio))
        add(1f)
        if (z.maxZoomRatio >= 2f) add(2f)
    }
    if (options.size < 2) return
    val active = options.lastOrNull { z.zoomRatio >= it - 0.05f } ?: options.first()
    Row(modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.32f)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { o ->
            val on = o == active
            val text = if (on && kotlin.math.abs(z.zoomRatio - o) > 0.05f) zoomLabel(z.zoomRatio) else zoomLabel(o)
            Box(Modifier.size(38.dp).clip(CircleShape).background(if (on) Color(0xBF140E15) else Color.Transparent)
                .semantics { contentDescription = "Zoom " + zoomLabel(o); selected = on }
                .clickable(role = Role.Button) { onPick(o) }, contentAlignment = Alignment.Center) {
                Text(text, color = if (on) Wu.cyan else Color.White, fontFamily = Fonts.digits, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (on) 13.sp else 12.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A filter's preview: [sample] seen through it (or a soft gradient while there is no picture yet). */
@Composable
internal fun FilterSample(filter: Filter, sample: ImageBitmap?, size: Dp, corner: Dp, on: Boolean, amount: Float = 1f) {
    val shape = RoundedCornerShape(corner)
    Box(Modifier.size(size).clip(shape).border(2.dp, if (on) Wu.teal else Color.Transparent, shape)) {
        val tint = if (filter.natural) null else ColorFilter.colorMatrix(ColorMatrix(filter.at(amount)))
        if (sample != null) Image(sample, contentDescription = null, contentScale = ContentScale.Crop, colorFilter = tint, modifier = Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF7A6AB8), Color(0xFFE58FB0), Color(0xFFF6C08A)))))
    }
}

/** The live filters, under the picture: Naturel, Doux, Vif… */
@Composable
internal fun FilterStrip(chosen: String, sample: ImageBitmap?, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Filters.all.forEach { f ->
            val on = f.id == chosen
            Column(Modifier.width(48.dp).semantics(mergeDescendants = true) { contentDescription = "Filtre " + f.label; selected = on }
                .clickable(role = Role.Button) { onPick(f.id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                FilterSample(f, sample, 44.dp, 12.dp, on)
                Text(f.label, color = if (on) Wu.teal else Color.White.copy(alpha = 0.75f), fontFamily = Fonts.body,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, fontSize = 10.5.sp, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
            }
        }
    }
}

/** The modes, side by side (scrolling if the phone offers many). */
@Composable
internal fun ModeRow(modes: List<Mode>, chosen: Mode, enabled: Boolean, onPick: (Mode) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
        modes.forEach { m ->
            val on = m == chosen
            Text(m.title, color = if (on) Wu.onTeal else Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Color.Transparent)
                    .semantics { selected = on }
                    .clickable(enabled = enabled, role = Role.Tab) { onPick(m) }.padding(horizontal = 12.dp, vertical = 7.dp))
        }
    }
}

/** The big round button: white for a photo, red for a video (a square while filming), the timer's stop while counting. */
@Composable
internal fun Shutter(video: Boolean, recording: Boolean, busy: Boolean, counting: Boolean, onClick: () -> Unit) {
    val label = when {
        counting -> "Arrêter le retardateur"
        video -> if (recording) "Arrêter" else "Filmer"
        else -> "Prendre la photo"
    }
    Box(Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
        .semantics { contentDescription = label }
        .clickable(enabled = !busy || recording || counting, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        when {
            recording || counting -> Box(Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(if (counting) Color.White else Color(0xFFE53935)))
            else -> Box(Modifier.fillMaxSize().clip(CircleShape).background(when { video -> Color(0xFFE53935); busy -> Color.White.copy(alpha = 0.5f); else -> Color.White }))
        }
    }
}

/** The last shot: a touch opens a photo in the Studio (a video in the Galerie); held, the Galerie. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LastThumb(last: Last?, fresh: Boolean, enabled: Boolean, onOpen: () -> Unit, onGallery: () -> Unit) {
    val label = when {
        last == null -> "Aucune prise"
        last.video -> "Dernière vidéo"
        else -> "Dernière photo, à retoucher"
    }
    Box(Modifier.size(54.dp)) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha = 0.12f))
            .border(2.dp, Color.White.copy(alpha = if (last != null) 0.85f else 0.2f), RoundedCornerShape(13.dp))
            .semantics { contentDescription = label }
            .combinedClickable(enabled = enabled && last != null, role = Role.Button,
                onClickLabel = if (last?.video == true) "Ouvrir dans la Galerie" else "Retoucher",
                onLongClickLabel = "Ouvrir dans la Galerie", onLongClick = onGallery, onClick = onOpen)) {
            last?.thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        // Just taken: a small ✨ says the Studio is one touch away.
        if (fresh && last != null && !last.video) Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).size(22.dp).clip(CircleShape).background(Wu.tealGlow),
            contentAlignment = Alignment.Center) {
            Text("✨", fontSize = 11.sp)
        }
    }
}

/** The camera's few settings (the level, the grid), over the picture under the gear. */
@Composable
internal fun CameraSettingsCard(grid: Boolean, level: Boolean, onGrid: (Boolean) -> Unit, onLevel: (Boolean) -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().clickable(onClickLabel = "Fermer", onClick = onClose)) {
        Column(Modifier.align(Alignment.TopEnd).padding(top = 52.dp, end = 10.dp).width(240.dp).clip(RoundedCornerShape(18.dp)).background(Wu.elev1)
            .clickable(enabled = false) {}.padding(vertical = 6.dp)) {
            SettingRow("Grille des tiers", grid, onGrid)
            SettingRow("Niveau", level, onLevel)
        }
    }
}

@Composable
private fun SettingRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!on) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(on, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedTrackColor = Wu.teal, checkedThumbColor = Wu.onTeal))
    }
}

/** A word on the scrim (the scanner's « QR / code-barres » and « Document »). */
@Composable
internal fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(text, color = if (on) Wu.onTeal else Color.White, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Wu.teal else Scrim)
            .semantics { selected = on }
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp))
}
