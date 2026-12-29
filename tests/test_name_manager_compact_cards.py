"""1.105.0: name-manager boxes are compact rectangles fitting their info."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class NameManagerCompactCardsTest(unittest.TestCase):
    def manager(self):
        start = MAIN.index('title = { Text("إدارة أسماء الخريطة") }')
        end = MAIN.index('savedPlacePendingDelete?.let', start)
        return MAIN[start:end]
    def test_cards_wrap_content_no_huge_box(self):
        seg = self.manager()
        self.assertEqual(seg.count("wrapContentHeight().heightIn(max = 248.dp)"), 2)
        self.assertIn("Compact rectangle fitting its info", seg)
        self.assertIn("Compact rectangle fitting name/coords/buttons", seg)
        self.assertIn("verticalArrangement = Arrangement.spacedBy(1.dp)", seg)
        self.assertIn("padding(horizontal = 6.dp, vertical = 4.dp)", seg)
    def test_compact_buttons_and_scroll_all_names(self):
        seg = self.manager()
        self.assertGreaterEqual(seg.count("heightIn(min = 30.dp)"), 10)
        self.assertIn("verticalScroll(rememberScrollState())", seg)
        self.assertIn("visiblePlaces.forEach", seg)
        self.assertIn("visibleOverrides.forEach", seg)
        for text in ("عرض على الخريطة", "الاتجاه إلى هنا", "تعديل الاسم",
                     "نسخ الإحداثيات", "حذف اسمي", "استعادة الأصلي"):
            self.assertIn(text, seg)
    def test_version(self):
        self.assertIn("versionCode = 136", GRADLE)
        self.assertIn('versionName = "1.135.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.135.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
