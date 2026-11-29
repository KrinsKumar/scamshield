# ScamShield

**Every text is checked privately on your phone. Only the suspicious ones go to the cloud for a plain-language explanation.**

An Android app for older Canadians who get fake CRA refunds, Canada Post fees and "Hi Mom, new number" texts.
Built for #BuildHybridAI with the **Firebase AI Logic hybrid inference SDK** and Gemini Nano.

## How the hybrid split works

| Tier | Where | Inference mode | What | Code |
| --- | --- | --- | --- | --- |
| 1. Rule check | Background, no AI | none | Links, lookalike domains, urgency, money and personal-info words, unknown sender. Risky texts get a "tap to check" notification. | `core/.../RuleEngine.kt`, `app/.../SmsReceiver.kt` |
| 2. Screen | **On this phone** | `InferenceMode.ONLY_ON_DEVICE` | Gemini Nano reads every text and returns safe / suspicious / scam. Private and free. | `app/.../Screener.kt` `screen()` |
| 3. Explain | **Cloud**, suspicious only | `InferenceMode.ONLY_IN_CLOUD` | Gemini explains why, the warning signs and what to do, in English or French. | `app/.../Screener.kt` `explain()` |

Why not `PREFER_ON_DEVICE` for screening? Falling back to the cloud would send every personal text off the phone.
So the privacy-safe fallback for tier 2 is the rule check, and the cloud is reserved for the messages that need it.
If Gemini Nano isn't available, the rule score decides which texts go to the cloud.

The on-device model only runs while the app is in the foreground, so the background receiver uses rules only and
the app screens queued texts with Nano as soon as it opens.

Each card shows an **On this phone / Cloud / Built-in rules** badge from the SDK's `response.inferenceSource`, and the
home screen counts texts checked on the phone versus sent to the cloud.

Also: a **share-sheet target** ("Check with ScamShield") for WhatsApp messages or emails, **Ask my family**, and
**Remote Config** (`scam_rules`, `cloud_model`) so keyword lists update without a release.

## Build

Requirements: Android Studio (recent), JDK 17, a phone with Gemini Nano support (e.g. Pixel 10) for the on-device tier.
The app still works on other phones using rules + cloud.

1. Firebase console: create/choose the project, enable **AI Logic** (Gemini Developer API) and **App Check**, add an
   Android app with package `app.scamshield`, download `google-services.json` into `app/` (it's gitignored).
2. Open the project in Android Studio and run the `app` configuration on your phone.
3. App Check: the debug build prints a debug token to logcat. Register it under App Check → Apps → Manage debug tokens.
4. In the app, grant SMS, contacts and notification permissions, then tap **Download** for Gemini Nano.
   No second phone? Tap **Try with sample messages**.

Core logic has JVM unit tests: `./gradlew :core:test`.

This is a sideloaded test build: Google Play restricts SMS permissions to default SMS apps.

## Disclosure
Written with an AI coding assistant (Claude Code). The logo was drawn as SVG with OpenAI Codex CLI. No other pre-existing code is included. Sample messages are fictional.

## License
Apache-2.0
