package app.scamshield

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.scamshield.core.Label
import app.scamshield.core.RuleEngine
import app.scamshield.core.Sms
import app.scamshield.core.Source
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as ScamShieldApp
    private val flow by lazy { CheckFlow(app) }
    private var openId by mutableStateOf<String?>(null)
    private var language by mutableStateOf("English")
    private var nano by mutableStateOf<NanoState>(NanoState.Checking)
    private var busy by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        lifecycleScope.launch {
            RemoteRules.refresh()
            nano = app.screener.nanoStatus()
            screenPending()
        }
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Green, background = Paper, surface = CardBg)) { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        // The on-device model only runs in the foreground, so screen anything the receiver queued.
        lifecycleScope.launch { screenPending() }
    }

    private suspend fun screenPending() {
        if (busy) return
        busy = true
        try { flow.screenPending(language) } finally { busy = false }
    }

    /** Notification tap or share sheet. */
    private fun handle(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(EXTRA_MESSAGE_ID)?.let { openId = it }
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() } ?: return
            val sms = Sms("shared-${System.currentTimeMillis()}", "Shared message", text, System.currentTimeMillis())
            app.store.upsert(Checked(sms, RuleEngine.score(sms, RemoteRules.current)))
            openId = sms.id
            lifecycleScope.launch { flow.check(sms, language) }
        }
    }

    @Composable
    private fun Root() {
        val id = openId
        if (id == null) Home() else {
            BackHandler { openId = null }
            Detail(id)
        }
    }

    @Composable
    private fun Home() {
        val items by app.store.items.collectAsStateWithLifecycle()
        val stats by app.store.stats.collectAsStateWithLifecycle()
        val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
        LaunchedEffect(Unit) {
            perms.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_CONTACTS, Manifest.permission.POST_NOTIFICATIONS))
        }
        Scaffold(containerColor = Paper) { pad ->
            LazyColumn(Modifier.padding(pad).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(44.dp).background(Green, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_notification), contentDescription = null, tint = Paper, modifier = Modifier.size(26.dp))
                        }
                        Text("ScamShield", fontSize = 30.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, color = Ink)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Every text is checked privately, right on this phone.", fontSize = 18.sp, lineHeight = 26.sp, color = Soft)
                }
                item { StatsCard(stats.total, stats.cloud) }
                item { NanoCard() }
                if (items.isEmpty()) item { EmptyState() }
                else item {
                    Text("YOUR TEXTS", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = Soft,
                        modifier = Modifier.padding(top = 6.dp))
                }
                items(items, key = { it.sms.id }) { c -> MessageRow(c) { openId = c.sms.id } }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    /** The privacy split: how many texts stayed on the phone, how many needed the cloud. */
    @Composable
    private fun StatsCard(checked: Int, cloud: Int) {
        val stayed = (checked - cloud).coerceAtLeast(0)
        Column(
            Modifier.fillMaxWidth().background(Green, RoundedCornerShape(22.dp)).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("$checked", fontSize = 56.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, color = Paper)
                Text(if (checked == 1) "text checked\non this phone" else "texts checked\non this phone",
                    fontSize = 18.sp, lineHeight = 23.sp, color = Paper, modifier = Modifier.padding(bottom = 7.dp))
            }
            Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(99.dp)).background(Color(0x33F3EEE4))) {
                if (stayed > 0) Box(Modifier.weight(stayed.toFloat()).fillMaxHeight().background(Paper))
                if (cloud > 0) Box(Modifier.weight(cloud.toFloat()).fillMaxHeight().background(CloudLight))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Legend(Paper, "$stayed stayed here")
                Legend(CloudLight, "$cloud sent to the cloud")
            }
        }
    }

    @Composable
    private fun Legend(dot: Color, text: String) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(10.dp).background(dot, RoundedCornerShape(99.dp)))
            Text(text, fontSize = 16.sp, color = Paper)
        }
    }

    @Composable
    private fun EmptyState() {
        Column(
            Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(22.dp)).border(1.dp, Line, RoundedCornerShape(22.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("No texts to show yet", fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, color = Ink)
            Text("New texts are checked as they arrive. You can also share any message to ScamShield from another app.",
                fontSize = 17.sp, lineHeight = 25.sp, color = Soft)
            Spacer(Modifier.height(4.dp))
            Button(onClick = {
                Samples.all().forEach { app.store.upsert(Checked(it, RuleEngine.score(it, RemoteRules.current))) }
                lifecycleScope.launch { screenPending() }
            }, Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Paper)) {
                Text("Try with sample messages", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    @Composable
    private fun NanoCard() {
        val (text, action) = when (val s = nano) {
            NanoState.Checking -> "Checking for Gemini Nano…" to null
            NanoState.Ready -> "Gemini Nano is ready on this phone." to null
            is NanoState.Downloading -> "Downloading Gemini Nano… ${s.percent}%" to null
            NanoState.NeedsDownload -> "Download Gemini Nano to check texts privately (one time)." to "Download"
            is NanoState.Unavailable -> "${s.why}. ScamShield will use its built-in rules, and the cloud for suspicious texts." to null
        }
        if (nano == NanoState.Ready) return
        Column(
            Modifier.fillMaxWidth().background(AmberBg, RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text, fontSize = 16.sp, lineHeight = 23.sp, color = AmberInk)
            if (nano is NanoState.Downloading || nano == NanoState.Checking) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = AmberInk, trackColor = Color(0x339A5B00))
            }
            if (action != null) Button(onClick = {
                lifecycleScope.launch { app.screener.download().collect { nano = it } }
            }, shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = AmberInk, contentColor = Color.White)) {
                Text(action, fontSize = 16.sp)
            }
        }
    }

    private data class Tone(val headline: String, val short: String, val bg: Color, val fg: Color, val strong: Color)

    private fun tone(l: Label?): Tone = when (l) {
        Label.SAFE -> Tone("This looks safe", "Looks safe", GreenBg, Green, Green)
        Label.SUSPICIOUS -> Tone("Be careful with this one", "Be careful", AmberBg, AmberInk, Color(0xFFC98A1B))
        Label.SCAM -> Tone("This looks like a scam", "Scam", RedBg, Red, Red)
        null -> Tone("Checking this text…", "Not checked yet", Color(0xFFE9E3D6), Soft, Line)
    }

    @Composable
    private fun MessageRow(c: Checked, onClick: () -> Unit) {
        val t = tone(c.explanation?.label ?: c.screen?.label)
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(18.dp))
                .background(CardBg).border(1.dp, Line, RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        ) {
            Box(Modifier.width(8.dp).fillMaxHeight().background(t.strong))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(c.sms.sender, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Verdict(c.explanation?.label ?: c.screen?.label)
                }
                Text(c.sms.body, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 17.sp, lineHeight = 24.sp, color = Soft)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    c.screen?.let { Badge(it.source) }
                    if (c.explanation != null) Badge(Source.CLOUD)
                }
            }
        }
    }

    @Composable
    private fun Verdict(l: Label?) {
        val t = tone(l)
        Text(t.short, color = t.fg, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            modifier = Modifier.background(t.bg, RoundedCornerShape(99.dp)).padding(horizontal = 12.dp, vertical = 5.dp))
    }

    @Composable
    private fun Badge(s: Source) {
        val txt = when (s) { Source.ON_DEVICE -> "On this phone"; Source.CLOUD -> "Cloud"; Source.RULES -> "Built-in rules" }
        val (bg, fg) = if (s == Source.CLOUD) CloudBg to CloudInk else GreenBg to Green
        Text(txt, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.background(bg, RoundedCornerShape(99.dp)).padding(horizontal = 10.dp, vertical = 3.dp))
    }

    @Composable
    private fun Detail(id: String) {
        val items by app.store.items.collectAsStateWithLifecycle()
        val c = items.firstOrNull { it.sms.id == id } ?: run { openId = null; return }
        var working by remember { mutableStateOf(false) }
        val label = c.explanation?.label ?: c.screen?.label
        val t = tone(label)
        Scaffold(containerColor = Paper) { pad ->
            Column(Modifier.padding(pad).padding(horizontal = 18.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = { openId = null }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
                    Text("‹  All texts", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Green)
                }

                // Verdict first, in the largest type on the screen.
                Column(
                    Modifier.fillMaxWidth().background(if (label == Label.SCAM) Red else t.bg, RoundedCornerShape(22.dp)).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val on = if (label == Label.SCAM) Color.White else t.fg
                    Text(t.headline, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Serif, color = on)
                    c.explanation?.let { Text(it.summary, fontSize = 19.sp, lineHeight = 27.sp, color = on) }
                    if (c.screen == null || working) LinearProgressIndicator(Modifier.fillMaxWidth(), color = on, trackColor = on.copy(alpha = 0.25f))
                }

                // The text itself, as a message bubble.
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("From ${c.sms.sender}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Soft)
                    Text(c.sms.body, fontSize = 18.sp, lineHeight = 26.sp, color = Ink,
                        modifier = Modifier.background(CardBg, RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp))
                            .border(1.dp, Line, RoundedCornerShape(4.dp, 20.dp, 20.dp, 20.dp)).padding(16.dp))
                }

                c.explanation?.let { e ->
                    if (e.redFlags.isNotEmpty()) Section("Warning signs", e.redFlags, "!", Red, RedBg)
                    if (e.whatToDo.isNotEmpty()) Section("What to do", e.whatToDo, "✓", Green, GreenBg)
                } ?: c.screen?.takeIf { it.reasons.isNotEmpty() }?.let { Section("Why", it.reasons, "•", t.fg, t.bg) }
                c.error?.let { Text(it, color = Red, fontSize = 16.sp, lineHeight = 23.sp) }

                HowChecked(c)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Explain in", fontSize = 16.sp, color = Soft)
                    listOf("English", "Français").forEach { lang ->
                        val sel = language == lang
                        Text(lang, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (sel) Paper else Ink,
                            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(if (sel) Green else CardBg)
                                .border(1.dp, if (sel) Green else Line, RoundedCornerShape(99.dp))
                                .clickable {
                                    language = lang
                                    if (c.explanation != null) {
                                        working = true
                                        lifecycleScope.launch { flow.check(c.sms, lang); working = false }
                                    }
                                }.padding(horizontal = 16.dp, vertical = 9.dp))
                    }
                }

                Button(onClick = {
                    val msg = "Can you look at this text I got? ScamShield says: ${c.explanation?.summary ?: c.screen?.label}\n\n\"${c.sms.body}\""
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg), "Ask my family"))
                }, Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Paper)) {
                    Text("Ask my family", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                }
                if (c.screen != null && c.explanation == null && c.screen.label == Label.SAFE) {
                    OutlinedButton(onClick = {
                        working = true
                        lifecycleScope.launch { flow.check(c.sms, language, explainIfNeeded = false); working = false }
                    }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, Green)) {
                        Text("Check again on this phone", fontSize = 17.sp, color = Green)
                    }
                }
                TextButton(onClick = { app.store.remove(c.sms.id); openId = null }, Modifier.fillMaxWidth()) {
                    Text("Remove from list", fontSize = 16.sp, color = Soft)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    @Composable
    private fun Section(title: String, lines: List<String>, mark: String, fg: Color, bg: Color) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 21.sp, fontFamily = FontFamily.Serif, color = Ink)
            lines.forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.padding(top = 2.dp).size(26.dp).background(bg, RoundedCornerShape(99.dp)), contentAlignment = Alignment.Center) {
                        Text(mark, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = fg)
                    }
                    Text(line, fontSize = 18.sp, lineHeight = 26.sp, color = Ink, modifier = Modifier.weight(1f))
                }
            }
        }
    }

    /** The three tiers, and which of them this text actually went through. */
    @Composable
    private fun HowChecked(c: Checked) {
        val onPhone = c.screen?.source == Source.ON_DEVICE
        val cloud = c.explanation != null
        Column(
            Modifier.fillMaxWidth().background(CardBg, RoundedCornerShape(18.dp)).border(1.dp, Line, RoundedCornerShape(18.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("HOW THIS WAS CHECKED", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = Soft)
            Tier("Built-in rules", "On this phone, no AI", true, Green, GreenBg)
            Tier("Gemini Nano", if (onPhone) "On this phone, private" else "Not used for this text", onPhone, Green, GreenBg)
            Tier("Gemini in the cloud", if (cloud) "Only this text was sent, to explain it" else "Not needed. This text never left the phone", cloud, CloudInk, CloudBg)
        }
    }

    @Composable
    private fun Tier(name: String, detail: String, ran: Boolean, fg: Color, bg: Color) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(30.dp).background(if (ran) bg else Color(0xFFE9E3D6), RoundedCornerShape(99.dp)), contentAlignment = Alignment.Center) {
                Text(if (ran) "✓" else "–", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (ran) fg else Soft)
            }
            Column(Modifier.weight(1f)) {
                Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = if (ran) Ink else Soft)
                Text(detail, fontSize = 15.sp, lineHeight = 21.sp, color = Soft)
            }
        }
    }

    companion object {
        const val EXTRA_MESSAGE_ID = "message_id"

        // Palette shared with the launcher icon: deep green on warm paper.
        private val Paper = Color(0xFFF3EEE4)
        private val CardBg = Color(0xFFFBF8F2)
        private val Ink = Color(0xFF1B1A17)
        private val Soft = Color(0xFF5E594F)
        private val Line = Color(0xFFDDD5C5)
        private val Green = Color(0xFF1E4D3A)
        private val GreenBg = Color(0xFFDCE9E0)
        private val Red = Color(0xFFA8261A)
        private val RedBg = Color(0xFFF8DDD8)
        private val AmberInk = Color(0xFF7A4A00)
        private val AmberBg = Color(0xFFFBECC9)
        private val CloudInk = Color(0xFF2B4C9B)
        private val CloudBg = Color(0xFFDFE6F5)
        private val CloudLight = Color(0xFF9DB6F2)
    }
}
