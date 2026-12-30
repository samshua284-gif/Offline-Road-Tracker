"""1.97.0: deleting a user name removes exactly that name; nearby/similar stay, undo restores."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class DeleteOneUserNameOnlyTest(unittest.TestCase):
    def test_legacy_duplicate_ids_made_unique_preserving_all(self):
        self.assertIn("private fun uniqueSavedPlaceIds", MAIN)
        self.assertIn("val unique = uniqueSavedPlaceIds(parsed)", MAIN)
        self.assertIn('if (item.has("id")) item.optLong("id") else 0L', MAIN)
        # migration persisted so ids stay stable
        self.assertIn("migrated", MAIN)
    def test_delete_exactly_selected_occurrence(self):
        self.assertIn("private fun <T> removeExactlyOne", MAIN)
        self.assertIn("persistSavedPlaces(removeExactlyOne(savedPlaces, place))", MAIN)
        self.assertNotIn("savedPlaces.filterNot { it.id == place.id }", MAIN)
    def test_confirm_shows_name_and_nearby_stay(self):
        self.assertIn("الأسماء القريبة أو المشابهة تبقى", MAIN)
        self.assertIn('place.name', MAIN[MAIN.index('title = { Text("حذف الاسم؟") }'):][:600])
    def test_undo_restores_deleted_name(self):
        self.assertIn("lastDeletedSavedPlace", MAIN)
        self.assertGreaterEqual(MAIN.count("تراجع عن الحذف"), 2)
        self.assertIn("persistSavedPlaces(savedPlaces + restored)", MAIN)
    def test_edit_and_override_delete_exactly_one(self):
        self.assertIn("val index = list.indexOf(editing)", MAIN)
        self.assertIn("removeExactlyOne(nameOverrides, o)", MAIN)
        self.assertIn("removeExactlyOne(savedDirections, direction)", MAIN)
    def test_routing_preserved(self):
        for text in ("الاتجاه إلى هنا", "اتجاهات محفوظة", "إيقاف مؤقت"):
            self.assertIn(text, MAIN)
    def test_version(self):
        self.assertIn("versionCode = 175", GRADLE)
        self.assertIn('versionName = "1.174.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.174.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
