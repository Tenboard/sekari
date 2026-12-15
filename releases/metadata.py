"""Build update.json from a verified APK and the release's Markdown notes."""

import hashlib
import json
import os
import re
import sys
from datetime import datetime, timezone
from pathlib import Path


def verify_certificate(output: str, expected: str) -> None:
    fingerprints = re.findall(
        r"^.+ certificate SHA-256 digest: ([0-9a-fA-F]{64})[ \t]*$", output, re.MULTILINE
    )
    if len(fingerprints) != 1 or fingerprints[0].lower() != expected.strip().replace(":", "").lower():
        raise ValueError("Signing certificate does not match SEKARI_CERT_SHA256")


def apk_version(badging: str, tag: str) -> tuple[int, str, int]:
    package = re.search(
        r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", badging, re.MULTILINE
    )
    sdk = re.search(r"^(?:minSdkVersion|sdkVersion):'([0-9]+)'", badging, re.MULTILINE)
    if not package or not sdk or int(sdk[1]) < 1:
        raise ValueError("Missing or invalid APK metadata")
    app_id, code, version = package.groups()
    if app_id != "io.github.sekari" or "application-debuggable" in badging.splitlines():
        raise ValueError("Expected a non-debuggable io.github.sekari APK")
    if not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?", tag):
        raise ValueError("Expected a version tag such as v0.1.0 or v0.2.0-beta.1")
    if tag != f"v{version}":
        raise ValueError(f"Tag {tag} does not match APK versionName {version}")
    return int(code), version, int(sdk[1])


def previous_code(path: Path) -> int:
    if not path.exists():
        return 0
    previous = json.loads(path.read_text(encoding="utf-8"))
    code = previous.get("versionCode") if isinstance(previous, dict) else None
    if type(code) is not int or code <= 0:
        raise ValueError("Invalid versionCode in previous update.json")
    return code


def read_changes(path: Path) -> list[str]:
    lines = [line.strip() for line in path.read_text(encoding="utf-8").splitlines() if line.strip()]
    if not lines or any(not line.startswith("- ") for line in lines):
        raise ValueError(f"{path} must contain a Markdown list with one change per line")
    return [line[2:].strip() for line in lines]


def apk_integrity(path: Path) -> tuple[int, str]:
    size = 0
    digest = hashlib.sha256()
    with path.open("rb") as apk:
        while chunk := apk.read(1024 * 1024):
            size += len(chunk)
            digest.update(chunk)
    if size == 0:
        raise ValueError(f"{path} is empty")
    return size, digest.hexdigest()


def generate(tag: str, work: Path, notes: Path, fingerprint: str) -> None:
    verify_certificate((work / "certificate.txt").read_text(encoding="utf-8"), fingerprint)
    code, version, sdk = apk_version((work / "badging.txt").read_text(encoding="utf-8"), tag)
    if code <= previous_code(work / "previous.json"):
        raise ValueError("APK versionCode must be higher than the previous release")

    apk_size, apk_sha256 = apk_integrity(work / "sekari.apk")
    manifest = {
        "versionCode": code,
        "versionName": version,
        "minSdk": sdk,
        "releaseDate": datetime.now(timezone.utc).date().isoformat(),
        "changes": read_changes(notes / f"{version}.md"),
        "apkSizeBytes": apk_size,
        "apkSha256": apk_sha256,
    }
    (work / "update.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n"
    )


if __name__ == "__main__":
    generate(sys.argv[1], Path(sys.argv[2]), Path(__file__).parent, os.environ["SEKARI_CERT_SHA256"])
