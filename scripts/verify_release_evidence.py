#!/usr/bin/env python3
"""Fail-closed, validation-only gate for MA Agent release-candidate evidence."""

import argparse
import hashlib
import hmac
import json
import os
import re
import stat
import sys
from datetime import datetime, timedelta, timezone

MAX_BYTES = 256 * 1024
REPOSITORY = "Mtzallqmy/Age1nt"
SOURCE_WORKFLOW = "Android source checks"
REPORTS = (
    "previous_phases", "build_configuration", "android_instrumentation", "ui_and_e2e",
    "dependency_advisories", "source_and_injection_security", "network_and_privacy",
    "provider_runtime", "mcp_and_connectors", "credential_and_signing_custody", "secure_updates",
    "arm64_packaging_and_16k_alignment",
)
COMMON_CHECKS = (
    "install_launch_and_upgrade", "planning_and_verified_outcomes", "browser_and_cross_app",
    "arabic_rtl_accessibility", "approval_revoke_stop_and_recovery", "keystore_and_deletion",
)
TIERS = {"entry", "mid", "high"}


class EvidenceError(ValueError):
    """A missing, malformed or unapproved evidence field; no payload is printed."""


def require(condition, problem):
    if not condition:
        raise EvidenceError(problem)


def fields(obj, expected, label):
    require(type(obj) is dict and obj.keys() == set(expected),
            f"{label}: unexpected or missing fields")


def exact_integer(value, low, high, label):
    require(type(value) is int and low <= value <= high, f"{label}: invalid integer")
    return value


def hex_id(value, length):
    return (isinstance(value, str) and len(value) == length and
            re.fullmatch(r"[a-f0-9]+", value) is not None and len(set(value)) > 1)


def check_hash(value, label):
    require(hex_id(value, 64), f"{label}: missing or invalid report digest")


def unique_object(items):
    obj = {}
    for key, value in items:
        require(key not in obj, "manifest: duplicated JSON member")
        obj[key] = value
    return obj


def reject_constant(_):
    raise EvidenceError("manifest: non-finite JSON constant")


