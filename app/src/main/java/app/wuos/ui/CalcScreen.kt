package app.wuos.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.calc.Calc

private val calcKeys = listOf(
    listOf("C", "( )", "%", "÷"),
    listOf("7", "8", "9", "×"),
    listOf("4", "5", "6", "−"),
    listOf("1", "2", "3", "+"),
    listOf("0", ",", "⌫", "="),
)

/**
 * WuOS's calculator: the sum as typed, its result live below; « = » keeps
 * the result to go on with it. A long press on the result copies it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CalcScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var expr by rememberSaveable { mutableStateOf("") }
    var done by rememberSaveable { mutableStateOf(false) } // « = » touched: the next digit starts a new sum
    val result = Calc.result(expr)

    fun press(k: String) {
        val ops = "+−×÷"
        when (k) {
            "C" -> expr = ""
            "⌫" -> expr = expr.dropLast(1)
            "=" -> result?.let { expr = it.replace(" ", ""); done = true; return }
            "( )" -> {
                val open = expr.count { it == '(' } - expr.count { it == ')' }
                val last = expr.lastOrNull()
                expr += if (open > 0 && last != null && (last.isDigit() || last == ')' || last == '%')) ")" else if (last != null && (last.isDigit() || last == ')')) "×(" else "("
            }
            in ops -> {
                // An operator after another one takes its place (except « −» for a negative number).
                expr = if (expr.isNotEmpty() && expr.last() in ops && !(k == "−" && expr.last() in "×÷")) expr.dropLast(1) + k
                else if (expr.isEmpty() && k != "−") expr else expr + k
            }
            "," -> {
                val number = expr.takeLastWhile { it.isDigit() || it == ',' }
                if (done) expr = "0,"
                else if (',' !in number) expr += if (number.isEmpty()) "0," else ","
            }
            else -> expr = if (done && k[0].isDigit()) k else expr + k
        }
        done = false
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Header("Calculatrice", onBack)
        Box(Modifier.weight(1f))
        // The sum, then its result (dim until « = »).
        Text(
            expr.ifEmpty { "0" }, color = Wu.text, fontFamily = Fonts.digits, textAlign = TextAlign.End,
            fontSize = if (expr.length > 14) 34.sp else 48.sp, lineHeight = 52.sp, maxLines = 3,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        )
        Text(
            if (done || result == null || result == expr) " " else "= $result",
            color = Wu.teal, fontFamily = Fonts.digits, fontSize = 28.sp, textAlign = TextAlign.End, maxLines = 1,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
                .combinedClickable(onClickLabel = "Garder le résultat", onClick = { press("=") }, onLongClick = {
                    result?.let {
                        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Résultat", it.replace(" ", "")))
                        Toast.makeText(context, "Résultat copié", Toast.LENGTH_SHORT).show()
                    }
                }),
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            calcKeys.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { k -> CalcKey(k, Modifier.weight(1f), onLong = if (k == "⌫") ({ expr = "" }) else null) { press(k) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CalcKey(k: String, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit) {
    val equals = k == "="
    val op = k in "+−×÷%" || k == "( )"
    val fill = when {
        equals -> Brush.linearGradient(listOf(Wu.teal, Wu.cyan))
        else -> Brush.verticalGradient(listOf(lerp(Wu.surface, Wu.text, 0.05f), Wu.surface))
    }
    Box(
        modifier.aspectRatio(1.15f).clip(CircleShape).background(fill)
            .border(1.dp, if (op) Wu.teal.copy(alpha = 0.35f) else Wu.line, CircleShape)
            .combinedClickable(onClickLabel = k, onClick = onClick, onLongClick = onLong),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            k, fontFamily = Fonts.digits, fontWeight = if (equals || op) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = if (k.length > 1) 22.sp else 28.sp,
            color = when { equals -> Wu.onTeal; op -> Wu.teal; k == "C" -> Wu.danger; else -> Wu.text },
        )
    }
}

