import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()

class CompletePackProgressPositionTest(unittest.TestCase):
    def test_counter_directly_above_complete_pack_button(self):
        progress = MAIN.index("val visibleDownloadWorkInfos")
        button = MAIN.index('"تنزيل عُمان كاملة • الطبقات الأربع')
        clear = MAIN.index('"مناطق واضحة كالحارس"')
        self.assertLess(clear, progress)
        self.assertLess(progress, button)
        # Nothing but the button opening between counter block end and label.
        between = MAIN[progress:button]
        self.assertNotIn("مناطق واضحة", between)
        self.assertNotIn("المناطق المحفوظة", between)
        self.assertIn('"country" -> "عُمان كاملة"', MAIN)
        self.assertIn("MB$speedText", MAIN)

    def test_unnecessary_technical_details_shortened(self):
        for gone in ["SHA-256", "حزم الخرائط الرسمية المنشورة",
                     "لا توجد تنزيلات قيد التشغيل حالياً",
                     "تاريخ إصدار البيانات"]:
            self.assertNotIn(gone, MAIN)
        self.assertIn("حجم الحزمة:", MAIN)
        self.assertIn("الطبقات المحلية المثبتة فعلياً", MAIN)

    def test_version_bumped(self):
        gradle = (ROOT / "app/build.gradle.kts").read_text()
        self.assertIn('versionName = "1.36.0"', gradle)
        self.assertIn("versionCode = 37", gradle)

if __name__ == "__main__":
    unittest.main()
