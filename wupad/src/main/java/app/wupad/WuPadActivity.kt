package app.wupad

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.wuos.BuildConfig
import app.wuos.home.Prefs
import app.wuos.keyboard.Backdrop
import app.wuos.keyboard.ColourMode
import app.wuos.keyboard.GradientWay
import app.wuos.keyboard.KeyboardChoice
import app.wuos.keyboard.OwnColours
import app.wuos.keyboard.Particles
import app.wuos.keyboard.TryKeyboard
import app.wuos.keyboard.KeyboardStyle
import app.wuos.keyboard.keyLook
import app.wuos.ui.Fonts
import app.wuos.ui.ACCENTS
import app.wuos.ui.BUBBLE_COLORS
import app.wuos.ui.KEYBOARD_BACKGROUNDS
import app.wuos.ui.MiniKeys
import app.wuos.ui.Wu
import app.wuos.ui.applyLook
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * WuPad's one screen. The first time: the guide, step by step (switch it on
 * in Android, choose it, try it, set it), each step checking by itself that
 * it is done. Afterwards: its state (and a button to put it back if Android
 * left it), its settings, the guide again, and the way back to the old keyboard.
 */
class WuPadActivity : ComponentActivity() {
    /** Opened from the « Nouvelle version » notification: install it at once. */
    private val updateAsked = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyLook(Setup.keyboardPrefs(this))
        Setup.firstLook(this)
        Updater.schedule(this)
        updateAsked.value = intent?.getBooleanExtra(Updater.EXTRA_UPDATE, false) == true
        setContent { WuPad(updateAsked) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(Updater.EXTRA_UPDATE, false)) updateAsked.value = true
    }
}

/** The guide's steps. */
private enum class Step { WELCOME, SWITCH_ON, CHOOSE, TRY, SETTINGS }

@Composable
private fun WuPad(updateAsked: androidx.compose.runtime.MutableState<Boolean>) {
    val context = LocalContext.current
    // Android 13+: WuPad's notifications (its updates) are asked once, at the end of the guide.
    val notifications = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    var guiding by remember { mutableStateOf(!Setup.guided(context)) }
    var step by remember { mutableStateOf(Step.WELCOME) }
    var enabled by remember { mutableStateOf(Setup.enabled(context)) }
    var chosen by remember { mutableStateOf(Setup.chosen(context)) }
    var tick by remember { mutableIntStateOf(0) }

    // Read again on each return (from Android's settings) and, while waiting for Android, every half second.
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    LaunchedEffect(tick, step, guiding) {
        while (true) {
            enabled = Setup.enabled(context)
            chosen = Setup.chosen(context)
            if (guiding && step == Step.SWITCH_ON && enabled) step = if (chosen) Step.TRY else Step.CHOOSE
            if (guiding && step == Step.CHOOSE && chosen) step = Step.TRY
            delay(500)
        }
    }

    Box(Modifier.fillMaxSize().background(Wu.bg).safeDrawingPadding().imePadding()) {
        if (guiding) {
            BackHandler(enabled = step != Step.WELCOME) { step = Step.entries[step.ordinal - 1] }
            Guide(step, enabled, chosen,
                next = { step = it },
                done = {
                    Setup.setGuided(context, true); guiding = false
                    if (android.os.Build.VERSION.SDK_INT >= 33) runCatching { notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                })
        } else {
            Home(enabled, chosen, updateAsked, onGuide = { step = Step.WELCOME; guiding = true })
        }
    }
}

// ───────────────────────────── The guide ──

@Composable
private fun Guide(step: Step, enabled: Boolean, chosen: Boolean, next: (Step) -> Unit, done: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp)) {
        if (step != Step.WELCOME) {
            Progress(step.ordinal)
            Text("Étape ${step.ordinal} sur 4", color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (step) {
                Step.WELCOME -> {
                    Glyph()
                    Title("Bonjour !")
                    Body("WuPad, c'est un nouveau clavier pour ton téléphone. On l'installe ensemble, en 4 petites étapes. Ça prend une minute.")
                    listOf(
                        "Les accents et apostrophes remis tout seuls",
                        "Le bon mot proposé quand on se trompe",
                        "Des couleurs et des styles au choix",
                        "Ton ancien clavier reste là, on y revient en un toucher",
                    ).forEach { Check(it) }
                }
                Step.SWITCH_ON -> {
                    Title("Allume WuPad dans Android")
                    Body("Le bouton en bas ouvre la liste des claviers d'Android. Là-bas :")
                    Card {
                        Small("CE QUE TU VAS VOIR")
                        FakeSwitch("Gboard (ou Clavier Samsung)", on = true, marked = false)
                        FakeSwitch("WuPad", on = false, marked = true)
                        Body("1. Touche l'interrupteur à côté de WuPad.\n2. Android affiche un message : touche « OK ».\n3. Reviens ici avec le bouton Retour.", color = Wu.text)
                    }
                    Hint("Le message d'Android (« peut collecter tout le texte… ») est le même pour tous les claviers. WuPad n'envoie rien : ce que tu tapes reste sur ton téléphone.")
                    if (enabled) Good("WuPad est allumé.")
                }
                Step.CHOOSE -> {
                    Good("WuPad est allumé.")
                    Title("Choisis-le comme clavier")
                    Body("Le bouton en bas ouvre une petite fenêtre d'Android par-dessus cet écran. Coche « WuPad ».")
                    Card {
                        Small("LA FENÊTRE D'ANDROID")
                        FakeRadio("Gboard", false)
                        FakeRadio("WuPad", true)
                    }
                    Hint("Plus tard, pour changer de clavier : garde le doigt sur la touche 🌐 de WuPad, la même fenêtre s'ouvre.")
                }
                Step.TRY -> {
                    Good("WuPad est ton clavier.")
                    Title("Essaie-le ici")
                    Body("Touche la case et écris « ca va deja » puis appuie sur espace : les accents se remettent tout seuls.")
                    TryField()
                    Hint("Si c'est encore l'ancien clavier qui apparaît, touche « Choisir WuPad » plus bas.")
                    Line("Choisir WuPad", Wu.teal) { Setup.openPicker(context) }
                }
                Step.SETTINGS -> {
                    Title("À ton goût")
                    Body("Tout se change plus tard, rien n'est obligatoire.")
                    KeyboardSettings()
                }
            }
        }
        when (step) {
            Step.WELCOME -> Big("C'est parti") { next(if (enabled && chosen) Step.TRY else if (enabled) Step.CHOOSE else Step.SWITCH_ON) }
            Step.SWITCH_ON -> if (enabled) Big("Continuer") { next(Step.CHOOSE) } else Big("Ouvrir la liste des claviers") { Setup.openKeyboardList(context) }
            Step.CHOOSE -> if (chosen) Big("Continuer") { next(Step.TRY) } else Big("Choisir WuPad") { Setup.openPicker(context) }
            Step.TRY -> Big("Il marche, continuer") { next(Step.SETTINGS) }
            Step.SETTINGS -> Big("Terminer", onClick = done)
        }
    }
}

