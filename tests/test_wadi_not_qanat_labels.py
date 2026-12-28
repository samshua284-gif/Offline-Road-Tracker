"""1.92.0: قنات removed map-wide; wadis labelled وادي + proper name."""
import csv
import io
import pathlib
import unittest
import zipfile

from scripts.build_oman_places_dataset import clean_builtin_name

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DB = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
PKG = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class WadiNotQanatLabelsTest(unittest.TestCase):
    def test_generic_qanat_dropped_compound_becomes_wadi(self):
        self.assertEqual(clean_builtin_name("قنات", "waterway:canal"), "")
        self.assertEqual(clean_builtin_name("قناة", "waterway:canal"), "")
        self.assertEqual(clean_builtin_name("Qanat", "waterway:canal"), "")
        self.assertEqual(
            clean_builtin_name("قنات بهلاء", "waterway:canal"), "وادي بهلاء")
        self.assertEqual(
            clean_builtin_name("عندام قنات", "waterway:canal"), "وادي عندام")
        self.assertEqual(
            clean_builtin_name("بهلاء", "waterway:river"), "وادي بهلاء")
        self.assertEqual(
            clean_builtin_name("وادي عندام", "waterway:river"), "وادي عندام")
        # A real falaj name is not renamed or deleted.
        self.assertEqual(
            clean_builtin_name("Falaj al Ayl", "waterway:canal"),
            "Falaj al Ayl")

    def test_examples_exist_in_trusted_offline_data(self):
        archive = zipfile.ZipFile(
            ROOT / "app/src/main/assets/oman-geonames-natural-features.zip")
        rows = list(csv.DictReader(
            io.StringIO(archive.read("places.tsv").decode("utf-8")),
            delimiter="\t"))
        arabic = {row["name_ar"] for row in rows}
        self.assertIn("وادي بهلاء", arabic)
        self.assertIn("وادي عندام", arabic)

    def test_vector_labels_cleaned_in_every_layer(self):
        self.assertIn("cleanBuiltInLabelExpression", PKG)
        self.assertIn('label.getString("sourceLayer") == "waterways"', PKG)
        self.assertIn("rawLabelContainsQanat()", PKG)
        self.assertIn('"river").put("wadi")', PKG)
        self.assertIn('"bahla" to "بهلاء"', PKG)
        self.assertIn('"andam" to "عندام"', PKG)
        # Saved style from an older app cannot redraw قنات first frame.
        self.assertIn("MAP_LABEL_RULES_VERSION = 190", PKG)
        self.assertIn('"mapLabelRulesVersion"', MAIN)

    def test_search_map_and_nearest_share_cleaner(self):
        self.assertIn("fun cleanBuiltInMapName", DB)
        self.assertIn("cleanBuiltInMapName(chosen, category)", DB)
        self.assertIn("if (display.isBlank()) continue", DB)
        self.assertIn('rawTokens.all { it in setOf("قنات", "قناه", "qanat") }', DB)
        self.assertIn("candidate.displayName.isNotBlank()", DB)
        self.assertIn("builtInOriginalDisplay(o)", MAIN)
        self.assertIn("line.displayName", MAIN)

    def test_user_names_never_cleaned(self):
        self.assertIn('nameSource == "user"', DB)
        self.assertIn('nameSource == "user-override"', DB)

    def test_version(self):
        self.assertIn("versionCode = 105", GRADLE)
        self.assertIn('versionName = "1.104.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.104.0")', MAIN)


if __name__ == "__main__":
    unittest.main()
