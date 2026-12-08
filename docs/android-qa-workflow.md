# Android QA workflow

Pull requests run the source checks and an Android API 26 x86_64 boot
diagnostic. Neither job packages an APK by default. The boot diagnostic
records the runner image, emulator and ADB versions, KVM access, the bounded
boot probe and the emulator startup log. The diagnostics artifact is uploaded
even when that step fails. A successful boot alone does not validate MA Agent.

After authorization for disposable test packages, the emulator workflow can
be dispatched with `install_test_app`. It requires successful on-device
storage, approval, emergency stop and offline HTML parsing checks. The
`full_matrix` input widens coverage after the API 26 smoke check succeeds.
Separately, the source-check workflow can build internal ARM64 QA packages
with the `internal_qa_packages` input. That build uses a disposable signing
identity and does not validate installation or update compatibility.

These workflows do not authorize production packaging. Keep the beta held
until the independent release evidence is complete, including confirmation on
physical Android 8+ ARM64 hardware and the owner-controlled signing identity.
