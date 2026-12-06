#!/usr/bin/env python3
"""Query public OSV advisories for resolved runtime Maven coordinates only.

Exit 0: query completed, no advisories returned. Exit 1: advisories need review.
Exit 2: coverage incomplete, unavailable, or response invalid. Not a release approval.
"""
import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import re
import sys
from urllib.request import HTTPRedirectHandler, Request, build_opener

API = "https://api.osv.dev/v1/querybatch"
COORD = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.-]{0,199}\Z")
VERSION = re.compile(r"[A-Za-z0-9][A-Za-z0-9_+.-]{0,79}\Z")
ADVISORY = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,159}\Z")


class RejectRedirects(HTTPRedirectHandler):
    def redirect_request(self, *_args, **_kwargs):
        return None


def inventory(path):
    if path.stat().st_size > 1_048_576:
        raise ValueError("inventory exceeds limit")
    root = json.loads(path.read_text(encoding="utf-8"))
    if root.get("schema") != 1 or set(root["modules"]) != {":app", ":provider-companion"}:
        raise ValueError("unexpected inventory")
    rows = {}
    for module, dependencies in root["modules"].items():
        for row in dependencies:
            group, artifact, version = (row[t] for t in ("group", "artifact", "version"))
            if not COORD.fullmatch(group) or not COORD.fullmatch(artifact) or not VERSION.fullmatch(version):
                raise ValueError("unsupported dependency coordinate")
            rows.setdefault((f"{group}:{artifact}", version), set()).add(module)
    if not rows or len(rows) > 400:
        raise ValueError("dependency inventory is incomplete or too large")
    return rows


def query(queries):
    request = Request(API, data=json.dumps({"queries": queries}).encode(),
                      headers={"Content-Type": "application/json", "Accept": "application/json"},
                      method="POST")
    with build_opener(RejectRedirects()).open(request, timeout=20) as reply:
        body = reply.read(2_097_153)
    if len(body) > 2_097_152:
        raise ValueError("OSV response too large")
    return json.loads(body)


def scan(rows, fetch=query):
    findings = []
    coords = sorted(rows)
    for start in range(0, len(coords), 80):
        batch = coords[start:start + 80]
        answer = fetch([{"package": {"ecosystem": "Maven", "name": n}, "version": v} for n, v in batch])
        results = answer.get("results", [])
        if not isinstance(results, list) or len(results) != len(batch):
            raise ValueError("incomplete OSV result")
        for (name, version), result in zip(batch, results):
            if not isinstance(result, dict) or result.get("next_page_token") or result.get("nextPageToken"):
                raise ValueError("OSV response requires further pagination")
            entries = result.get("vulns", [])
            if not isinstance(entries, list):
                raise ValueError("invalid advisory list")
            ids = sorted({x["id"] for x in entries})
            if not all(ADVISORY.fullmatch(a) for a in ids):
                raise ValueError("invalid OSV identifier")
            if ids:
                findings.append({"package": name, "version": version, "modules": sorted(rows[name, version]),
                                 "advisories": ids})
    return findings


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("inventory", type=Path)
    parser.add_argument("report", type=Path)
    args = parser.parse_args()
    report = {"advisory_source": API, "checked_at_utc": datetime.now(timezone.utc).isoformat(),
              "scope": "resolved release runtime Maven coordinates"}
    try:
        rows = inventory(args.inventory)
        report.update(coordinates=len(rows), findings=scan(rows), complete=True)
        status = 1 if report["findings"] else 0
    except (OSError, ValueError, TypeError, AttributeError, KeyError):
        report.update(complete=False, error="Dependency advisory coverage cannot be verified.")
        status = 2
    args.report.parent.mkdir(parents=True, exist_ok=True)
    args.report.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))
    return status


if __name__ == "__main__":
    sys.exit(main())