@Composable
private fun Progress(at: Int) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for (i in 1..4) Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(if (i <= at) Wu.teal else Wu.elev2))
}

// ───────────────────────────── Every day ──

@Composable
private fun Home(enabled: Boolean, chosen: Boolean, updateAsked: androidx.compose.runtime.MutableState<Boolean>, onGuide: () -> Unit) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var update by remember { mutableStateOf<Updater.Latest?>(null) }
    /** -1: not started; 0..100: downloading; 101: handed to Android. */
    var progress by remember { mutableIntStateOf(-1) }
    var needsAllow by remember { mutableStateOf(false) }
    fun go(latest: Updater.Latest) {
        if (progress in 0..100) return
        if (!Updater.allowed(context)) { needsAllow = true; Updater.askAllow(context); return }
        needsAllow = false
        progress = 0
        scope.launch {
            val ok = Updater.install(context, latest) { progress = it }
            progress = if (ok) 101 else -1
        }
    }
    LifecycleResumeEffect(Unit) {
        scope.launch {
            update = Updater.newer(context)
            val u = update
            // From the notification, or back from Android's « Autoriser » page: carry on by itself.
            if (u != null && (updateAsked.value || (needsAllow && Updater.allowed(context)))) { updateAsked.value = false; go(u) }
        }
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(44)
            Text("WuPad", color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.semantics { heading() })
        }
        when {
            enabled && chosen -> Status(Wu.teal, "Tout est en ordre.", "WuPad est ton clavier.", null, null)
            enabled -> Status(Color(0xFFFBBF24), "Un autre clavier est choisi.", "Android utilise un autre clavier en ce moment.", "Remettre WuPad") { Setup.openPicker(context) }
            else -> Status(Color(0xFFFBBF24), "WuPad est éteint dans Android.", "Une mise à jour d'Android l'a peut-être éteint.", "Le rallumer") { Setup.openKeyboardList(context) }
        }
        // Only when the owner's Tower restricted this phone (it never joined: nothing).
        app.wuos.ui.TowerRestrictedBanner()
        update?.let { latest ->
            when {
                progress in 0..100 -> Status(Wu.teal, "Téléchargement… $progress %", "Puis Android demande « Installer ». Tes réglages sont gardés.", null, null)
                progress == 101 -> Status(Wu.teal, "Presque fini", "Touche « Installer » dans la fenêtre d'Android. WuPad redémarre à jour.", null, null)
                needsAllow -> Status(Color(0xFFFBBF24), "Une seule fois : autoriser WuPad", "Dans la page d'Android, allume « Autoriser cette source », puis reviens ici : ça continue tout seul.", "Ouvrir") { Updater.askAllow(context) }
                else -> Status(Color(0xFFFBBF24), "Nouvelle version prête", "Un toucher : WuPad la télécharge, la vérifie, puis Android demande « Installer ». Tes réglages sont gardés.", "Mettre à jour") { go(latest) }
            }
        }
        Section("Essayer")
        TryField()
        Section("Réglages")
        KeyboardSettings()
        Section("Aide")
        Line("Refaire le guide", onClick = onGuide)
        Line("Revenir à mon ancien clavier", Color(0xFFFCA5A5)) { Setup.openPicker(context) }
        Hint("Dans la fenêtre qui s'ouvre, coche ton ancien clavier (Gboard, Clavier Samsung…). WuPad reste installé, tu peux revenir quand tu veux. Pour l'enlever tout à fait : désinstalle WuPad, rien ne reste.")
        Section("À propos")
        // Hidden: a long press switches between the family's versions and « test » (the owner's newest);
        // a double tap opens « Rejoindre la Tour » (only the owner shows it).
        var test by remember { mutableStateOf(Updater.followsTest(context)) }
        var join by remember { mutableStateOf(false) }
        if (join) app.wuos.ui.JoinTowerDialog { join = false }
        Hint("WuPad ${BuildConfig.VERSION_NAME}${if (test) " (versions de test)" else ""} · le clavier de WuOS. Ce que tu tapes ne quitte jamais ton téléphone ; WuPad ne va sur Internet que pour voir s'il y a une nouvelle version et la liste des kaomoji.\nDictionnaire : Lexique 3.83 (B. New, C. Pallier, lexique.org), licence CC BY-SA 4.0. Kaomoji : kaomoji-collection, licence MIT.", Modifier.pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { join = true }, onLongPress = {
                test = !test
                Updater.setFollowsTest(context, test)
                Toast.makeText(context, if (test) "WuPad suit les versions de test" else "WuPad suit les versions de la famille", Toast.LENGTH_SHORT).show()
                scope.launch { update = Updater.newer(context) }
            })
        })
    }
}

