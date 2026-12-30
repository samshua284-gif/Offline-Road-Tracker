import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
BACKUP=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text()
class LastBackupDateTime(unittest.TestCase):
    def test_created_backup_carries_its_moment(self):
        self.assertIn("data class CreatedBackup",BACKUP)
        self.assertIn('.put("createdAt", createdAt)',BACKUP)
    def test_file_and_drive_moments_persist_separately(self):
        self.assertIn('"last_file_backup_at"',MAIN)
        self.assertIn('"last_drive_backup_at"',MAIN)
        self.assertIn("rememberLastBackup(true, createdAt)",MAIN)
        self.assertIn("rememberLastBackup(false, driveBackupAt)",MAIN)
    def test_drive_restore_records_backup_date(self):
        self.assertIn('rememberLastBackup(false, parsed.summary.createdAt)',MAIN)
    def test_display_has_date_and_time(self):
        self.assertIn('"yyyy-MM-dd HH:mm:ss"',MAIN)
        self.assertIn('lastBackupText("آخر نسخة ملف", lastFileBackupAt)',MAIN)
        self.assertIn('"آخر نسخة في Google Drive", lastDriveBackupAt',MAIN)
    def test_unknown_is_honest(self):
        self.assertIn("لا توجد نسخة محفوظة بعد",MAIN)
if __name__=="__main__": unittest.main()
