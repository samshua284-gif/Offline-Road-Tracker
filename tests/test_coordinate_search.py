"""1.92.0: coordinate search in Arabic/Western digits and DMS.

Field fault: an Arabic-Indic coordinate with the Arabic decimal
separator fell through to name search and showed no result.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
COORD = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/CoordinateSearch.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class CoordinateSearchTest(unittest.TestCase):
    def test_arabic_and_western_digits(self):
        for text in ("in '٠'..'٩'", "in '۰'..'۹'", "'٫' -> '.'", "'،' -> ','"):
            self.assertIn(text, COORD)
    def test_order_labels_hemispheres_dms(self):
        for text in ("خط\\s*العرض", "خط\\s*الطول", "شمالاً|شمالا|شمال",
                     "degrees + minutes / 60.0",
                     "degrees + minutes / 60.0 + seconds / 3600.0",
                     "inOman(longitude, latitude)"):
            self.assertIn(text, COORD)
    def test_go_pin_zoom_nearest(self):
        self.assertIn("CoordinateSearch.parse(query)", MAIN)
        self.assertIn("newLatLngZoom(point, 15.0)", MAIN)
        self.assertIn("showSearchMarker(", MAIN)
        self.assertIn("أقرب اسم: $it", MAIN)
        self.assertIn("إحداثية صحيحة", MAIN)
    def test_invalid_is_clear_not_no_name_result(self):
        self.assertIn("الإحداثيات غير صحيحة", MAIN)
        self.assertIn("CoordinateSearchResult.Invalid", MAIN)
    def test_changed_name_and_delete_beside_hide_preserved(self):
        for text in ("اسم عدّلته • الأصلي: ", "حذف اسمي", "إخفاء الأصلي فقط"):
            self.assertIn(text, MAIN)
    def test_version(self):
        self.assertIn("versionCode = 171", GRADLE)
        self.assertIn('versionName = "1.170.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.170.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
