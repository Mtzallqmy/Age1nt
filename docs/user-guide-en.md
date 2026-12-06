# MA Agent user guide

[الدليل العربي](user-guide-ar.md) · [Architecture](architecture.md) · [Open items](mcp-and-permission-checkpoint.md#backlog-for-the-end-review)

**Current status: source preview, not a stable release.** There is no verified installation package or download link for this checkpoint. GitHub source checks are not a substitute for on-device tests. The compatibility floor in the source is Android 8 (API 26), pending device verification. Some features need newer Android releases and compatible device services.

## Run a local task

1. Open **Workspace**. Type a supported command or select an example. In a plan of up to five commands, put one command on each line and put Wi-Fi settings last, if included.
2. Tap **Preview plan**. Check the exact action and tap **Approve once** only if it matches what you want. Each step needs its own fresh approval.
3. **Pause before action** discards the current approval; **Resume review** requires a new one. **Emergency stop** cancels remaining steps, not actions that already happened. Workflows stop when the app leaves the foreground. An expired review must be previewed again.

| Try | What it actually does |
| --- | --- |
| `note: Plan tomorrow` | Replaces the single encrypted note. View it in **Dashboard → Private workspace**. Text can contain 1–500 characters. |
| `focus: 30` | Runs an on-screen timer for 1–120 seconds. Leaving the app stops it. |
| `wifi` | Hands off to Android Wi-Fi settings. It does not change or inspect settings and cannot verify what happens there. |

The Dashboard also offers focus presets and opt-in reminders. Reminders only notify, may be delayed by Android, and do not run workflows. Restore after a device restart is optional; missed notices are not replayed.

## Use Arabic, speech, and images

- The app follows the Android locale and supports Arabic, English, and right-to-left layouts. Use **Appearance** to select the system theme, Light, Dark, or AMOLED. Try `ملاحظة: خطة الغد` or `تركيز: ٣٠` in Arabic.
- Dictation is optional on Android 12+ and depends on the device having an on-device recognizer for the selected language. Allow microphone access only if you want it. Dictation edits the draft and never approves a step. Read-aloud requires an installed offline voice and speaks app status, not note contents or OCR output.
- On Android 9 and later, choose a picture and explicitly request OCR for Latin-script text. On Android 8, use typed or pasted text instead. Arabic OCR is not supported. Text extracted from images is shown as data, not treated as a command.
- **Screen preview** on Android 14+ uses the Android sharing prompt and a visible notification to capture one frame. It does not capture audio, run OCR, or control the selected app. Prefer sharing one app, not the entire display. Dismiss or stop at any time. Protected screens can appear black, and the local preview expires after 20 seconds or on leaving.

## Browser, local tools and sharing

- **Browser:** enter a full public-style HTTPS address or search, preview the destination, then open it in a compatible browser. You control sign-in, forms, security checks and downloads there. The app receives no live page, browser session, or login data. Browser handoff is not proof the page loaded.
- **Text brief:** paste text or select a saved UTF-8 text/HTML file. The app extracts up to three original sentences offline without opening the website or running scripts. Plain text is limited to 6,000 characters; saved HTML is limited to 96 KiB.
- **Dashboard → Local tools · MCP:** discover the built-in text counter, enter text, review the exact input, and allow it once. The app independently checks the result. **Disconnect and clear** revokes pending approval and clears text. Remote MCP, OAuth, external connectors, and automatic multi-agent control are not available.
- **App handoff:** enter the text you want to share, review that exact text, then pick the destination in Android. No note, screen, conversation or browser data is automatically attached. MA Agent cannot confirm the receiving app sent anything.

## Private data and optional network service

The main app has no Internet permission. Browser handoff and file providers operate under their own Android permissions. A cloud file destination may upload an exported file. **Export redacted activity** writes up to 20 entries with day, operation, and outcome only. The local log does not store command text. The saved note and manually archived conversation turns are encrypted; archiving is opt-in for each turn. **Erase local data** removes the saved note, log, and saved conversations; it cannot recall prior exports or shares.

The optional [Provider companion](../provider-companion/README.md) is a separate application for manually submitting public text. It is not an AI planner or a remote-control channel. To open it from MA Agent, both installed apps must have the same signing identity. A trusted operator must deploy an HTTPS gateway and provide a short-lived gateway token. Enter only that token in the companion, **never an OpenAI API key**. The upstream key stays on the operator's server. Review the exact text and destination before sending; the gateway and provider can see the text and charges may apply. No gateway is preconfigured, and automated tests use a fake upstream, not a live provider account.

## Troubleshooting

- **Unknown or expired command:** use the listed formats, one per line, and preview again. Do not treat OCR, browser content, or provider replies as executable plans.
- **Permission unavailable:** enable only the permission needed in **Android Settings → Apps → MA Agent → Permissions**. Use text input on devices without an offline recognizer. A blocked screen is not something to bypass.
- **Reminder delayed or absent:** check Android notification settings and system scheduling restrictions. Reminders are inexact.
- **Browser did not open:** install or enable a compatible browser and retry with a public HTTPS address. Local names, raw IP addresses and embedded credentials are rejected.
- **Provider unavailable:** check for the matching companion, a valid HTTPS gateway, and an unexpired token. Do not share tokens or keys in chat.
- **Accessibility/display:** adjust Android font size, theme and screen-reader settings to suit your device. TalkBack, large-text, RTL and hardware-specific behavior still require physical-device validation.

## Future installation and maintenance

When an official package is available, download it only from the official release channel. Check the release's SHA-256 file hash and compare the APK signing-certificate fingerprint with the published trusted fingerprint using [Android's apksigner](https://developer.android.com/tools/apksigner) (`apksigner verify --print-certs <file.apk>`). An [Android App Bundle](https://developer.android.com/guide/app-bundle/) is for distribution, not a file to install directly on the phone. Do not uninstall an existing app merely to make a mismatched signature install; doing so can erase its stored data.

For source-only maintenance, follow the root [README](../README.md). Report the exact commit, Android version, model, UI action and non-sensitive error text; redact notes, credentials, screenshots and provider tokens. Current device performance, installation, upgrade, and end-to-end behavior have not been established.

The optional provider can return a successful reply to MA Agent only when both apps bear the same signing certificate and you approve the return. It appears as temporary, display-only text, not a task. No notes, prompt history or credentials are passed between apps.
