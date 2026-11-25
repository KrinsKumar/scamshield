package app.scamshield

import android.content.Context
import app.scamshield.core.Explanation
import app.scamshield.core.Label
import app.scamshield.core.RiskResult
import app.scamshield.core.Screen
import app.scamshield.core.Sms
import app.scamshield.core.Source
import app.scamshield.core.Stats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One checked message and everything we learned about it. Stored only on the phone. */
data class Checked(
    val sms: Sms,
    val risk: RiskResult,
    val screen: Screen? = null,
    val explanation: Explanation? = null,
    val error: String? = null,
)

/** Tiny JSON-file store. Messages never leave the phone except the suspicious one being explained. */
class MessageStore(context: Context) {
    private val file = File(context.filesDir, "messages.json")
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<Checked>> = _items
    private val _stats = MutableStateFlow(loadStats())
    val stats: StateFlow<Stats> = _stats

    @Synchronized fun upsert(c: Checked) {
        _items.update { list -> (listOf(c) + list.filter { it.sms.id != c.sms.id }).sortedByDescending { it.sms.receivedAt }.take(500) }
        save()
    }

    @Synchronized fun recordStats(s: Stats) { _stats.value = s; save() }

    @Synchronized fun remove(id: String) { _items.update { l -> l.filter { it.sms.id != id } }; save() }

    fun get(id: String) = _items.value.firstOrNull { it.sms.id == id }

    private fun save() {
        val arr = JSONArray()
        _items.value.forEach { arr.put(toJson(it)) }
        val s = _stats.value
        file.writeText(JSONObject().put("items", arr)
            .put("stats", JSONObject().put("onDevice", s.onDevice).put("cloud", s.cloud).put("rulesOnly", s.rulesOnly)).toString())
    }

    private fun root() = runCatching { JSONObject(file.readText()) }.getOrNull()
    private fun load(): List<Checked> = root()?.optJSONArray("items")?.let { a -> (0 until a.length()).mapNotNull { runCatching { fromJson(a.getJSONObject(it)) }.getOrNull() } } ?: emptyList()
    private fun loadStats(): Stats = root()?.optJSONObject("stats")?.let { Stats(it.optInt("onDevice"), it.optInt("cloud"), it.optInt("rulesOnly")) } ?: Stats()

    private fun strs(l: List<String>) = JSONArray().apply { l.forEach { put(it) } }
    private fun list(a: JSONArray?) = a?.let { (0 until it.length()).map(it::getString) } ?: emptyList()

    private fun toJson(c: Checked) = JSONObject()
        .put("id", c.sms.id).put("sender", c.sms.sender).put("body", c.sms.body).put("at", c.sms.receivedAt).put("contact", c.sms.senderInContacts)
        .put("score", c.risk.score).put("signals", strs(c.risk.signals))
        .put("screen", c.screen?.let { JSONObject().put("label", it.label.name).put("reasons", strs(it.reasons)).put("source", it.source.name) })
        .put("explanation", c.explanation?.let {
            JSONObject().put("label", it.label.name).put("summary", it.summary).put("redFlags", strs(it.redFlags)).put("whatToDo", strs(it.whatToDo)).put("source", it.source.name)
        })
        .put("error", c.error)

    private fun fromJson(o: JSONObject) = Checked(
        sms = Sms(o.getString("id"), o.getString("sender"), o.getString("body"), o.getLong("at"), o.optBoolean("contact")),
        risk = RiskResult(o.optInt("score"), list(o.optJSONArray("signals"))),
        screen = o.optJSONObject("screen")?.let { Screen(Label.valueOf(it.getString("label")), list(it.optJSONArray("reasons")), Source.valueOf(it.getString("source"))) },
        explanation = o.optJSONObject("explanation")?.let {
            Explanation(Label.valueOf(it.getString("label")), it.getString("summary"), list(it.optJSONArray("redFlags")), list(it.optJSONArray("whatToDo")), Source.valueOf(it.getString("source")))
        },
        error = o.optString("error").takeIf { it.isNotEmpty() && it != "null" },
    )
}
