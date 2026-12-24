import math
import struct
import zlib
import unittest

from scripts.terrain_rgb import (
    decode_mapbox_terrain_rgb,
    decode_terrarium,
    encode_mapbox_terrain_rgb,
    encode_terrarium,
    encode_terrain_rgb_png,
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


    def test_terrain_png_preserves_rgb_samples_losslessly(self):
        png = encode_terrain_rgb_png([[0.0, 12.5], [-4.25, 8848.0]], "terrarium")
        self.assertTrue(png.startswith(b"\x89PNG\r\n\x1a\n"))
        offset = 8
        image_data = b""
        while offset < len(png):
            length = struct.unpack(">I", png[offset:offset + 4])[0]
            kind = png[offset + 4:offset + 8]
            payload = png[offset + 8:offset + 8 + length]
            crc = struct.unpack(">I", png[offset + 8 + length:offset + 12 + length])[0]
            self.assertEqual(crc, zlib.crc32(kind + payload) & 0xFFFFFFFF)
            if kind == b"IHDR":
                self.assertEqual(struct.unpack(">IIBBBBB", payload), (2, 2, 8, 2, 0, 0, 0))
            if kind == b"IDAT":
                image_data += payload
            offset += 12 + length
            if kind == b"IEND":
                break
        raw = zlib.decompress(image_data)
        expected = bytes([0, *encode_terrarium(0.0), *encode_terrarium(12.5),
                          0, *encode_terrarium(-4.25), *encode_terrarium(8848.0)])
        self.assertEqual(raw, expected)

    def test_terrain_png_rejects_invalid_grids_and_encoding(self):
        for rows, encoding in (([], "terrarium"), ([[1], [2, 3]], "terrarium"),
                               ([[1]], "unknown"), ([[]], "terrarium")):
            with self.subTest(rows=rows, encoding=encoding):
                with self.assertRaises(ValueError):
                    encode_terrain_rgb_png(rows, encoding)

    def test_rejects_invalid_rgb_channels(self):
        for pixel in ((-1, 0, 0), (0, 256, 0), (0, 0, 1.5),
                      (True, 0, 0), (0, False, 0), (0, 0, True)):
            with self.subTest(pixel=pixel):
                with self.assertRaises(ValueError):
                    decode_mapbox_terrain_rgb(*pixel)
                with self.assertRaises(ValueError):
                    decode_terrarium(*pixel)


if __name__ == "__main__":
    unittest.main()
