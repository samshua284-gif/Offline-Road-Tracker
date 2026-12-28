"""1.80.0: Adam-area villages Hilal could not find, plus the Adam
census locality audit (GeoNames CC-BY coordinates/spellings)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
DB = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class AdamAreaVillagesTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 125", GRADLE)
        self.assertIn('versionName = "1.124.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.124.0")', MAIN)
        self.assertIn("PLACES_SEED_VERSION = 124", MAIN)

    def test_hilal_villages_with_his_spellings(self):
        for name in ["المنائف الشمالي", "المنائف الشمالية",
                     "المنائف الجنوبي", "المنائف الجنوبية",
                     "الوديم", "الحبي"]:
            self.assertIn(name, DB)
        for source_id in ["11835138", "11845231", "286002", "289242"]:
            self.assertIn(f'"geonames-oman", "{source_id}"', DB)

    def test_adam_census_audit_added(self):
        for name in ["أبو طوينة", "الحديثة", "الحويجر", "الخر",
                     "العشيش", "الراكي", "الصامتي", "قطينة", "روبان",
                     "طوي العود", "القري الجنوبية", "القري الشمالية",
                     "القاعة الشمالية", "القاعة الجنوبية",
                     "الغبيطة الشمالية", "الغبيطة الجنوبية"]:
            self.assertIn(name, DB)

    def test_dedupe_no_redownload(self):
        self.assertIn("name_source = ? AND source_id = ?", DB)
        self.assertIn("latitude BETWEEN", DB)
        self.assertIn("ensureSupplementalPlaces", MAIN)


if __name__ == "__main__":
    unittest.main()
