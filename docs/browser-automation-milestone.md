# Interaction and browser automation checkpoint

For later changes to local history, screen previews, text import, and opt-in reminder
restoration, see the [prerequisite hardening checkpoint](prerequisite-hardening.md).

Built on the bilingual Compose workspace and local approval engine. No Android
installation package is built at this checkpoint.

## Boundary and interface

- Browser navigation is initiated by the user through a new Browser section.
  MA Agent previews the destination and hands it to a browser-backed Custom Tab
  or compatible external browser. No launch or retry happens just from entering a
  URL, and handing it off does not prove a page loaded. The application does not
  read browser tabs, cookies, passwords, forms or other app data. Search terms
  and URLs entered for handoff go to the selected browser; the website/search
  provider, not MA Agent, handles navigation, forms and data transfer.
- Sign-in, CAPTCHA, security checks, uploading and downloading are manual
  operations in the user's browser. No AccessibilityService, WebView JavaScript
  bridge, arbitrary HTTP client, session import, DOM automation, or background
  browser control was added.
- The app itself continues to have **no INTERNET permission**. Bundled OCR stays
  installed and its existing privacy boundary is preserved. Its new in-memory
  thumbnail is for a user-picked image only, not live screen observation.
- The browser workspace also has a local text brief. Paste text manually; it
  extracts up to three existing sentences from a bounded input. It never fetches,
  executes, or verifies the page. The input and result are cleared when leaving
  that view or when the app stops.
- Focus templates store only selected duration, number of repetitions and a
  final optional Wi-Fi handoff flag. A saved template cannot carry an approval,
  URL, or free-form action. A review stages at most four approved timers and one
  optional final action. Each stage still needs a fresh approval and successful
  verification before the following stage may be offered. A failed check halts
  the remaining plan. This is not generic programmable loops or automatic
  replanning.
- Scheduled or recurring reminders notify only, subject to device permission,
  idle restrictions and OS availability. One reminder supports 15 minutes, 1 hour
  or 24 hours from now, with one-time, 24-hour and seven-day recurrence options.
  The 10-minute alarm window is a minimum inexact scheduling window, not a delivery
  guarantee. Reopen the reminder panel after reboot to restore future reminders;
  missed reminders do not run in a burst. No boot or exact-alarm permission.
  The reminder never executes a template or a browser action.

## Upstream review

- [Android Custom Tabs](https://developer.android.com/develop/ui/views/layout/webapps/overview-of-android-custom-tabs)
  delegates rendering and browser sessions; application-space browser
  extensions are intentionally not needed here.
- [AndroidX source license](https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/LICENSE.txt)
  covers AndroidX Browser, WebKit, and WorkManager under Apache 2.0. No upstream
  browser or scheduling engine code copied. The implementation uses platform
  intents and inexact AlarmManager instead of importing another library.
- GeckoView supplies a separate engine with its own
  [integration requirements](https://firefox-source-docs.mozilla.org/mobile/android/geckoview/consumer/geckoview-quick-start.html)
  and [MPL 2.0 source](https://searchfox.org/firefox-main/source/mobile/android/geckoview/src/main/java/org/mozilla/geckoview/GeckoView.java).
  It adds native engine dependencies and update responsibility, so it was not
  selected for this checkpoint.
- [Android alarm scheduling](https://developer.android.com/develop/background-work/services/alarms)
  and [notification permissions](https://developer.android.com/develop/ui/compose/notifications/notification-permission)
  describe time deferral and runtime notification consent.
- [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure)
  notes SDK analytics. Retaining the app's no-INTERNET manifest avoids weakening
  the OCR privacy boundary just to fetch external pages.

## Verification and open issues

```sh
./gradlew --no-daemon :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug
python3 scripts/check_source_boundary.py
```

Device validation after the APK gate needs a browser without Custom Tabs, manual
authentication/verification, notification denial/revocation, delayed delivery,
process death and reboot, TalkBack, RTL, and the existing timer and note flows.
Do not call a source-only build an integration or UI run.

Still open: live capture with separate MediaProjection consent, browser
automatic page extraction and summary through an isolated, opt-in design, approved
cross-application access, comprehensive task dependencies and checkpoints,
resilient treatment of reboot, durable conversation transcripts, provider setup,
and provider token/cost tracking. This checkpoint does not complete both phases.
