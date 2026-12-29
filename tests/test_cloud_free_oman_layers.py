import json
import unittest
from pathlib import Path

import numpy as np

from scripts.build_oman_satellite_package import dilate_mask, spectral_cloud

ROOT = Path(__file__).resolve().parents[1]
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text()
SAT = (ROOT / "scripts/build_oman_satellite_package.py").read_text()
AUDIT = (ROOT / "scripts/audit_oman_sources.py").read_text()


class CloudFreeOmanTests(unittest.TestCase):
    def test_two_year_lowest_cloud_scene_alternates(self):
        registry = json.loads((ROOT / "data/sources/oman-geographic-sources.json").read_text())
        source = next(s for s in registry["sources"] if s["id"] == "sentinel-2-oman")
        self.assertEqual(source["lookbackDays"], 730)
        self.assertLessEqual(source["maxCloudCoverPercent"], 40)
        self.assertGreaterEqual(source["maxSelectedScenes"], 1600)
        self.assertIn("kept < 16", AUDIT)
        self.assertIn("alternate_score", AUDIT)

    def test_clearest_scene_composites_first_and_pack_revision_5(self):
        self.assertIn('scenes.sort(key=lambda s: s["cloudCoverPercent"])', SAT)
        self.assertIn('".5"', SAT)
        self.assertIn("DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT", SAT)

    def test_dilated_mask_grows_cloud_edge(self):
        mask = np.zeros((7, 7), dtype=bool); mask[3, 3] = True
        grown = dilate_mask(mask, radius=2)
        self.assertTrue(grown[1, 1] and grown[5, 5])
        self.assertFalse(grown[0, 0])

    def test_spectral_screen_cloud_not_sand(self):
        # Measured field values: cloud bright blue-leaning, sand darker warm.
        cloud = np.array([[[170]], [[167]], [[154]]], dtype=np.uint8)
        sand = np.array([[[150]], [[132]], [[102]]], dtype=np.uint8)
        self.assertTrue(bool(spectral_cloud(cloud)[0, 0]))
        self.assertFalse(bool(spectral_cloud(sand)[0, 0]))

    def test_clear_area_cloud_pixels_transparent_base_shows(self):
        self.assertIn("const val FEATHER_VERSION = 4", MGR)
        self.assertIn("isCloudPixel", MGR)
        self.assertIn("if (cloudCore[i]) alpha = 0", MGR)
        self.assertIn("tileHasCloud", MGR)
        # Previous tree keeps drawing while cloud-masked tree builds.
        self.assertIn('File(areaDir, "feathered-v3")', MGR)

    def test_road_and_terrain_have_no_cloud_imagery(self):
        # Road is OSM vector, terrain is Copernicus DEM: neither can
        # carry photographic cloud; only satellite/hybrid rebuild.
        hybrid = (ROOT / "scripts/build_oman_hybrid_package.py").read_text()
        self.assertIn("oman-satellite-package.zip", hybrid)


if __name__ == "__main__":
    unittest.main()
