"""1.14.0: real Oman names from several sources, deduped, all layers;
hybrid and satellite distinguished."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
DB = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GEO = (ROOT/"scripts/build_oman_geonames_dataset.py").read_text(encoding="utf-8")
PLACES = (ROOT/"scripts/build_oman_places_dataset.py").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class NamesAllLayersTest(unittest.TestCase):
    def test_version_and_seed(self):
        self.assertIn("versionCode = 122", GRADLE)
        self.assertIn('versionName = "1.121.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.121.0")', MAIN)
        self.assertIn("PLACES_SEED_VERSION = 124", MAIN)
    def test_sources_cover_wadi_shaab_mountain_road_street(self):
        for code in ('"WAD"', '"GRGE"', '"VAL"', '"MT"', '"RDGE"', '"PASS"'):
            self.assertIn(code, GEO)
        self.assertIn('"hot-osm-oman-roads", "hotosm_omn_roads", "highway", "road"', PLACES)
        self.assertIn('"hot-osm-oman-waterways"', PLACES)
    def test_deduped_and_verbatim(self):
        self.assertIn("seen_names", GEO); self.assertIn("seen_names", PLACES)
        self.assertIn("vectorWaterwayKeys", DB)
        self.assertIn('put("get").put("name")', KT)  # name_ar, name, name_en verbatim
    def test_labels_on_all_layers(self):
        for fam in ("mountain:", "valley:", "relief:", "waterway:", "place:"):
            self.assertIn(fam, DB)
        self.assertIn("listOf(4, 5, 6, 7, 8, 9, 10, 11, 12)", MAIN)
    def test_satellite_pure_hybrid_geometry(self):
        self.assertIn('installed.layerType == "satellite"', KT)
        self.assertIn('layer.optString("type") != "symbol"', KT)
        self.assertIn('if (installed.layerType == "hybrid") 0.94 else 1.0', KT)
        self.assertIn("ownSourceLayers", KT)  # never draw a layer twice
    def test_place_label_layer_valid_and_always_drawn(self):
        # Zoom interpolate nested inside "+" invalidates the symbol layer.
        self.assertNotIn('put("text-size", JSONArray().put("+")', MAIN)
        self.assertIn('put("text-size", JSONArray().put("interpolate")', MAIN)
        self.assertIn('put("text-allow-overlap", false)', MAIN)
        self.assertIn('put("text-ignore-placement", false)', MAIN)
if __name__ == "__main__":
    unittest.main()