// ───────────────────────────── The settings (guide and every day) ──

@Composable
private fun KeyboardSettings() {
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(Setup.keyboardPrefs(context)) }
    var choice by remember { mutableStateOf(KeyboardChoice.load(context)) }
    fun set(p: Prefs) { prefs = p; Setup.saveKeyboardPrefs(context, p) }
    fun pick(c: KeyboardChoice) { choice = c; KeyboardChoice.save(context, c) }

    Small("LANGUES")
    Line("Français, espagnol ou les deux") { Setup.openLanguages(context) }
    Hint("Avec les deux, la touche 🌐 passe de l'un à l'autre.")

    Small("APPARENCE")
    // The real keyboard, at its size: it changes with each choice below (what is typed stays here).
    TryKeyboard(choice, onNextStyle = {
        val styles = KeyboardStyle.shown
        pick(choice.copy(style = styles[(styles.indexOf(choice.style) + 1) % styles.size]))
    }, modifier = Modifier.fillMaxWidth().height(266.dp))

    Small("STYLE")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KeyboardStyle.shown.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { st ->
                    val on = choice.style == st
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (on) Wu.elev2 else Wu.elev1)
                            .border(2.dp, if (on) Wu.teal else Color.Transparent, RoundedCornerShape(14.dp))
                            .clickable(role = Role.RadioButton, onClickLabel = "Style ${st.label}") { pick(choice.copy(style = st)) }
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        MiniKeys(keyLook(st, Wu.palette, choice.colours, choice.own))
                        Text(st.label, color = Wu.text, fontFamily = Fonts.body, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    Small("COULEURS")
    Segments(listOf(ColourMode.ORIGINAL to "D'origine", ColourMode.MINE to "Les miennes"), choice.colours.takeIf { it != ColourMode.THEME } ?: ColourMode.ORIGINAL) {
        pick(choice.copy(colours = it))
    }
    if (choice.colours == ColourMode.MINE) {
        val own = choice.own
        fun setOwn(o: OwnColours) = pick(choice.copy(own = o))
        Label("Fond")
        Segments(Backdrop.entries.map { it to if (it == Backdrop.GRADIENT) "Dégradé" else it.label }, own.backdrop) { setOwn(own.copy(backdrop = it)) }
        when (own.backdrop) {
            Backdrop.STYLE -> {}
            Backdrop.SOLID -> Swatches(own.bg1, KEYBOARD_BACKGROUNDS) { setOwn(own.copy(bg1 = it)) }
            Backdrop.GRADIENT -> {
                Label("De")
                Swatches(own.bg1, KEYBOARD_BACKGROUNDS) { setOwn(own.copy(bg1 = it)) }
                Label("Vers")
                Swatches(own.bg2, KEYBOARD_BACKGROUNDS) { setOwn(own.copy(bg2 = it)) }
                Label("Sens")
                Segments(GradientWay.entries.map { it to it.label }, own.way) { setOwn(own.copy(way = it)) }
            }
        }
        Label("Touches")
        Swatches(own.keys, BUBBLE_COLORS, origin = { setOwn(own.copy(keys = null)) }) { setOwn(own.copy(keys = it)) }
        Label("Particules")
        Swatches(own.particles, ACCENTS + 0xFFFFFFFF, origin = { setOwn(own.copy(particles = null)) }) { setOwn(own.copy(particles = it)) }
    }
    Label("Effets quand on tape")
    Segments(Particles.entries.map { it to it.label }, choice.particles) { pick(choice.copy(particles = it)) }

    Small("CONFORT")
    Toggle("Remettre les accents (français)", "ca → ça, deja → déjà, jai → j'ai. Le bon mot est proposé au-dessus des touches.", prefs.keyboardCorrect) { set(prefs.copy(keyboardCorrect = it)) }
    Toggle("Espace avant ? ! : ;", "quoi? → quoi ? comme en français. Jamais dans 12:30, un lien ou un smiley :)", prefs.keyboardFrenchSpaces) { set(prefs.copy(keyboardFrenchSpaces = it)) }
    Toggle("Kaomoji de MemoChat", "Tape « câlin » : (づ｡◕‿‿◕｡)づ est proposé ; « ( » propose des visages.", prefs.keyboardKaomoji) { set(prefs.copy(keyboardKaomoji = it)) }
}

