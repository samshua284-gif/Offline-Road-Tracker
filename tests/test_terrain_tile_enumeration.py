import unittest

from scripts.terrain_tile_grid import iter_xyz_tiles_for_bbox


class TerrainTileEnumerationTests(unittest.TestCase):
    def test_enumerates_in_stable_row_major_order(self):
        tiles = list(iter_xyz_tiles_for_bbox(-90, -66.513260443, 90, 66.513260443, 2))
        self.assertEqual(tiles, [(2, 1, 1), (2, 2, 1), (2, 1, 2), (2, 2, 2)])

    def test_exact_single_tile_bounds_enumerate_once(self):
        tiles = list(iter_xyz_tiles_for_bbox(-90, 0, 0, 66.513260443, 2))
        self.assertEqual(tiles, [(2, 1, 1)])

    def test_rejects_requests_over_configured_tile_limit(self):
        with self.assertRaises(ValueError):
            list(iter_xyz_tiles_for_bbox(-180, -85, 180, 85, 4, max_tiles=10))

    def test_rejects_invalid_tile_limit(self):
        for limit in (0, -1, 1.5, True):
            with self.subTest(limit=limit), self.assertRaises(ValueError):
                list(iter_xyz_tiles_for_bbox(-10, -10, 10, 10, 2, max_tiles=limit))


if __name__ == "__main__":
    unittest.main()
