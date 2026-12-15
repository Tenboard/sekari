import hashlib
import json
import tempfile
import unittest
from datetime import date
from pathlib import Path

from metadata import generate


class ReleaseMetadataTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.work = Path(temp.name)
        self.notes = self.work / "releases"
        self.notes.mkdir()
        self.apk = self.work / "sekari.apk"
        self.apk.write_bytes(b"apk")
        self.fingerprint = "ab" * 32
        self.certificate = f"V2 Signer: certificate SHA-256 digest: {self.fingerprint}\n"
        self.write("certificate.txt", self.certificate)
        self.version("0.1.0", 1)

    def write(self, name, contents):
        (self.work / name).write_text(contents, encoding="utf-8")

    def version(self, name, code, app_id="io.github.sekari", extra=""):
        self.write(
            "badging.txt",
            f"package: name='{app_id}' versionCode='{code}' versionName='{name}'\n"
            f"minSdkVersion:'26'\ntargetSdkVersion:'37'\n{extra}",
        )
        self.write(f"releases/{name}.md", "- 서재에 등록\n\n- 보유 범위 확인\n")

    def build(self, tag="v0.1.0"):
        generate(tag, self.work, self.notes, self.fingerprint)
        return json.loads((self.work / "update.json").read_text(encoding="utf-8"))

    def assert_rejected(self, tag="v0.1.0", error=ValueError):
        with self.assertRaises(error):
            generate(tag, self.work, self.notes, self.fingerprint)
        self.assertFalse((self.work / "update.json").exists())

    def test_first_release_uses_apk_and_markdown(self):
        self.fingerprint = ":".join(["AB"] * 32)
        payload = b"\x00" * (1024 * 1024) + b"\xff"
        self.apk.write_bytes(payload)
        result = self.build()
        date.fromisoformat(result.pop("releaseDate"))
        self.assertEqual(
            result,
            {
                "versionCode": 1,
                "versionName": "0.1.0",
                "minSdk": 26,
                "changes": ["서재에 등록", "보유 범위 확인"],
                "apkSizeBytes": len(payload),
                "apkSha256": hashlib.sha256(payload).hexdigest(),
            },
        )

    def test_prerelease_uses_its_own_notes_and_a_higher_code(self):
        self.write("previous.json", '{"versionCode": 1}')
        self.version("0.2.0-beta.1", 2)
        self.write("releases/0.2.0-beta.1.md", "- 미리 보기\n")
        payload = self.apk.read_bytes()
        result = self.build("v0.2.0-beta.1")
        self.assertEqual(result["versionName"], "0.2.0-beta.1")
        self.assertEqual(result["changes"], ["미리 보기"])
        self.assertEqual(result["apkSizeBytes"], len(payload))
        self.assertEqual(result["apkSha256"], hashlib.sha256(payload).hexdigest())

    def test_rejects_missing_apk(self):
        self.apk.unlink()
        self.assert_rejected(error=FileNotFoundError)

    def test_rejects_empty_apk(self):
        self.apk.write_bytes(b"")
        self.assert_rejected()

    def test_rejects_equal_or_lower_code_and_invalid_previous_metadata(self):
        for previous in ('{"versionCode": 1}', '{"versionCode": 2}', '{}', '{"versionCode": false}', 'bad'):
            with self.subTest(previous=previous):
                self.write("previous.json", previous)
                self.assert_rejected()

    def test_rejects_missing_wrong_or_multiple_certificates(self):
        for cert in ("", self.certificate.replace("ab", "cd"), self.certificate * 2):
            with self.subTest(cert=cert):
                self.write("certificate.txt", cert)
                self.assert_rejected()

    def test_rejects_missing_fingerprint_setting(self):
        self.fingerprint = ""
        self.assert_rejected()

    def test_rejects_other_app_debuggable_and_missing_metadata(self):
        self.version("0.1.0", 1, app_id="io.github.other")
        self.assert_rejected()
        self.version("0.1.0", 1, extra="application-debuggable\n")
        self.assert_rejected()
        self.write("badging.txt", "")
        self.assert_rejected()

    def test_rejects_incorrect_or_malformed_tags(self):
        self.assert_rejected("v0.2.0")
        self.version("preview", 2)
        self.assert_rejected("vpreview")

    def test_rejects_missing_empty_or_malformed_notes(self):
        (self.notes / "0.1.0.md").unlink()
        self.assert_rejected(error=FileNotFoundError)
        for notes in ("", "- ", "- 정상 항목\n잘못된 항목"):
            with self.subTest(notes=notes):
                self.write("releases/0.1.0.md", notes)
                self.assert_rejected()
