"""1.92.0: pressing a wadi segment/end shows its original branch.

Hilal: a wadi is a large course; pressing one of its ends shows its
original branch in the name. قنات stays deleted map-wide and the
name shown is وادي + proper name (وادي بهلاء، وادي عندام).
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DB = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class WadiOriginalBranchPressTest(unittest.TestCase):
    def test_plain_tap_on_wadi_and_long_press_anywhere(self):
        self.assertIn("fun handleMapPress(coordinate: LatLng, onlyWadi: Boolean)", MAIN)
        self.assertIn("map.addOnMapClickListener", MAIN)
        self.assertIn("handleMapPress(coordinate, onlyWadi = true)", MAIN)
        self.assertIn("map.addOnMapLongClickListener", MAIN)
        self.assertIn("handleMapPress(coordinate, onlyWadi = false)", MAIN)
        # A plain tap away from any exact name does not open the card;
        # tapping an original or written label opens its own card.
        self.assertIn('if (onlyWadi && lineLabel?.sourceLayer != "waterways" &&', MAIN)
        self.assertIn("pointSelection == null", MAIN)

    def test_connected_geometry_finds_original_branch(self):
        self.assertIn('"offline-waterway-lines"', MAIN)
        self.assertIn("queryRenderedFeatures(wide", MAIN)
        self.assertIn("org.maplibre.geojson.LineString", MAIN)
        self.assertIn("org.maplibre.geojson.MultiLineString", MAIN)
        # Shared ends join segments into one course; the longest
        # named connected course is the original branch.
        self.assertIn("val seen = mutableSetOf(tappedIndex)", MAIN)
        self.assertIn(".groupBy { it.displayName }", MAIN)
        self.assertIn("entry.value.sumOf { it.length }", MAIN)
        self.assertIn("val branchName: String", MAIN)

    def test_card_names_original_branch(self):
        self.assertIn('"المجرى الأصلي: " + line.branchName', MAIN)
        self.assertIn('"هذا الطرف فرع من المجرى الأصلي: "', MAIN)

    def test_fallback_is_documented_wadi_only(self):
        self.assertIn("fun nearestWadiName", DB)
        self.assertIn("isWadiCategory(category)", DB)
        self.assertIn("cleanBuiltInMapName(it, category)", DB)
        self.assertIn("offlinePlaceDatabase.nearestWadiName(", MAIN)
        # Bounded fallback: no far wadi claimed as the origin.
        self.assertIn("(latitude - 0.03)", DB)

    def test_qanat_stays_deleted_wadi_name_kept(self):
        self.assertIn("fun cleanBuiltInMapName", DB)
        self.assertIn('listOf("قنات", "قناة", "qanat")', DB)
        self.assertIn('"وادي $name"', DB)

    def test_version(self):
        self.assertIn("versionCode = 167", GRADLE)
        self.assertIn('versionName = "1.166.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.166.0")', MAIN)


if __name__ == "__main__":
    unittest.main()
