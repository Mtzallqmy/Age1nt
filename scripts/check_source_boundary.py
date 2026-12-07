#!/usr/bin/env python3
"""Verify the integrated app and legacy companion boundaries after the source-only Gradle tasks."""
from pathlib import Path
import sys
from xml.etree import ElementTree

manifest = Path("app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml")
ns = "{http://schemas.android.com/apk/res/android}"
allowed = {
    "android.permission.INTERNET",
    "android.permission.RECORD_AUDIO",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
    "dev.maagent.qa.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
root = ElementTree.parse(manifest).getroot()
assert root.get("package") == "dev.maagent.qa", "Expected an isolated internal QA application ID"
assert root.find("uses-sdk").get(ns + "minSdkVersion") == "26", "Android 8 main-app base expected"
permissions = {
    child.attrib.get(ns + "name", "")
    for child in root
    if child.tag.startswith("uses-permission")
}
unexpected = permissions - allowed
if unexpected:
    sys.exit(f"Unexpected app permissions: {sorted(unexpected)}")
required = {
    "android.permission.INTERNET",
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
activities = {a.get(ns + "name"): a.get(ns + "exported") for a in app.findall("activity")}
assert activities == {"dev.maagent.ui.MainActivity": "true", "dev.maagent.provider.ProviderActivity": "false"}
known_services = {
    "androidx.room.MultiInstanceInvalidationService",
    "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery",
}
captures = []
for service in app.findall("service"):
    name = service.get(ns + "name", "")
    if name == "dev.maagent.phone.NavigationObserver":
        assert service.get(ns + "exported") == "true"
        assert service.get(ns + "permission") == "android.permission.BIND_ACCESSIBILITY_SERVICE"
        assert service.find("meta-data").get(ns + "resource") == "@xml/navigation_observer"
        continue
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
companion_manifest = Path("provider-companion/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml")
companion = ElementTree.parse(companion_manifest).getroot()
assert companion.get("package") == "dev.maagent.provider.qa"
assert companion.find("uses-sdk").get(ns + "minSdkVersion") == "26", "Android 8 companion base expected"
assert {x.get(ns + "name") for x in companion if x.tag.startswith("uses-permission")} == {
    "android.permission.INTERNET",
}, "Unexpected companion permissions"
provider = companion.find("application")
assert provider is not None and provider.get(ns + "allowBackup") == "false"
assert provider.get(ns + "usesCleartextTraffic") == "false"
assert provider.get(ns + "sharedUserId") is None and companion.get(ns + "sharedUserId") is None
assert not any(provider.findall(kind) for kind in ("service", "receiver", "provider")), "Unexpected companion IPC"
assert {activity.get(ns + "name") for activity in provider.findall("activity")} == {
    "dev.maagent.provider.ProviderActivity",
}
assert {a.get(ns + "name") for a in provider.findall("./activity/intent-filter/action")} == {
    "android.intent.action.MAIN",
}
if "--fresh-ci" in sys.argv and any(
    path.is_file() and path.suffix in {".apk", ".aab"}
    for root_dir in ("app/build", "provider-companion/build") for path in Path(root_dir).rglob("*")
):
    sys.exit("Unexpected installation package in source-only CI")
print("Source-only manifest boundaries passed: integrated private provider activity and optional legacy client")
