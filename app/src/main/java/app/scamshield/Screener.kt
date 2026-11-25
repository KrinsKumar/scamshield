@file:OptIn(PublicPreviewAPI::class)

package app.scamshield

import android.content.Context
import app.scamshield.core.Explanation
import app.scamshield.core.Prompts
import app.scamshield.core.RiskResult
import app.scamshield.core.Screen
import app.scamshield.core.Sms
import app.scamshield.core.Source
import app.scamshield.core.Triage
import com.google.firebase.Firebase
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.ai
import com.google.firebase.ai.ondevice.FirebaseAIOnDevice
import com.google.firebase.ai.ondevice.OnDeviceModelStatus // verify package on first build
import com.google.firebase.ai.ondevice.DownloadStatus // verify package on first build
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI // verify package on first build
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** What the onboarding screen shows about Gemini Nano on this phone. */
sealed interface NanoState {
    data object Checking : NanoState
    data object Ready : NanoState
    data class Downloading(val percent: Int) : NanoState
    data object NeedsDownload : NanoState
    /** Unsupported phone or AICore missing: rules + cloud fallback keep the app working. */
    data class Unavailable(val why: String) : NanoState
}

/**
 * The two AI tiers, both through Firebase AI Logic.
 *  - screen():  Gemini Nano, ONLY_ON_DEVICE. Every message, private, free. Never falls back to cloud,
 *               because that would send every text off the phone; the rule check is the fallback instead.
 *  - explain(): Gemini in the cloud, ONLY_IN_CLOUD. Only messages already judged suspicious.
 */
class Screener(private val context: Context) {
    private val backend = Firebase.ai(backend = GenerativeBackend.googleAI())

    private val nano = backend.generativeModel(
        modelName = BuildConfig.CLOUD_MODEL, // unused in ONLY_ON_DEVICE, kept for SDK signature
        onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_ON_DEVICE),
    )

    private fun cloud() = backend.generativeModel(
        modelName = RemoteRules.cloudModel ?: BuildConfig.CLOUD_MODEL,
        generationConfig = generationConfig { responseMimeType = "application/json" },
        onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_IN_CLOUD),
    )

    suspend fun nanoStatus(): NanoState = runCatching {
        when (FirebaseAIOnDevice.checkStatus()) {
            OnDeviceModelStatus.AVAILABLE -> NanoState.Ready
            OnDeviceModelStatus.DOWNLOADABLE -> NanoState.NeedsDownload
            OnDeviceModelStatus.DOWNLOADING -> NanoState.Downloading(0)
            else -> NanoState.Unavailable("Gemini Nano isn't supported on this phone")
        }
    }.getOrElse { NanoState.Unavailable(it.message ?: "Gemini Nano unavailable") }

    fun download(): Flow<NanoState> = flow {
        var total = 1L
        FirebaseAIOnDevice.download().collect { s ->
            when (s) {
                is DownloadStatus.DownloadStarted -> { total = s.bytesToDownload.coerceAtLeast(1); emit(NanoState.Downloading(0)) }
                is DownloadStatus.DownloadInProgress -> emit(NanoState.Downloading((s.totalBytesDownloaded * 100 / total).toInt()))
                is DownloadStatus.DownloadCompleted -> emit(NanoState.Ready)
                is DownloadStatus.DownloadFailed -> emit(NanoState.Unavailable("Download failed"))
                else -> Unit
            }
        }
    }

    /** Tier 2. Returns null if Nano can't run; the caller then uses Triage.fromRules(). */
    suspend fun screen(sms: Sms, risk: RiskResult): Screen? = runCatching {
        val r = nano.generateContent(Prompts.screen(sms, risk))
        val src = if (r.inferenceSource.toString().contains("CLOUD", true)) Source.CLOUD else Source.ON_DEVICE
        Triage.parseScreen(r.text.orEmpty(), src)
    }.getOrNull()

    /** Tier 3. Only the one suspicious message is sent. */
    suspend fun explain(sms: Sms, language: String): Explanation {
        val r = cloud().generateContent(Prompts.explain(sms, language))
        val src = if (r.inferenceSource.toString().contains("DEVICE", true)) Source.ON_DEVICE else Source.CLOUD
        return Triage.parseExplanation(r.text.orEmpty(), src)
            ?: error("The cloud reply couldn't be read. Please try again.")
    }
}
