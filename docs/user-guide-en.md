# Using MA Agent

The internal ARM64 build installs alongside the production package on Android 8 or later. The app follows Android’s language, supports Arabic RTL, and offers system, light, dark and AMOLED themes under **Appearance**.

## Run and reuse a task

Enter one command per line, up to five, and tap **Preview**. Try `note: Plan tomorrow`, `focus: 30`, `research: https://example.org/`, or `wifi`. Wi-Fi settings and app launches belong at the end of a task. Approve the displayed action once. A saved note replaces the previous note. A timer ends after the approved interval. A research step shows the URL and retrieved text. Android controls what happens after a settings handoff.

Pause invalidates the pending approval. Resume creates another review. Emergency stop cancels remaining steps. Work already dispatched can still have effects. The app clears the foreground transcript when you leave. The observation associated with an approved app launch can finish while the target comes to the foreground.

Use **Save** on individual turns you want to retain. Open the archive to search the encrypted turns or review a previously completed command again. Deleting the archive removes the saved turns and their encryption key. Focus presets and optional reminders are on the dashboard. Android may delay notifications or require separate notification permission.

## Phone, voice and images

- In **Dashboard → App navigation**, enable the navigation observer in Android Accessibility settings, choose an app and review the launch. The permission binds to its launcher and signing certificate. The observer checks its foreground package for five seconds. **Revoke app access** clears the selection. You can also disable the service in Android settings.
- **Screen preview** asks Android for a new MediaProjection grant and requires a visible notification. The service captures one frame. Older Android versions share the whole display and may include notifications. Protected content may appear black. The local preview expires after 20 seconds.
- Choose an image to read Arabic or English locally. Android 8 supports static PNG. Newer devices also support static JPEG and WebP. OCR results appear in the preview. On Android 12 or later, optional dictation requires an installed on-device recognizer. Read-aloud needs an offline voice.
- A redacted activity export contains up to 20 entries with the day, operation and outcome. Choose the export destination yourself. A cloud-backed document provider may upload that file.

## Browser, providers and tools

The built-in reader fetches one public HTTPS document per approval. Review each link before moving to it. Up to four reader tabs stay in memory. Use the Android browser for sign-in, forms, security challenges and downloads. Text briefs can also extract up to three sentences from local plain text or saved HTML.

Open **Provider settings** in the dashboard to use OpenAI, Gemini, Claude, DeepSeek, OpenRouter, a compatible AutoGLM endpoint, a custom HTTPS endpoint, or a paired private HTTPS endpoint. Enter a model ID supported by the service. Gateway mode uses the short-lived gateway token supplied by its operator. Direct mode uses a vendor credential. Saving a credential is optional and limited to its endpoint. Use **Forget saved credential** to delete it. Providers receive the text you review and may charge the account.

**Suggest local task steps** requests a structured suggestion. A valid suggestion can be opened for review. Each local action still requires a fresh approval. The bundled MCP text counter requires separate tool approval and independently verifies word and code-point counts. The Android share chooser sends only the text you review.

The remote MCP panel supports HTTPS Streamable HTTP with JSON or SSE replies. Review discovery separately from dispatch. Only a discovered `text.stats` tool with the expected bounded input schema can be called. The active session expires in five minutes or when you leave the app. The app independently counts the exact text before accepting the result.

## Installation and feedback

Install a QA APK only from the intended test build. Compare its SHA-256 and signing identity with the matching build report. Disposable QA signers may differ between runs. Keep existing data when a signer mismatch prevents an upgrade. Include the commit, Android API, device model and non-sensitive error in a bug report.

[Build and QA instructions](../README.md) · [Release requirements](release-evidence.md)
