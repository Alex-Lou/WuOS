package app.wuos.assist

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import app.wuos.OwnAppActivity
import app.wuos.apps.Family
import app.wuos.apps.FamilyTrust
import app.wuos.apps.Installed
import app.wuos.apps.OwnApp
import app.wuos.apps.Web
import app.wuos.home.AppInfo
import app.wuos.home.JsonStore
import app.wuos.home.Prefs
import app.wuos.panel.NightScreen
import app.wuos.panel.ShieldState
import app.wuos.panel.ToolsState
import app.wuos.panel.Torch
import app.wuos.phone.Person
import app.wuos.phone.PhoneData
import app.wuos.system.Safety
import app.wuos.ui.AppIcon
import app.wuos.ui.Fonts
import app.wuos.ui.ProvideLook
import app.wuos.ui.Wu
import app.wuos.ui.WuTheme
import app.wuos.ui.applyLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * « Assistant WuOS »: what Android opens on a long press of its home button (or the assist
 * gesture) once WuOS is the « Assistant numérique par défaut » ([Assistant] says why this
 * activity is enough). A see-through sheet over whatever is on screen: a search field with
 * the keyboard up, results as you type (apps, WuOS's own apps, contacts, the web) and a few
 * quick actions. In its own task, kept out of the recent apps: it never mixes with the home's
 * or the WuOS apps' windows. Back, a tap outside, or leaving it closes it for good: nothing of
 * it runs once closed. Nothing goes on the network but the web search the person touches
 * (and the voice, see [listen]).
 */
class AssistActivity : ComponentActivity() {
    private var query by mutableStateOf(TextFieldValue(""))
    private var installed by mutableStateOf<List<AppInfo>>(emptyList())
    private var people by mutableStateOf<List<Person>>(emptyList())
    private var prefs by mutableStateOf(Prefs())
    private var listening by mutableStateOf(false)
    /** Bumped when Android opens the assistant again while it is there: the field takes the focus again. */
    private var opened by mutableIntStateOf(0)
    private var recognizer: SpeechRecognizer? = null

    /** The microphone, asked only when the person touches it (Android's own question). */
    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) listen() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // WuOS crashed twice in a few minutes: nothing of WuOS opens until it is safe again.
        if (Safety.inRescue(this)) {
            finish()
            return
        }
        // Personnaliser's look, a small file read at once (as OwnAppActivity does): the first frame in the right colours.
        runCatching { (JsonStore(this, "prefs.json", Prefs.serializer()).load() ?: Prefs()).also { prefs = it; applyLook(it) } }
        enableEdgeToEdge()
        setContent { WuTheme { ProvideLook(prefs) { Sheet() } } }
        load()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        query = TextFieldValue("")
        opened++
    }

    /** Left (another app, the home, the screen off): closed for good, the microphone first. */
    override fun onStop() {
        super.onStop()
        stopListening()
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        stopListening()
        runCatching { recognizer?.destroy() }
        recognizer = null
        super.onDestroy()
    }

    /**
     * The apps, and the contacts only if WuOS may already read them (never asked here), off the
     * main thread. Read each time it opens: nothing is kept or refreshed while it is closed.
     */
    private fun load() {
        val app = applicationContext
        lifecycleScope.launch {
            installed = withContext(Dispatchers.IO) { runCatching { Installed.load(app) }.getOrDefault(emptyList()) }
            if (PhoneData.has(app, Manifest.permission.READ_CONTACTS)) {
                people = withContext(Dispatchers.IO) { runCatching { PhoneData.people(app) }.getOrDefault(emptyList()) }
            }
        }
    }

    // ------------------------------------------------------------------ what a touch does

    private fun done(ok: Boolean, failure: String) {
        if (ok) finish() else say(failure)
    }

    private fun open(pkg: String) {
        val ok = runCatching {
            when (AssistSearch.opening(pkg)) {
                AssistSearch.Opening.OWN_WINDOW -> OwnApp.ofPkg(pkg)?.let { OwnAppActivity.open(this, it) } == true
                AssistSearch.Opening.IN_HOME -> Assistant.openInHome(this, pkg)
                AssistSearch.Opening.INSTALLED -> Installed.launch(this, pkg)
            }
        }.getOrDefault(false)
        done(ok, "Impossible d'ouvrir cette app")
    }

    private fun web(text: String) = done(runCatching { Web.search(this, text) }.getOrDefault(false), "Aucun navigateur sur ce téléphone")

    /** The keyboard's « Rechercher »: the first app found, else the web (as the drawers' search does). */
    private fun go() {
        val text = query.text.trim()
        if (text.isEmpty()) return
        val first = AssistSearch.apps(AssistSearch.everyApp(installed), text).firstOrNull()
        if (first != null) open(first.pkg) else web(text)
    }

    /** A contact: the phone app's keypad with the number (nothing is called without a touch there). */
    private fun dial(number: String) =
        done(Installed.start(this, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))), "Aucune app de téléphone")

    private fun sms(number: String) =
        done(Installed.start(this, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))), "Aucune app de SMS")

    private fun torch() {
        runCatching { Torch.toggle(this) }
    }

    /** As the quick settings tile does: Android's permission page first if it is missing. */
    private fun night() {
        if (!ToolsState.night && !NightScreen.allowed(this)) {
            say("Autorise WuOS à s'afficher par-dessus les autres applis, puis réessaie.")
            done(Installed.start(this, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))), "Réglage introuvable")
            return
        }
        val wanted = !ToolsState.night
        runCatching { ToolsState.setNight(this, wanted) }
        if (wanted && !ToolsState.night) ToolsState.message?.let { say(it) }
    }

    /** As the quick settings tile does: Android's VPN consent first, then a touch switches it on. */
    private fun shield() {
        runCatching {
            if (ShieldState.running) return ShieldState.turnOff(this)
            val ask = ShieldState.consent(this)
            if (ask != null) {
                say("Accepte la demande d'Android, puis touche à nouveau « Bouclier ».")
                Installed.start(this, ask)
                return
            }
            ShieldState.turnOn(this)
        }
    }

    /** 5 minutes in MemoClock if it is ours and there, else in the phone's own clock (its screen shows it running). */
    private fun timer() {
        val set = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, 5 * 60)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Minuteur")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        val memo = runCatching { FamilyTrust.isFamily(this, Family.CLOCK) }.getOrDefault(false)
        val ok = (memo && Installed.start(this, Intent(set).setPackage(Family.CLOCK))) || Installed.start(this, Intent(set))
        done(ok, "Aucune horloge ne sait lancer un minuteur ici")
    }

    /** What is typed, as a new note in Kit-nNote (only the real one: the button shows only then); empty: Kit-nNote opens. */
    private fun note() {
        val text = query.text.trim()
        val ok = if (text.isEmpty()) Installed.launch(this, Family.NOTES)
        else Installed.start(this, Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(Family.NOTES).putExtra(Intent.EXTRA_TEXT, text))
        done(ok, "Kit-nNote ne répond pas")
    }

    // ------------------------------------------------------------------ the voice

    private fun mic() {
        if (listening) return stopListening()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runCatching { askMic.launch(Manifest.permission.RECORD_AUDIO) }
            return
        }
        listen()
    }

    /**
     * Dictation into the field, and nothing else (no command is acted on). Plainly: the words
     * are recognized by the phone's own recognizer service, often Google's, which may send the
     * voice to its servers. WuOS does no recognition itself; the button shows only when the
     * phone has such a service.
     */
    private fun listen() {
        val r = recognizer ?: runCatching { SpeechRecognizer.createSpeechRecognizer(this) }.getOrNull()?.also {
            it.setRecognitionListener(heard)
            recognizer = it
        } ?: return say("Pas de reconnaissance vocale sur ce téléphone")
        val ask = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        listening = runCatching { r.startListening(ask) }.isSuccess
    }

    private fun stopListening() {
        if (!listening) return
        listening = false
        runCatching { recognizer?.cancel() }
    }

    private fun fill(text: String?) {
        if (!text.isNullOrBlank()) query = TextFieldValue(text, TextRange(text.length))
    }

    private val heard = object : RecognitionListener {
        override fun onPartialResults(partial: Bundle?) = fill(partial?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
        override fun onResults(results: Bundle?) {
            listening = false
            fill(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
        }
        override fun onError(error: Int) {
            if (!listening) return
            listening = false
            say(if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) "Je n'ai rien entendu" else "La reconnaissance vocale ne répond pas")
        }
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------ the sheet

    @Composable
    private fun Sheet() {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        val quiet = remember { MutableInteractionSource() }
        // Asked once per opening, cheap: is there a recognizer service, is Kit-nNote the real one, a torch?
        val canListen = remember { runCatching { SpeechRecognizer.isRecognitionAvailable(this) }.getOrDefault(false) }
        val canNote = remember { runCatching { FamilyTrust.isFamily(this, Family.NOTES) }.getOrDefault(false) }
        val hasTorch = remember { runCatching { Torch.init(this); Torch.available }.getOrDefault(false) }
        LaunchedEffect(opened) {
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
        val text = query.text.trim()
        val all = remember(installed) { AssistSearch.everyApp(installed) }
        val apps = remember(all, text) { AssistSearch.apps(all, text) }
        val contacts = remember(people, text) { AssistSearch.contacts(people, text) }

        // A tap on the dimmed part (outside the card) closes it.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(quiet, indication = null) { finish() }) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(12.dp)) {
                Column(
                    Modifier.weight(1f, fill = false).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Wu.elev1)
                        .clickable(quiet, indication = null) { }
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Wu.text, fontFamily = Fonts.body, fontSize = 22.sp),
                            cursorBrush = SolidColor(Wu.teal),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { go() }),
                            modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "Rechercher" },
                            decorationBox = { field ->
                                Box(Modifier.clip(RoundedCornerShape(16.dp)).background(Wu.elev2).padding(horizontal = 14.dp, vertical = 12.dp)) {
                                    if (query.text.isEmpty()) Text(
                                        if (listening) "Je t'écoute…" else "Une app, un contact, une recherche…",
                                        color = Wu.muted, fontFamily = Fonts.body, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    field()
                                }
                            },
                        )
                        if (canListen) MicButton(listening) { mic() }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasTorch) Chip("Lampe", Torch.lit) { torch() }
                        Chip("Écran nuit", ToolsState.night) { night() }
                        Chip("Bouclier", ShieldState.running) { shield() }
                        Chip("Minuteur 5 min", false) { timer() }
                        if (canNote) Chip("Note rapide", false) { note() }
                    }
                    if (text.isNotEmpty()) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        apps.forEach { app -> AppRow(app) { open(app.pkg) } }
                        if (contacts.isNotEmpty()) Heading("Contacts")
                        contacts.forEach { p -> ContactRow(p) }
                        ResultRow("Chercher « $text » sur le web", Wu.cyan) { web(text) }
                    }
                }
            }
        }
    }

    @Composable
    private fun AppRow(app: AppInfo, onClick: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppIcon(app.pkg, 40.dp, badge = false)
            Text(app.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    @Composable
    private fun ContactRow(p: Person) {
        val number = p.numbers.firstOrNull()?.number ?: return
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = "Appeler") { dial(number) }
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(p.name, color = Wu.text, fontFamily = Fonts.body, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(number, color = Wu.text2, fontFamily = Fonts.body, fontSize = 13.sp, maxLines = 1)
            }
            Chip("SMS", false) { sms(number) }
        }
    }

    @Composable
    private fun Heading(text: String) =
        Text(text, color = Wu.muted, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp))

    @Composable
    private fun ResultRow(text: String, color: Color, onClick: () -> Unit) =
        Text(
            text, color = color, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            modifier = Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Wu.elev2)
                .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp),
        )

    @Composable
    private fun Chip(text: String, lit: Boolean, onClick: () -> Unit) =
        Text(
            text, color = if (lit) Wu.teal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (lit) Wu.teal.copy(alpha = 0.18f) else Wu.elev2)
                .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        )

    /** A plain microphone drawn in the theme's colour (lit while listening). */
    @Composable
    private fun MicButton(on: Boolean, onClick: () -> Unit) {
        val line = if (on) Wu.onTeal else Wu.teal
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(if (on) Wu.teal else Wu.elev2)
                .clickable(role = Role.Button, onClickLabel = if (on) "Arrêter la dictée" else "Dicter", onClick = onClick)
                .semantics { contentDescription = "Micro" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(24.dp)) {
                val u = size.minDimension / 24f
                val stroke = Stroke(width = 2f * u)
                drawRoundRect(line, topLeft = Offset(9f * u, 3f * u), size = Size(6f * u, 11f * u), cornerRadius = CornerRadius(3f * u), style = stroke)
                drawArc(line, startAngle = 0f, sweepAngle = 180f, useCenter = false, topLeft = Offset(5f * u, 6f * u), size = Size(14f * u, 12f * u), style = stroke)
                drawLine(line, Offset(12f * u, 18f * u), Offset(12f * u, 21f * u), strokeWidth = 2f * u)
            }
        }
    }
}
