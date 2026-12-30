import json
import tempfile
import unittest
from unittest import mock
from pathlib import Path

import numpy as np

from scripts.build_oman_satellite_package import (
    _translate_to_mbtiles, dilate_mask, spectral_cloud,
)

ROOT = Path(__file__).resolve().parents[1]
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text()
SAT = (ROOT / "scripts/build_oman_satellite_package.py").read_text()
AUDIT = (ROOT / "scripts/audit_oman_sources.py").read_text()
HYBRID = (ROOT / "scripts/build_oman_hybrid_package.py").read_text()
COUNTRY = (ROOT / "scripts/build_oman_country_bundle.py").read_text()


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

    def test_packaging_frees_intermediates_before_zip(self):
        # Disk-full regression: strips + MBTiles + PMTiles + ZIP must
        # never peak together after the tiles are already built.
        self.assertIn("_free_intermediates(strips_dir, mosaic_vrt)", SAT)
        self.assertIn("_free_intermediates(mbtiles)", SAT)
        self.assertIn("_free_intermediates(work)", SAT)
        self.assertIn("_require_free_space", SAT)
        self.assertIn("required_clear_coverage", SAT)
        # Hybrid/complete stream entry-to-entry and free staging
        # downloads as they are copied; no whole-package RAM copies.
        self.assertIn("shutil.copyfileobj", HYBRID)
        self.assertIn("consume_sources=bool(a.download_dir)", HYBRID)
        self.assertNotIn("z.read(\"assets/\"+item[\"file\"])", HYBRID)
        self.assertIn("z.write(path,name)", COUNTRY)
        self.assertIn("path.unlink(missing_ok=True)", COUNTRY)
        self.assertNotIn("data=path.read_bytes()", COUNTRY)

    def test_tile_writing_retries_safest_after_silent_kill(self):
        # Pass 2 died at 24% with no explicit error: a killed process
        # must retry single-threaded, deleting only the partial
        # MBTiles, and a second kill must name the signal explicitly.
        class FakeProcess:
            def __init__(self, return_code, mbtiles):
                self.stdout = iter(["Pass 2: 24%\n"])
                self._rc = return_code
                Path(mbtiles).write_bytes(b"partial")
            def wait(self):
                return self._rc
        with tempfile.TemporaryDirectory() as directory:
            mosaic = Path(directory) / "mosaic.vrt"
            mosaic.write_text("vrt")
            mbtiles = Path(directory) / "oman-satellite.mbtiles"
            calls = []
            def fake_popen(command, env, **kwargs):
                calls.append(env)
                return FakeProcess(-9 if len(calls) == 1 else 0, mbtiles)
            with mock.patch(
                    "scripts.build_oman_satellite_package.subprocess.Popen",
                    side_effect=fake_popen):
                _translate_to_mbtiles(mosaic, mbtiles)
            self.assertEqual([c["GDAL_NUM_THREADS"] for c in calls], ["2", "1"])
            self.assertEqual([c["GDAL_CACHEMAX"] for c in calls], ["256", "128"])
            calls.clear()
            def always_killed(command, env, **kwargs):
                calls.append(env)
                return FakeProcess(-9, mbtiles)
            with mock.patch(
                    "scripts.build_oman_satellite_package.subprocess.Popen",
                    side_effect=always_killed):
                with self.assertRaisesRegex(RuntimeError, "SIGKILL"):
                    _translate_to_mbtiles(mosaic, mbtiles)
            self.assertEqual(len(calls), 2)


if __name__ == "__main__":
    unittest.main()