// ───────────────────────────── Pieces ──

/** One choice among a few, side by side (the one chosen filled). */
@Composable
private fun <T> Segments(items: List<Pair<T, String>>, chosen: T, onPick: (T) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Wu.elev1).padding(3.dp),
) {
    items.forEach { (v, name) ->
        val on = v == chosen
        Text(
            name, color = if (on) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, textAlign = TextAlign.Center, maxLines = 1,
            modifier = Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (on) Wu.teal else Color.Transparent)
                .clickable(role = Role.RadioButton) { onPick(v) }.padding(vertical = 11.dp),
        )
    }
}

/** A row of colours (scrolls); [origin]: a first « D'origine » (the style's own). */
@Composable
private fun Swatches(chosen: Long?, colours: List<Long>, origin: (() -> Unit)? = null, onPick: (Long) -> Unit) = Row(
    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
) {
    if (origin != null) {
        val none = chosen == null
        Text(
            "D'origine", color = if (none) Wu.onTeal else Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (none) Wu.teal else Wu.elev2).clickable(role = Role.RadioButton, onClick = origin)
                .padding(horizontal = 12.dp, vertical = 9.dp),
        )
    }
    colours.forEach { c ->
        val on = c == chosen
        Box(
            Modifier.size(40.dp).clip(CircleShape).border(if (on) 3.dp else 1.dp, if (on) Wu.teal else Wu.line, CircleShape)
                .padding(if (on) 5.dp else 0.dp).clip(CircleShape).background(Color(c))
                .clickable(role = Role.RadioButton, onClickLabel = "Cette couleur") { onPick(c) },
        )
    }
}

@Composable
private fun Label(text: String) = Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))

