import contextlib
import hashlib
import io
import json
import unittest
from datetime import datetime, timedelta, timezone
from unittest.mock import patch

from scripts import verify_release_evidence as gate


NOW = datetime(2026, 12, 6, 19, 15, tzinfo=timezone.utc)
COMMIT = "0123456789abcdef0123456789abcdef01234567"
OTHER_COMMIT = "fedcba9876543210fedcba9876543210fedcba98"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def report(name):
    return sha(f"fictional test fixture: {name}".encode())


def valid_fixture():
    return {
        "schema_version": 1,
        "source_commit": COMMIT,
        "version": "1.0.0",
        "version_code": 1,
        "collected_utc": NOW.strftime("%Y-%m-%dT%H:%M:%SZ"),
        "source_ci": {
            "repository": gate.REPOSITORY, "workflow": gate.SOURCE_WORKFLOW,
            "head_sha": COMMIT, "run_id": 9, "attempt": 1, "conclusion": "success",
            "report_sha256": report("CI"),
        },
        "reports": {
            name: {"status": "passed", "report_sha256": report(name)} for name in gate.REPORTS
        },
        "security": {"unresolved_critical": 0, "unresolved_high": 0},
        "devices": [{
            "qa_label": f"qa-{tier}{api}",
            "tier": tier,
            "android_api": api,
            "abi": "arm64-v8a",
            "physical": True,
            "checks": dict.fromkeys(gate.COMMON_CHECKS, "passed") | {
                "consent_screen_capture": "passed" if api >= 34 else "unavailable_verified",
                "image_ocr": "passed" if api >= 28 else "unavailable_verified",
                "speech_dictation": "passed" if api >= 31 else "unavailable_verified",
            },
            "performance": {
                "cold_start_samples": 20, "cold_start_p95_ms": 1600, "peak_pss_mib": 160,
                "idle_minutes": 60, "battery_drain_mwh_per_hour": 72, "crashes": 0, "anrs": 0,
            },
            "report_sha256": report(f"{tier}{api}"),
        } for tier, api in (("entry", 26), ("entry", 29), ("mid", 34), ("high", 36))],
    }


