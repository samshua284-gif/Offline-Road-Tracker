"""1.27.0: terrain good, hybrid/satellite blurry in field screenshots.

Cause proven from pack script: Sentinel-2 visual native 10 m was averaged
onto a 20 m grid and tiled only to zoom 13, so town zoom overzoomed blur.
Strict fix: native 10 m grid, zoom 14, cubic visual warp, JPEG 85,
revision .4 so merged download replaces satellite and hybrid packs.
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SAT = (ROOT / "scripts/build_oman_satellite_package.py").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()


class SatelliteNativeClarityTests(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 104", GRADLE)
        self.assertIn('versionName = "1.103.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.103.0")', MAIN)

    def test_native_resolution_and_zoom(self):
        self.assertIn("RESOLUTION_METRES = 10", SAT)
        self.assertIn("MAX_TILE_ZOOM = 14", SAT)
        self.assertIn("512)", SAT)  # overview pyramid reaches zoom 5 from 14

    def test_no_averaging_blur_on_visual(self):
        self.assertIn("resampling=Resampling.cubic", SAT)
        self.assertIn('"QUALITY=85"', SAT)

    def test_revision_forces_merged_update(self):
        self.assertIn('strftime("%Y.%m.%d") + ".4"', SAT)


if __name__ == "__main__":
    unittest.main()
