"""1.105.0: delete notice/undo auto-dismiss after exactly 5 seconds."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class DeleteNoticeFiveSecondsTest(unittest.TestCase):
    def test_exactly_five_seconds_with_generation_guard(self):
        self.assertIn("LaunchedEffect(lastDeletedSavedPlace, lastDeletedGeneration)", MAIN)
        self.assertIn("delay(5000)", MAIN)
        self.assertIn("lastDeletedGeneration == generation", MAIN)
        self.assertIn("lastDeletedGeneration++", MAIN)
    def test_clears_on_search_and_name_actions(self):
        self.assertIn("LaunchedEffect(searchText, savedPlaceFilter)", MAIN)
        self.assertGreaterEqual(MAIN.count("lastDeletedSavedPlace = null"), 5)
    def test_undo_still_inside_window(self):
        self.assertGreaterEqual(MAIN.count("تراجع عن الحذف"), 2)
        self.assertIn("persistSavedPlaces(savedPlaces + restored)", MAIN)
    def test_preserved(self):
        for text in ("الاتجاه إلى هنا", "دون صوت عند بدء رسم الطريق", "وادي"):
            self.assertIn(text, MAIN)
    def test_version(self):
        self.assertIn("versionCode = 111", GRADLE)
        self.assertIn('versionName = "1.110.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.110.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
