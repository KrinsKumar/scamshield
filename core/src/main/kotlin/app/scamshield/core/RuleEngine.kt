package app.scamshield.core

/**
 * Keyword lists for the background check. Defaults are built in; the app can replace them
 * from Remote Config (key: scam_rules) without a release.
 */
data class RuleSet(
    val urgency: List<String> = listOf(
        "urgent", "immediately", "final notice", "last chance", "within 24", "within 48", "today only",
        "suspended", "locked", "expire", "act now", "avoid penalty", "arrest", "warrant",
    ),
    val money: List<String> = listOf(
        "refund", "rebate", "owe", "outstanding balance", "payment failed", "e-transfer", "etransfer",
        "deposit", "prize", "won", "reward", "gift card", "bitcoin", "crypto", "fee", "unpaid", "toll",
    ),
    val impersonation: List<String> = listOf(
        "cra", "canada revenue", "service canada", "canada post", "purolator", "interac", "rbc", "td bank",
        "scotiabank", "bmo", "cibc", "desjardins", "amazon", "netflix", "407 etr", "serviceontario", "ircc",
    ),
    val personalInfo: List<String> = listOf(
        "sin", "social insurance", "pin", "password", "verify your account", "confirm your identity",
        "card number", "login", "security code", "one-time code",
    ),
    /** Official domains that should never be flagged as lookalikes. */
    val officialDomains: List<String> = listOf(
        "canada.ca", "gc.ca", "canadapost-postescanada.ca", "interac.ca", "rbc.com", "td.com",
        "scotiabank.com", "bmo.com", "cibc.com", "desjardins.com", "amazon.ca", "amazon.com",
    ),
    val shorteners: List<String> = listOf("bit.ly", "tinyurl", "t.co", "rb.gy", "cutt.ly", "is.gd", "shorturl"),
) {
    companion object {
        /** At or above this, the receiver posts a "tap to check" notification. */
        const val NOTIFY_THRESHOLD = 40
        /** Used when Gemini Nano is unavailable: at or above this, go straight to the cloud. */
        const val CLOUD_WITHOUT_NANO_THRESHOLD = 40
    }
}

private val URL_RE = Regex("""(?i)\b((?:https?://|www\.)\S+|[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:com|ca|net|org|info|xyz|top|co|io|me|ly|link|click|online|site|app)(?:/\S*)?)""")

object RuleEngine {
    fun links(text: String): List<String> = URL_RE.findAll(text).map { it.value.trimEnd('.', ',', ')') }.toList()

    private fun host(url: String) = url.lowercase()
        .removePrefix("http://").removePrefix("https://").removePrefix("www.")
        .substringBefore('/').substringBefore('?')

    private fun hasWord(text: String, word: String): Boolean {
        val w = Regex.escape(word.lowercase())
        return Regex("""(?<![\p{L}\p{N}])$w(?![\p{L}\p{N}])""").containsMatchIn(text)
    }

    /** Scores 0..100. Runs in the SMS receiver with no model, so it must be fast and explainable. */
    fun score(sms: Sms, rules: RuleSet = RuleSet()): RiskResult {
        val text = sms.body.lowercase()
        val signals = mutableListOf<String>()
        var score = 0

        val urls = links(sms.body)
        val hosts = urls.map(::host)
        val official = hosts.filter { h -> rules.officialDomains.any { h == it || h.endsWith(".$it") } }
        val unofficial = hosts - official.toSet()
        if (unofficial.isNotEmpty()) { score += 25; signals += "Contains a link (${unofficial.first()})" }
        if (hosts.any { h -> rules.shorteners.any { h.startsWith(it) } }) { score += 15; signals += "Uses a link shortener that hides the real site" }

        val brands = rules.impersonation.filter { hasWord(text, it) }
        if (brands.isNotEmpty()) {
            score += 15; signals += "Mentions ${brands.first().uppercase()}"
            // e.g. "cra-refund-canada.com": brand words in a domain that isn't the brand's.
            val brandTokens = brands.flatMap { it.split(' ') }.filter { it.length >= 3 }
            if (unofficial.any { h -> brandTokens.any { h.contains(it) } }) { score += 20; signals += "Link pretends to be ${brands.first().uppercase()} but isn't an official site" }
        }
        rules.urgency.firstOrNull { hasWord(text, it) }?.let { score += 15; signals += "Pressure to act fast (\"$it\")" }
        rules.money.firstOrNull { hasWord(text, it) }?.let { score += 15; signals += "Talks about money (\"$it\")" }
        rules.personalInfo.firstOrNull { hasWord(text, it) }?.let { score += 20; signals += "Asks for personal or login details (\"$it\")" }
        if (!sms.senderInContacts) {
            score += 5
            if (sms.sender.any { it.isLetter() } || sms.sender.filter { it.isDigit() }.length >= 10) signals += "Sender isn't in your contacts"
        } else {
            score -= 20
        }
        return RiskResult(score.coerceIn(0, 100), signals)
    }
}
