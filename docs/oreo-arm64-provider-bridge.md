# Android 8 / ARM64 and provider bridge checkpoint

This is source work for the requested experimental build, not a release or
proof of installation on an Oreo or ARM64 phone. No installable package is
created while mandatory integration, device and signing evidence is missing.

## UI → companion → gateway → UI

1. The offline main app opens the explicit Activity of the same-signed companion
   using the Android Activity Result API. Only an expiring, nonpersistent
   128-bit request identifier is sent. It never supplies notes, screen data,
   browser content, private conversations, API credentials, or a model request.
2. The companion independently verifies its calling package and signing match.
   The user enters public text and a gateway authorization token **in the
   companion**, reviews the HTTPS origin and approves sending there. The
   [gateway operator guide](../provider-companion/README.md) still applies.
3. After an actual successful response, the companion can return text only after
   the user separately approves the preview. Android supplies the native
   Activity result to the caller. The result has only the request ID, bounded
   plain text and optional validated usage counters. It carries no Intent links,
   executable instruction, attachment or credential.
4. MA Agent rechecks the signature and the one-use request, rejects unrecognized
   data fields and displays the reply as transient plain text. The reply cannot
   enter the command engine or trigger a tool. Leaving the pane, process restart,
   dismissal, wrong request, expiry and malformed returns do not restore authority.

See [Android Activity caller identification](https://developer.android.com/reference/android/app/Activity#getCallingPackage()).
No automatic sending or autonomous remote execution was added. The provider
gateway and the phone-to-gateway flow still require separately verified live
staging credentials and actual device E2E testing.

## Compatibility and signing

- Both source modules target a minimum of Android 8.0 (API 26). On Android 8.0 and
  8.1, text entry and paste are the fallback for image OCR; the bounded framework
  decoder is only used from Android 9 (API 28). Dictation still requires Android 12
  plus an on-device recognizer; one-frame preview starts with Android 14 and
  system permission.
- Both release configurations target `arm64-v8a`. The source audit resolves the
  actual release AAR inputs and checks their ARM64 ELF headers and LOAD segment
  alignment, without packaging or making claims about the eventual APK.
  For packed native libraries, separately check the final APK's 16 KiB ZIP
  alignment and verify installation on supported devices.
  [Android ABI guide](https://developer.android.com/ndk/guides/abis) ·
  [Android 16 KiB page-size guide](https://developer.android.com/guide/practices/page-sizes)
- The main app works without the companion for existing local features. Provider
  integration needs **two separately installed applications signed using the same
  intended owner certificate**, plus an approved deployed gateway. No signing
  material belongs in the repo, logs or chat. The build's package lock stays
  enabled; version remains `0.1.0`.

## Remaining before an experimental download

Verify on physical ARM64 devices beginning with API 26; verify the Android 8
fallback, newer permissions, task lifecycle, signer mismatch and the real
Activity return through an approved staging gateway. Leave the broader remote
MCP, external connectors/OAuth, and autonomous model integration limitations
explicit. Validate signing custody, origin, package integrity and repeatable
updates before uploading even a beta. Current source checks do not replace APK,
installation, signing or end-to-end evidence.

## Verified source snapshot

Debug and release source, including the instrumentation source, compiled; local
unit tests and lint ran. The source-only ABI check found two main-app shared
libraries with AArch64 ELF64 headers and 16 KiB minimum LOAD alignment. The
Java-only companion has no packaged native dependencies in the resolved classpath.
This checks neither the final APK's ZIP layout nor installation on an ARM64 device.
