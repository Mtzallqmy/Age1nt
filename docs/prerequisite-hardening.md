# Prerequisite hardening (before integrations)

This checkpoint closes specific gaps in the existing UI and browser phases.
It is **not** an MCP, OAuth, remote-agent or cloud-provider milestone.

## Changes

- The Screen preview screen uses Android's MediaProjection consent picker on
  Android 14 and later. The requested observation is limited to one bounded
  frame, a five-second foreground service window with a system notification,
  and an in-memory preview that expires after 20 seconds. The capture is independent of the local task
  engine and never stored, sent or used to choose actions. Android's system
  protection for secure windows stays in place. No AccessibilityService or
  continuous recording. See [Android MediaProjection restrictions](https://developer.android.com/about/versions/14/behavior-changes-14)
  and the [MediaProjection guide](https://developer.android.com/media/grow/media-projection).
- Manually save a completed local conversation turn after explicit
  confirmation. The separately encrypted archive is not part of the
  automatic command audit. It opens on explicit reveal and can be deleted;
  global local-data erase also clears it. New turns are never archived
  automatically. Do not manually archive secrets.
- The local browser text brief can import a file chosen in Android's picker.
  Only nonempty, valid UTF-8 plain text up to 6,000 UTF-16 code units and
  24 KiB is accepted. The application reads no browser process data and
  renders imported text as inert text; links and instructions never enter
  the agent planner. The provider worker is bounded and the import result
  stays in memory only.
- Optional, off-by-default restore after device reboot re-arms only
  opted-in user reminders with a future due time. One-time notices missed
  while the device was off are not replayed, and recurring notices skip
  missed occurrences. Restoration only schedules an inexact notification,
  not an agent action or task. It is subject to platform restrictions and
  notification availability. See [Android alarm scheduling](https://developer.android.com/develop/background-work/services/alarms).

## Practical threat model

| Boundary | Untrusted input | Enforcement |
| --- | --- | --- |
| Shared screen | Visible system/app UI | Native fresh consent, nonexported media-projection service, one short session, no agent/network/disk sink |
| Browser and files | URLs, provider bytes, copied page text | Explicit user handoff; bounded UTF-8 SAF import, no HTML/JS execution, no preprocessing into commands |
| User history | Local commands may contain sensitive text | Explicit per-turn Save, authenticated encryption with Android Keystore, no backup, explicit reveal and deletion |
| Reboot | A system wake does not mean command approval | Nonexported receiver, immutable pending intent, saved opt-in, reminders only |
| Execution | Local text, approvals, verification | Closed typed command set, fresh approval per step, no remote or screen-driven decisions |

The merged-manifest check still rejects INTERNET, accessibility, storage, and
exact-alarm permissions. The media-projection service must be private, typed, and stop with
the app task.

## Verification gates

Run source compilation, JVM tests, lint and the merged-manifest check:
```sh
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug
python3 scripts/check_source_boundary.py
```

No APK is generated. Real device checks are still required for Android 14+ capture
consent and denial, projection revocation, protected windows, returning to inspect,
notification loss, reboot restoration, Keystore behavior (including erase), and
device-provider file handling. No claim is made about passing those checks.

Automatic DOM/page observation, cross-app control, background action execution,
and cloud provider configuration/usage tracking are still not implemented. The
advanced MCP/external integration phases have not started.
