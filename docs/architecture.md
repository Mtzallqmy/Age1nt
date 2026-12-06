# Architecture and safety

Stage 1 separates command interpretation, plan approval, Android action dispatch, and user-visible history. A command is not an approval. A plan is for one typed action, and the executor never receives arbitrary shell commands or gestures. A stop or rejection clears pending authorization. An unused plan also expires after two minutes; an expired plan must be previewed again. The app cannot undo an action Android already dispatched to another app.

## Do not widen the execution boundary silently

- Treat screen text and model output as untrusted data rather than instructions. A provider may propose bounded actions; only an explicit user decision authorizes the executor.
- Default to storing no command contents, credentials or screenshots in execution logs. Future provider secrets require Android Keystore-backed protection, explicit opt-in and deletion controls.
- Screen capture, if added, must follow [MediaProjection](https://developer.android.com/media/grow/media-projection) consent and lifecycle requirements, and stop when permission is revoked.
- [Google Play's Accessibility policy](https://support.google.com/googleplay/android-developer/answer/10964491) restricts general autonomous actions via Accessibility. System permission alone is not Play eligibility. Keep Accessibility out of this build; review any future distribution independently.
- No arbitrary tool discovery and execution, no remote shell, no automatic purchases or external messages. Future MCP integration should start with explicitly enabled, scoped read-only tools; use a per-action approval boundary before any external mutation.

## Final device checklist (after all milestones)

1. On Android 10+ open the debug APK. Set the UI to Arabic and confirm right-to-left layout, then switch to English.
2. Enter `wifi` or `إعدادات الواي فاي`. Confirm the Android settings activity does not open until approval.
3. Reject a plan and confirm it is not executed. Repeat with Stop. Then approve a new plan and check that only its displayed action launches.
4. Start a 10-second timer and press Stop. Verify it does not complete. Enter an unsupported command such as `open https://example.com` and confirm it cannot become executable.
5. Save an approved private note and read it back. Quit and reopen the app; check history persists without displaying the note contents in the execution log.

Future work: this milestone does not activate voice input, MediaProjection, Accessibility, cloud/local language models, REST or MCP. Add those incrementally with tests and independent review of the permission and distribution boundaries.

## Phase 9–10 checkpoint

- The main Android package stays offline. Its visible UI invokes only typed local
  operations after approval; the bundled in-process MCP adapter exposes only a
  bounded text-statistics operation and independently verifies returned counts.
- Recognition, capture, imported pages and provider replies do not grant authority
  and are not forwarded into the command engine. The single-frame capture is
  Android 14+ with system consent and memory-only retention.
- The same-signed optional provider uses a distinct application ID/UID and a
  manually approved, bounded public-text gateway. The Android app never receives
  the upstream provider key. The loopback server still needs an independently
  deployed and reviewed TLS reverse proxy.
- Room stores structural local activity and encrypted note ciphertext. Erasing
  notes deletes the note key under a lock; user-selected conversation archive
  data has its own separate key. Structural audit export uses explicit user consent
  and the storage provider selected in Android.
- CI compiles and checks source only. Read the current
  [release audit](release-audit.md) and [evidence gate](release-evidence.md)
  before any release enablement; device evidence and signing are not satisfied.
