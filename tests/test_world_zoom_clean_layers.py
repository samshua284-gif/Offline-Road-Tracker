"""1.52.0 field video: layer switching at world zoom.

Road/satellite Oman speckled or blank, hybrid milky rectangle,
terrain green rectangle. Now: clean world base with tinted Oman
shape at low zoom, imagery/relief fade in 4.5->6.5, mask above
raster+DEM+vector fills, geometry/place labels from zoom 6.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MGR = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class WorldZoomCleanTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 108", GRADLE)
        self.assertIn('versionName = "1.107.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.107.0")', MAIN)
    def test_oman_tint_and_imagery_fade(self):
        self.assertIn('"world-oman-tint"', MGR)
        self.assertIn('.put(4.5).put(0.95).put(6.5).put(0.0)', MGR)
        self.assertIn('.put(4.5).put(0.0).put(6.5)', MGR)  # raster + relief
        self.assertIn('0.0 to 0.0, 4.5 to 0.0, 6.5 to 1.25', MGR)
    def test_mask_above_all_imagery_and_relief(self):
        mask_at = MGR.index("Mask above ALL imagery and relief")
        self.assertGreater(mask_at, MGR.index('"offline-terrain-hillshade"'))
        self.assertGreater(mask_at, MGR.index('"offline-raster-layer"'))
        self.assertEqual(MGR.count("worldBaseLayers(aboveImagery = true)"), 1)
    def test_no_speckle_geometry_at_world_zoom(self):
        self.assertIn("val minZoom = maxOf(rawMinZoom as Double, 6.0)", MGR)
        self.assertIn('.put("minzoom", maxOf(bucket, 6).toDouble())', MAIN)
        for lid in ("offline-road-casing", "offline-waterway-lines"):
            self.assertIn(f'.put("id", "{lid}-$assetIndex").put("minzoom", 6.0)', MGR)
if __name__ == "__main__":
    unittest.main()
