package app.wuos.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.mail.Sensitive

// Sensitive data in a mail (codes, passwords, IBANs…): hidden in a pill, shown only after a ✓.
// What is shown lives in the caller's memory only (it ends when the mail is left); nothing is saved or logged.

/** The key of a sensitive part, for « shown » and « asking »: the row's key and where the part starts. */
fun sensitiveKey(rowKey: String, hit: Sensitive.Hit) = "$rowKey#${hit.start}"

/** Words of a mail with its sensitive parts hidden in pills (see above). [shown]: keys revealed; [asking]: the key being asked. */
@Composable
fun SensitiveText(
    text: String, hits: List<Sensitive.Hit>, rowKey: String,
    shown: Set<String>, asking: String?,
    onAsk: (String?) -> Unit, onShow: (String) -> Unit, onHide: (String) -> Unit, onCopy: (String) -> Unit,
) {
    val density = LocalDensity.current
    val segs = Sensitive.segments(text, hits)
    val inline = HashMap<String, InlineTextContent>()
    val revealed = mutableListOf<Sensitive.Seg>()
    val styled = buildAnnotatedString {
        for (s in segs) {
            val h = s.hit
            if (h == null) { append(s.text); continue }
            val key = sensitiveKey(rowKey, h)
            if (key in shown) {
                revealed += s
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = Wu.teal, background = Wu.teal.copy(alpha = 0.12f))) { append(s.text) }
            } else {
                val id = "s${h.start}"
                val asked = key == asking
                val mask = Sensitive.mask(s.text.length)
                // The pill's size is counted from its words (a placeholder needs a size before it is drawn).
                val width = with(density) { (if (asked) 200.dp else (h.kind.length * 7 + mask.length * 8 + 28).dp).toSp() }
                val height = with(density) { (if (asked) 44.dp else 28.dp).toSp() }
                inline[id] = InlineTextContent(Placeholder(width, height, PlaceholderVerticalAlign.Center)) {
                    if (asked) AskPill(h.kind, onYes = { onShow(key); onAsk(null) }, onNo = { onAsk(null) })
                    else HiddenPill(h.kind, mask) { onAsk(key) }
                }
                appendInlineContent(id, mask)
            }
        }
    }
    Column {
        Text(styled, inlineContent = inline, color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, lineHeight = 23.sp)
        if (revealed.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in revealed) {
                val hit = s.hit ?: continue
                Chip("Copier · ${hit.kind}") { onCopy(s.text) }
                Chip("Masquer") { onHide(sensitiveKey(rowKey, hit)) }
            }
        }
    }
}

/** The hidden value: its kind, and a stand-in (bullets, blurred on Android 12+) of about the same length. */
@Composable
private fun HiddenPill(kind: String, mask: String, onAsk: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Wu.elev2).border(1.dp, Wu.line, shape)
            .clearAndSetSemantics { contentDescription = "$kind masqué. Toucher pour afficher" }
            .clickable(role = Role.Button, onClick = onAsk).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(kind, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1)
        // The bullets are what hides the value, everywhere; the blur is a bonus.
        Text(mask, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1,
            modifier = if (Build.VERSION.SDK_INT >= 31) Modifier.blur(3.dp) else Modifier)
    }
}

/** « Afficher ? » with a ✓ and a ✕, each a 40dp touch target. */
@Composable
private fun AskPill(kind: String, onYes: () -> Unit, onNo: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Wu.elev3).border(1.dp, Wu.teal.copy(alpha = 0.5f), shape).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Afficher ?", color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
        Tick(Icons.Filled.Check, "Afficher $kind", Wu.teal, onYes)
        Tick(Icons.Filled.Close, "Garder masqué", Wu.text2, onNo)
    }
}

@Composable
private fun Tick(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun Chip(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(label, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1,
        modifier = Modifier.clip(shape).background(Wu.teal.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp))
}

/**
 * The line at the top of a mail holding sensitive data: « 3 données sensibles masquées » and « Tout afficher »,
 * which asks first (✓ / ✕). With everything shown: « Tout masquer ».
 */
@Composable
fun SensitiveBar(hidden: Int, total: Int, asking: Boolean, onAsk: (Boolean) -> Unit, onShowAll: () -> Unit, onHideAll: () -> Unit) {
    if (total <= 0) return
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val said = if (hidden == 0) "Données sensibles affichées"
            else if (hidden == 1) "1 donnée sensible masquée" else "$hidden données sensibles masquées"
        Text(said, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, modifier = Modifier.weight(1f))
        if (hidden == 0) Chip("Tout masquer", onHideAll)
        else if (asking) {
            Text("Afficher ?", color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp)
            Tick(Icons.Filled.Check, "Tout afficher", Wu.teal) { onShowAll(); onAsk(false) }
            Tick(Icons.Filled.Close, "Garder masqué", Wu.text2) { onAsk(false) }
        } else Chip("Tout afficher") { onAsk(true) }
    }
}
