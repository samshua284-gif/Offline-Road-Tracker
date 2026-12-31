import sqlite3
import tempfile
import unittest
from pathlib import Path

from rasterio.transform import from_origin
from rasterio.windows import Window
from rasterio.io import MemoryFile
import numpy as np

from scripts.build_oman_satellite_package import (
    CLOUD_CLASSES, DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT, TONE_LUT,
    _encode_jpeg_tile, dilate_mask, fill_low_zoom_tiles, mbtiles_zooms,
    fetch_supplemental_scenes, prepare_scenes, required_clear_coverage,
    shadow_cloud, spectral_cloud,
    validate_asset_url,
    validate_pmtiles, window_transform, write_rgba_block,
)

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = (ROOT / "scripts/build_oman_satellite_package.py").read_text(
    encoding="utf-8")


class OmanSatellitePackageTests(unittest.TestCase):
    def test_default_clear_pixel_coverage_gate_is_ninety_nine_percent(self):
        self.assertEqual(DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT, 99.0)

    def test_workflow_ninety_is_raised_to_ninety_nine_floor(self):
        # The workflow still passes --minimum-clear-coverage 90; the
        # builder must enforce 99 regardless.
        self.assertEqual(required_clear_coverage(90), 99.0)
        self.assertEqual(required_clear_coverage(99), 99.0)
        self.assertEqual(required_clear_coverage(99.5), 99.5)

    def test_mosaic_builds_parallel_resumable_strips(self):
        self.assertIn("ProcessPoolExecutor", SCRIPT)
        self.assertIn("_cached_strip", SCRIPT)
        self.assertIn("STRIP_CACHE_VERSION", SCRIPT)
        self.assertIn('"compress": "ZSTD"', SCRIPT)
        # gdal_translate MBTILES writes only base zoom 14 (run #31:
        # PMTiles zooms 14-14 after 99.9410% clear coverage); the
        # 5..13 pyramid is built explicitly with bounded gdaladdo
        # plus synthesised low zooms, gated on the exact zoom set.
        self.assertIn('"gdaladdo"', SCRIPT)
        self.assertIn("_build_overviews(mbtiles)", SCRIPT)
        self.assertIn("fill_low_zoom_tiles(mbtiles, MIN_TILE_ZOOM)", SCRIPT)
        self.assertIn("list(range(MIN_TILE_ZOOM, MAX_TILE_ZOOM + 1))", SCRIPT)
        # -multi/-wo are gdalwarp-only; gdal_translate rejects them
        # after the mosaic is built (99.941% clear run died there).
        self.assertNotIn('"-multi"', SCRIPT)
        self.assertNotIn('"-wo"', SCRIPT)
        # Pass 2 tile writing died silently at 24% with unbounded
        # threads and a 1 GiB cache; threads/cache stay bounded with
        # a safest retry, and the unbounded setting never returns.
        self.assertNotIn("ALL_" + "CPUS", SCRIPT)
        self.assertNotIn('GDAL_CACHEMAX="1024"', SCRIPT)
        self.assertIn("_translate_to_mbtiles", SCRIPT)
        self.assertIn("attempts = ((2, 256), (1, 128))", SCRIPT)
        self.assertIn("killed by signal", SCRIPT)

    def test_cloud_and_shadow_screens_catch_field_screenshot_pixels(self):
        # Hilal 2026-12-30: white cumulus + black shadows remained in
        # the .5 pack despite 99.9410% reported coverage.
        cloud_edge = np.array([[[130]], [[138]], [[142]]], dtype=np.uint8)
        sand = np.array([[[170]], [[140]], [[105]]], dtype=np.uint8)
        self.assertTrue(bool(spectral_cloud(cloud_edge)[0, 0]))
        self.assertFalse(bool(spectral_cloud(sand)[0, 0]))
        cloud_shadow = np.array([[[30]], [[38]], [[48]]], dtype=np.uint8)
        dark_rock = np.array([[[52]], [[40]], [[30]]], dtype=np.uint8)
        self.assertTrue(bool(shadow_cloud(cloud_shadow)[0, 0]))
        self.assertFalse(bool(shadow_cloud(dark_rock)[0, 0]))

    def test_second_pass_requires_temporal_consistency(self):
        # The old second pass filled spectrally rejected pixels from
        # the first SCL-clear scene, reintroducing missed clouds, and
        # coverage counted filled pixels as clear.
        self.assertIn("Single-pass temporal consistency", SCRIPT)
        self.assertIn("cand_agree", SCRIPT)
        self.assertIn("diff <= 30", SCRIPT)
        self.assertIn("STRIP_CACHE_VERSION = 8", SCRIPT)
        # Run #37 verified-clear 98.9804% missed the 99% gate by
        # 0.0196 points: supplemental alternates and a third
        # candidate slot, gate and screens unchanged.
        self.assertIn("fetch_supplemental_scenes", SCRIPT)
        self.assertIn("CANDIDATE_SLOTS = 3", SCRIPT)
        self.assertIn("open_scene(scene)", SCRIPT)
        # Run #33 timed out at 240 minutes: the second pass re-read
        # every other scene for every scene (N^2 remote reads).  Each
        # scene is now read at most once per block; the witness loop
        # over all opened scenes must never return.
        self.assertNotIn("other_visual", SCRIPT)
        self.assertNotIn("for other,", SCRIPT)
        self.assertIn('".7"', SCRIPT)
        self.assertIn("radius=5", SCRIPT)
        self.assertIn("shadow_cloud(values)", SCRIPT)

    def test_supplemental_scenes_exclude_primary_and_cap_per_tile(self):
        import datetime as dt
        host = "https://sentinel-cogs.s3.us-west-2.amazonaws.com/"
        def feature(index, cloud):
            return {
                "id": f"extra-{index}",
                "geometry": {"type": "Polygon", "coordinates": [[
                    [55, 20], [56, 20], [56, 21], [55, 21], [55, 20]]]},
                "properties": {"eo:cloud_cover": cloud,
                               "grid:code": "MGRS-40QAA",
                               "datetime": "2025-01-01T00:00:00Z"},
                "assets": {"visual": {"href": host + "v.tif"},
                           "scl": {"href": host + "s.tif"}},
            }
        pages = [{"features": [feature(0, 5), feature(1, 10),
                               feature(2, 80)], "links": []}]
        primary = [{"itemId": "extra-0", "mgrsTile": "40QAA"}]
        chosen = fetch_supplemental_scenes(
            primary, now=dt.datetime(2026, 12, 31,
                                     tzinfo=dt.timezone.utc),
            post=lambda body: pages.pop(0))
        self.assertEqual([c["itemId"] for c in chosen], ["extra-1"])


    def test_dilate_mask_matches_iterative_chebyshev_dilation(self):
        rng = np.random.default_rng(7)
        for shape in ((1, 1), (3, 5), (64, 64), (257, 131)):
            for radius in (1, 3, 5):
                mask = rng.random(shape) < 0.2
                grown = mask
                for _ in range(radius):
                    padded = np.pad(grown, 1, mode="constant",
                                    constant_values=False)
                    grown = (
                        padded[1:-1, 1:-1] | padded[:-2, 1:-1]
                        | padded[2:, 1:-1] | padded[1:-1, :-2]
                        | padded[1:-1, 2:] | padded[:-2, :-2]
                        | padded[:-2, 2:] | padded[2:, :-2]
                        | padded[2:, 2:])
                self.assertTrue(np.array_equal(
                    dilate_mask(mask, radius), grown))

    def test_tone_lut_matches_highlight_rolloff_curve(self):
        self.assertEqual(int(TONE_LUT[255]), 191)
        self.assertEqual(int(TONE_LUT[200]), 169)
        self.assertEqual(int(TONE_LUT[128]), 120)
        self.assertEqual(int(TONE_LUT[1]), 1)
        self.assertEqual(int(TONE_LUT[0]), 0)

    def test_window_transform_receives_window_before_base_transform(self):
        base = from_origin(100, 200, 10, 10)
        actual = window_transform(Window(10, 20, 5, 6), base)
        expected = from_origin(200, 0, 10, 10)
        self.assertEqual(actual, expected)

    def test_writes_rgb_and_alpha_to_four_band_raster(self):
        profile = {
            "driver": "GTiff", "width": 4, "height": 3, "count": 4,
            "dtype": "uint8", "crs": "EPSG:3857",
            "transform": from_origin(0, 30, 10, 10),
        }
        rgb = np.full((3, 3, 4), 120, dtype=np.uint8)
        alpha = np.full((3, 4), 255, dtype=np.uint8)
        with MemoryFile() as memory:
            with memory.open(**profile) as dataset:
                write_rgba_block(dataset, rgb, alpha, Window(0, 0, 4, 3))
                self.assertTrue(np.all(dataset.read((1, 2, 3)) == 120))
                self.assertTrue(np.all(dataset.read(4) == 255))

    def test_cloud_and_shadow_classes_are_excluded(self):
        self.assertTrue({0, 1, 3, 8, 9, 10, 11}.issubset(CLOUD_CLASSES))
        self.assertNotIn(7, CLOUD_CLASSES)
        self.assertNotIn(4, CLOUD_CLASSES)
        self.assertNotIn(5, CLOUD_CLASSES)
        self.assertNotIn(6, CLOUD_CLASSES)

    def test_rejects_untrusted_asset_hosts(self):
        with self.assertRaises(ValueError):
            validate_asset_url("https://example.com/image.tif")

    def test_accepts_only_https_allowed_asset_hosts(self):
        url = "https://sentinel-cogs.s3.us-west-2.amazonaws.com/sample.tif"
        self.assertEqual(validate_asset_url(url), url)
        with self.assertRaises(ValueError):
            validate_asset_url("http://sentinel-cogs.s3.us-west-2.amazonaws.com/sample.tif")

    def test_rejects_truncated_stac_audit(self):
        with self.assertRaises(ValueError):
            prepare_scenes({"satelliteSources": [{
                "paginationComplete": False, "nextPageAvailable": True,
                "selectedScenes": [],
            }]})

    def test_rejects_scenes_without_scl_mask_asset(self):
        audit = {"satelliteSources": [{
            "paginationComplete": True, "nextPageAvailable": False,
            "selectedScenes": [{
                "itemId": "scene-1", "geometry": {
                    "type": "Polygon",
                    "coordinates": [[[55, 20], [56, 20], [56, 21], [55, 21], [55, 20]]],
                },
                "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}},
            }],
        }]}
        with self.assertRaises(ValueError):
            prepare_scenes(audit)

    def test_validates_jpeg_raster_pmtiles_header(self):
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        header[72:80] = (7).to_bytes(8, "little")
        header[99] = 3
        header[100:102] = bytes([5, 14])
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "satellite.pmtiles"
            path.write_bytes(header)
            self.assertEqual(validate_pmtiles(path)["tileCount"], 7)

    def test_rejects_satellite_pmtiles_without_required_overview_zooms(self):
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        header[72:80] = (7).to_bytes(8, "little")
        header[99] = 3
        header[100:102] = bytes([11, 11])
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "satellite.pmtiles"
            path.write_bytes(header)
            with self.assertRaisesRegex(ValueError, "must include zooms 5-14"):
                validate_pmtiles(path)

    def test_rejects_vector_pmtiles_as_satellite(self):
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        header[72:80] = (7).to_bytes(8, "little")
        header[99] = 1
        header[100:102] = bytes([5, 14])
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "satellite.pmtiles"
            path.write_bytes(header)
            with self.assertRaises(ValueError):
                validate_pmtiles(path)


    def _mbtiles(self, directory, zoom):
        path = Path(directory) / "satellite.mbtiles"
        tile = _encode_jpeg_tile(np.full((3, 256, 256), 120, dtype=np.uint8))
        connection = sqlite3.connect(path)
        connection.execute(
            "CREATE TABLE tiles (zoom_level INTEGER, tile_column INTEGER,"
            " tile_row INTEGER, tile_data BLOB)")
        connection.execute(
            "CREATE TABLE metadata (name TEXT, value TEXT)")
        connection.execute(
            "INSERT INTO tiles VALUES (?, ?, ?, ?)", (zoom, 81, 55, tile))
        connection.commit()
        connection.close()
        return path

    def test_fill_low_zooms_synthesises_down_to_zoom_five(self):
        # gdaladdo stops at zoom 7 for Oman; 6 and 5 are synthesised.
        with tempfile.TemporaryDirectory() as directory:
            path = self._mbtiles(directory, 7)
            self.assertEqual(fill_low_zoom_tiles(path, 5), [5, 6, 7])
            self.assertEqual(mbtiles_zooms(path), [5, 6, 7])
            connection = sqlite3.connect(path)
            metadata = dict(connection.execute(
                "SELECT name, value FROM metadata"))
            connection.close()
            self.assertEqual(metadata["minzoom"], "5")
            self.assertEqual(metadata["maxzoom"], "7")

    def test_fill_low_zooms_refuses_base_zoom_only_pyramid(self):
        # A zoom-14-only MBTiles (the run #31 failure) must not be
        # papered over by synthesis; gdaladdo has to build 13..7.
        with tempfile.TemporaryDirectory() as directory:
            path = self._mbtiles(directory, 14)
            with self.assertRaisesRegex(ValueError, "stopped at zoom 14"):
                fill_low_zoom_tiles(path, 5)



if __name__ == "__main__":
    unittest.main()
