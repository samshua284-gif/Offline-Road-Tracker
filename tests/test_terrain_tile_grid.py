import math
import unittest

from scripts.terrain_tile_grid import (
    WEB_MERCATOR_MAX_LAT,
    bbox_to_tile_range,
    lon_lat_to_tile,
    tile_bounds,
    tile_pixel_center_lon_lat,
)


class TerrainTileGridTests(unittest.TestCase):
    def test_world_tile_and_outer_edges(self):
        self.assertEqual(lon_lat_to_tile(0, 0, 0), (0, 0))
        self.assertEqual(lon_lat_to_tile(-180, 90, 2), (0, 0))
        self.assertEqual(lon_lat_to_tile(180, -90, 2), (3, 3))
        self.assertEqual(lon_lat_to_tile(0, WEB_MERCATOR_MAX_LAT, 3), (4, 0))
        self.assertEqual(lon_lat_to_tile(0, -WEB_MERCATOR_MAX_LAT, 3), (4, 7))

    def test_tile_bounds_are_inverse_at_world_edges(self):
        self.assertEqual(tile_bounds(0, 0, 0), (-180.0, -WEB_MERCATOR_MAX_LAT, 180.0, WEB_MERCATOR_MAX_LAT))
        west, south, east, north = tile_bounds(1, 1, 2)
        self.assertAlmostEqual(west, -90.0)
        self.assertAlmostEqual(east, 0.0)
        self.assertLess(south, north)

    def test_bbox_returns_inclusive_range_without_adjacent_edge_tiles(self):
        # At z=2, this exact tile-sized box must select one tile only.
        west, south, east, north = tile_bounds(1, 1, 2)
        self.assertEqual(bbox_to_tile_range(west, south, east, north, 2), (1, 1, 1, 1))

    def test_bbox_spanning_multiple_tiles(self):
        self.assertEqual(bbox_to_tile_range(-100, -10, 10, 10, 2), (0, 1, 2, 2))

    def test_antimeridian_bbox_yields_tiles_on_both_world_edges(self):
        from scripts.terrain_tile_grid import iter_xyz_tiles_for_bbox
        tiles = list(iter_xyz_tiles_for_bbox(170, -10, -170, 10, 2))
        self.assertTrue(any(x == 3 for _z, x, _y in tiles))
        self.assertTrue(any(x == 0 for _z, x, _y in tiles))
        self.assertEqual(tiles, sorted(set(tiles), key=lambda tile: (tile[2], tile[1])))

    def test_antimeridian_bbox_handles_exact_world_edge_endpoints(self):
        from scripts.terrain_tile_grid import iter_xyz_tiles_for_bbox
        east_edge = list(iter_xyz_tiles_for_bbox(170, -10, -180, 10, 3))
        west_edge = list(iter_xyz_tiles_for_bbox(180, -10, -170, 10, 3))
        self.assertTrue(east_edge)
        self.assertTrue(west_edge)
        self.assertTrue(all(x == 7 for _z, x, _y in east_edge))
        self.assertTrue(all(x == 0 for _z, x, _y in west_edge))

    def test_antimeridian_tile_limit_applies_to_combined_ranges(self):
        from scripts.terrain_tile_grid import iter_xyz_tiles_for_bbox
        with self.assertRaises(ValueError):
            list(iter_xyz_tiles_for_bbox(170, -10, -170, 10, 3, max_tiles=1))

    def test_rejects_invalid_antimeridian_bbox(self):
        from scripts.terrain_tile_grid import iter_xyz_tiles_for_bbox
        for bbox in ((180, -10, 180, 10), (170, 10, -170, 10), (170, -91, -170, 10)):
            with self.subTest(bbox=bbox), self.assertRaises(ValueError):
                list(iter_xyz_tiles_for_bbox(*bbox, 3))

    def test_pixel_center_round_trips_to_containing_tile(self):
        lon, lat = tile_pixel_center_lon_lat(3, 4, 5, 127, 201)
        self.assertEqual(lon_lat_to_tile(lon, lat, 5), (3, 4))

    def test_rejects_invalid_zoom_coordinates_and_pixel(self):
        for zoom in (-1, 31, 1.5, True):
            with self.subTest(zoom=zoom), self.assertRaises(ValueError):
                lon_lat_to_tile(0, 0, zoom)
        for coord in ((181, 0), (0, 91), (math.nan, 0), (0, math.inf)):
            with self.subTest(coord=coord), self.assertRaises(ValueError):
                lon_lat_to_tile(*coord, 2)
        for bbox in ((0, 0, 0, 1), (10, 0, -10, 1), (-181, 0, 10, 1), (0, -91, 10, 1)):
            with self.subTest(bbox=bbox), self.assertRaises(ValueError):
                bbox_to_tile_range(*bbox, 2)
        with self.assertRaises(ValueError):
            tile_bounds(4, 0, 2)
        with self.assertRaises(ValueError):
            tile_pixel_center_lon_lat(0, 0, 0, 256, 0)


if __name__ == "__main__":
    unittest.main()
