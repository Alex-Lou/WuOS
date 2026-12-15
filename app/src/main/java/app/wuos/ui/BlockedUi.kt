package app.wuos.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wuos.phone.BlockSheet
import app.wuos.phone.BlockState
import app.wuos.phone.Blocked
import app.wuos.phone.Numbers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether [number] is blocked, read from Android off the main thread (null
 * while reading), again when [refresh] changes.
 */
@Composable
internal fun rememberBlockState(number: String, refresh: Any? = Unit): MutableState<BlockState?> {
    val context = LocalContext.current
    val state = remember(number) { mutableStateOf<BlockState?>(null) }
    LaunchedEffect(number, refresh) { state.value = withContext(Dispatchers.IO) { Blocked.state(context, number) } }
    return state
}

/**
 * « Bloquer » / « Débloquer » touched on a sheet in [before] state: done in
 * WuOS when it is the phone app, else Android's own list opened. Gives the
 * state read again and what to say. Never throws.
 */
internal suspend fun toggleBlock(context: Context, number: String, before: BlockState): Pair<BlockState, String> {
    val action = BlockSheet.action(before)
    if (action == BlockSheet.Action.OPEN_ANDROID) {
        val opened = Blocked.openAndroidList(context, number)
        return BlockState.UNKNOWN to BlockSheet.said(action, opened, BlockState.UNKNOWN)
    }
    return withContext(Dispatchers.IO) {
        val done = if (action == BlockSheet.Action.BLOCK) Blocked.block(context, number) else Blocked.unblock(context, number)
        val after = Blocked.state(context, number)
        after to BlockSheet.said(action, done, after)
    }
}

/** The same, as a toast, for the sheets and menus. */
internal suspend fun toggleBlockAndSay(context: Context, number: String, before: BlockState): BlockState {
    val (after, said) = toggleBlock(context, number, before)
    runCatching { Toast.makeText(context, said, Toast.LENGTH_LONG).show() }
    return after
}

/**
 * « Numéros bloqués »: WuOS's list when it is the phone app (each one
 * unblocked here), else Android's own screen. [onOpen] shows the list.
 */
internal suspend fun openBlockedNumbers(context: Context, onOpen: () -> Unit) {
    if (withContext(Dispatchers.IO) { Blocked.allowed(context) }) onOpen()
    else if (!Blocked.openAndroidList(context)) runCatching {
        Toast.makeText(context, "Impossible : ce téléphone n'ouvre pas sa liste de numéros bloqués", Toast.LENGTH_LONG).show()
    }
}

/** The blocked numbers kept by Android, each with « Débloquer » (by its line, whatever its writing). */
@Composable
internal fun BlockedNumbersDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var blocked by remember { mutableStateOf<List<Pair<Long, String>>?>(null) }
    LaunchedEffect(Unit) { blocked = withContext(Dispatchers.IO) { Blocked.list(context) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Wu.elev1,
        title = { Text("Numéros bloqués", color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val list = blocked
                if (list == null) Text("…", color = Wu.text2, fontFamily = Fonts.body)
                else if (list.isEmpty()) Text("Aucun. « Bloquer » sur la fiche d'un contact ou d'un numéro.", color = Wu.text2, fontFamily = Fonts.body)
                list.orEmpty().forEach { (id, number) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Numbers.format(number), color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("Débloquer", color = Wu.teal, fontFamily = Fonts.body, fontSize = 14.sp,
                            modifier = Modifier.clip(CircleShape).clickable(role = Role.Button) {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { Blocked.unblockId(context, id) }
                                    blocked = withContext(Dispatchers.IO) { Blocked.list(context) }
                                    runCatching {
                                        Toast.makeText(context, if (ok) "Numéro débloqué" else "Impossible : Android n'a pas débloqué ce numéro", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }.padding(10.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer", color = Wu.text, fontFamily = Fonts.body) } },
    )
}
