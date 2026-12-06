# MA Agent: phases 9–10 source audit

**Release decision: HOLD.** Neither app is a production v1.0, and no APK/AAB,
signing key, release tag or installation link was created at this checkpoint.

## Findings and remediation

| Area | Finding and change | Evidence remaining |
| --- | --- | --- |
| Note deletion | Room deletion previously left the AES key. The app now deletes and rechecks the note's Keystore alias before clearing data; read/save/erase share a lock. Temporary plaintext byte arrays are cleared after encryption/decryption. | Verify key invalidation and encrypted record behavior on actual devices. |
| Test isolation | The Android smoke runner now uses a separate random fixture alias and checks the actual app alias remains unchanged. Its emergency-stop selector was updated to match the UI. | Execute the instrumentation and validate the user journey on disposable devices only. |
| Foreground privacy | Main app hides a revealed note on pause and opts out of platform autofill/content capture where supported. The provider clears its pending consent and form when paused. Other keyboards/accessibility tools are outside this guarantee. Already-sent requests can still complete or incur cost. | Test overlays, lifecycle cancellation, permissions, RTL, accessibility, and common OEM behaviors. |
| Cloud input | Detect and block recognizable secrets/OTP indicators on both sides. This is a small high-confidence filter, not a general personal-data detector or safe redaction guarantee. | Live TLS gateway/account, real devices, and a full privacy review remain blocked. |
| Gateway | Only loopback, bounded admitted workers, absolute socket budget, duplicate field rejection, existing single upstream operation and request quota. Use a hardened reverse proxy; no public deployment verified. | Confirm effective TLS, proxy timeouts/rate limits, operational quotas and provider policy. |
| Build | Source checks only in GitHub Actions. Source and test compilation do not create installable outputs. Gradle rejects installation-package task graphs. Production shrinker settings are configured; no shrunk/signed binary claimed. | Independent signing custody, reproducibility, content checks, and signed update validation. |
| Supply chain | Inventory actual release runtime Maven coordinates in both modules and query OSV. This does not scan Gradle build tooling, undocumented vulnerabilities, firmware, or live network traffic. Any advisory or scanner failure blocks a clean report. | Full build-chain SBOM, independent review and release-attested security evidence. |
| Performance | Reuse extractive-brief regexes; existing screenshot, OCR and tool payload limits remain. | No measured startup, jank, RAM, battery, APK size, or device tier result. Screen classification on the main thread and a stalled OCR document provider are test targets. |

## Dependency scan snapshot

OSV returned no known advisories on 2026-12-06 for the 131 resolved release-runtime
Maven coordinates queried across both apps. This is a time-limited observation,
not evidence that the application or its whole build chain has no vulnerabilities.
Re-run the inventory and scan before any release decision.

## What exists and what does not

The verified source covers a closed local planner for notes, focus and Wi-Fi settings,
local OCR and single-frame consent, text/saved HTML extraction, manual Android browser
and share handoffs, reminders, encrypted user-selected archive, a local MCP statistics
tool and scoped per-call permissions, and an isolated optional public-text provider.

Not verified or not implemented: general phone/browser automation, live DOM reading,
a continuously operating screen agent, remote MCP, OAuth, service connectors, coordinated
cloud agents, live provider integration, and secure updates. The main app has no
Internet permission and does not self-update. A future update channel needs documented
artifact provenance, signature and expected certificate identity, version policy,
replay and downgrade protections, and a distribution decision. Do not substitute a
checksum alone for origin or signing verification.

The active build version remains **0.1.0**. Do not send signing private keys or tokens
in chat or commit them. A protected release environment, independently reviewed
[evidence](release-evidence.md) and owner-controlled signing are future gates.

## Validation recorded at this checkpoint

- 93 main-app JVM tests and 4 companion JVM tests passed, plus 5 local
  fake-gateway tests and 14 script tests (116 total).
- Debug/release source and Android instrumentation source compiled; Android
  Lint completed with zero errors (15 main-app and 2 companion warnings).
  Instrumentation was **compiled, not run**. The fake gateway tests never use
  a real provider account.
- The merged Android manifests satisfy the offline/companion boundary guard.
  A Gradle dry run proved that the release APK and AAB task graph is rejected
  before task execution. Old development APK hashes were unchanged; no
  installable package was generated.
- The local source verification build took about 96 seconds on the build
  host. This is a CI/source timing, **not** app startup, battery, memory,
  device latency or package size.
