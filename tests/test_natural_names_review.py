import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
DB=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt').read_text()
SCRIPT=(ROOT/'scripts/build_oman_geonames_dataset.py').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class NaturalNamesReview(unittest.TestCase):
 def test_version_and_seed_reimport(self):
  self.assertIn('versionCode = 176',GRADLE);self.assertIn('versionName = "1.175.0"',GRADLE)
  self.assertIn('Text("الإصدار 1.175.0")',MAIN);self.assertIn('PLACES_SEED_VERSION = 125',MAIN)
 def test_wadis_shaab_plateaus_mountains_codes(self):
  for code in ('"WAD"','"WADB"','"WADJ"','"VAL"','"GRGE"','"CNYN"','"PLAT"','"PLATX"','"MT"','"MTS"','"PK"','"PKS"','"RDGE"'):
   self.assertIn(code,SCRIPT)
 def test_arabic_first_english_fallback_dedupe_zoom(self):
  self.assertIn('Arabic-script alternate',SCRIPT)
  self.assertIn('name_ar',SCRIPT)
  self.assertIn('seen_names',SCRIPT)
  self.assertIn('row.category.startsWith("mountain:") -> Triple(9',DB)
  self.assertIn('row.category.startsWith("valley:") -> Triple(10',DB)
  self.assertIn('row.category.startsWith("relief:") -> Triple(10',DB)
  self.assertIn('row.category.startsWith("waterway:") -> Triple(10',DB)
  self.assertIn('allow-overlap=false',DB)
if __name__=='__main__':unittest.main()
