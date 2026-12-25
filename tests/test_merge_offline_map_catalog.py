import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path
from scripts.merge_offline_map_catalog import build_entry, merge, load_existing, validate_entry


def package(path, layer="road", package_id="oman-roads"):
    data = b"verified-pmtiles-placeholder-for-unit-test"
    import hashlib
    manifest = {
        "packageSchemaVersion": 1, "packageId": package_id,
        "version": "2026.12.25", "region": "OM", "layerType": layer,
        "sources": [{"id": "test-source", "name": "Test source", "release": "2026-12-25"}],
        "assets": [{"file": "assets/map.pmtiles", "sha256": hashlib.sha256(data).hexdigest()}]
    }
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("manifest.json", json.dumps(manifest))
        z.writestr("assets/map.pmtiles", data)


class CatalogMergeTests(unittest.TestCase):
    def entry(self, layer):
        return {"layerType": layer, "packageId": "oman-" + layer,
            "version": "2026.12.25", "region": "OM",
            "url": "https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/oman-" + layer + ".zip",
            "sha256": "a" * 64}

    def test_merging_road_preserves_other_published_layers(self):
        existing = {"schemaVersion": 1, "region": "OM",
            "packages": [self.entry("satellite"), self.entry("terrain")]}
        result = merge(existing, self.entry("road"))
        self.assertEqual({p["layerType"] for p in result["packages"]}, {"road", "satellite", "terrain"})

    def test_same_layer_is_replaced_without_duplicates(self):
        old = self.entry("road")
        new = dict(old, version="2026.12.26", sha256="b" * 64)
        result = merge({"schemaVersion": 1, "region": "OM", "packages": [old]}, new)
        self.assertEqual(len(result["packages"]), 1)
        self.assertEqual(result["packages"][0]["sha256"], "b" * 64)

    def test_rejects_non_official_urls_and_bad_hashes(self):
        bad = self.entry("road")
        bad["url"] = "https://example.com/package.zip"
        with self.assertRaises(ValueError): validate_entry(bad)
        bad = self.entry("road")
        bad["sha256"] = "not-a-hash"
        with self.assertRaises(ValueError): validate_entry(bad)

    def test_build_entry_checks_zip_asset_hash_and_manifest(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "layer.zip"
            package(path, "satellite")
            entry = build_entry(path, "https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/oman-satellite-package.zip")
            self.assertEqual(entry["layerType"], "satellite")
            self.assertEqual(entry["sha256"], hashlib.sha256(path.read_bytes()).hexdigest())
            self.assertEqual(entry["dataUpdatedAt"], "2026.12.25")
            self.assertEqual(entry["sourceReleases"], ["Test source: 2026-12-25"])

    def test_build_entry_resolves_asset_basename_under_package_assets_directory(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "layer.zip"
            data = b"realistic-assets-directory-layout"
            manifest = {
                "packageSchemaVersion": 1, "packageId": "oman-roads",
                "version": "2026.12.25", "region": "OM", "layerType": "road",
                "sources": [{"id": "test-source", "name": "Test source", "release": "2026-12-25"}],
                "assets": [{"file": "oman-roads.pmtiles", "sha256": hashlib.sha256(data).hexdigest()}]
            }
            with zipfile.ZipFile(path, "w") as z:
                z.writestr("manifest.json", json.dumps(manifest))
                z.writestr("assets/oman-roads.pmtiles", data)
            entry = build_entry(path, "https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/oman-roads.zip")
            self.assertEqual(entry["layerType"], "road")

    def test_build_entry_rejects_tampered_asset(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "layer.zip"
            package(path)
            with zipfile.ZipFile(path, "a") as z:
                z.writestr("assets/map.pmtiles", b"tampered")
            with self.assertRaises((ValueError, KeyError)):
                build_entry(path, "https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/oman-road.zip")

    def test_existing_catalog_rejects_duplicate_layers(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "catalog.json"
            e = self.entry("road")
            path.write_text(json.dumps({"schemaVersion": 1, "region": "OM", "packages": [e, e]}))
            with self.assertRaises(ValueError):
                load_existing(path)


if __name__ == "__main__":
    unittest.main()