@Composable
private fun TryField() {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    BasicTextField(
        value = text, onValueChange = { text = it },
        textStyle = TextStyle(color = Wu.text, fontSize = 18.sp, fontFamily = Fonts.body),
        cursorBrush = SolidColor(Wu.teal),
        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).clip(RoundedCornerShape(16.dp)).background(Wu.elev1)
            .border(2.dp, Wu.teal, RoundedCornerShape(16.dp)).padding(14.dp).focusRequester(focus),
        decorationBox = { inner -> Box { if (text.isEmpty()) Text("Écris ici…", color = Wu.muted, fontSize = 18.sp, fontFamily = Fonts.body); inner() } },
    )
}

@Composable
private fun Glyph(size: Int = 72) = Box(
    Modifier.size(size.dp).clip(RoundedCornerShape((size / 3.6f).dp)).background(Color(0xFF134E4A)),
    contentAlignment = Alignment.Center,
) { Text("⌨", color = Wu.teal, fontSize = (size / 2).sp) }

@Composable
private fun Title(text: String) = Text(text, color = Wu.text, fontFamily = Fonts.digits, fontWeight = FontWeight.Bold, fontSize = 28.sp,
    modifier = Modifier.semantics { heading() })

@Composable
private fun Body(text: String, color: Color = Wu.text2) = Text(text, color = color, fontFamily = Fonts.body, fontSize = 17.sp, lineHeight = 25.sp)

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, color = Wu.muted, fontFamily = Fonts.body, fontSize = 14.sp, lineHeight = 20.sp, modifier = modifier)

@Composable
private fun Small(text: String) = Text(text, color = Wu.muted, fontFamily = Fonts.body, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun Section(text: String) = Text(text, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp,
    modifier = Modifier.padding(top = 14.dp).semantics { heading() })

@Composable
private fun Check(text: String) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("✓", color = Wu.teal, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    Text(text, color = Wu.text, fontFamily = Fonts.body, fontSize = 17.sp)
}

@Composable
private fun Good(text: String) = Text("✓  $text", color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

@Composable
private fun Card(content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Wu.elev1).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
) { content() }

@Composable
private fun FakeSwitch(name: String, on: Boolean, marked: Boolean) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if (marked) Modifier.border(2.dp, Wu.teal, RoundedCornerShape(12.dp)) else Modifier).padding(10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = if (marked) FontWeight.Bold else FontWeight.Normal, fontSize = 16.sp, modifier = Modifier.weight(1f))
    Box(Modifier.width(40.dp).height(22.dp).clip(CircleShape).background(if (on) Wu.teal else Wu.elev3))
}

@Composable
private fun FakeRadio(name: String, on: Boolean) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Box(Modifier.size(20.dp).clip(CircleShape).border(if (on) 6.dp else 2.dp, if (on) Wu.teal else Wu.muted, CircleShape))
    Text(name, color = Wu.text, fontFamily = Fonts.body, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, fontSize = 16.sp)
}

@Composable
private fun Status(dot: Color, title: String, text: String, action: String?, onAction: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Wu.elev1)
        .then(if (onAction != null) Modifier.clickable(role = Role.Button, onClickLabel = action, onClick = onAction) else Modifier).padding(14.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
    Column(Modifier.weight(1f)) {
        Text(title, color = Wu.text, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(text, color = Wu.text2, fontFamily = Fonts.body, fontSize = 14.sp)
    }
    if (action != null) Text(action, color = Wu.teal, fontFamily = Fonts.body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
}

@Composable
private fun Line(text: String, color: Color = Wu.text, onClick: () -> Unit) = Text(
    text, color = color, fontFamily = Fonts.body, fontSize = 17.sp,
    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 14.dp),
)

@Composable
private fun Toggle(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Switch) { onChange(!on) }.padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    Column(Modifier.weight(1f)) {
        Text(title, color = Wu.text, fontFamily = Fonts.body, fontSize = 17.sp)
        Text(hint, color = Wu.muted, fontFamily = Fonts.body, fontSize = 13.sp)
    }
    Switch(checked = on, onCheckedChange = null, colors = SwitchDefaults.colors(
        checkedThumbColor = Wu.onTeal, checkedTrackColor = Wu.teal, uncheckedThumbColor = Wu.text2, uncheckedTrackColor = Wu.elev2, uncheckedBorderColor = Wu.elev3,
    ))
}

@Composable
private fun Big(text: String, onClick: () -> Unit) = Box(
    Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 58.dp).clip(RoundedCornerShape(18.dp)).background(Wu.teal)
        .clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Text(text, color = Wu.onTeal, fontFamily = Fonts.body, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
