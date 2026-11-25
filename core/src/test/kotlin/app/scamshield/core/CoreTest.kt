package app.scamshield.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreTest {
    private fun sms(body: String, sender: String = "+16475550123", contact: Boolean = false) =
        Sms("1", sender, body, 0L, contact)

    private val scams = listOf(
        "CRA: You have a pending tax refund of \$428.30. Claim before it expires: https://cra-refund-canada.com/claim",
        "Canada Post: your parcel is on hold due to an unpaid fee of \$1.99. Pay now at canadapost-delivery.info",
        "Interac: Your e-transfer of \$750 is pending. Verify your account at bit.ly/3xYz to deposit.",
        "RBC Alert: your account has been locked. Confirm your identity immediately at rbc-secure-login.com",
        "407 ETR: final notice, unpaid toll balance. Avoid penalty: www.407etr-pay.top",
    )
    private val normal = listOf(
        "Hey, dinner at 7 tonight? I'll bring dessert",
        "Reminder: your dental appointment is on Thu Nov 26 at 2:30 PM. Reply C to confirm.",
        "Can you call me when you're free? Love, Priya",
        "Your Uber is arriving in 3 minutes",
    )

    @Test fun scamsScoreAsRisky() {
        for (s in scams) {
            val r = RuleEngine.score(sms(s))
            assertTrue(r.risky, "expected risky: $s -> $r")
        }
    }

    @Test fun normalMessagesStayQuiet() {
        for (s in normal) {
            val r = RuleEngine.score(sms(s))
            assertFalse(r.risky, "expected quiet: $s -> $r")
        }
    }

    @Test fun lookalikeDomainIsCalledOut() {
        val r = RuleEngine.score(sms(scams[0]))
        assertTrue(r.signals.any { it.contains("pretends to be CRA") }, r.signals.toString())
    }

    @Test fun officialDomainsAreNotLinksToWorryAbout() {
        val r = RuleEngine.score(sms("Your CRA notice is ready. Sign in at canada.ca/my-cra-account", contact = false))
        assertFalse(r.signals.any { it.startsWith("Contains a link") }, r.signals.toString())
    }

    @Test fun contactsLowerTheScore() {
        val stranger = RuleEngine.score(sms("Urgent: call me about the refund"))
        val friend = RuleEngine.score(sms("Urgent: call me about the refund", contact = true))
        assertTrue(friend.score < stranger.score)
    }

    @Test fun wordMatchingIgnoresPartsOfWords() {
        // "pin" must not match "pinned", "won" must not match "wonderful"
        val r = RuleEngine.score(sms("I pinned the photo, wonderful day", contact = true))
        assertEquals(0, r.score)
    }

    @Test fun parsesScreenWithFencesAndProse() {
        val s = Triage.parseScreen("Sure!\n```json\n{\"verdict\": \"Scam\", \"reasons\": [\"fake CRA link\", \"\"]}\n```", Source.ON_DEVICE)
        assertEquals(Screen(Label.SCAM, listOf("fake CRA link"), Source.ON_DEVICE), s)
        assertNull(Triage.parseScreen("I can't tell", Source.ON_DEVICE))
        assertNull(Triage.parseScreen("{\"verdict\": \"maybe\"}", Source.ON_DEVICE))
    }

    @Test fun parsesExplanationWithEscapes() {
        val e = Triage.parseExplanation(
            """{"verdict":"scam","summary":"This is not the CRA.\nDelete it.","red_flags":["link isn’t canada.ca"],"what_to_do":["Don't tap the link"]}""",
            Source.CLOUD,
        )
        assertNotNull(e)
        assertEquals(Label.SCAM, e.label)
        assertEquals("This is not the CRA.\nDelete it.", e.summary)
        assertEquals("link isn’t canada.ca", e.redFlags.single())
    }

    @Test fun onlySuspiciousGoesToCloud() {
        val risk = RuleEngine.score(sms(normal[0]))
        assertFalse(Triage.needsCloud(risk, Screen(Label.SAFE, emptyList(), Source.ON_DEVICE)))
        assertTrue(Triage.needsCloud(risk, Screen(Label.SUSPICIOUS, emptyList(), Source.ON_DEVICE)))
        // Without Nano, the rule score decides.
        assertTrue(Triage.needsCloud(RuleEngine.score(sms(scams[0])), null))
        assertFalse(Triage.needsCloud(risk, null))
    }

    @Test fun rulesFallbackLabelsAndStats() {
        val scam = Triage.fromRules(RuleEngine.score(sms(scams[0])))
        assertEquals(Source.RULES, scam.source)
        assertTrue(scam.label != Label.SAFE)
        val st = Stats().record(Screen(Label.SAFE, emptyList(), Source.ON_DEVICE), false).record(scam, true)
        assertEquals(Stats(onDevice = 1, cloud = 1, rulesOnly = 1), st)
        assertEquals(2, st.total)
    }

    @Test fun promptsStayShort() {
        val long = "x".repeat(10_000)
        assertTrue(Prompts.screen(sms(long), RiskResult(0, emptyList())).length < 2_500)
        assertTrue(Prompts.explain(sms(long), "English").length < 4_000)
    }
}
