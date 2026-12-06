#!/usr/bin/env python3
"""Verify the current offline app boundary after the source-only Gradle tasks."""
from pathlib import Path
import sys
from xml.etree import ElementTree

manifest = Path("app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml")
ns = "{http://schemas.android.com/apk/res/android}"
allowed = {
    "android.permission.RECORD_AUDIO",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
    "dev.maagent.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
root = ElementTree.parse(manifest).getroot()
permissions = {
    child.attrib.get(ns + "name", "")
    for child in root
    if child.tag.startswith("uses-permission")
}
unexpected = permissions - allowed
if unexpected:
    sys.exit(f"Unexpected app permissions: {sorted(unexpected)}")
required = {
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
}
assert required <= permissions, "Missing user-visible reminder or projection permissions"
app = root.find("application")
assert app is not None
for name, expected in (("allowBackup", "false"), ("usesCleartextTraffic", "false")):
    assert app.get(ns + name) == expected, name
known_services = {
    "com.google.mlkit.common.internal.MlKitComponentDiscoveryService",
    "androidx.room.MultiInstanceInvalidationService",
    "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery",
    "com.google.android.datatransport.runtime.scheduling.jobscheduling.JobInfoSchedulerService",
}
captures = []
for service in app.findall("service"):
    name = service.get(ns + "name", "")
    assert service.get(ns + "exported") == "false", "Unexpected exported service"
    if name == "dev.maagent.capture.FrameCaptureService":
        assert service.get(ns + "foregroundServiceType") == "mediaProjection"
        assert service.get(ns + "stopWithTask") == "true"
        captures.append(service)
    else:
        assert name in known_services, "Unexpected background service"
assert len(captures) == 1, "Expected one private consent-only capture service"
reminder = [a for a in app.findall("receiver") if a.get(ns + "name") == "dev.maagent.schedule.ReminderReceiver"]
assert len(reminder) == 1 and reminder[0].get(ns + "exported") == "false", "Reminder receiver must be private"
assert {a.get(ns + "name") for a in reminder[0].findall("./intent-filter/action")} == {
    "android.intent.action.BOOT_COMPLETED",
}, "Unexpected restoration broadcast"
if "--fresh-ci" in sys.argv and any(
    path.is_file() and path.suffix in {".apk", ".aab"}
    for path in Path("app/build").rglob("*")
):
    sys.exit("Unexpected installation package in source-only CI")
print("Source-only manifest boundary passed")
