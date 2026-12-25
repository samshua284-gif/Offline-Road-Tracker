import hashlib, json, tempfile, unittest
from pathlib import Path
from scripts.build_oman_terrain_package import sha256, validate_pmtiles

class OmanTerrainPackageTests(unittest.TestCase):
    def test_validates_raster_pmtiles_header(self):
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        header[72:80] = (123).to_bytes(8, "little")
        header[99] = 2
        header[100] = 5
        header[101] = 11
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "terrain.pmtiles"
            path.write_bytes(header)
            self.assertEqual(validate_pmtiles(path)["tileCount"], 123)
            self.assertEqual(validate_pmtiles(path)["tileType"], 2)

    def test_rejects_vector_pmtiles_as_terrain(self):
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        header[72:80] = (1).to_bytes(8, "little")
        header[99] = 1
        header[100:102] = bytes([5, 11])
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "wrong.pmtiles"
            path.write_bytes(header)
            with self.assertRaises(ValueError):
                validate_pmtiles(path)

    def test_sha256_streaming(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "data"
            path.write_bytes(b"terrain")
            self.assertEqual(sha256(path), hashlib.sha256(b"terrain").hexdigest())

if __name__ == "__main__":
    unittest.main()
