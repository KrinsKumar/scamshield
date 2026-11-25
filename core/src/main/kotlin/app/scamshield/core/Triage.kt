package app.scamshield.core

private fun label(v: Any?): Label? = when (v?.toString()?.trim()?.lowercase()) {
    "safe" -> Label.SAFE
    "suspicious" -> Label.SUSPICIOUS
    "scam" -> Label.SCAM
    else -> null
}

@Suppress("UNCHECKED_CAST")
private fun strings(v: Any?): List<String> = (v as? List<Any?>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotEmpty) } ?: emptyList()

object Triage {
    fun parseScreen(raw: String, source: Source): Screen? {
        val o = Json.parseObject(raw) ?: return null
        val l = label(o["verdict"]) ?: return null
        return Screen(l, strings(o["reasons"]).take(4), source)
    }

    fun parseExplanation(raw: String, source: Source): Explanation? {
        val o = Json.parseObject(raw) ?: return null
        val l = label(o["verdict"]) ?: return null
        val summary = o["summary"]?.toString()?.trim().orEmpty()
        if (summary.isEmpty()) return null
        return Explanation(l, summary, strings(o["red_flags"]).take(4), strings(o["what_to_do"]).take(3), source)
    }

    /**
     * The hybrid decision. Safe messages stay on the phone; only suspicious ones go to the cloud.
     * If Nano is unavailable (unsupported phone, not downloaded), fall back to the rule score.
     */
    fun needsCloud(risk: RiskResult, screen: Screen?): Boolean = when {
        screen != null -> screen.label != Label.SAFE
        else -> risk.score >= RuleSet.CLOUD_WITHOUT_NANO_THRESHOLD
    }

    /** Fallback screen from the rules alone, used when Nano can't run. */
    fun fromRules(risk: RiskResult): Screen = Screen(
        label = when {
            risk.score >= 70 -> Label.SCAM
            risk.score >= RuleSet.CLOUD_WITHOUT_NANO_THRESHOLD -> Label.SUSPICIOUS
            else -> Label.SAFE
        },
        reasons = risk.signals.take(4),
        source = Source.RULES,
    )
}

/** The home screen's hybrid story: "142 checked on this phone, 3 sent to the cloud, $0.00". */
data class Stats(val onDevice: Int = 0, val cloud: Int = 0, val rulesOnly: Int = 0) {
    val total get() = onDevice + rulesOnly
    fun record(screen: Screen, wentToCloud: Boolean) = copy(
        onDevice = onDevice + if (screen.source == Source.ON_DEVICE) 1 else 0,
        rulesOnly = rulesOnly + if (screen.source == Source.RULES) 1 else 0,
        cloud = cloud + if (wentToCloud) 1 else 0,
    )
}
