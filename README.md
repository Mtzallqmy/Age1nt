# MA Agent

MA Agent is a native Android assistant built around a visible plan and explicit approval for each supported action. The task engine runs on-device and keeps the execution boundary independent of image text and external AI providers. The browser section delegates web requests to a compatible browser, not to the engine.

## Stage 1

- Android 10+ (API 29), Kotlin and Jetpack Compose.
- Type a supported command in Arabic or English, review its proposed action, and approve or stop it from the app.
- Try `note: Review the plan` / `ملاحظة: راجع الخطة` to save a private encrypted note, `focus: 10` / `تركيز: 10` to start a stoppable timer, or `wifi` / `إعدادات الواي فاي` to open Android’s Wi-Fi settings without changing anything.
- Room stores event history without command text. Private note storage uses Android Keystore-backed AES-GCM.
- Supported actions use Android public APIs. The app does not operate other apps in the background, collect credentials, or request Accessibility or screen recording in this milestone.
- This is a development milestone, not a Play Store or signed production release.

## Agent engine
- Enter up to five supported commands, one per line. Review the sequence and approve each action separately.
- The engine verifies the local note or timer result before offering the next action. Android Settings is a final handoff, not proof that a setting changed.
- Read Latin-script text from an explicitly selected image with on-device OCR. In this version, screen text cannot become an instruction, and Arabic OCR is not included.
- See the [engine design and remaining work](docs/engine-milestone.md).

## Interaction workspace

The bilingual workspace adds themes, task progress, per-step approvals, optional offline speech,
and a dashboard backed by the local event ledger. See the [interaction milestone](docs/interaction-milestone.md)
for device requirements and features not yet implemented.

## Browser and local automation

The [browser and automation checkpoint](docs/browser-automation-milestone.md) documents manual
browser handoff, local text briefs, reusable focus presets, and opt-in reminders.

Local HTML extraction, user-controlled text handoff, and isolated provider setup are documented in the
[local handoff and provider checkpoint](docs/local-handoffs-and-provider.md).

The [MCP and permission checkpoint](docs/mcp-and-permission-checkpoint.md) documents the
local protocol adapter, capability approvals, activity export, and end-review backlog.

## Build

JDK 21, Android SDK Platform 36, Build Tools 36.0.0. Install the Android SDK and set `ANDROID_HOME` or open the project in Android Studio.

```sh
./gradlew --no-daemon :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug
```

GitHub Actions only compiles source, runs unit tests and lint, and uploads reports. Do not assemble or publish an APK until all milestones are complete. See [architecture and safety](docs/architecture.md) and [upstream research](docs/upstream.md).

## Incremental delivery

Work on a `phase/*` branch. Check the diff and automated results before merging to `main`. Run the device checklist before calling any build release-ready. A successful CI build is not proof that an interaction works on a real device.

[خارطة الطريق بالعربية](docs/roadmap-ar.md)
