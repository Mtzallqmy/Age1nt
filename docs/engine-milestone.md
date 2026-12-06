# Agent engine milestone

## Local execution and verification

Enter one command per line (up to five). Example: save a note, run a focus timer, then open Wi-Fi settings. Wi-Fi must be last because it hands control to Android Settings. The app shows the sequence without exposing future note contents until that step is presented. A new, one-time approval is required before each action. Stop, rejection or expiry discards unapproved work. A completed local write is not undone by Stop.

The current loop observes typed local evidence: note read-back, measured timer completion, and Android accepting an intent to launch Settings. An accepted intent does not prove what the external screen shows. The loop can retry one unavailable read-only observation, but never repeats an approved note write or intent dispatch. Processing has deadlines and an upper step limit; no model can authorize an action. The durable ledger contains action type, timestamp and outcome, not commands, pictures, extracted text, or secrets.

## Explicitly selected image observation

Choose a screenshot or image through the Android picker. Latin-script text recognition runs on-device. The extracted text is display-only: it does not reach the planner, logs, vault, or a remote service. It is cleared when the app leaves the foreground. There is no continuous capture, general file access, or Accessibility service in this milestone.

References: [Android Photo Picker](https://developer.android.com/training/data-storage/shared/photopicker), [ML Kit languages](https://developers.google.com/ml-kit/vision/text-recognition/v2/languages). Android ML Kit v2 does not list Arabic. An offline Arabic candidate is [Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android/blob/master/LICENSE) with the [official Arabic model](https://github.com/tesseract-ocr/tessdata_fast/blob/main/ara.traineddata), both Apache-2.0. Native notices, ABIs and Arabic/RTL accuracy need validation before shipping; no Tesseract source or weights are bundled here.

## Boundaries for follow-up work

- Add session-specific [MediaProjection](https://developer.android.com/media/grow/media-projection) only with system consent and teardown on revocation. Never attempt alternate capture of protected or obscured contexts.
- Keep general-purpose background control, arbitrary gestures, form submissions and remote commands outside this milestone. [Android Accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491) also limits general autonomous action for Play distribution. Explore bounded, user-initiated public Android APIs and read-only connector adapters before wider control.
- Provider adapters must emit strictly validated typed suggestions, never authority. Start with one explicit opt-in text-only provider; do not send screen contents by default or bundle credentials. Compare [OpenAI](https://developers.openai.com/api/docs/guides/structured-outputs), [Gemini](https://ai.google.dev/gemini-api/docs/structured-output), [Claude](https://platform.claude.com/docs/en/build-with-claude/structured-outputs), and [AutoGLM](https://github.com/zai-org/Open-AutoGLM/blob/main/README_en.md) by actual endpoint and model compatibility, not assumed JSON support. No cloud or third-party model was connected here.
- Use source compilation, unit tests, and lint during development. APK assembly and device installation wait until each planned milestone is complete. See the [Arabic roadmap](roadmap-ar.md).

No upstream agent code was copied. See the [existing research and license notes](upstream.md).
