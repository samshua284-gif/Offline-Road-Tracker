import collections, json, pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
DATA = json.loads((ROOT / "app/src/main/assets/oman-missing-roads.geojson").read_text(encoding="utf-8"))

class MissingMainSecondaryRoads(unittest.TestCase):
    def test_version_and_style_cache_invalidated(self):
        self.assertIn("versionCode = 216", GRADLE)
        self.assertIn('versionName = "1.215.0"', GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 224", BASE)

    def test_real_documented_segments_only(self):
        features = DATA["features"]
        self.assertEqual(734, len(features))
        self.assertEqual(734, len({f["properties"]["id"] for f in features}))
        counts = collections.Counter(f["properties"]["highway"] for f in features)
        self.assertEqual({
            "motorway": 9, "motorway_link": 27,
            "trunk": 87, "trunk_link": 91,
            "primary": 142, "primary_link": 31,
            "secondary": 139, "secondary_link": 4,
            "tertiary": 189, "tertiary_link": 15,
        }, dict(counts))
        named = sum(bool(f["properties"].get("name") or f["properties"].get("name_ar")
                         or f["properties"].get("name_en")) for f in features)
        self.assertEqual(399, named)
        for feature in features:
            self.assertEqual("LineString", feature["geometry"]["type"])
            self.assertGreaterEqual(len(feature["geometry"]["coordinates"]), 2)
            for lon, lat in feature["geometry"]["coordinates"]:
                self.assertTrue(51.8 <= lon <= 60.1)
                self.assertTrue(16.4 <= lat <= 26.6)

    def test_drawn_and_named_offline_all_layers(self):
        self.assertIn('assets.open("oman-missing-roads.geojson")', BASE)
        self.assertIn('"oman-missing-road-lines"', BASE)
        self.assertIn('"oman-missing-road-names"', BASE)
        self.assertIn('"© OpenStreetMap contributors"', BASE)
        self.assertIn('expr("get", "name_ar")', BASE)
        self.assertIn("Geofabrik GCC extract", BASE)
        self.assertIn("deduplicated by OSM way ID", BASE)

if __name__ == "__main__":
    unittest.main()
