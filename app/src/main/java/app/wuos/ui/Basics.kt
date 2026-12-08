package app.wuos.ui

import android.graphics.BitmapFactory
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.apps.Catalog
import app.wuos.apps.FamilyApp

/*
 * WuOS's basic pieces (cards, buttons, titles, our apps' icons, the press and
 * the breathing of a button): moved here from Components.kt, PhoneParts.kt and
 * PhoneScreen.kt as they were, so that Wu Store on its own (wustore/) takes
 * them too. Nothing of WuOS's home here: only the theme ([Wu], [Fonts]).
 */

/**
 * Tile and icon sizes. Four tiles per row fit on any phone (a 360 dp wide
 * screen leaves ~300 dp inside an open drawer); labels are cut with "…"
 * so nothing overlaps.
 */
data class TileSizes(val tile: Dp, val icon: Dp) {
    companion object {
        val Normal = TileSizes(68.dp, 50.dp)
        val Big = TileSizes(74.dp, 58.dp)
    }
}

/** Set once at the top from the settings ("Grandes icônes"). */
val LocalTileSizes = staticCompositionLocalOf { TileSizes.Normal }

internal val iconShape = RoundedCornerShape(14.dp)

/** One of our apps that is not installed: its bundled icon (or its initial), dimmed. */
@Composable
fun FamilyIcon(app: FamilyApp, size: Dp = LocalTileSizes.current.icon) {
    Box(Modifier.size(size).clip(iconShape).background(Wu.elev3), contentAlignment = Alignment.Center) {
        val context = LocalContext.current
        val downloaded = remember(app.pkg) {
            Catalog.iconFile(context, app.pkg).takeIf { it.exists() }?.let { f -> runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() }
        }
        if (app.icon != null) {
            Image(painterResource(app.icon), contentDescription = null, modifier = Modifier.size(size))
        } else if (downloaded != null) {
            Image(downloaded, contentDescription = null, modifier = Modifier.size(size))
        } else {
            Text(app.name.take(1), color = Wu.cyan, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }
    }
}

/** A small soft title, in the font chosen in Personnaliser (sentence case: warmer than capitals). */
@Composable
fun MonoLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = modifier)
}

/** A rounded card on night. */
@Composable
fun WuCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Wu.surface)
            .border(1.dp, Wu.line, RoundedCornerShape(16.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(12.dp),
    ) { content() }
}

/** The wordmark: "Wu" in white, "OS" in turquoise. */
@Composable
fun WordMark(size: Int) {
    Row {
        Text("Wu", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = size.sp)
        Text("OS", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = size.sp)
    }
}

/**
 * A button that answers the finger: a short vibration, and it sinks a
 * little while pressed (then comes back with a small bounce). Put it
 * before the button's shape and colour, so the whole button moves.
 */
fun Modifier.press(label: String? = null, onClick: () -> Unit): Modifier = composed {
    val view = LocalView.current
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) 0.92f else 1f, spring(dampingRatio = 0.45f, stiffness = 600f), label = "press")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(source, indication = null, onClickLabel = label, role = Role.Button) {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
}

/** Something is going on (checking, downloading, installing): it breathes softly. */
fun Modifier.pulse(active: Boolean): Modifier = composed {
    if (!active) return@composed this
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(1f, 0.55f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulseAlpha")
    val s by t.animateFloat(1f, 1.04f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulseScale")
    this.graphicsLayer { alpha = a; scaleX = s; scaleY = s }
}

@Composable
fun WideButton(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (quiet) Wu.elev2 else Wu.teal)
            .clickable(role = Role.Button, onClick = onClick).padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (quiet) Wu.text else Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

@Composable
internal fun Header(title: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Retour", onClick = onBack), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = Wu.text)
        }
        Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() })
        end()
    }
}
