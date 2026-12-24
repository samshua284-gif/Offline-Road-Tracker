import gzip
import io
import json
import struct
import unittest

import pyarrow as pa
import pyarrow.parquet as pq

from scripts.inspect_oman_assets import (
    download_asset,
    inspect_geoparquet,
    inspect_hot_collections,
    inspect_pmtiles,
    MAX_PMTILES_METADATA_BYTES,
)


class HotAssetInspectionTests(unittest.TestCase):
    def test_pmtiles_reads_real_layer_names_and_fields_from_metadata(self):
        metadata = json.dumps({
            "name": "test",
            "vector_layers": [
                {"id": "waterway", "fields": {"name": "String", "name:ar": "String"}},
                {"id": "place", "fields": {"name": "String"}}
            ]
        }).encode("utf-8")
        compressed = gzip.compress(metadata)
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        struct.pack_into("<Q", header, 24, 127)
        struct.pack_into("<Q", header, 32, len(compressed))
        header[97] = 2
        header[99] = 1
        header[100] = 4
        header[101] = 15
        struct.pack_into("<Q", header, 72, 12)
        struct.pack_into("<Q", header, 80, 10)
        struct.pack_into("<Q", header, 88, 8)
        result = inspect_pmtiles(bytes(header) + compressed)
        self.assertEqual(result["tileType"], "mvt")
        self.assertEqual(result["minZoom"], 4)
        self.assertEqual(result["maxZoom"], 15)
        self.assertEqual(result["vectorLayers"][0]["id"], "waterway")
        self.assertEqual(result["vectorLayers"][0]["fields"], ["name", "name:ar"])

    def test_pmtiles_rejects_duplicate_or_malformed_vector_layer_metadata(self):
        cases = [
            [{"id": "roads", "fields": {}}, {"id": "roads", "fields": {}}],
            [{"id": "", "fields": {}}],
            [{"id": "roads", "fields": []}],
            [{"id": "roads", "fields": {}, "minzoom": 12, "maxzoom": 4}],
            [{"id": "roads", "fields": {}, "minzoom": True}],
            [{"id": "roads", "fields": {}, "maxzoom": 31}],
        ]
        for layers in cases:
            with self.subTest(layers=layers):
                metadata = gzip.compress(json.dumps({"vector_layers": layers}).encode())
                header = bytearray(127)
                header[:7] = b"PMTiles"
                header[7] = 3
                struct.pack_into("<Q", header, 24, 127)
                struct.pack_into("<Q", header, 32, len(metadata))
                header[97] = 2
                header[99] = 1
                with self.assertRaises(ValueError):
                    inspect_pmtiles(bytes(header) + metadata)

    def test_pmtiles_rejects_bad_header_and_out_of_range_metadata(self):
        with self.assertRaisesRegex(ValueError, "version 3"):
            inspect_pmtiles(b"not pmtiles" + bytes(120))
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        struct.pack_into("<Q", header, 24, 127)
        struct.pack_into("<Q", header, 32, 100)
        with self.assertRaisesRegex(ValueError, "exceeds downloaded asset"):
            inspect_pmtiles(bytes(header))

    def test_pmtiles_rejects_gzip_metadata_decompression_bomb(self):
        expanded = b" " * (MAX_PMTILES_METADATA_BYTES + 1)
        compressed = gzip.compress(expanded)
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        struct.pack_into("<Q", header, 24, 127)
        struct.pack_into("<Q", header, 32, len(compressed))
        header[97] = 2
        header[99] = 1
        with self.assertRaisesRegex(ValueError, "16 MiB"):
            inspect_pmtiles(bytes(header) + compressed)

    def test_pmtiles_rejects_truncated_gzip_metadata(self):
        compressed = gzip.compress(b'{"vector_layers": []}')[:-4]
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        struct.pack_into("<Q", header, 24, 127)
        struct.pack_into("<Q", header, 32, len(compressed))
        header[97] = 2
        header[99] = 1
        with self.assertRaisesRegex(ValueError, "incomplete"):
            inspect_pmtiles(bytes(header) + compressed)

    def test_geoparquet_reports_schema_and_geometry_metadata(self):
        geo = {
            "version": "1.1.0",
            "primary_column": "geometry",
            "columns": {
                "geometry": {
                    "encoding": "WKB",
                    "geometry_types": ["LineString", "MultiLineString"],
                    "bbox": [51.0, 16.0, 60.0, 27.0]
                }
            }
        }
        schema = pa.schema([
            pa.field("osm_id", pa.int64()),
            pa.field("name", pa.string()),
            pa.field("geometry", pa.binary())
        ], metadata={b"geo": json.dumps(geo).encode("utf-8")})
        sink = io.BytesIO()
        pq.write_table(pa.Table.from_pylist([], schema=schema), sink)
        result = inspect_geoparquet(sink.getvalue())
        self.assertEqual(result["rowCount"], 0)
        self.assertEqual(result["primaryColumn"], "geometry")
        self.assertEqual(result["geometryColumns"]["geometry"]["geometryTypes"],
                         ["LineString", "MultiLineString"])
        self.assertEqual([x["name"] for x in result["columns"]],
                         ["osm_id", "name", "geometry"])

    def test_asset_download_rejects_untrusted_host_before_network(self):
        with self.assertRaisesRegex(ValueError, "untrusted data asset URL"):
            download_asset("https://example.com/data.pmtiles")

    def test_collection_asset_inspection_checks_size_and_digest(self):
        metadata = json.dumps({"vector_layers": [{"id": "roads", "fields": {"name": "String"}}]}).encode()
        compressed = gzip.compress(metadata)
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        struct.pack_into("<Q", header, 24, 127)
        struct.pack_into("<Q", header, 32, len(compressed))
        header[97] = 2
        header[99] = 1
        pmtiles = bytes(header) + compressed
        collection = {
            "sourceId": "hot-test",
            "assets": {
                "pmtiles": {"href": "https://production-raw-data-api.s3.amazonaws.com/test.pmtiles",
                            "fileSize": len(pmtiles)}
            }
        }
        result = inspect_hot_collections([collection],
            downloader=lambda _url, _hosts, _limit: pmtiles)
        asset = result[0]["assets"]["pmtiles"]
        self.assertEqual(asset["byteLength"], len(pmtiles))
        self.assertEqual(len(asset["sha256"]), 64)
        self.assertEqual(asset["inspection"]["vectorLayers"][0]["id"], "roads")

    def test_collection_asset_inspection_rejects_size_mismatch(self):
        collection = {"sourceId": "hot-test", "assets": {
            "pmtiles": {"href": "https://production-raw-data-api.s3.amazonaws.com/test.pmtiles",
                        "fileSize": 999}
        }}
        with self.assertRaisesRegex(ValueError, "size mismatch"):
            inspect_hot_collections([collection],
                downloader=lambda _url, _hosts, _limit: b"tiny")


    def test_catalog_discovery_inspects_pmtiles_and_geoparquet_for_every_collection(self):
        import gzip
        import json
        import struct
        from scripts.inspect_oman_assets import inspect_hot_collections

        metadata = gzip.compress(json.dumps({
            "vector_layers": [{"id": "roads", "fields": {"name": "String"}}]
        }).encode())
        header = bytearray(127)
        header[:7] = b"PMTiles"
        header[7] = 3
        struct.pack_into("<Q", header, 24, 127)
        struct.pack_into("<Q", header, 32, len(metadata))
        header[97] = 2
        header[99] = 1
        pmtiles = bytes(header) + metadata

        import io
        import pyarrow as pa
        import pyarrow.parquet as pq
        geo = {"version": "1.1.0", "primary_column": "geometry",
               "columns": {"geometry": {"encoding": "WKB", "geometry_types": ["LineString"]}}}
        schema = pa.schema([pa.field("name", pa.string()), pa.field("geometry", pa.binary())],
                           metadata={b"geo": json.dumps(geo).encode()})
        sink = io.BytesIO()
        pq.write_table(pa.Table.from_pylist([], schema=schema), sink)
        parquet = sink.getvalue()
        payloads = {"pmtiles": pmtiles, "geoparquet": parquet}
        catalog_items = [
            {"collectionId": "hotosm_omn_roads", "itemId": "roads-v1",
             "assets": {k: {"href": f"https://production-raw-data-api.s3.amazonaws.com/{k}",
                            "fileSize": len(v)} for k, v in payloads.items()}},
            {"collectionId": "hotosm_omn_buildings", "itemId": "buildings-v1",
             "assets": {k: {"href": f"https://production-raw-data-api.s3.amazonaws.com/{k}",
                            "fileSize": len(v)} for k, v in payloads.items()}},
        ]
        inputs = [{
            "sourceId": item["collectionId"],
            "collectionId": item["collectionId"],
            "itemId": item["itemId"],
            "assets": item["assets"],
        } for item in catalog_items]
        results = inspect_hot_collections(
            inputs, downloader=lambda url, _hosts, _limit: payloads[url.rsplit("/", 1)[-1]])
        self.assertEqual([r["sourceId"] for r in results],
                         ["hotosm_omn_roads", "hotosm_omn_buildings"])
        for result in results:
            self.assertEqual(result["assets"]["pmtiles"]["inspection"]["vectorLayers"][0]["id"], "roads")
            self.assertEqual(result["assets"]["geoparquet"]["inspection"]["rowCount"], 0)



if __name__ == "__main__":
    unittest.main()
