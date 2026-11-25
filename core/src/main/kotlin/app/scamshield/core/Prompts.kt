package app.scamshield.core

/** Prompts for both tiers. Short on purpose: Android on-device requests are capped at ~4,000 tokens. */
object Prompts {
    fun screen(sms: Sms, risk: RiskResult) = """
You check text messages for scams. Reply with JSON only:
{"verdict": "safe" | "suspicious" | "scam", "reasons": ["short reason", ...]}
Most messages from friends, family, appointments and real businesses are safe.
Common Canadian scams: fake CRA or Service Canada refunds, Canada Post or Purolator delivery fees,
Interac e-transfer or bank "account locked" alerts, toll or 407 ETR bills, prize wins, and "Hi Mom, new number".
Sender: ${sms.sender} (${if (sms.senderInContacts) "in contacts" else "not in contacts"})
Rule check: ${risk.signals.joinToString("; ").ifEmpty { "nothing unusual" }}
Message:
""${'"'}${sms.body.take(1500)}""${'"'}
""".trimIndent()

    /** Only suspicious messages reach this prompt. No contacts, no history, just this one text. */
    fun explain(sms: Sms, language: String) = """
An older person received this text message and is not sure if it is a scam.
Explain in $language, in plain words a 75-year-old would understand, at a grade 5 reading level.
Reply with JSON only:
{"verdict": "safe" | "suspicious" | "scam",
 "summary": "one or two sentences: what this message is and whether to trust it",
 "red_flags": ["up to 4 short points"],
 "what_to_do": ["up to 3 short steps, e.g. do not tap the link; call the organisation using the number on its official website"]}
Never include a phone number or link of your own. If it is a scam, say so plainly.
Sender: ${sms.sender}
Message:
""${'"'}${sms.body.take(3000)}""${'"'}
""".trimIndent()
}
