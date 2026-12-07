"""Inspect the actual APK using Android build-tools and the independently expected certificate."""
import argparse
import hashlib
import json
import re
import subprocess
import zipfile
from pathlib import Path

from check_arm64_inputs import ELF_LIMIT, PAGE_16K, alignments


def verify(apk, build_tools, package, version, code, signer):
    def tool(command, *args):
        return subprocess.check_output([str(build_tools / command), *map(str, args)], text=True)

    if not re.fullmatch("[0-9a-f]{64}", signer):
        raise ValueError("Expected certificate SHA-256 must be 64 lowercase hex digits")
    badging = tool("aapt2", "dump", "badging", apk)
    header = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging, re.M)
    if not header or header.groups() != (package, str(code), version):
        raise ValueError("Unexpected package identity or version")
    if not re.search(r"^(?:minSdkVersion|sdkVersion):'26'$", badging, re.M):
        raise ValueError("Unexpected minimum SDK")
    if ("application-debuggable" in badging.splitlines()) != package.endswith(".qa"):
        raise ValueError("Unexpected debuggable setting")
    signatures = tool("apksigner", "verify", "--min-sdk-version", "26", "--verbose", "--print-certs", apk)
    observed = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([a-f0-9]{64})$", signatures, re.M)
    if observed != [signer]:
        raise ValueError("Unexpected signing certificate")
    tool("zipalign", "-c", "-P", "16", "4", apk)
    libraries = []
    with zipfile.ZipFile(apk) as archive:
        if len(archive.namelist()) != len(set(archive.namelist())):
            raise ValueError("Duplicate APK entries")
        for entry in archive.namelist():
            if not entry.startswith("lib/") or entry.endswith("/"):
                continue
            if not re.fullmatch(r"lib/arm64-v8a/[^/]+\.so", entry):
                raise ValueError("Unexpected APK native entry")
            with archive.open(entry) as stream:
                if min(alignments(stream.read(ELF_LIMIT))) < PAGE_16K:
                    raise ValueError("Unaligned ELF LOAD segment")
            libraries.append(entry)
    if not libraries:
        raise ValueError("Expected packaged ARM64 libraries")
    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return dict(package=package, version=version, version_code=code, certificate_sha256=signer,
                sha256=digest, bytes=apk.stat().st_size, arm64_libraries=sorted(libraries))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--build-tools", type=Path, required=True)
    parser.add_argument("--package", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--version-code", required=True, type=int)
    parser.add_argument("--certificate", required=True)
    args = parser.parse_args()
    print(json.dumps(verify(args.apk, args.build_tools, args.package, args.version,
                            args.version_code, args.certificate), indent=2))
