# MA Agent

MA Agent is a Kotlin and Jetpack Compose assistant for ARM64 Android phones starting at Android 8. The local engine accepts up to five steps and presents each action for approval. An internal testing APK uses the package name `dev.maagent.qa`. Public beta signing and publication require independent review and physical-device evidence.

## Using the agent

| Task | Entry point |
| --- | --- |
| Save a private note, start a focus timer, or open Wi-Fi settings | Enter `note: Plan tomorrow`, `focus: 30`, or `wifi` in the workspace. Arabic commands work too. |
| Research a page | Enter `research: https://example.org/` or use the Browser tab. Review the URL before fetching. The reader displays bounded text and links from public HTTPS pages. |
| Open an installed app | Choose its launcher from the dashboard, enable the Android navigation observer, then review the component and signing certificate. The observer waits up to five seconds for the chosen app to appear. |
| Read Arabic or English from an image | Choose an image in the workspace. Both recognition models are bundled. Android 8 accepts static PNG images. Screen preview separately asks Android for permission to capture one frame. |
| Reuse a task | Save a completed turn, then open the encrypted archive, search in Arabic or English, and review the steps again. |
| Run a remote tool | In the dashboard, review an HTTPS MCP endpoint, discover its tools, and approve the exact input for a compatible text counter. The app independently verifies the result. |
| Ask a provider | Open the provider screen in the dashboard. Choose a vendor, a trusted gateway, or a compatible HTTPS server. Review the exact destination and text. Selecting a suggested task opens a separate action review. |

The single APK includes the provider client. Notes, timers, OCR, briefs, the encrypted archive, and the bundled MCP tool work offline. Research and provider requests need a network connection. The integrated browser supports text research. For interactive pages, use the Android browser handoff. The navigation observer only checks the foreground package during a reviewed launch.

## Build and review

Use JDK 21, Android SDK Platform 37.2 and Build Tools 36.0.0. The target API is 37 and the minimum is 26. The following commands test the sources and assemble the internal ARM64 build.

```sh
./gradlew :app:testDebugUnitTest :provider-companion:testDebugUnitTest :app:lintDebug
python3 -m unittest discover -s scripts/tests
python3 -m unittest discover -s provider-companion/gateway
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

The main QA APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Pushes and pull requests run source checks. Internal artifact generation and full emulator instrumentation are available through the Actions workflow inputs. Production release tasks remain gated.

[English user guide](docs/user-guide-en.md) · [دليل المستخدم بالعربية](docs/user-guide-ar.md) · [QA workflows](docs/android-qa-workflow.md) · [Release evidence](docs/release-evidence.md) · [Upstream software and licenses](docs/upstream.md)

The dated phase and milestone documents describe earlier repository revisions. Current limitations include general cross-app interaction, authenticated browser workflows, remote connectors, and coordinated external agents. A live account result, physical-device measurement, owner-signed beta, or public download must be supported by evidence on the released revision.
