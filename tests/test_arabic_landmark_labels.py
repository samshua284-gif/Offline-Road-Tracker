"""1.73.0: Arabic landmark labels first, English kept if untranslated."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class ArabicLandmarkLabelsTest(unittest.TestCase):
    def test_arabic_source_wins(self):
        self.assertIn("arabicLabelExpression", KT)
        self.assertIn('coalesce(get(field), "")', KT)
    def test_common_terms_and_known_places_translate_offline(self):
        for text in ('"izki" to "إزكي"', '"ruined fortress" to "حصن متهدم"',
                     '"fortress" to "حصن"', '"mosque" to "مسجد"',
                     '"school" to "مدرسة"', '"hospital" to "مستشفى"'):
            self.assertIn(text, KT)
        self.assertIn('"index-of"', KT)
        self.assertIn('"slice"', KT)
        self.assertIn('"downcase"', KT)
    def test_english_kept_when_no_translation(self):
        self.assertIn("No translation exists: keep the English source name", KT)
        self.assertIn("translated.put(base())", KT)
    def test_exact_repeats_deduped_no_overlap(self):
        self.assertIn("in namedPointLayers -> 30", KT)
        self.assertIn('.put("text-allow-overlap", false)', KT)
        self.assertIn('.put("text-ignore-placement", false)', KT)
    def test_version(self):
        self.assertIn("versionCode = 163", GRADLE)
        self.assertIn('versionName = "1.162.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.162.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
