import math
import unittest

from scripts.terrain_rgb import (
    decode_mapbox_terrain_rgb,
    decode_terrarium,
    encode_mapbox_terrain_rgb,
    encode_terrarium,
)


class TerrainRgbEncodingTests(unittest.TestCase):
    def test_mapbox_known_zero_elevation_pixel(self):
        pixel = encode_mapbox_terrain_rgb(0)
        self.assertEqual(pixel, (1, 134, 160))
        self.assertEqual(decode_mapbox_terrain_rgb(*pixel), 0.0)

    def test_terrarium_known_zero_elevation_pixel(self):
        pixel = encode_terrarium(0)
        self.assertEqual(pixel, (128, 0, 0))
        self.assertEqual(decode_terrarium(*pixel), 0.0)

    def test_round_trip_preserves_mapbox_decimetre_precision(self):
        for elevation in (-500.04, -12.34, 0.0, 8848.86, 12000.09):
            with self.subTest(elevation=elevation):
                decoded = decode_mapbox_terrain_rgb(*encode_mapbox_terrain_rgb(elevation))
                self.assertLessEqual(abs(decoded - elevation), 0.05)

    def test_round_trip_preserves_terrarium_precision(self):
        for elevation in (-12000.123, -1.25, 0.0, 8848.123, 30000.5):
            with self.subTest(elevation=elevation):
                decoded = decode_terrarium(*encode_terrarium(elevation))
                self.assertLessEqual(abs(decoded - elevation), 1 / 512)

    def test_rejects_non_finite_and_out_of_range_elevations(self):
        for value in (math.nan, math.inf, -math.inf, -10001, 1667722):
            with self.subTest(value=value):
                with self.assertRaises(ValueError):
                    encode_mapbox_terrain_rgb(value)
        for value in (math.nan, math.inf, -math.inf, -32769, 32768):
            with self.subTest(value=value):
                with self.assertRaises(ValueError):
                    encode_terrarium(value)

    def test_rejects_invalid_rgb_channels(self):
        for pixel in ((-1, 0, 0), (0, 256, 0), (0, 0, 1.5)):
            with self.subTest(pixel=pixel):
                with self.assertRaises(ValueError):
                    decode_mapbox_terrain_rgb(*pixel)
                with self.assertRaises(ValueError):
                    decode_terrarium(*pixel)


if __name__ == "__main__":
    unittest.main()
