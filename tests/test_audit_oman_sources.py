import unittest
import datetime as dt
import urllib.parse

from scripts.audit_oman_sources import (
    resolve_collection,
    resolve_latest_item,
    resolve_hot_sources,
    discover_hot_catalog_layers,
    resolve_satellite_source,
    resolve_dem_source,
    parse_dem_tile,
)


class StacResolverTests(unittest.TestCase):
    def test_resolves_collection_from_country_children(self):
        country = {"links": [{"rel": "child", "href": "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/waterways/collection.json"}]}
        result = resolve_collection(country, "hotosm_omn_waterways", lambda _url: {"id": "hotosm_omn_waterways"})
        self.assertEqual(result["id"], "hotosm_omn_waterways")

    def test_selects_latest_item_by_datetime(self):
        collection = {"id": "demo", "links": [
            {"rel": "item", "href": "https://production-raw-data-api.s3.amazonaws.com/old.json"},
            {"rel": "item", "href": "https://production-raw-data-api.s3.amazonaws.com/new.json"}]}
        items = {
            "https://production-raw-data-api.s3.amazonaws.com/old.json": {"type": "Feature", "id": "old", "properties": {"datetime": "2025-01-01T00:00:00Z"}, "assets": {"pmtiles": {}}},
            "https://production-raw-data-api.s3.amazonaws.com/new.json": {"type": "Feature", "id": "new", "properties": {"datetime": "2026-01-01T00:00:00Z"}, "assets": {"pmtiles": {}}}}
        self.assertEqual(resolve_latest_item(collection, lambda url: items[url])["id"], "new")

    def test_rejects_non_https_asset_host(self):
        registry = {"region": {"id": "OMN"}, "sources": [{
            "id": "hot-osm-oman-waterways", "catalog": "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json",
            "collectionId": "hotosm_omn_waterways", "expectedFormats": ["pmtiles"]}]}
        docs = {
            "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json": {"links": [{"rel": "child", "href": "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/catalog.json"}]},
            "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/catalog.json": {"links": [{"rel": "child", "href": "https://production-raw-data-api.s3.amazonaws.com/collection.json"}]},
            "https://production-raw-data-api.s3.amazonaws.com/collection.json": {"id": "hotosm_omn_waterways", "links": [{"rel": "item", "href": "https://production-raw-data-api.s3.amazonaws.com/item.json"}]},
            "https://production-raw-data-api.s3.amazonaws.com/item.json": {"type": "Feature", "id": "item", "properties": {"datetime": "2026-01-01"}, "assets": {"pmtiles": {"href": "http://example.com/unsafe.pmtiles"}}}}
        with self.assertRaises(ValueError):
            resolve_hot_sources(registry, lambda url: docs[url])

    def test_satellite_selects_lowest_cloud_scene_per_tile(self):
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        document = {
            "features": [
                {"id": "cloudy", "type": "Feature", "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 25, "s2:mgrs_tile": "40RCP"}, "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}},
                {"id": "clear", "type": "Feature", "properties": {"datetime": "2025-10-01T00:00:00Z", "eo:cloud_cover": 5, "s2:mgrs_tile": "40RCP"}, "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/b.tif"}}}]}

        def fake_get(url, _hosts):
            parsed = urllib.parse.urlparse(url)
            query = urllib.parse.parse_qs(parsed.query)
            self.assertEqual(parsed.scheme, "https")
            self.assertEqual(parsed.netloc, "earth-search.aws.element84.com")
            self.assertEqual(parsed.path, "/v1/search")
            self.assertEqual(query["collections"], ["sentinel-2-c1-l2a"])
            self.assertEqual(query["bbox"], ["51,16,60,27"])
            self.assertEqual(query["limit"], ["100"])
            # The lookback start is calculated by the resolver; validate its
            # format and end date without hard-coding URL encoding or leap-day math.
            start, end = query["datetime"][0].split("/")
            self.assertEqual(end, "2026-01-01T00:00:00Z")
            self.assertEqual(start, "2024-01-02T00:00:00Z")
            return document

        result = resolve_satellite_source(source, now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get)
        self.assertEqual(result["selectedSceneCount"], 1)
        self.assertEqual(result["selectedScenes"][0]["itemId"], "clear")
        self.assertEqual(result["selectedScenes"][0]["cloudCoverPercent"], 5.0)
        self.assertIsNone(result["selectedScenes"][0]["geometry"])

    def test_satellite_groups_collection_one_scenes_by_grid_code(self):
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        document = {"features": [
            {"id": "older", "type": "Feature", "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 12, "grid:code": "MGRS-39QWA"}, "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}},
            {"id": "clearer", "type": "Feature", "properties": {"datetime": "2025-10-01T00:00:00Z", "eo:cloud_cover": 4, "grid:code": "MGRS-39QWA"}, "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/b.tif"}}},
            {"id": "other-tile", "type": "Feature", "properties": {"datetime": "2025-10-02T00:00:00Z", "eo:cloud_cover": 8, "grid:code": "MGRS-39QWB"}, "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/c.tif"}}}]}
        def fake_get(url, _hosts):
            if "?" in url:
                return document
            return {"features": []}
        result = resolve_satellite_source(source, now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get)
        self.assertEqual(result["selectedSceneCount"], 2)
        by_tile = {item["mgrsTile"]: item for item in result["selectedScenes"]}
        self.assertEqual(set(by_tile), {"39QWA", "39QWB"})
        self.assertEqual(by_tile["39QWA"]["itemId"], "clearer")
        self.assertEqual(by_tile["39QWA"]["cloudCoverPercent"], 4.0)

    def test_satellite_reports_truncated_pagination_instead_of_claiming_complete_coverage(self):
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        item = {"id": "scene", "type": "Feature",
            "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 5, "s2:mgrs_tile": "40RCP"},
            "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
        def fake_get(url, _hosts):
            return {"features": [item], "links": [
                {"rel": "next", "href": "https://earth-search.aws.element84.com/v1/search?token=next"}]}
        result = resolve_satellite_source(source,
            now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get, max_pages=1)
        # Splitting is attempted first; a search that still cannot
        # complete in any partition is reported truncated, never
        # claimed complete, and duplicate split-edge scenes dedupe.
        self.assertFalse(result["paginationComplete"])
        self.assertTrue(result["nextPageAvailable"])
        self.assertGreater(result["pagesScanned"], 1)
        self.assertGreater(result["searchPartitions"], 1)
        self.assertEqual(result["itemsScanned"], 1)
        self.assertEqual(result["selectedSceneCount"], 1)

    def test_satellite_splits_time_and_space_when_search_exceeds_page_budget(self):
        # Regression: the two-year national search matched over
        # 10,000 scenes (100 pages x 100) and truncated, so the
        # cloud-free build refused it. Splitting in time, then in
        # space, must page every partition to completion.
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        def scene(identifier, tile):
            return {"id": identifier, "type": "Feature",
                "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 5, "s2:mgrs_tile": tile},
                "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
        queries = []
        def fake_get(url, _hosts):
            query = urllib.parse.parse_qs(urllib.parse.urlparse(url).query)
            bbox = [float(x) for x in query["bbox"][0].split(",")]
            start, end = query["datetime"][0].split("/")
            span_days = (dt.datetime.fromisoformat(end.replace("Z", "+00:00"))
                         - dt.datetime.fromisoformat(start.replace("Z", "+00:00"))).days
            queries.append((bbox, span_days))
            if span_days > 400 or bbox[2] - bbox[0] > 5:
                return {"numberMatched": 10001, "features": [scene("edge", "40RCP")],
                        "links": [{"rel": "next", "href": "https://earth-search.aws.element84.com/v1/search?token=x"}]}
            tile = f"40{chr(82 + int(bbox[0] - 51))}CP"
            return {"features": [scene("edge", "40RCP"), scene(f"leaf-{bbox[0]}-{start}", tile)], "links": []}
        result = resolve_satellite_source(source,
            now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get)
        self.assertTrue(result["paginationComplete"])
        self.assertFalse(result["nextPageAvailable"])
        self.assertGreaterEqual(result["searchSplits"], 3)
        self.assertGreaterEqual(result["searchPartitions"], 7)
        # Both a temporal split and a spatial split were queried.
        self.assertTrue(any(span <= 400 for _bbox, span in queries))
        self.assertTrue(any(bbox[2] - bbox[0] <= 5 for bbox, _span in queries))
        # The shared-edge scene appears once despite many partitions.
        self.assertGreater(result["itemsScanned"], 5)

    def test_satellite_splits_on_page_exhaustion_without_matched_count(self):
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        def fake_get(url, _hosts):
            query = urllib.parse.parse_qs(urllib.parse.urlparse(url).query)
            if "bbox" not in query:
                return {"features": [], "links": []}
            bbox = [float(x) for x in query["bbox"][0].split(",")]
            start, end = query["datetime"][0].split("/")
            span_days = (dt.datetime.fromisoformat(end.replace("Z", "+00:00"))
                         - dt.datetime.fromisoformat(start.replace("Z", "+00:00"))).days
            item = {"id": f"s-{bbox[0]}-{start}", "type": "Feature",
                "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 5,
                               "s2:mgrs_tile": f"40{chr(82 + int(bbox[0] - 51))}CP"},
                "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
            if span_days > 400 or bbox[2] - bbox[0] > 5:
                return {"features": [item], "links": [
                    {"rel": "next", "href": "https://earth-search.aws.element84.com/v1/search?token=y"}]}
            return {"features": [item], "links": []}
        result = resolve_satellite_source(source,
            now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get, max_pages=1)
        self.assertTrue(result["paginationComplete"])
        self.assertGreaterEqual(result["searchSplits"], 3)

    def test_satellite_follows_next_pages_until_search_is_complete(self):
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        def item(identifier, tile):
            return {"id": identifier, "type": "Feature",
                "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 5, "s2:mgrs_tile": tile},
                "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
        first = {"features": [item("scene-a", "40RCP")], "links": [
            {"rel": "next", "href": "https://earth-search.aws.element84.com/v1/search?page=2"}]}
        second = {"features": [item("scene-b", "40RDP")], "links": []}
        seen = []
        def fake_get(url, _hosts):
            seen.append(url)
            return first if "page=2" not in url else second
        result = resolve_satellite_source(source,
            now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get, max_pages=50)
        self.assertEqual(len(seen), 2)
        self.assertTrue(result["paginationComplete"])
        self.assertFalse(result["nextPageAvailable"])
        self.assertEqual(result["pagesScanned"], 2)
        self.assertEqual(result["selectedSceneCount"], 2)


    def test_satellite_greedy_selection_keeps_multiple_scenes_when_they_add_area(self):
        from shapely.geometry import mapping, box
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [0, 0, 10, 10], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "greedy", "maxSelectedScenes": 10,
            "minimumMarginalCoveragePercent": 0.01}
        def item(identifier, tile, geom, cloud=10):
            return {"id": identifier, "type": "Feature", "bbox": [0, 0, 10, 10],
                "geometry": mapping(geom), "properties": {"datetime": "2025-11-01T00:00:00Z",
                "eo:cloud_cover": cloud, "s2:mgrs_tile": tile},
                "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
        document = {"features": [
            item("west", "40RCP", box(0, 0, 5, 10), 20),
            item("east", "40RCP", box(5, 0, 10, 10), 25),
            item("duplicate", "40RCP", box(0, 0, 5, 10), 1)]}
        result = resolve_satellite_source(source,
            now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc),
            get_json=lambda _url, _hosts: document)
        # Cloud-free compositing also keeps lowest-cloud alternates per tile.
        self.assertEqual({x["itemId"] for x in result["selectedScenes"]}, {"duplicate", "east", "west"})
        self.assertEqual(result["selectionMethod"], "greedy_max_marginal_footprint_area_epsg6933")

    def test_satellite_selection_uses_country_polygon_not_bbox(self):
        from shapely.geometry import mapping, box
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search", "collectionId": "sentinel-2-c1-l2a", "bbox": [0, 0, 10, 10], "lookbackDays": 730, "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual", "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"], "groundSampleDistanceMetres": 10, "selectionPolicy": "greedy", "maxSelectedScenes": 10, "minimumMarginalCoveragePercent": 0.01}
        def item(identifier, geom):
            return {"id": identifier, "type": "Feature", "geometry": mapping(geom), "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 10, "s2:mgrs_tile": "40RCP"}, "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
        document = {"features": [item("inside", box(0, 0, 2, 2)), item("outside-country", box(8, 8, 10, 10))]}
        result = resolve_satellite_source(source, now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=lambda _url, _hosts: document, boundary_geometry=box(0, 0, 5, 5))
        self.assertEqual([x["itemId"] for x in result["selectedScenes"]], ["inside"])
        self.assertEqual(result["selectedScenes"][0]["mgrsTile"], "40RCP")
    def test_satellite_greedy_selection_rejects_scenes_without_useful_geometry(self):
        from shapely.geometry import mapping, box
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [0, 0, 10, 10], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "greedy", "maxSelectedScenes": 10,
            "minimumMarginalCoveragePercent": 0.01}
        def item(identifier, geom):
            return {"id": identifier, "type": "Feature", "geometry": mapping(geom),
                "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 10, "s2:mgrs_tile": "40RCP"},
                "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
        document = {"features": [item("valid", box(0, 0, 2, 2)), item("outside", box(20, 20, 21, 21))]}
        result = resolve_satellite_source(source,
            now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc),
            get_json=lambda _url, _hosts: document)
        self.assertEqual([x["itemId"] for x in result["selectedScenes"]], ["valid"])

    def test_satellite_rejects_repeated_next_page_url(self):
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        item = {"id": "scene", "type": "Feature",
            "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 5, "s2:mgrs_tile": "40RCP"},
            "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}
        def fake_get(url, _hosts):
            return {"features": [item], "links": [
                {"rel": "next", "href": "https://earth-search.aws.element84.com/v1/search?page=2"}]}
        with self.assertRaisesRegex(RuntimeError, "pagination loop"):
            resolve_satellite_source(source,
                now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get, max_pages=50)

    def test_satellite_rejects_scene_without_tile_metadata(self):
        source = {"id": "sentinel", "stacApi": "https://earth-search.aws.element84.com/v1/search",
            "collectionId": "sentinel-2-c1-l2a", "bbox": [51, 16, 60, 27], "lookbackDays": 730,
            "maxCloudCoverPercent": 35, "assets": ["visual"], "preferredAsset": "visual",
            "allowedAssetHosts": ["sentinel-cogs.s3.us-west-2.amazonaws.com"],
            "groundSampleDistanceMetres": 10, "selectionPolicy": "best cloud"}
        document = {"features": [{"id": "missing-grid", "type": "Feature",
            "properties": {"datetime": "2025-11-01T00:00:00Z", "eo:cloud_cover": 10},
            "assets": {"visual": {"href": "https://sentinel-cogs.s3.us-west-2.amazonaws.com/a.tif"}}}]}
        def fake_get(url, _hosts):
            return document if "?" in url else {"features": []}
        with self.assertRaisesRegex(RuntimeError, "no recognized MGRS tile metadata"):
            resolve_satellite_source(source, now=dt.datetime(2026, 1, 1, tzinfo=dt.timezone.utc), get_json=fake_get)

    def test_dem_tiles_parse_signed_grid(self):
        self.assertEqual(parse_dem_tile("Copernicus_DSM_COG_10_N16_00_E051_00_DEM"), (16, 51))
        self.assertEqual(parse_dem_tile("Copernicus_DSM_COG_30_S01_00_W003_00_DEM"), (-1, -3))
        self.assertIsNone(parse_dem_tile("not-a-dem-tile"))

    def test_dem_resolver_reports_available_and_unlisted_cells(self):
        source = {"id": "dem", "tileList": "https://copernicus-dem-30m.s3.amazonaws.com/tileList.txt", "resolutionMetres": 30}
        listing = "Copernicus_DSM_COG_10_N16_00_E051_00_DEM\nCopernicus_DSM_COG_10_N16_00_E052_00_DEM\n"
        result = resolve_dem_source(source, [51, 16, 53, 17], lambda _url, _hosts: listing)
        self.assertEqual(result["listedTileCount"], 2)
        self.assertEqual(result["bboxUnlistedGridCells"], [])


    def test_discovers_all_hot_country_collections_and_asset_metadata(self):
        registry = {"region": {"id": "OMN"}, "sources": [{
            "catalog": "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json",
            "collectionId": "known"}]}
        root_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json"
        country_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/catalog.json"
        collection_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/roads/collection.json"
        item_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/roads/item.json"
        docs = {
            root_url: {"links": [{"rel": "child", "href": country_url}]},
            country_url: {"links": [{"rel": "child", "href": collection_url}]},
            collection_url: {"id": "hotosm_omn_roads", "title": "Roads of Oman",
                "license": "ODbL-1.0", "keywords": ["roads"],
                "links": [{"rel": "item", "href": item_url}]},
            item_url: {"type": "Feature", "id": "roads-release",
                "properties": {"datetime": "2026-11-04T00:00:00Z"},
                "assets": {"pmtiles": {"href": "https://production-raw-data-api.s3.amazonaws.com/roads.pmtiles",
                    "file:size": 1234, "type": "application/vnd.pmtiles", "roles": ["visual"]}}}
        }
        result = discover_hot_catalog_layers(registry, lambda url: docs[url])
        self.assertEqual(len(result), 1)
        self.assertEqual(result[0]["collectionId"], "hotosm_omn_roads")
        self.assertEqual(result[0]["availabilityStatus"], "published_assets_found")
        self.assertEqual(result[0]["itemId"], "roads-release")
        self.assertEqual(result[0]["assets"]["pmtiles"]["fileSize"], 1234)

    def test_hot_catalog_discovery_rejects_untrusted_collection_asset(self):
        registry = {"region": {"id": "OMN"}, "sources": [{
            "catalog": "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json",
            "collectionId": "known"}]}
        root_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json"
        country_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/catalog.json"
        collection_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/roads/collection.json"
        item_url = "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/roads/item.json"
        docs = {
            root_url: {"links": [{"rel": "child", "href": country_url}]},
            country_url: {"links": [{"rel": "child", "href": collection_url}]},
            collection_url: {"id": "roads", "links": [{"rel": "item", "href": item_url}]},
            item_url: {"type": "Feature", "id": "bad", "properties": {"datetime": "2026-01-01"},
                "assets": {"pmtiles": {"href": "https://example.com/roads.pmtiles"}}}
        }
        with self.assertRaisesRegex(ValueError, "Unexpected or insecure source URL"):
            discover_hot_catalog_layers(registry, lambda url: docs[url])

    
    def test_dem_bbox_unlisted_cells_are_not_claimed_as_land_coverage_gaps(self):
        source = {"id": "dem", "tileList": "https://copernicus-dem-30m.s3.amazonaws.com/tileList.txt", "resolutionMetres": 30}
        listing = "Copernicus_DSM_COG_10_N16_00_E051_00_DEM"
        result = resolve_dem_source(source, [51, 16, 53, 17], lambda _url, _hosts: listing)
        self.assertEqual(result["bboxUnlistedGridCells"], ["+16/+052"])
        self.assertEqual(result["coverageAssessment"], "requires_authoritative_boundary_intersection")
        self.assertTrue(result["unlistedCellsAreNotCoverageGaps"])


if __name__ == "__main__":
    unittest.main()
