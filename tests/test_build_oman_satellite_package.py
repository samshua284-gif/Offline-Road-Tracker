import json
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

from rasterio.transform import from_origin
from rasterio.windows import Window
from rasterio.io import MemoryFile
import numpy as np

from scripts.build_oman_satellite_package import (
    CLOUD_CLASSES, DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT, prepare_scenes, validate_asset_url, validate_pmtiles, window_transform,
    write_rgba_block,
)


class OmanSatellitePackageTests(unittest.TestCase):
    def test_default_clear_pixel_coverage_gate_is_ninety_nine_percent(self):
        self.assertEqual(DEFAULT_MINIMUM_CLEAR_COVERAGE_PERCENT, 99.0)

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
        self.assertTrue({0, 1, 3, 7, 8, 9, 10, 11}.issubset(CLOUD_CLASSES))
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


if __name__ == "__main__":
    unittest.main()
