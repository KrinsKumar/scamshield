package app.scamshield

import app.scamshield.core.RuleEngine
import app.scamshield.core.Sms
import app.scamshield.core.Triage

/**
 * The hybrid pipeline for one message: rules (background) -> Nano (on device) -> cloud (only if needed).
 * Runs from the foreground UI, because the on-device model only works while the app is open.
 */
class CheckFlow(private val app: ScamShieldApp) {
    suspend fun check(sms: Sms, language: String, explainIfNeeded: Boolean = true): Checked {
        val risk = app.store.get(sms.id)?.risk ?: RuleEngine.score(sms, RemoteRules.current)
        val nano = app.screener.screen(sms, risk)
        val screen = nano ?: Triage.fromRules(risk)
        var checked = Checked(sms, risk, screen)
        app.store.upsert(checked)

        val toCloud = explainIfNeeded && Triage.needsCloud(risk, nano)
        if (toCloud) {
            checked = runCatching { checked.copy(explanation = app.screener.explain(sms, language), error = null) }
                .getOrElse { checked.copy(error = "Couldn't reach the cloud: ${it.message}. The on-phone check above still applies.") }
            app.store.upsert(checked)
        }
        app.store.recordStats(app.store.stats.value.record(screen, toCloud && checked.explanation != null))
        return checked
    }

    /** Batch: screen every message the receiver saved but Nano hasn't seen yet. */
    suspend fun screenPending(language: String) {
        app.store.items.value.filter { it.screen == null }.forEach { check(it.sms, language) }
    }
}
