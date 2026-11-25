package app.scamshield

import android.Manifest
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
        super.onCreate(savedInstanceState)
        handle(intent)
        lifecycleScope.launch {
            RemoteRules.refresh()
            nano = app.screener.nanoStatus()
            screenPending()
        }
        setContent { MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF1A56DB))) { Root() } }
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
        Scaffold { pad ->
            LazyColumn(Modifier.padding(pad).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Spacer(Modifier.height(8.dp))
                    Text("ScamShield", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("Every text is checked privately on this phone.", fontSize = 18.sp, color = Color.DarkGray)
                }
                item { StatsCard(stats.total, stats.cloud) }
                item { NanoCard() }
                if (items.isEmpty()) item {
                    OutlinedButton(onClick = {
                        Samples.all().forEach { app.store.upsert(Checked(it, RuleEngine.score(it, RemoteRules.current))) }
                        lifecycleScope.launch { screenPending() }
                    }, Modifier.fillMaxWidth().height(56.dp)) { Text("Try with sample messages", fontSize = 18.sp) }
                }
                items(items, key = { it.sms.id }) { c -> MessageRow(c) { openId = c.sms.id } }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }

    @Composable
    private fun StatsCard(checked: Int, cloud: Int) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("$checked texts checked on this phone", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("$cloud sent to the cloud for an explanation · \$0.00 for the rest", fontSize = 16.sp, color = Color.DarkGray)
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
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4DE))) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text, fontSize = 16.sp)
                if (action != null) Button(onClick = {
                    lifecycleScope.launch { app.screener.download().collect { nano = it } }
                }) { Text(action) }
            }
        }
    }

    @Composable
    private fun MessageRow(c: Checked, onClick: () -> Unit) {
        Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Verdict(c.explanation?.label ?: c.screen?.label)
                    c.screen?.let { Badge(it.source) }
                    if (c.explanation != null) Badge(Source.CLOUD)
                }
                Text(c.sms.sender, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(c.sms.body, maxLines = 2, fontSize = 16.sp)
            }
        }
    }

    @Composable
    private fun Verdict(l: Label?) {
        val (txt, bg, fg) = when (l) {
            Label.SAFE -> Triple("Looks safe", Color(0xFFE6F4ED), Color(0xFF0F7B4F))
            Label.SUSPICIOUS -> Triple("Be careful", Color(0xFFFFF4DE), Color(0xFF9A5B00))
            Label.SCAM -> Triple("Scam", Color(0xFFFDECEA), Color(0xFFB42318))
            null -> Triple("Not checked yet", Color(0xFFEEEEEE), Color.DarkGray)
        }
        Text(txt, color = fg, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            modifier = Modifier.background(bg, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
    }

    @Composable
    private fun Badge(s: Source) {
        val txt = when (s) { Source.ON_DEVICE -> "On this phone"; Source.CLOUD -> "Cloud"; Source.RULES -> "Built-in rules" }
        val (bg, fg) = if (s == Source.CLOUD) Color(0xFFE8EFFC) to Color(0xFF1A56DB) else Color(0xFFE6F4ED) to Color(0xFF0F7B4F)
        Text(txt, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.background(bg, RoundedCornerShape(99.dp)).padding(horizontal = 8.dp, vertical = 2.dp))
    }

    @Composable
    private fun Detail(id: String) {
        val items by app.store.items.collectAsStateWithLifecycle()
        val c = items.firstOrNull { it.sms.id == id } ?: run { openId = null; return }
        var working by remember { mutableStateOf(false) }
        Scaffold { pad ->
            Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                TextButton(onClick = { openId = null }) { Text("‹ Back", fontSize = 18.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Verdict(c.explanation?.label ?: c.screen?.label)
                    c.screen?.let { Badge(it.source) }
                    if (c.explanation != null) Badge(Source.CLOUD)
                }
                Card { Column(Modifier.padding(16.dp)) {
                    Text("From ${c.sms.sender}", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text(c.sms.body, fontSize = 18.sp)
                } }
                c.explanation?.let { e ->
                    Text(e.summary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp)
                    if (e.redFlags.isNotEmpty()) Section("Warning signs", e.redFlags)
                    if (e.whatToDo.isNotEmpty()) Section("What to do", e.whatToDo)
                } ?: c.screen?.takeIf { it.reasons.isNotEmpty() }?.let { Section("Why", it.reasons) }
                c.error?.let { Text(it, color = Color(0xFFB42318), fontSize = 16.sp) }
                if (c.screen == null || working) LinearProgressIndicator(Modifier.fillMaxWidth())

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("English", "Français").forEach { lang ->
                        FilterChip(selected = language == lang, onClick = {
                            language = lang
                            if (c.explanation != null) {
                                working = true
                                lifecycleScope.launch { flow.check(c.sms, lang); working = false }
                            }
                        }, label = { Text(lang, fontSize = 16.sp) })
                    }
                }
                if (c.screen != null && c.explanation == null && c.screen.label == Label.SAFE) {
                    OutlinedButton(onClick = {
                        working = true
                        lifecycleScope.launch { flow.check(c.sms, language, explainIfNeeded = false); working = false }
                    }) { Text("Check again on this phone") }
                }
                Button(onClick = {
                    val msg = "Can you look at this text I got? ScamShield says: ${c.explanation?.summary ?: c.screen?.label}\n\n\"${c.sms.body}\""
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, msg), "Ask my family"))
                }, Modifier.fillMaxWidth().height(56.dp)) { Text("Ask my family", fontSize = 18.sp) }
                OutlinedButton(onClick = { app.store.remove(c.sms.id); openId = null }, Modifier.fillMaxWidth().height(56.dp)) {
                    Text("Remove from list", fontSize = 18.sp)
                }
            }
        }
    }

    @Composable
    private fun Section(title: String, lines: List<String>) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            lines.forEach { Text("• $it", fontSize = 18.sp, lineHeight = 26.sp) }
        }
    }

    companion object { const val EXTRA_MESSAGE_ID = "message_id" }
}
