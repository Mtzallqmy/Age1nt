# Upstream research

| Project | License and decision |
| --- | --- |
| [MobileAgent-Android](https://github.com/GiggleWang/MobileAgent-Android) | MIT. Closest reference for native screen capture and UI interaction. No source copied. |
| [DroidRun / Mobilerun](https://github.com/droidrun/mobilerun) | MIT framework; useful as a reference for provider and orchestration boundaries. The separate [Android Portal](https://github.com/droidrun/mobilerun-portal/blob/main/LICENSE) is AGPL-3.0-or-later; not included. |
| [Open-AutoGLM](https://github.com/zai-org/Open-AutoGLM) | Apache-2.0 repository. Its Android control uses ADB; reference for interfaces only, not a runtime dependency. No code or weights included. |

The app does not vendor code from these projects. Re-evaluate the specific source and license at the pinned revision before any future reuse.

The integrated OCR implementation uses Tesseract4Android 4.9.0 (standard ARM64 library)
and bundled Arabic and English tessdata_fast models from revision
`87416418657359cb625c412a48b6e1d6d41c29bd`. Distribution notices for the
models, engine, Leptonica, libpng and IJG JPEG are included under
`app/src/main/assets/licenses`. The models are copied to the app-private directory
on first use. Recognition operates locally.
