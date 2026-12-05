package app.wuos.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.wuos.apps.Installed
import app.wuos.phone.PhoneStore
import app.wuos.phone.PhoneText
import app.wuos.phone.Sim
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Téléphone and Messages read the phone while they are on screen (and the app in front). */
@Composable
fun WatchPhone(store: PhoneStore) {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val on = state.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(on) {
        val stop = if (on) store.watch() else null
        onDispose { stop?.invoke() }
    }
}

/** Pictures of the phone (contact photos, MMS pictures), read once and kept a little while. */
private object Pictures {
    // Counted in memory, not in pictures: at most a sixteenth of what the app may use.
    val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Counts the photos changed from WuOS: each change reads the pictures again. */
    var changed by mutableIntStateOf(0)

    fun load(context: Context, uri: String, maxPx: Int): Bitmap? {
        val key = "$uri@$maxPx"
        cache.get(key)?.let { return it }
        return runCatching {
            val r = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            r.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            // Halved until its longest side fits (a 4000×3000 photo is not decoded whole: ~48 MB).
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxPx) sample *= 2
            r.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }.getOrNull()?.also { cache.put(key, it) }
    }
}

@Composable
fun rememberPicture(uri: String?, maxPx: Int): ImageBitmap? {
    val context = LocalContext.current
    val picture by produceState<ImageBitmap?>(null, uri, maxPx, Pictures.changed) {
        value = uri?.let { withContext(Dispatchers.IO) { Pictures.load(context, it, maxPx)?.asImageBitmap() } }
    }
    return picture
}

/** A contact's photo was changed: the pictures kept are read again. */
fun forgetPictures() {
    Pictures.cache.evictAll()
    Pictures.changed++
}

/** The avatar of a conversation with several people. */
const val GROUP = "👥"

/** A round photo, or the initials on a colour of the theme (the same name, the same colour). */
@Composable
fun Avatar(name: String, photo: String?, size: Dp = 44.dp) {
    val picture = rememberPicture(photo, 192)
    Box(Modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        if (name == GROUP) {
            Box(Modifier.size(size).background(Wu.elev2), contentAlignment = Alignment.Center) { Text("👥", fontSize = (size.value * 0.42f).sp) }
        } else if (picture != null) {
            Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        } else {
            val c = Wu.drawerColor(name.hashCode())
            Box(Modifier.size(size).background(Brush.linearGradient(listOf(c, lerp(c, Wu.bg, 0.45f)))), contentAlignment = Alignment.Center) {
                Text(PhoneText.initials(name), color = Wu.bg, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.38f).sp)
            }
        }
    }
}

/**
 * Asks Android for what a screen needs, the first time; says what to do if
 * Android refuses without asking (Android 13+ can block these for an app not
 * installed from the Play Store: « Autoriser les paramètres restreints »).
 */
@Composable
fun PermissionCard(title: String, why: String, permissions: Array<String>, onDone: () -> Unit) {
    val context = LocalContext.current
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        refused = result.values.any { !it }
        onDone()
    }
    Column(
        Modifier.padding(20.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Wu.surface).padding(20.dp),
    ) {
        Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 19.sp)
        Text(why, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp))
        WideButton("Autoriser", Modifier.padding(top = 16.dp)) { ask.launch(permissions) }
        if (refused) {
            Text(
                "Android a refusé. Si rien ne s'est affiché : Infos de l'appli WuOS → ⋮ (en haut à droite) → « Autoriser les paramètres restreints », puis Autorisations.",
                color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 14.dp),
            )
            WideButton("Ouvrir les infos de WuOS", Modifier.padding(top = 10.dp), quiet = true) { Installed.details(context, context.packageName) }
        }
    }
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

/** With two SIM cards, which one: asked each time (a call, an SMS). With one or none, no question. */
class SimAsk {
    var pending by mutableStateOf<((Sim?) -> Unit)?>(null)

    fun then(sims: List<Sim>, action: (Sim?) -> Unit) {
        if (sims.size <= 1) action(sims.firstOrNull()) else pending = action
    }
}

@Composable
fun SimDialog(ask: SimAsk, sims: List<Sim>, title: String) {
    val action = ask.pending ?: return
    AlertDialog(
        onDismissRequest = { ask.pending = null },
        containerColor = Wu.elev1,
        title = { Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                sims.forEach { sim ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(Wu.surface)
                            .clickable(role = Role.Button) { ask.pending = null; action(sim) }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(sim.label, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { ask.pending = null }) { Text("Annuler", color = Wu.text2) } },
    )
}

/** The SIM a call went through, short (« SIM 2 »), when there are two. */
fun simShort(sims: List<Sim>, accountId: String?): String? =
    if (sims.size < 2) null else sims.firstOrNull { it.accountId != null && it.accountId == accountId }?.label?.substringBefore(" ·")

/** Hands a number to the phone (permission given or not: without it, Android's keypad opens with the number). */
fun PhoneStore.callWith(ask: SimAsk, number: String) = ask.then(sims) { call(number, it) }
