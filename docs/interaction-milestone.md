# Interaction milestone

This integrates an interaction workspace with the existing offline, approval-first engine.
It does not turn the bounded local command planner into a cloud AI agent.

## Available features

- Material 3 system, light, dark, and AMOLED themes; appearance alone is stored as a setting.
  One-column content is width-bounded on larger screens and command chips wrap with text scaling.
  Arabic and English use Android locale and layout direction. Touch controls use Material defaults;
  task status changes use polite accessibility announcements.
- The workspace shows up to five recent submitted commands and their local responses during
  the foreground session only. Commands are plain text; assistant status cards use bounded native
  Compose Markdown, without WebView, remote image loading, or clickable external links.
  Session content is cleared at activity stop and can also be cleared manually. Room records
  timestamp, type, and outcome only. The separate note is encrypted with Android Keystore.
- Per-step confirmation is an explicit native dialog. Task progress is updated only after the
  engine verifies a step. Wi-Fi verification means the Settings intent was dispatched.
  Pause is available **before dispatch** only: it invalidates the old token, expires after two
  minutes, and resume opens a fresh review. It is not possible to pause an in-progress write or
  suspend an already running focus timer. Emergency stop cancels remaining work, not completed
  actions; the app also stops workflows when it leaves the foreground.
- The attachment picker requests local content and does not retain a URI or send it to the
  planner. File/document attachments show bounded metadata; images may be read using the
  existing Latin-script OCR after a separate tap. No Arabic OCR. Content-provider behavior is
  outside the app's control.
- Speech-to-text is optional, Android 12 (API 31) and later, only through Android's on-device
  recognition API when available and after microphone permission. Dictation only edits the
  draft; speech does not approve or run actions. Read-aloud only uses an installed, non-network
  voice for the current language and speaks app-authored status, not note contents or OCR results.
  Availability and accuracy depend on the device's speech services and installed language packs.
- The dashboard shows real activity for the last 20 ledger events, not an invented history of
  workflows, and allows revealing the saved note and erasing it plus the ledger after confirmation. It also
  offers a direct link to manage the app’s permissions using Android Settings.

## Remaining gates

No live screen capture, background scheduling, durable conversation transcripts, provider
settings, cloud token/cost reporting, or free-form AI chat. Those features are not represented by
working-looking controls. The app remains offline and does not request INTERNET.

Source-only verification:
```sh
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug
```

With the no-APK gate lifted, device validation still needs to cover native dialog focus and
Wi-Fi return; TalkBack, font scaling and RTL; theme change on rotation; SAF cancellation and
unsupported images; microphone denied/unavailable; Arabic and English speech service
availability; and crossing foreground/background during review, OCR and speech.
