import json
from pathlib import Path
import tempfile
import unittest
from scripts.scan_runtime_dependencies import inventory, scan


class DependencyScannerTests(unittest.TestCase):
    def test_reports_exact_module_coordinate_and_advisory(self):
        coords = {("test:one", "1.0"): {":app"}, ("test:two", "2"): {":provider-companion"}}
        def fixture(queries):
            self.assertEqual(queries[0], {"version": "1.0", "package": {"ecosystem": "Maven", "name": "test:one"}})
            return {"results": [{"vulns": [{"id": "TEST-ONLY-1"}]}, {}]}
        self.assertEqual(scan(coords, fixture), [{"package": "test:one", "version": "1.0",
            "modules": [":app"], "advisories": ["TEST-ONLY-1"]}])

    def test_missing_invalid_or_paginated_response_never_passes(self):
        for response in ({}, {"results": []}, {"results": [{"next_page_token": "not-complete"}]},
                         {"results": [{"vulns": "wrong"}]}):
            with self.assertRaises(ValueError):
                scan({("test:a", "1"): {":app"}}, lambda _: response)

    def test_inventory_deduplicates_across_modules(self):
        with tempfile.TemporaryDirectory() as root:
            path = Path(root) / "runtime.json"
            row = {"group": "example", "artifact": "example", "version": "1.2"}
            path.write_text(json.dumps({"schema": 1, "modules": {":app": [row], ":provider-companion": [row]}}))
            self.assertEqual(inventory(path), {("example:example", "1.2"): {":app", ":provider-companion"}})
