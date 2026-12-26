"""1.10.0: hybrid/satellite blurry, landmarks unclear (field screenshot)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
SAT = (ROOT/"scripts/build_oman_satellite_package.py").read_text(encoding="utf-8")
ROAD = (ROOT/"scripts/build_oman_road_package.py").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class ClarityTest(unittest.TestCase):
    def test_overlay_above_hybrid_skipping_duplicate_roads(self):
        self.assertIn('setOf("terrain", "satellite", "hybrid")', KT)
        self.assertIn('layer.optString("source-layer") in ownSourceLayers', KT)
        self.assertIn('layer.optString("type") != "symbol"', KT)  # satellite labels only
        self.assertIn('"overlay-" + layer.optString("id")', KT)
        self.assertIn("overImagery = true", KT)
    def test_landmarks_stronger_over_imagery(self):
        self.assertIn("offline-vector-outlines-", KT)
        self.assertIn("if (onImagery) 0.95", KT)
        self.assertIn("if (onImagery) 3.4 else 2.2", KT)
        self.assertIn("maxOf(label.optDouble(\"haloWidth\", 1.25), 2.0)", KT)
        self.assertIn('if (installed.layerType == "hybrid") -0.02 else 0.0', KT)
        self.assertIn('if (installed.layerType == "hybrid") -0.12 else 0.0', KT)
    def test_clearer_packs_triggered(self):
        self.assertIn("RESOLUTION_METRES = 30", SAT); self.assertIn("MAX_TILE_ZOOM = 12", SAT)
        self.assertIn("RESAMPLING=CUBIC", SAT)
        self.assertIn('"classification": "building", "minZoom": 12', ROAD)
    def test_version(self):
        self.assertIn("versionCode = 15", GRADLE); self.assertIn('versionName = "1.14.0"', GRADLE)
if __name__ == "__main__": unittest.main()
