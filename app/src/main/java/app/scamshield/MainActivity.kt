package app.scamshield

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handle(intent)
        lifecycleScope.launch {
            RemoteRules.refresh()
            nano = app.screener.nanoStatus()
            screenPending()
        }
        setContent { ScamShieldTheme { Root() } }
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
        Scaffold(containerColor = P.bg) { pad ->
            LazyColumn(
                Modifier.padding(pad),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item { Header() }
                item { StatsCard(stats.total, stats.cloud) }
                item { NanoCard() }
                if (items.isEmpty()) item { EmptyState() } else {
                    item {
                        val flagged = items.count { (it.explanation?.label ?: it.screen?.label) != Label.SAFE }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent texts", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = P.ink, modifier = Modifier.weight(1f))
                            if (flagged > 0) Chip("$flagged need a look", P.scam, P.scamBg)
                        }
                    }
                    items(items, key = { it.sms.id }) { c -> MessageRow(c) { openId = c.sms.id } }
                }
            }
        }
    }

    @Composable
    private fun Header() {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF1E4D3A)), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.size(78.dp))
            }
            Column {
                Text("ScamShield", fontSize = 28.sp, fontWeight = FontWeight.Black, color = P.ink, letterSpacing = (-0.5).sp)
                Text("Every text is checked privately on this phone", fontSize = 15.sp, color = P.muted, lineHeight = 20.sp)
            }
        }
    }

    @Composable
    private fun StatsCard(checked: Int, cloud: Int) {
        val private = (checked - cloud).coerceAtLeast(0)
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E4D3A), contentColor = Color(0xFFF3EEE4)),
        ) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("TEXTS CHECKED ON THIS PHONE", fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Color(0xFFB9D3C5))
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("$checked", fontSize = 56.sp, fontWeight = FontWeight.Black, lineHeight = 56.sp)
                    Text("texts", fontSize = 18.sp, modifier = Modifier.padding(bottom = 10.dp), color = Color(0xFFD5E4DB))
                }
                // Share of texts that never left the phone.
                Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)).background(Color(0x33F3EEE4))) {
                    if (checked > 0) {
                        if (private > 0) Box(Modifier.weight(private.toFloat()).fillMaxHeight().background(Color(0xFF9FDDB9)))
                        if (cloud > 0) Box(Modifier.weight(cloud.toFloat()).fillMaxHeight().background(Color(0xFFAFC0FF)))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Legend(Color(0xFF9FDDB9), "$private stayed private")
                    Legend(Color(0xFFAFC0FF), "$cloud explained in the cloud")
                }
                Text("Only suspicious texts ever leave your phone. Checking the rest is free.", fontSize = 14.sp, color = Color(0xFFD5E4DB), lineHeight = 19.sp)
            }
        }
    }

    @Composable
    private fun Legend(color: Color, text: String) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun NanoCard() {
        val (text, action) = when (val s = nano) {
            NanoState.Checking -> "Checking for Gemini Nano…" to null
            NanoState.Ready -> "Gemini Nano is ready on this phone." to null
            is NanoState.Downloading -> "Downloading Gemini Nano… ${s.percent}%" to null
            NanoState.NeedsDownload -> "Download Gemini Nano to check texts privately. It's a one-time download." to "Download"
            is NanoState.Unavailable -> "${s.why}. ScamShield will use its built-in rules, and the cloud for suspicious texts." to null
        }
        // No banner when this phone has no Gemini Nano: the built-in rules take over quietly.
        if (nano == NanoState.Ready || nano is NanoState.Unavailable) return
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = P.card), border = BorderStroke(1.dp, P.line),
        ) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                GlyphCircle("i", P.careful, P.carefulBg, 36.dp, 17)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text, fontSize = 15.sp, color = P.ink, lineHeight = 21.sp)
                    if (nano is NanoState.Downloading) LinearProgressIndicator(
                        progress = { (nano as NanoState.Downloading).percent / 100f }, Modifier.fillMaxWidth(), color = P.brand, trackColor = P.sunk,
                    )
                    if (action != null) Button(onClick = {
                        lifecycleScope.launch { app.screener.download().collect { nano = it } }
                    }, shape = RoundedCornerShape(14.dp)) { Text(action, fontSize = 16.sp) }
                }
            }
        }
    }

    @Composable
    private fun EmptyState() {
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = P.card), border = BorderStroke(1.dp, P.line),
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                GlyphCircle("✓", P.safe, P.safeBg, 64.dp, 30)
                Text("No texts yet", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = P.ink)
                Text("New texts are checked as they arrive. You can also share a message here from WhatsApp or email.",
                    fontSize = 16.sp, color = P.muted, textAlign = TextAlign.Center, lineHeight = 22.sp)
                Button(onClick = {
                    Samples.all().forEach { app.store.upsert(Checked(it, RuleEngine.score(it, RemoteRules.current))) }
                    lifecycleScope.launch { screenPending() }
                }, Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp)) {
                    Text("Try with sample messages", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    @Composable
    private fun MessageRow(c: Checked, onClick: () -> Unit) {
        val v = verdictStyle(c.explanation?.label ?: c.screen?.label)
        Card(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick = onClick), shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = P.card), border = BorderStroke(1.dp, P.line),
        ) {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                GlyphCircle(v.glyph, v.fg, v.bg)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.sms.sender, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = P.ink, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(ago(c.sms.receivedAt), fontSize = 13.sp, color = P.muted)
                    }
                    Text(c.sms.body, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 16.sp, color = P.muted, lineHeight = 22.sp)
                    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Chip(v.title, v.fg, v.bg)
                        c.screen?.let { SourceChip(it.source) }
                        if (c.explanation != null) SourceChip(Source.CLOUD)
                    }
                }
            }
        }
    }

    private fun ago(t: Long) = DateUtils.getRelativeTimeSpanString(t, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

    @Composable
    private fun Detail(id: String) {
        val items by app.store.items.collectAsStateWithLifecycle()
        val c = items.firstOrNull { it.sms.id == id } ?: run { openId = null; return }
        var working by remember { mutableStateOf(false) }
        val label = c.explanation?.label ?: c.screen?.label
        val v = verdictStyle(label)
        Scaffold(containerColor = P.bg) { pad ->
            Column(
                Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TextButton(onClick = { openId = null }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("←  All texts", fontSize = 18.sp, color = P.ink, fontWeight = FontWeight.SemiBold)
                }

                // Verdict banner
                Column(
                    Modifier.fillMaxWidth().background(v.bg, RoundedCornerShape(28.dp)).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        GlyphCircle(v.glyph, P.card, v.fg, 52.dp, 24)
                        Text(v.title, fontSize = 32.sp, fontWeight = FontWeight.Black, color = v.fg, letterSpacing = (-0.5).sp)
                    }
                    c.explanation?.let { Text(it.summary, fontSize = 21.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp, color = P.ink) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        c.screen?.let { SourceChip(it.source) }
                        if (c.explanation != null) SourceChip(Source.CLOUD)
                    }
                    if (c.screen == null || working) LinearProgressIndicator(Modifier.fillMaxWidth(), color = v.fg, trackColor = P.card)
                }

                // The message itself, as a chat bubble
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("From ${c.sms.sender} · ${ago(c.sms.receivedAt)}", fontSize = 14.sp, color = P.muted, fontWeight = FontWeight.SemiBold)
                    Text(c.sms.body, fontSize = 18.sp, lineHeight = 26.sp, color = P.ink,
                        modifier = Modifier.fillMaxWidth().background(P.card, RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp))
                            .border(1.dp, P.line, RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp)).padding(18.dp))
                }

                c.explanation?.let { e ->
                    if (e.redFlags.isNotEmpty()) Section("Warning signs", e.redFlags) { GlyphCircle("!", P.careful, P.carefulBg, 28.dp, 14) }
                    if (e.whatToDo.isNotEmpty()) Section("What to do", e.whatToDo, numbered = true)
                } ?: c.screen?.takeIf { it.reasons.isNotEmpty() }?.let { Section("Why", it.reasons) { GlyphCircle("•", P.muted, P.sunk, 28.dp, 14) } }
                c.error?.let { Text(it, color = P.scam, fontSize = 16.sp) }

                // Language for the cloud explanation
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Explain in", fontSize = 14.sp, color = P.muted, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth().background(P.sunk, RoundedCornerShape(16.dp)).padding(4.dp)) {
                        listOf("English", "Français").forEach { lang ->
                            val on = language == lang
                            Box(
                                Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (on) P.card else Color.Transparent)
                                    .clickable {
                                        language = lang
                                        if (c.explanation != null) {
                                            working = true
                                            lifecycleScope.launch { flow.check(c.sms, lang); working = false }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) { Text(lang, fontSize = 17.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) P.ink else P.muted) }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        val msg = "Can you look at this text I got? ScamShield says: ${c.explanation?.summary ?: c.screen?.label}\n\n\"${c.sms.body}\""
                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg), "Ask my family"))
                    }, Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(18.dp)) {
                        Text("Ask my family", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                    if (c.screen != null && c.explanation == null && c.screen.label == Label.SAFE) {
                        OutlinedButton(onClick = {
                            working = true
                            lifecycleScope.launch { flow.check(c.sms, language, explainIfNeeded = false); working = false }
                        }, Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp), border = BorderStroke(1.5.dp, P.line)) {
                            Text("Check again on this phone", fontSize = 17.sp, color = P.ink)
                        }
                    }
                    TextButton(onClick = { app.store.remove(c.sms.id); openId = null }, Modifier.fillMaxWidth().height(52.dp)) {
                        Text("Remove from list", fontSize = 17.sp, color = P.muted)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    @Composable
    private fun Section(title: String, lines: List<String>, numbered: Boolean = false, bullet: (@Composable () -> Unit)? = null) {
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = P.card), border = BorderStroke(1.dp, P.line),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = P.ink)
                lines.forEachIndexed { i, line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (numbered) GlyphCircle("${i + 1}", P.onBrand, P.brand, 28.dp, 14) else bullet?.invoke()
                        Text(line, fontSize = 18.sp, lineHeight = 25.sp, color = P.ink, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
    }

    companion object { const val EXTRA_MESSAGE_ID = "message_id" }
}
