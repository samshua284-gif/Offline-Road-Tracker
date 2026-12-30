"""1.73.0: a place name draws once (field screenshot: town name twice)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
DB = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class PlaceNameDedupeTest(unittest.TestCase):
    def test_vector_populated_labels_skipped_single_truth(self):
        self.assertIn('label.optString("sourceLayer") ==', KT)
        self.assertIn('"populated_places") continue', KT)
    def test_arabic_spelling_variants_fold_to_one_key(self):
        for text in (".replace('أ', 'ا')", ".replace('إ', 'ا')",
                     ".replace('ى', 'ي')", ".replace('ة', 'ه')",
                     '"ولايه "', '"محافظه "'):
            self.assertIn(text, DB)
    def test_every_source_spelling_claims_the_spot(self):
        self.assertIn("listOf(row.name, row.altName) + row.alternateNames", DB)
        self.assertIn("keptByName", DB)
    def test_arabic_first_english_kept_no_overlap(self):
        self.assertIn("arabicAlternate", DB)
        self.assertIn('.put("text-allow-overlap", false)', MAIN)
        self.assertIn('.put("text-ignore-placement", false)', MAIN)
    def test_version(self):
        self.assertIn("versionCode = 156", GRADLE)
        self.assertIn('versionName = "1.155.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.155.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
