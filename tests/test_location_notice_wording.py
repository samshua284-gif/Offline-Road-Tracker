import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class LocationNoticeWording(unittest.TestCase):
    def test_notice_without_first_attempt(self):
        self.assertIn('notifyLocation("جارٍ تحديد موقعك...")',MAIN)
        self.assertNotIn("من أول محاولة",MAIN)
    def test_version(self):
        self.assertIn("versionCode = 213",GRADLE)
        self.assertIn('versionName = "1.212.0"',GRADLE)
        self.assertIn("الإصدار 1.212.0",MAIN)
if __name__=="__main__": unittest.main()