def verify(data, *, expected_commit, approved_sha256, now=None, phase="stable",
           candidate_digest=None, artifact_digest=None, signer_digest=None):
    """Validate only; the caller must obtain expected inputs from a protected approval."""
    require(hex_id(expected_commit, 40), "missing or invalid trusted source commit")
    require(hex_id(approved_sha256, 64), "missing or invalid independently approved evidence digest")
    require(isinstance(data, bytes) and 0 < len(data) <= MAX_BYTES, "manifest: invalid size")
    actual = hashlib.sha256(data).hexdigest()
    require(hmac.compare_digest(actual, approved_sha256), "manifest: evidence digest mismatch")
    try:
        manifest = json.loads(data.decode("utf-8"), object_pairs_hook=unique_object,
                              parse_constant=reject_constant)
    except (UnicodeError, json.JSONDecodeError, RecursionError, OverflowError) as exc:
        raise EvidenceError("manifest: malformed or unsupported JSON") from exc
    except ValueError as exc:
        if isinstance(exc, EvidenceError):
            raise
        raise EvidenceError("manifest: malformed JSON number") from exc

    require(phase in {"stable", "beta-sign", "beta-publish"}, "unknown release phase")
    beta = phase != "stable"
    root_fields = {"schema_version", "source_commit", "version", "version_code",
                   "collected_utc", "source_ci", "reports", "security", "devices"}
    if beta:
        root_fields.add("phase")
    if phase == "beta-publish":
        root_fields.add("signed_candidate")
    fields(manifest, root_fields, "manifest")
    schema = 2 if beta else 1
    exact_integer(manifest["schema_version"], schema, schema, "manifest schema")
    require(manifest["source_commit"] == expected_commit, "manifest: wrong source commit")
    version = manifest["version"]
    if beta:
        require(manifest["phase"] == phase and version == "0.2.0-beta.1",
                "manifest: wrong beta phase or version")
        exact_integer(manifest["version_code"], 2, 2, "beta version code")
    else:
        require(isinstance(version, str) and
                re.fullmatch(r"[1-9][0-9]{0,3}\.(0|[1-9][0-9]{0,3})\.(0|[1-9][0-9]{0,3})", version),
                "manifest: expected a stable version in MAJOR.MINOR.PATCH form")
        exact_integer(manifest["version_code"], 1, 2_100_000_000, "version code")

    if phase == "beta-publish":
        signed = manifest["signed_candidate"]
        fields(signed, {"signing_approval_sha256", "apk_sha256", "certificate_sha256"}, "signed candidate")
        for key, expected in (("signing_approval_sha256", candidate_digest), ("apk_sha256", artifact_digest),
                              ("certificate_sha256", signer_digest)):
            check_hash(expected, "trusted " + key)
            require(signed[key] == expected, "signed candidate: wrong " + key)
    value = manifest["collected_utc"]
    require(isinstance(value, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z", value),
            "manifest: expected a UTC collection timestamp")
    try:
        collected = datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)
    except ValueError as exc:
        raise EvidenceError("manifest: invalid UTC collection timestamp") from exc
    now = now or datetime.now(timezone.utc)
    require(now - timedelta(days=14) <= collected <= now + timedelta(minutes=5),
            "manifest: stale or future evidence")

    ci = manifest["source_ci"]
    fields(ci, ("repository", "workflow", "head_sha", "run_id", "attempt", "conclusion",
                "report_sha256"), "source CI")
    require(ci["repository"] == REPOSITORY and ci["workflow"] == SOURCE_WORKFLOW,
            "source CI: unrecognized repository or workflow")
    require(ci["head_sha"] == expected_commit and ci["conclusion"] == "success",
            "source CI: exact-commit successful run required")
    exact_integer(ci["run_id"], 1, (1 << 63) - 1, "source CI run")
    exact_integer(ci["attempt"], 1, 1000, "source CI attempt")
    check_hash(ci["report_sha256"], "source CI")

    reports = manifest["reports"]
    required_reports = set(REPORTS)
    if beta:
        required_reports.update({"direct_and_gateway_providers", "telegram_bot_and_user", "emulator_matrix"})
    if phase == "beta-sign":
        required_reports.remove("arm64_packaging_and_16k_alignment")
        required_reports.add("internal_arm64_packaging_and_16k_alignment")
    if phase == "beta-publish":
        required_reports.update({"final_signed_install_and_upgrade", "signed_apk_provenance"})
    fields(reports, required_reports, "reports")
    for name in required_reports:
        report = reports[name]
        fields(report, ("status", "report_sha256"), name)
        require(report["status"] == "passed", f"{name}: report did not pass")
        check_hash(report["report_sha256"], name)
    security = manifest["security"]
    fields(security, ("unresolved_critical", "unresolved_high"), "security")
    exact_integer(security["unresolved_critical"], 0, 0, "unresolved critical issues")
    exact_integer(security["unresolved_high"], 0, 0, "unresolved high issues")

    devices = manifest["devices"]
    require(type(devices) is list and 4 <= len(devices) <= 12,
            "devices: expected at least one physical device per tier")
    seen, tiers, apis, hashes = set(), set(), set(), set()
    for device in devices:
        fields(device, ("qa_label", "tier", "android_api", "abi", "physical", "checks",
                        "performance", "report_sha256"), "device")
        label, tier = device["qa_label"], device["tier"]
        require(isinstance(label, str) and re.fullmatch(r"qa-[a-z0-9]{2,16}", label),
                "device: use an anonymous QA label, not a serial number")
        require(label not in seen and isinstance(tier, str) and tier in TIERS,
                "device: duplicate QA label or invalid performance tier")
        seen.add(label)
        tiers.add(tier)
        api = exact_integer(device["android_api"], 26, 100, "device API")
        require(device["abi"] == "arm64-v8a", "device: ARM64 release ABI evidence required")
        apis.add(api)
        require(device["physical"] is True, "device: physical device evidence required")
        check_hash(device["report_sha256"], "device")
        require(device["report_sha256"] not in hashes, "device: duplicate report digest")
        hashes.add(device["report_sha256"])

        checks = device["checks"]
        fields(checks, COMMON_CHECKS + ("consent_screen_capture", "image_ocr", "speech_dictation"), "device checks")
        for name in COMMON_CHECKS:
            require(checks[name] == "passed", f"device checks: {name} did not pass")
        capture = "passed" if beta or api >= 34 else "unavailable_verified"
        require(checks["consent_screen_capture"] == capture,
                "device checks: capture or older-API fail-closed result missing")
        require(checks["image_ocr"] == ("passed" if beta or api >= 28 else "unavailable_verified"),
                "device checks: OCR or older-API fail-closed result missing")
        require(checks["speech_dictation"] == ("passed" if api >= 31 else "unavailable_verified"),
                "device checks: speech dictation or older-API fail-closed result missing")

        perf = device["performance"]
        fields(perf, ("cold_start_samples", "cold_start_p95_ms", "peak_pss_mib",
                      "idle_minutes", "battery_drain_mwh_per_hour", "crashes", "anrs"),
               "device performance")
        exact_integer(perf["cold_start_samples"], 20, 10_000, "cold-start samples")
        exact_integer(perf["cold_start_p95_ms"], 1, 3000, "cold-start p95 milliseconds")
        exact_integer(perf["peak_pss_mib"], 1, 256, "peak PSS MiB")
        exact_integer(perf["idle_minutes"], 60, 1440, "idle observation minutes")
        exact_integer(perf["battery_drain_mwh_per_hour"], 1, 100, "idle battery drain mWh/h")
        exact_integer(perf["crashes"], 0, 0, "device crashes")
        exact_integer(perf["anrs"], 0, 0, "device ANRs")

    require(tiers == TIERS, "devices: entry, mid, and high hardware tiers required")
    require({26, 29, 34} <= apis and any(api >= 36 for api in apis),
            "devices: Android API 26, 29, 34, and 36+ coverage required")
    return version


def read_bounded_file(path):
    flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0)
    with os.fdopen(os.open(path, flags), "rb") as handle:
        require(stat.S_ISREG(os.fstat(handle.fileno()).st_mode), "manifest: expected a regular file")
        return handle.read(MAX_BYTES + 1)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--evidence", required=True)
    parser.add_argument("--commit", required=True, help="trusted exact 40-hex source commit")
    parser.add_argument("--approved-sha256", required=True,
                        help="digest from a separately authenticated protected approval")
    parser.add_argument("--phase", choices=("stable", "beta-sign", "beta-publish"), default="stable")
    parser.add_argument("--signing-approval-sha256")
    parser.add_argument("--apk-sha256")
    parser.add_argument("--certificate-sha256")
    options = parser.parse_args(argv)
    try:
        version = verify(read_bounded_file(options.evidence), expected_commit=options.commit,
                         approved_sha256=options.approved_sha256, phase=options.phase,
                         candidate_digest=options.signing_approval_sha256, artifact_digest=options.apk_sha256,
                         signer_digest=options.certificate_sha256)
    except (OSError, EvidenceError) as exc:
        suffix = str(exc) if isinstance(exc, EvidenceError) else "cannot safely read the manifest"
        print("RELEASE EVIDENCE BLOCKED: " + suffix, file=sys.stderr)
        return 1
    print(f"Evidence validated for v{version}. This output does not authorize packaging or release.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
