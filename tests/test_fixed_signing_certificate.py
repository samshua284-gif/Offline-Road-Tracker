import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
MAIN = (
    ROOT
    / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt"
).read_text(encoding="utf-8")
SCRIPT = (ROOT / "scripts/sign_fixed_certificate.sh").read_text(encoding="utf-8")
GITIGNORE = (ROOT / ".gitignore").read_text(encoding="utf-8")


class FixedSigningCertificateTest(unittest.TestCase):
    def test_version_and_android6_preserved(self):
        self.assertIn("versionCode = 125", GRADLE)
        self.assertIn('versionName = "1.124.0"', GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn('Text("الإصدار 1.124.0")', MAIN)

    def test_signing_script_uses_external_keystore_only(self):
        self.assertIn("offline-road-tracker-signing", SCRIPT)
        self.assertIn("OUTSIDE this repository", SCRIPT)
        self.assertIn("zipalign", SCRIPT)
        self.assertIn('"$ZIPALIGN" -c -p 4', SCRIPT)
        self.assertIn("--v1-signing-enabled true", SCRIPT)
        self.assertIn("--v2-signing-enabled true", SCRIPT)
        self.assertIn("--v3-signing-enabled true", SCRIPT)
        # No secret material may live in the repository.
        self.assertIn("*.jks", GITIGNORE)
        self.assertIn("*.keystore", GITIGNORE)
        for path in ROOT.rglob("*"):
            if path.is_file() and ".git" not in path.parts:
                self.assertNotIn(
                    path.suffix, {".jks", ".keystore"}, str(path)
                )

    def test_owner_setup_says_certificate_is_fixed(self):
        self.assertIn("شهادة التوقيع ثابتة من هذه النسخة", MAIN)
        self.assertIn("نسخ بصمة SHA-1", MAIN)
        self.assertNotIn("ثبّت شهادة التوقيع أولًا", MAIN)


if __name__ == "__main__":
    unittest.main()
