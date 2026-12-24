import json
import hashlib
import tempfile
import unittest
from unittest.mock import patch
from urllib.error import HTTPError

from pathlib import Path

from scripts.download_copernicus_dem_tiles import (
    build, fetch, intersects, parse_tile_list, parse_tile_name, split_antimeridian_bbox,
    validate_bbox, write_manifest,
)


class CopernicusDemTileTests(unittest.TestCase):
    def test_parses_northern_eastern_tile(self):
        tile = parse_tile_name("Copernicus_DSM_COG_10_N23_00_E058_00_DEM", "10")
        self.assertEqual((tile["south"], tile["north"], tile["west"], tile["east"]), (23, 24, 58, 59))

    def test_parses_southern_western_tile(self):
        tile = parse_tile_name("Copernicus_DSM_COG_30_S24_00_W058_00_DEM", "30")
        self.assertEqual((tile["south"], tile["north"], tile["west"], tile["east"]), (-24, -23, -58, -57))

    def test_rejects_wrong_resolution(self):
        self.assertIsNone(parse_tile_name("Copernicus_DSM_COG_30_N23_00_E058_00_DEM", "10"))

    def test_rejects_tiles_outside_geographic_limits(self):
        self.assertIsNone(parse_tile_name("Copernicus_DSM_COG_10_N90_00_E058_00_DEM", "10"))
        self.assertIsNone(parse_tile_name("Copernicus_DSM_COG_10_N23_00_E180_00_DEM", "10"))

    def test_accepts_valid_outermost_tiles(self):
        north_west = parse_tile_name("Copernicus_DSM_COG_10_N89_00_W180_00_DEM", "10")
        south_east = parse_tile_name("Copernicus_DSM_COG_10_S90_00_E179_00_DEM", "10")
        self.assertEqual((north_west["south"], north_west["north"], north_west["west"], north_west["east"]), (89, 90, -180, -179))
        self.assertEqual((south_east["south"], south_east["north"], south_east["west"], south_east["east"]), (-90, -89, 179, 180))

    def test_tile_list_is_deduplicated_and_sorted(self):
        text = "\n".join([
            "Copernicus_DSM_COG_10_N24_00_E058_00_DEM",
            "Copernicus_DSM_COG_10_N23_00_E058_00_DEM",
            "Copernicus_DSM_COG_10_N24_00_E058_00_DEM",
        ])
        tiles = parse_tile_list(text, "10")
        self.assertEqual([item["south"] for item in tiles], [23, 24])

    def test_bbox_intersection_uses_actual_tile_bounds(self):
        tile = parse_tile_name("Copernicus_DSM_COG_10_N23_00_E058_00_DEM", "10")
        self.assertTrue(intersects(tile, (58.5, 23.5, 58.7, 23.8)))
        self.assertFalse(intersects(tile, (59, 23, 60, 24)))

    def test_fetch_retries_transient_http_failure_and_verifies_tiff(self):
        class Response:
            status = 200
            def __init__(self):
                self.chunks = [b"II*\x00", b""]
                self.headers = {"Content-Length": "4"}
            def __enter__(self):
                return self
            def __exit__(self, *_):
                return False
            def read(self, _size):
                return self.chunks.pop(0)

        transient = HTTPError("https://example.test/tile.tif", 503, "temporary", {}, None)
        with tempfile.TemporaryDirectory() as directory:
            destination = Path(directory) / "tile.tif"
            with patch("scripts.download_copernicus_dem_tiles.urllib.request.urlopen",
                       side_effect=[transient, Response()]) as opener, \
                 patch("scripts.download_copernicus_dem_tiles.time.sleep"):
                size, digest = fetch("https://example.test/tile.tif", destination, 1024)
            self.assertEqual(opener.call_count, 2)
            self.assertEqual(destination.read_bytes(), b"II*\x00")
            self.assertEqual(size, 4)
            self.assertEqual(digest, hashlib.sha256(b"II*\x00").hexdigest())
            self.assertFalse(destination.with_suffix(".tif.part").exists())

    def test_fetch_retries_silently_truncated_content_length(self):
        class Response:
            status = 200
            def __init__(self, body, content_length):
                self.chunks = [body, b""]
                self.headers = {"Content-Length": str(content_length)}
            def __enter__(self):
                return self
            def __exit__(self, *_):
                return False
            def read(self, _size):
                return self.chunks.pop(0)

        with tempfile.TemporaryDirectory() as directory:
            destination = Path(directory) / "tile.tif"
            with patch("scripts.download_copernicus_dem_tiles.urllib.request.urlopen",
                       side_effect=[Response(b"II*\x00", 8), Response(b"II*\x00", 4)]) as opener:
                with patch("scripts.download_copernicus_dem_tiles.time.sleep"):
                    size, digest = fetch("https://example.test/tile.tif", destination, 1024)
            self.assertEqual(opener.call_count, 2)
            self.assertEqual(size, 4)
            self.assertEqual(destination.read_bytes(), b"II*\x00")
            self.assertEqual(digest, hashlib.sha256(b"II*\x00").hexdigest())
            self.assertFalse(destination.with_suffix(".tif.part").exists())

    def test_build_records_source_only_coverage_and_dsm_provenance(self):
        class ListingResponse:
            def __enter__(self):
                return self
            def __exit__(self, *_):
                return False
            def read(self, _size):
                return b"Copernicus_DSM_COG_10_N23_00_E058_00_DEM\n"

        with tempfile.TemporaryDirectory() as directory:
            args = type("Args", (), {
                "resolution": "glo30",
                "bbox": (58.2, 23.2, 58.8, 23.8),
                "output": directory,
                "max_tiles": 8,
                "max_tile_bytes": 1024 * 1024,
            })()
            with patch("scripts.download_copernicus_dem_tiles.urllib.request.urlopen", return_value=ListingResponse()):
                with patch("scripts.download_copernicus_dem_tiles.fetch",
                           return_value=(4, hashlib.sha256(b"tile").hexdigest())) as download:
                    manifest = build(args)

            self.assertEqual(download.call_count, 1)
            self.assertEqual(manifest["tileCount"], 1)
            self.assertEqual(manifest["nativeResolutionMetres"], 30)
            self.assertEqual(manifest["elevationModelType"], "DSM")
            self.assertEqual(manifest["verticalUnits"], "metres")
            self.assertFalse(manifest["countryBoundaryApplied"])
            self.assertEqual(manifest["coverageAssessment"], "source_tiles_intersecting_bbox_only")
            saved = json.loads((Path(directory) / "source-manifest.json").read_text("utf-8"))
            self.assertEqual(saved, manifest)

    def test_manifest_is_valid_json_with_real_trailing_newline(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "source-manifest.json"
            write_manifest(path, {"schemaVersion": 1, "tiles": []})
            raw = path.read_bytes()
            self.assertTrue(raw.endswith(b"\n"))
            self.assertEqual(json.loads(raw), {"schemaVersion": 1, "tiles": []})

    def test_manifest_replacement_is_atomic_and_leaves_no_partial_file(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "source-manifest.json"
            path.write_text('{"old": true}\\n', encoding="utf-8")
            write_manifest(path, {"schemaVersion": 1, "tiles": [{"id": "new"}]})
            self.assertEqual(json.loads(path.read_text("utf-8")), {"schemaVersion": 1, "tiles": [{"id": "new"}]})
            self.assertFalse(path.with_name(path.name + ".part").exists())

    def test_build_rejects_unsafe_download_limits_before_network_access(self):
        for limits in ({"max_tiles": 0, "max_tile_bytes": 1024},
                       {"max_tiles": 1, "max_tile_bytes": 1023}):
            with self.subTest(limits=limits):
                args = type("Args", (), {
                    "resolution": "glo30",
                    "bbox": (58.2, 23.2, 58.8, 23.8),
                    "output": "unused",
                    "max_tiles": limits["max_tiles"],
                    "max_tile_bytes": limits["max_tile_bytes"],
                })()
                with patch("scripts.download_copernicus_dem_tiles.urllib.request.urlopen") as opener:
                    with self.assertRaises(ValueError):
                        build(args)
                opener.assert_not_called()

    def test_bbox_validation_accepts_antimeridian_crossing(self):
        bbox = validate_bbox((170, -10, -170, 10))
        self.assertEqual(
            split_antimeridian_bbox(bbox),
            ((170, -10, 180.0, 10), (-180.0, -10, -170, 10)),
        )

    def test_bbox_validation_keeps_ordinary_bbox_as_one_box(self):
        bbox = validate_bbox((58, 20, 60, 25))
        self.assertEqual(split_antimeridian_bbox(bbox), (bbox,))

    def test_antimeridian_split_omits_zero_width_world_edge_halves(self):
        self.assertEqual(
            split_antimeridian_bbox(validate_bbox((170, -10, -180, 10))),
            ((170, -10, 180.0, 10),),
        )
        self.assertEqual(
            split_antimeridian_bbox(validate_bbox((180, -10, -170, 10))),
            ((-180.0, -10, -170, 10),),
        )

    def test_bbox_validation_rejects_equal_longitudes_or_invalid_latitudes(self):
        for values in ((10, 10, 10, 11), (-181, -10, 10, 10), (10, -91, 20, 10)):
            with self.subTest(values=values), self.assertRaises(ValueError):
                validate_bbox(values)

    def test_build_selects_tiles_on_both_sides_of_antimeridian_once(self):
        class ListingResponse:
            def __enter__(self):
                return self
            def __exit__(self, *_):
                return False
            def read(self, _size):
                return (
                    b"Copernicus_DSM_COG_10_N00_00_E179_00_DEM\n"
                    b"Copernicus_DSM_COG_10_N00_00_W180_00_DEM\n"
                )

        with tempfile.TemporaryDirectory() as directory:
            args = type("Args", (), {
                "resolution": "glo30",
                "bbox": (179.5, 0.1, -179.5, 0.9),
                "output": directory,
                "max_tiles": 8,
                "max_tile_bytes": 1024 * 1024,
            })()
            with patch("scripts.download_copernicus_dem_tiles.urllib.request.urlopen", return_value=ListingResponse()):
                with patch("scripts.download_copernicus_dem_tiles.fetch",
                           return_value=(4, hashlib.sha256(b"tile").hexdigest())) as download:
                    manifest = build(args)

            self.assertEqual(download.call_count, 2)
            self.assertEqual(manifest["tileCount"], 2)
            self.assertEqual(manifest["requestedBboxesWsen"], [
                [179.5, 0.1, 180.0, 0.9], [-180.0, 0.1, -179.5, 0.9]
            ])


if __name__ == "__main__":
    unittest.main()
