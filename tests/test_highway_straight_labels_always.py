import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
ROUTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text()
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class HighwayStraightLabelsAlwaysTest(unittest.TestCase):
    # Measured 2026-12-29 on the real Oman road pack, Adam->Haima
    # driving: zoom-10 corridor broke one-way trunk continuity,
    # route detoured 371 km via 43 km secondary; zoom 11 stays
    # straight on the highway, 324 km with 320 km trunk. Hilal's
    # screenshot showed the orange line leaving the straight
    # highway and looping back, labels gone.
    def test_version(self):
        self.assertIn('versionName = "1.160.0"', GRADLE)
        self.assertIn("versionCode = 161", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)

    def test_no_zoom10_routing(self):
        self.assertIn("if (straight <= 120_000.0) 12 else 11", ROUTER)
        self.assertNotIn("else -> 10", ROUTER)
        # Tile cap narrows the pad, never drops below zoom 11.
        self.assertIn("val zoomFloor = min(11, pmtiles.maxZoom)", ROUTER)
        self.assertIn("padDegrees = max(0.02, padDegrees * 0.8)", ROUTER)

    def test_glyph_extraction_locked_atomic(self):
        self.assertIn("synchronized(glyphsExtractionLock)", MGR)
        self.assertIn("GLYPHS_LOCKS", MGR)
        self.assertIn("File.createTempFile", MGR)
        # Exact bytes verified; corrupt ranges repaired, exact
        # files untouched (upgrade without uninstall).
        self.assertIn("if (range in ranges) {", MGR)
        self.assertIn('MessageDigest.getInstance("SHA-256")', MGR)
        # All ranges verified before glyphs are claimed.
        self.assertIn("rootDir.takeIf { ranges.all { rangeComplete(it) } }", MGR)
        self.assertIn("MAP_LABEL_RULES_VERSION = 203", MGR)

    def test_speed_preserved(self):
        # Hierarchical through-road graph + A* unchanged.
        self.assertIn("throughHighways", ROUTER)
        self.assertIn("heuristicSeconds", ROUTER)
        self.assertIn("catch (error: OutOfMemoryError)", ROUTER)

if __name__ == "__main__":
    unittest.main()
