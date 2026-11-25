package app.scamshield.core

/** One text message as the app sees it. */
data class Sms(
    val id: String,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    /** True if the sender is in the user's contacts. Known senders are far less risky. */
    val senderInContacts: Boolean = false,
)

enum class Label { SAFE, SUSPICIOUS, SCAM }

/** Where an answer came from. Shown as a badge on every card. */
enum class Source { RULES, ON_DEVICE, CLOUD }

/** Tier 1: cheap background rule check. */
data class RiskResult(val score: Int, val signals: List<String>) {
    val risky: Boolean get() = score >= RuleSet.NOTIFY_THRESHOLD
}

/** Tier 2: on-device Gemini Nano verdict. */
data class Screen(val label: Label, val reasons: List<String>, val source: Source)

/** Tier 3: cloud explanation, only for suspicious messages. */
data class Explanation(
    val label: Label,
    val summary: String,
    val redFlags: List<String>,
    val whatToDo: List<String>,
    val source: Source,
)
