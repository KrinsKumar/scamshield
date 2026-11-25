package app.scamshield

import app.scamshield.core.RuleSet
import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

/**
 * Remote Config key `scam_rules`: {"urgency": [...], "money": [...], "impersonation": [...],
 * "personalInfo": [...], "officialDomains": [...], "shorteners": [...]}. Any missing list keeps
 * its built-in default, so a bad config can't switch the shield off.
 */
object RemoteRules {
    @Volatile var current: RuleSet = RuleSet()
        private set
    @Volatile var cloudModel: String? = null
        private set

    suspend fun refresh() {
        runCatching {
            val rc = Firebase.remoteConfig
            rc.setConfigSettingsAsync(remoteConfigSettings { minimumFetchIntervalInSeconds = 3600 }).await()
            rc.fetchAndActivate().await()
            parse(rc.getString("scam_rules"))?.let { current = it }
            rc.getString("cloud_model").takeIf { it.isNotBlank() }?.let { cloudModel = it }
        }
    }

    fun parse(json: String): RuleSet? = runCatching {
        if (json.isBlank()) return null
        val o = JSONObject(json)
        fun l(k: String, d: List<String>) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it).lowercase() } }?.takeIf { it.isNotEmpty() } ?: d
        val d = RuleSet()
        RuleSet(l("urgency", d.urgency), l("money", d.money), l("impersonation", d.impersonation),
            l("personalInfo", d.personalInfo), l("officialDomains", d.officialDomains), l("shorteners", d.shorteners))
    }.getOrNull()
}
