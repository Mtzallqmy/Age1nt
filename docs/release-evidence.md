# Release evidence: fail-closed gate

**Status: not release-ready.** No approved evidence manifest or trusted digest is
present in this checkpoint. No release workflow, signing credentials, artifact,
tag, or download is created by the validator or its synthetic unit tests.

## Trust and use

The script validates a bounded JSON manifest and binds its exact raw bytes to
an independently approved SHA-256 digest and exact source commit. It never
requests signing credentials, packages anything, calls GitHub, downloads an
artifact, or publishes. A strict structure cannot prove that a human performed
a test: **validation is not authorization**. A digest calculated from the
same unreviewed document is not approval.

Before this helper could be part of a future packaging flow, a maintainer must
review the linked evidence and reports, verify the referenced GitHub run was
successful on the exact reviewed commit (confirm the checked-out commit in the
report; a PR head label alone is not proof of the tree actually tested), and
independently approve both
that commit and the digest through protected CI, with a trusted release job
and a separate reviewer. Keep the expected digest in separately controlled
protected configuration or a verified attestation; do not use a value that
the untrusted document, PR, or workflow-dispatch caller also controls. Never
run a key-bearing environment against untrusted PR code. Do not treat a local
run, status flag, self-signed assertion, or this script's return code as
authority to sign, merge, package, or publish. Ensure that eventual production
signing keys stay in managed release custody, never the evidence manifest.

Only after establishing these independent facts, CI may call:

```sh
python3 scripts/verify_release_evidence.py \
  --evidence release-evidence.json \
  --commit "$TRUSTED_APPROVED_SOURCE_COMMIT" \
  --approved-sha256 "$TRUSTED_APPROVED_EVIDENCE_SHA256"
```

Use the exact reviewed file, without reformatting it. Populate those arguments
only from the trusted approval, not by hashing the current file in the job.
A nonzero exit blocks the candidate. A zero exit shows only that the supplied
approval matches a structurally valid document; review and source-provenance
gates still apply. No release capability is wired to this helper.

## Evidence format (schema 1)

All fields are required and unknown or duplicate fields are invalid. SHA-256
values are 64 lowercase hexadecimal characters; commit IDs are full 40-character
lowercase hexadecimal Git SHAs. Repeated-character dummy digests are invalid.
The max manifest size is 256 KiB. Use anonymous project QA labels only; no
identities, serial numbers, provider tokens, URLs containing credentials,
network captures, private input, or platform/build signing secrets.

| Section | Required fields |
| --- | --- |
| Root | `schema_version` = 1, `source_commit`, stable `version` (e.g. `1.0.0`), positive `version_code`, `collected_utc` (UTC ISO date/time ending in Z; no older than 14 days), `source_ci`, `reports`, `security`, `devices`. |
| `source_ci` | `repository` = `Mtzallqmy/Age1nt`, `workflow` = `Android source checks`, matching `head_sha`, positive `run_id` and `attempt`, `conclusion` = `success`, and `report_sha256`. |
| `reports` | Eleven records: `previous_phases`, `build_configuration`, `android_instrumentation`, `ui_and_e2e`, `dependency_advisories`, `source_and_injection_security`, `network_and_privacy`, `provider_runtime`, `mcp_and_connectors`, `credential_and_signing_custody`, `secure_updates`. Each is an object with `status` = `passed` and `report_sha256`. |
| `security` | Numeric `unresolved_critical` and `unresolved_high`, both exactly zero. |
| ARM64 report | `reports.arm64_packaging_and_16k_alignment` is required. Check the eventual signed APK’s native ABI, packaged and ELF alignment, and device installation; source AAR analysis is not this evidence. |
| `devices` | Four to twelve separately evidenced physical ARM64 devices. Each supplies unique anonymous `qa_label` (`qa-` plus 2–16 lowercase alphanumeric characters), `tier` (`entry`, `mid`, or `high`; all required), `android_api`, `abi` = `arm64-v8a`, boolean `physical` = true, `checks`, `performance` and unique `report_sha256`. At least four distinct API levels are required: API 26 (Android 8), API 29, API 34 (first capture API), and API 36 or above. |
| `devices[].checks` | `install_launch_and_upgrade`, `planning_and_verified_outcomes`, `browser_and_cross_app`, `arabic_rtl_accessibility`, `approval_revoke_stop_and_recovery` and `keystore_and_deletion` all = `passed`. `consent_screen_capture` = `passed` on API 34+; on older devices it is `unavailable_verified` only after verifying a safe unavailable state. `image_ocr` must pass on API 28+ and `speech_dictation` on API 31+; both require verified unavailable behavior on older APIs. |
| `devices[].performance` | Integer `cold_start_samples` ≥ 20, `cold_start_p95_ms` ≤ 3000, `peak_pss_mib` ≤ 256, `idle_minutes` ≥ 60, `battery_drain_mwh_per_hour` ≤ 100, `crashes` = 0 and `anrs` = 0. Empty or zero-valued measurement placeholders do not count. |

The performance numbers are project release budgets, **not measured
results**. Use a reproducible benchmark protocol and put device model class,
OS build, power measurement method, baseline subtraction, battery state,
startup/interaction workloads, and sample counts in the reviewed QA artifacts
(not the manifest). If a method cannot measure a value, the gate remains
blocked. The same requirements apply to real provider and connector smoke
tests: a mocked gateway, unavailable integration, local-only simulation or
scope omission is not an affirmative release result. Any proposed scope
change must first be separately agreed and reflected in the user's release
criteria; this format implements no skip or waiver.

## What still needs human and runtime verification

- Every SHA-256 is a reference to evidence a reviewer must open and verify.
  The validator does not assert the referenced artifacts or GitHub run exist.
- Instrumentation, UI, upgrades and performance need the same source revision
  exercised on real hardware. They generally require separately authorized
  internal QA artifacts, not a public or stable release. While APK generation
  remains prohibited, keep these checks marked pending rather than inventing
  measurements.
- After an authorized production build, verify the actual release artifact's
  version, signer, permissions, SHA-256, installation, and update behavior
  again before publication. Pre-build source/device evidence is not proof
  about the final signed bytes.
- Pure Python regression tests are intentionally synthetic and do not produce
  evidence, signing material, or APKs. Run them with
  `python3 -m unittest discover -s scripts/tests`.
