import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DRIVE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/GoogleDriveBackupClient.kt").read_text(encoding="utf-8")
BACKUP = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class DriveConnectedEmailTest(unittest.TestCase):
    def test_version_and_android6(self):
        self.assertIn('versionName = "1.178.0"', GRADLE)
        self.assertIn("versionCode = 179", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn('Text("الإصدار 1.178.0")', MAIN)

    def test_email_from_drive_about_same_appdata_scope_only(self):
        self.assertIn("fun connectedAccountEmail", DRIVE)
        self.assertIn("drive/v3/about", DRIVE)
        self.assertIn("fields=user(emailAddress)", DRIVE)
        # Still exactly one OAuth scope: no email/profile scope added.
        self.assertEqual(DRIVE.count("https://www.googleapis.com/auth/"), 1)
        self.assertIn("https://www.googleapis.com/auth/drive.appdata", DRIVE)
        self.assertNotIn("userinfo.email", DRIVE)
        self.assertIn('"appDataFolder"', DRIVE)
        self.assertIn("spaces=appDataFolder", DRIVE)

    def test_email_only_after_success_and_failure_never_breaks_backup(self):
        self.assertIn("Only after the save/restore itself succeeded", MAIN)
        self.assertIn(".connectedAccountEmail(accessToken)", MAIN)
        self.assertIn("runCatching", DRIVE)
        self.assertIn("حساب Google متصل، ولم يُظهر Google البريد", MAIN)
        self.assertIn("الحساب المتصل:", MAIN)

    def test_display_only_persist_clear_change_not_in_backup(self):
        self.assertIn('"google_drive_connected_email"', MAIN)
        self.assertIn("إخفاء البريد المتصل", MAIN)
        self.assertIn('.remove("google_drive_connected_email")', MAIN)
        self.assertIn("للعرض فقط", MAIN)
        self.assertIn("ولا يدخل ملف النسخة الاحتياطية", MAIN)
        # Never exported/restored as a setting.
        self.assertNotIn("google_drive_connected_email", BACKUP)
        # A different account on the next operation replaces the old line;
        # an unavailable address clears it instead of showing a stale one.
        self.assertIn("googleDriveConnectedEmail = connectedEmail", MAIN)
        self.assertIn("Do not keep showing a previous account", MAIN)

    def test_file_backup_and_offline_preserved(self):
        self.assertIn("تصدير ملف نسخة احتياطية دون حساب", MAIN)
        self.assertIn("حفظ نسخة في Google Drive", MAIN)
        self.assertIn("استعادة نسخة من Google Drive", MAIN)
        self.assertIn("اختياري تمامًا، والتطبيق يعمل دون إنترنت ودون حساب", MAIN)


if __name__ == "__main__":
    unittest.main()
