"""1.126.0: smaller name-manager boxes, per-name font size and colour."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
BACKUP = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class WrittenNameSizeColorTest(unittest.TestCase):
    def manager(self):
        start = MAIN.index('title = { Text("إدارة أسماء الخريطة") }')
        end = MAIN.index('savedPlacePendingDelete?.let', start)
        return MAIN[start:end]
    def test_defaults_unchanged(self):
        self.assertIn("val textSizeSp: Float = 14f", MAIN)
        self.assertIn('val colorHex: String = "#4A148C"', MAIN)
        self.assertIn("WRITTEN_NAME_SIZES = listOf(14f, 18f, 22f, 28f)", MAIN)
    def test_controls_in_manager(self):
        seg = self.manager()
        for text in ("حجم الخط:", "لون الاسم:", "setSavedPlaceStyle(place, size, place.colorHex)",
                     "setSavedPlaceStyle(place, place.textSizeSp, hex)",
                     "fontSize = place.textSizeSp.sp", "CircleShape"):
            self.assertIn(text, seg)
    def test_smaller_boxes_buttons_never_wrap(self):
        seg = self.manager()
        self.assertIn("padding(horizontal = 6.dp, vertical = 4.dp)", seg)
        self.assertGreaterEqual(seg.count("heightIn(min = 30.dp)"), 10)
        self.assertGreaterEqual(seg.count("maxLines = 1"), 6)
        for text in ("عرض على الخريطة", "الاتجاه إلى هنا", "تعديل الاسم",
                     "إخفاء اسمي", "نسخ الإحداثيات", "حذف اسمي"):
            self.assertIn(text, seg)
    def test_map_draws_size_and_colour_no_halo(self):
        self.assertIn('addNumberProperty("textSize", place.textSizeSp)', MAIN)
        self.assertIn('addStringProperty("color", place.colorHex)', MAIN)
        self.assertIn('textSize(Expression.get("textSize"))', MAIN)
        self.assertIn("textHaloWidth(0f)", MAIN)
        self.assertIn("it.textSizeSp + \"|\" + it.colorHex", MAIN)
    def test_persisted_and_backed_up(self):
        self.assertIn('put("textSizeSp", place.textSizeSp.toDouble())', MAIN)
        self.assertIn('put("colorHex", place.colorHex)', MAIN)
        self.assertIn('.put("textSizeSp", writtenNameSize(item))', BACKUP)
        self.assertIn('.put("colorHex", writtenNameColor(item))', BACKUP)
        self.assertIn('doubleValue(item, "textSizeSp", 14.0)', BACKUP)
    def test_version(self):
        self.assertIn("versionCode = 127", GRADLE)
        self.assertIn('versionName = "1.126.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.126.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
