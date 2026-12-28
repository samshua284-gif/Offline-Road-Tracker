"""1.80.0: user can add/edit/delete map names and locally rename/hide built-ins."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DB = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class UserPlaceNameManagerTest(unittest.TestCase):
    def test_long_press_add_edit_hide_restore_ui(self):
        for text in ("إضافة اسم هنا", "تعديل الاسم الأصلي", "إخفاء الأصلي فقط",
                     "استعادة الأصلي", "إدارة أسماء الخريطة", "أقرب اسم أصلي"):
            self.assertIn(text, MAIN)
        self.assertIn("addOnMapLongClickListener", MAIN)
        self.assertIn("nearestPlace(", MAIN)
    def test_persistence_offline(self):
        self.assertIn('getString("overrides"', MAIN)
        self.assertIn('putString("overrides"', MAIN)
        self.assertIn("persistNameOverrides", MAIN)
        self.assertIn("persistSavedPlaces", MAIN)
    def test_labels_user_first_override_local(self):
        self.assertIn("UserMapName", DB); self.assertIn("UserNameOverride", DB)
        self.assertIn('"user:place" -> -1', DB)
        self.assertIn("o.hidden -> null", DB)
        self.assertIn("source rows stay intact", DB)
        self.assertIn("userNames = savedPlaces.map", MAIN)
        self.assertIn("overrides = nameOverrides", MAIN)
        self.assertIn('.put("text-allow-overlap", false)', MAIN)
    def test_search_includes_user_and_applies_overrides(self):
        self.assertIn("userMatches", MAIN); self.assertIn("overrideMatches", MAIN)
        self.assertIn("effectiveBuiltIn", MAIN)
    def test_delete_beside_hide_and_clear_labels(self):
        for text in ("اسم أضفته أنت", "حذف اسمي", "تعديل اسمي",
                     "إخفاء الأصلي لا يحذف اسمك", "حذف الإخفاء",
                     "حذف التعديل", "overridePendingDelete",
                     "savedPlacePendingDelete = userPlace"):
            self.assertIn(text, MAIN)
    def test_version(self):
        self.assertIn("versionCode = 101", GRADLE)
        self.assertIn('versionName = "1.100.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.100.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
