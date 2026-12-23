import unittest

from scripts.audit_oman_sources import (
    resolve_collection,
    resolve_latest_item,
    resolve_hot_sources,
)


class StacResolverTests(unittest.TestCase):
    def test_resolves_collection_from_country_children(self):
        country = {"links": [
            {"rel": "child", "href": "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/waterways/collection.json"}
        ]}
        collection = {"id": "hotosm_omn_waterways"}
        result = resolve_collection(country, "hotosm_omn_waterways", lambda _url: collection)
        self.assertEqual(result["id"], "hotosm_omn_waterways")

    def test_selects_latest_item_by_datetime(self):
        collection = {"id": "demo", "links": [
            {"rel": "item", "href": "https://production-raw-data-api.s3.amazonaws.com/old.json"},
            {"rel": "item", "href": "https://production-raw-data-api.s3.amazonaws.com/new.json"},
        ]}
        items = {
            "https://production-raw-data-api.s3.amazonaws.com/old.json": {
                "type": "Feature", "id": "old", "properties": {"datetime": "2025-01-01T00:00:00Z"}, "assets": {"pmtiles": {}}
            },
            "https://production-raw-data-api.s3.amazonaws.com/new.json": {
                "type": "Feature", "id": "new", "properties": {"datetime": "2026-01-01T00:00:00Z"}, "assets": {"pmtiles": {}}
            },
        }
        result = resolve_latest_item(collection, lambda url: items[url])
        self.assertEqual(result["id"], "new")

    def test_rejects_non_https_asset_host(self):
        registry = {
            "region": {"id": "OMN"},
            "sources": [{
                "id": "hot-osm-oman-waterways", "catalog": "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json",
                "collectionId": "hotosm_omn_waterways", "expectedFormats": ["pmtiles"]
            }]
        }
        root = {"links": [{"rel": "child", "href": "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/catalog.json"}]}
        country = {"links": [{"rel": "child", "href": "https://production-raw-data-api.s3.amazonaws.com/collection.json"}]}
        collection = {"id": "hotosm_omn_waterways", "links": [{"rel": "item", "href": "https://production-raw-data-api.s3.amazonaws.com/item.json"}]}
        item = {"type": "Feature", "id": "item", "properties": {"datetime": "2026-01-01"}, "assets": {
            "pmtiles": {"href": "http://example.com/unsafe.pmtiles"}
        }}
        docs = {
            "https://production-raw-data-api.s3.amazonaws.com/ISO3/catalog.json": root,
            "https://production-raw-data-api.s3.amazonaws.com/ISO3/OMN/catalog.json": country,
            "https://production-raw-data-api.s3.amazonaws.com/collection.json": collection,
            "https://production-raw-data-api.s3.amazonaws.com/item.json": item,
        }
        with self.assertRaises(ValueError):
            resolve_hot_sources(registry, lambda url: docs[url])


if __name__ == "__main__":
    unittest.main()