class ReleaseEvidenceTest(unittest.TestCase):
    def validate(self, evidence=None):
        raw = json.dumps(valid_fixture() if evidence is None else evidence).encode()
        return gate.verify(raw, expected_commit=COMMIT, approved_sha256=sha(raw), now=NOW)

    def test_complete_synthetic_document_validates_structure(self):
        self.assertEqual(self.validate(), "1.0.0")

    def test_digest_missing_or_replacement_never_matches(self):
        raw = json.dumps(valid_fixture()).encode()
        for invalid in ("", "0" * 64, report("different approved artifact")):
            with self.subTest(invalid=invalid), self.assertRaises(gate.EvidenceError):
                gate.verify(raw, expected_commit=COMMIT, approved_sha256=invalid, now=NOW)

    def test_wrong_source_commit_and_wrong_ci_attempt_fail(self):
        evidence = valid_fixture()
        evidence["source_commit"] = OTHER_COMMIT
        with self.assertRaisesRegex(gate.EvidenceError, "wrong source commit"):
            self.validate(evidence)
        evidence = valid_fixture()
        evidence["source_ci"]["head_sha"] = OTHER_COMMIT
        with self.assertRaisesRegex(gate.EvidenceError, "exact-commit"):
            self.validate(evidence)
        evidence["source_ci"]["head_sha"] = COMMIT
        evidence["source_ci"]["attempt"] = True
        with self.assertRaisesRegex(gate.EvidenceError, "invalid integer"):
            self.validate(evidence)

    def test_missing_skipped_and_placeholder_reports_fail(self):
        evidence = valid_fixture()
        del evidence["reports"]["previous_phases"]
        with self.assertRaisesRegex(gate.EvidenceError, "missing fields"):
            self.validate(evidence)
        for name, replacement in (
            ("provider_runtime", {"status": "skipped", "report_sha256": report("provider")}),
            ("credential_and_signing_custody", {"status": "passed", "report_sha256": "a" * 64}),
        ):
            evidence = valid_fixture()
            evidence["reports"][name] = replacement
            with self.subTest(name=name), self.assertRaises(gate.EvidenceError):
                self.validate(evidence)

    def test_stale_and_future_evidence_are_blocked(self):
        for delta in (timedelta(days=-15), timedelta(minutes=6)):
            evidence = valid_fixture()
            evidence["collected_utc"] = (NOW + delta).strftime("%Y-%m-%dT%H:%M:%SZ")
            with self.assertRaisesRegex(gate.EvidenceError, "stale or future"):
                self.validate(evidence)

    def test_unknown_fields_duplicate_keys_and_infinities_are_rejected(self):
        evidence = valid_fixture()
        evidence["raw_secret"] = "SENSITIVE-FAKE-INPUT"
        with self.assertRaises(gate.EvidenceError) as caught:
            self.validate(evidence)
        self.assertNotIn("SENSITIVE", str(caught.exception))
        for raw in (b'{"version":1,"version":2}', b'{"version":NaN}', b"\xff", b"x" * (gate.MAX_BYTES + 1)):
            with self.subTest(size=len(raw)), self.assertRaises(gate.EvidenceError):
                gate.verify(raw, expected_commit=COMMIT, approved_sha256=sha(raw), now=NOW)

    def test_emulator_and_missing_coverage_do_not_count(self):
        for index, key, value in ((0, "physical", False), (0, "android_api", 30), (2, "tier", "high"),
                                  (0, "report_sha256", report("mid34"))):
            evidence = valid_fixture()
            evidence["devices"][index][key] = value
            with self.subTest(key=key), self.assertRaises(gate.EvidenceError):
                self.validate(evidence)

    def test_invalid_performance_or_any_unresolved_high_or_critical_is_blocking(self):
        for section, key, value in (
            ("performance", "cold_start_p95_ms", 3001),
            ("performance", "cold_start_samples", 1),
            ("performance", "battery_drain_mwh_per_hour", 0),
            ("performance", "crashes", 1),
            ("performance", "anrs", 1),
            ("security", "unresolved_critical", 1),
            ("security", "unresolved_high", 1),
        ):
            evidence = valid_fixture()
            target = evidence["security"] if section == "security" else evidence["devices"][0]["performance"]
            target[key] = value
            with self.subTest(key=key), self.assertRaises(gate.EvidenceError):
                self.validate(evidence)

    def test_first_capture_api_requires_device_coverage(self):
        evidence = valid_fixture()
        evidence["devices"][2]["android_api"] = 35
        with self.assertRaisesRegex(gate.EvidenceError, "Android API 26, 29, 34, and 36"):
            self.validate(evidence)

    def test_oreo_and_arm64_must_be_independently_verified(self):
        evidence = valid_fixture()
        evidence["devices"][0]["android_api"] = 27
        with self.assertRaisesRegex(gate.EvidenceError, "Android API 26"):
            self.validate(evidence)
        evidence = valid_fixture()
        evidence["devices"][0]["abi"] = "x86_64"
        with self.assertRaisesRegex(gate.EvidenceError, "ARM64"):
            self.validate(evidence)

    def test_real_device_checks_are_not_inferred_from_api_support(self):
        for index, result in ((0, "passed"), (2, "unavailable_verified")):
            evidence = valid_fixture()
            evidence["devices"][index]["checks"]["consent_screen_capture"] = result
            with self.subTest(index=index), self.assertRaisesRegex(gate.EvidenceError, "capture"):
                self.validate(evidence)

    def test_signing_and_publication_bind_separate_evidence(self):
        evidence = valid_fixture()
        evidence.update(schema_version=2, version="0.2.0-beta.1", version_code=2, phase="beta-sign")
        reports = evidence["reports"]
        for name in ("direct_and_gateway_providers", "telegram_bot_and_user", "emulator_matrix"):
            reports[name] = {"status": "passed", "report_sha256": report(name)}
        reports["internal_arm64_packaging_and_16k_alignment"] = reports.pop("arm64_packaging_and_16k_alignment")
        for device in evidence["devices"]:
            device["checks"].update(consent_screen_capture="passed", image_ocr="passed")
        candidate = json.dumps(evidence).encode()
        def check(data, phase, **kwargs):
            return gate.verify(data, expected_commit=COMMIT, approved_sha256=sha(data), now=NOW, phase=phase, **kwargs)
        self.assertEqual(check(candidate, "beta-sign"), evidence["version"])
        for phase in ("stable", "beta-publish"):
            with self.assertRaises(gate.EvidenceError):
                check(candidate, phase)
        evidence["phase"] = "beta-publish"
        reports["arm64_packaging_and_16k_alignment"] = reports.pop("internal_arm64_packaging_and_16k_alignment")
        for name in ("final_signed_install_and_upgrade", "signed_apk_provenance"):
            reports[name] = {"status": "passed", "report_sha256": report(name)}
        trusted = dict(candidate_digest=sha(candidate), artifact_digest=report("apk"), signer_digest=report("signer"))
        evidence["signed_candidate"] = dict(signing_approval_sha256=sha(candidate), apk_sha256=report("apk"),
                                            certificate_sha256=report("signer"))
        publication = json.dumps(evidence).encode()
        self.assertEqual(check(publication, "beta-publish", **trusted), evidence["version"])
        for field in trusted:
            with self.assertRaises(gate.EvidenceError):
                check(publication, "beta-publish", **(trusted | {field: report("other")}))

    def test_cli_success_never_claims_release_authorization(self):
        evidence = valid_fixture()
        evidence["collected_utc"] = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        raw = json.dumps(evidence).encode()
        with patch.object(gate, "read_bounded_file", return_value=raw), contextlib.redirect_stdout(io.StringIO()) as stdout:
            code = gate.main(["--evidence", "synthetic.json", "--commit", COMMIT, "--approved-sha256", sha(raw)])
        self.assertEqual(code, 0)
        self.assertIn("does not authorize packaging or release", stdout.getvalue())


if __name__ == "__main__":
    unittest.main()
