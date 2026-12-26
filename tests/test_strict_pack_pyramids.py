"""1.25.0 strict pack fixes.

Field failure every version: terrain vanishes zoom-out, hybrid/satellite
blurry. Proven from published packs: terrain PMTiles header min=max=12
(zoom-12 tiles only, no overview pyramid), satellite pack still the old
60 m / zoom 11 build because its CI test step failed in 39 s (tests
pinned PNG/zooms 5-12 while the script builds JPEG 5-13).
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TERRAIN = (ROOT / "scripts/build_oman_terrain_package.py").read_text()
SATELLITE = (ROOT / "scripts/build_oman_satellite_package.py").read_text()
SAT_TESTS = (ROOT / "tests/test_build_oman_satellite_package.py").read_text()
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class StrictPackPyramids(unittest.TestCase):
    def test_version_1_25_0(self):
        self.assertIn("versionCode = 26", GRADLE)
        self.assertIn('versionName = "1.25.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.25.0")', MAIN)

    def test_terrain_builds_explicit_overview_pyramid_to_zoom0(self):
        # gdal_translate MBTILES alone writes only the base zoom; the
        # pyramid must be built with gdaladdo for DEM and relief alike.
        self.assertEqual(TERRAIN.count('"gdaladdo"'), 2)
        self.assertIn('"-r", "nearest"', TERRAIN)
        self.assertIn('"-r", "average"', TERRAIN)
        self.assertIn("range(1, 13)", TERRAIN)  # factors 2..4096: z12 -> z0
        self.assertIn('"-co", "MAXZOOM=12"', TERRAIN)
        self.assertNotIn("MAXZOOM=13", TERRAIN)
        self.assertIn('tile_info["minZoom"] != 0', TERRAIN)
        self.assertIn('relief_info["minZoom"] != 0', TERRAIN)

    def test_terrain_relief_jpeg_dem_stays_lossless_png(self):
        self.assertIn('"-co", "TILE_FORMAT=JPEG"', TERRAIN)
        self.assertIn('"-co", "TILE_FORMAT=PNG"', TERRAIN)
        self.assertIn('tile_info["tileType"] != 2', TERRAIN)
        self.assertIn('".3"', TERRAIN)  # revision forces merged-download update

    def test_satellite_ci_tests_match_jpeg_zoom13_script(self):
        self.assertIn("header[99] = 3", SAT_TESTS)
        self.assertIn("bytes([5, 13])", SAT_TESTS)
        self.assertIn("must include zooms 5-13", SAT_TESTS)
        self.assertNotIn("header[99] = 2", SAT_TESTS)
        self.assertIn("RESOLUTION_METRES = 20", SATELLITE)
        self.assertIn("MAX_TILE_ZOOM = 13", SATELLITE)
        self.assertIn('"gdaladdo"', SATELLITE)

    def test_settings_show_installed_pack_versions(self):
        self.assertIn("layerNamesAr", MAIN)
        self.assertIn("pack.version", MAIN)


if __name__ == "__main__":
    unittest.main()
