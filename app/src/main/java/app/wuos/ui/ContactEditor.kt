package app.wuos.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.wuos.phone.ContactForm
import app.wuos.phone.ContactForm.Field
import app.wuos.phone.ContactForm.Kind
import app.wuos.phone.ContactWrite
import app.wuos.phone.PhoneData
import app.wuos.phone.SimContacts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WuOS's contact editor, full screen: a new contact ([id] null, [number] already
 * in if given) or one to change. Saved on the phone (ContactForm); the
 * « write contacts » permission is asked at the first « Enregistrer ».
 */
@Composable
fun ContactEditor(id: Long?, number: String? = null, onDone: (saved: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var before by remember { mutableStateOf<ContactForm.Form?>(null) }
    var form by remember {
        mutableStateOf(ContactForm.Form(fields = listOf(Field(null, Kind.PHONE, number.orEmpty(), ContactForm.PHONE_TYPES[0].first))))
    }
    var saving by remember { mutableStateOf(false) }
    // Where a new contact goes: the phone, SIM 1, SIM 2, or several (at least one).
    val sims = remember { if (id == null) PhoneData.sims(context) else emptyList() }
    var onPhone by remember { mutableStateOf(true) }
    var onSims by remember { mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(id) {
        if (id != null) withContext(Dispatchers.IO) { ContactForm.read(context, id) }?.let { before = it; form = it }
    }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    fun save() {
        if (form.name.isBlank() && form.fields.all { it.value.isBlank() }) return say("Un nom ou un numéro, au moins")
        val first = form.fields.firstOrNull { it.kind == Kind.PHONE && it.value.isNotBlank() }?.value
        val toSims = sims.filter { it.subId in onSims }
        if (toSims.isNotEmpty() && (first == null || form.name.isBlank())) return say("Sur la SIM : un nom et un numéro")
        saving = true
        scope.launch {
            val (ok, refused) = withContext(Dispatchers.IO) {
                val b = before
                val ok = when {
                    id != null && b != null -> ContactForm.update(context, id, b, form)
                    onPhone -> ContactForm.create(context, form) != null
                    else -> true
                }
                ok to toSims.filterNot { SimContacts.save(context, it.subId, form.name, first.orEmpty()) }
            }
            saving = false
            if (refused.isNotEmpty()) say(refused.joinToString(" et ") { it.label.substringBefore(" ·") } + " : la carte a refusé ce contact")
            when {
                !ok -> say("Android n'a pas enregistré ce contact")
                onPhone || refused.size < toSims.size -> onDone(true)
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) save() else say("Sans l'autorisation, WuOS ne peut pas enregistrer de contact")
    }

    Dialog(onDismissRequest = { onDone(false) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler { onDone(false) }
        Column(Modifier.fillMaxSize().background(Wu.bg).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Header(if (id == null) "Nouveau contact" else "Modifier", { onDone(false) }) {
                Text(
                    if (saving) "…" else "Enregistrer", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = !saving, role = Role.Button) {
                        if (PhoneData.has(context, ContactWrite.PERMISSION)) save() else permission.launch(ContactWrite.PERMISSION)
                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            if (id != null && before == null) {
                Text("…", color = Wu.text2, fontFamily = Fonts.body, modifier = Modifier.padding(20.dp))
                return@Column
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sims.isNotEmpty()) {
                    MonoLabel("Enregistrer dans", Modifier.padding(top = 12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Several at once; the last one chosen cannot be taken off.
                        Place("Téléphone", onPhone, Wu.teal) { if (!onPhone || onSims.isNotEmpty()) onPhone = !onPhone }
                        sims.forEach { sim ->
                            val label = sim.label.substringBefore(" ·")
                            val on = sim.subId in onSims
                            Place(label, on, simColor(label)) { if (!on || onPhone || onSims.size > 1) onSims = if (on) onSims - sim.subId else onSims + sim.subId }
                        }
                    }
                    if (onSims.isNotEmpty()) Text(
                        "Sur la SIM : le nom (court) et le premier numéro seulement, c'est tout ce qu'une carte garde.",
                        color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp,
                    )
                }
                MonoLabel("Nom", Modifier.padding(top = 12.dp))
                FormField(form.given, "Prénom", capitalize = true) { form = form.copy(given = it) }
                FormField(form.family, "Nom", capitalize = true) { form = form.copy(family = it) }

                for (kind in Kind.entries) {
                    MonoLabel(if (kind == Kind.PHONE) "Numéros" else "E-mails", Modifier.padding(top = 12.dp))
                    form.fields.withIndex().filter { it.value.kind == kind }.forEach { (i, f) ->
                        FieldRow(f,
                            onChange = { changed -> form = form.copy(fields = form.fields.toMutableList().also { it[i] = changed }) },
                            onRemove = { form = form.copy(fields = form.fields.toMutableList().also { it.removeAt(i) }) })
                    }
                    val types = if (kind == Kind.PHONE) ContactForm.PHONE_TYPES else ContactForm.EMAIL_TYPES
                    Text(
                        if (kind == Kind.PHONE) "+ Ajouter un numéro" else "+ Ajouter un e-mail", color = Wu.teal, fontFamily = Fonts.body, fontSize = 15.sp,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                            form = form.copy(fields = form.fields + Field(null, kind, "", types[0].first))
                        }.padding(vertical = 8.dp, horizontal = 4.dp),
                    )
                }
                Toggle("Favori (en haut du téléphone)", form.starred) { form = form.copy(starred = it) }
                if (onPhone) Text("Enregistré sur le téléphone. Un nouveau contact n'est envoyé à aucun compte (Google…).", color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp)
                Box(Modifier.height(24.dp))
            }
        }
    }
}

/** One place to save in (Téléphone, SIM 1, SIM 2): lit in its colour when chosen. */
@Composable
private fun Place(label: String, on: Boolean, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Text(
        (if (on) "✓ " else "") + label, color = if (on) color else Wu.text2, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
        modifier = Modifier.clip(CircleShape).background(if (on) color.copy(alpha = 0.16f) else Wu.elev2)
            .border(1.dp, if (on) color.copy(alpha = 0.5f) else Wu.line, CircleShape)
            .clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun FormField(value: String, placeholder: String, modifier: Modifier = Modifier, capitalize: Boolean = false, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev2).border(1.dp, Wu.line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, color = Wu.muted, fontFamily = Fonts.body, fontSize = 15.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 15.sp),
            cursorBrush = SolidColor(Wu.teal),
            keyboardOptions = KeyboardOptions(capitalization = if (capitalize) KeyboardCapitalization.Words else KeyboardCapitalization.None, keyboardType = type),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** A number or an e-mail: its type (touch to change), the value, and ✕. */
@Composable
private fun FieldRow(f: Field, onChange: (Field) -> Unit, onRemove: () -> Unit) {
    val types = if (f.kind == Kind.PHONE) ContactForm.PHONE_TYPES else ContactForm.EMAIL_TYPES
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            ContactForm.typeName(f.kind, f.type), color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).background(Wu.elev2).clickable(role = Role.Button) {
                val at = types.indexOfFirst { it.first == f.type }
                onChange(f.copy(type = types[(at + 1) % types.size].first))
            }.padding(horizontal = 10.dp, vertical = 6.dp),
        )
        FormField(f.value, if (f.kind == Kind.PHONE) "Numéro" else "Adresse e-mail", Modifier.weight(1f).padding(start = 8.dp),
            type = if (f.kind == Kind.PHONE) KeyboardType.Phone else KeyboardType.Email) { onChange(f.copy(value = it)) }
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Retirer", onClick = onRemove), contentAlignment = Alignment.Center) {
            Text("✕", color = Wu.text2, fontFamily = Fonts.body, fontSize = 16.sp)
        }
    }
}
