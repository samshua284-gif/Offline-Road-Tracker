import json
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CATALOG = ROOT / "data" / "sources" / "global-map-layers.json"


class GlobalMapLayerCatalogTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.catalog = json.loads(CATALOG.read_text(encoding="utf-8"))
        cls.sources = {item["id"]: item for item in cls.catalog["sources"]}

    def test_exactly_four_distinct_map_types_and_package_roles(self):
        layers = {item["id"]: item for item in self.catalog["mapTypes"]}
        self.assertEqual(set(layers), {"road", "satellite", "hybrid", "terrain"})
        self.assertEqual(layers["road"]["requiredRoles"], ["vector"])
        self.assertEqual(layers["satellite"]["requiredRoles"], ["raster"])
        self.assertEqual(set(layers["hybrid"]["requiredRoles"]), {"raster", "vector"})
        self.assertEqual(layers["terrain"]["requiredRoles"], ["raster-dem"])

    def test_all_preferred_sources_are_declared(self):
        for layer in self.catalog["mapTypes"]:
            for source_id in layer["preferredSources"]:
                self.assertIn(source_id, self.sources, (layer["id"], source_id))

    def test_every_source_has_license_and_attribution(self):
        for source in self.catalog["sources"]:
            self.assertTrue(source.get("license"), source["id"])
            self.assertTrue(source.get("licenseUrl", "").startswith("https://"), source["id"])
            self.assertTrue(source.get("attribution"), source["id"])
            self.assertTrue(source.get("url", "").startswith("https://"), source["id"])

    def test_satellite_resolution_is_not_overstated(self):
        sentinel = self.sources["sentinel-2-l2a"]
        landsat = self.sources["landsat-collection-2"]
        self.assertEqual(sentinel["nativeResolutionMetres"]["RGB"], 10)
        self.assertEqual(landsat["nativeResolutionMetres"]["multispectral"], 30)

    def test_terrain_model_types_and_resolution_are_explicit(self):
        self.assertEqual(self.sources["copernicus-dem-glo30"]["elevationModelType"], "DSM")
        self.assertEqual(self.sources["copernicus-dem-glo30"]["nativeResolutionMetres"], 30)
        self.assertEqual(self.sources["copernicus-dem-glo90"]["nativeResolutionMetres"], 90)

    def test_hybrid_reuses_the_standalone_layer_releases(self):
        hybrid = next(x for x in self.catalog["mapTypes"] if x["id"] == "hybrid")
        self.assertIn("satellite-raster", hybrid["styleProfile"]["drawOrder"])
        self.assertIn("road-lines", hybrid["styleProfile"]["drawOrder"])
        self.assertIn("reuse the exact imagery and vector dataset releases", hybrid["styleProfile"]["identity"])

    def test_each_asset_requires_traceable_provenance(self):
        rules = self.catalog["packageRules"]
        self.assertEqual(set(rules["eachAssetMustInclude"]), {"file", "role", "sourceId", "sha256"})
        self.assertEqual(set(rules["eachSourceMustInclude"]), {"id", "name", "url", "release", "license", "attribution"})
        self.assertIn("exactly one source record", rules["assetSourceReference"])
        self.assertEqual(set(self.catalog["packageRules"]["road"]), {"vector"})
        self.assertEqual(set(self.catalog["packageRules"]["satellite"]), {"raster"})
        self.assertEqual(set(self.catalog["packageRules"]["hybrid"]), {"raster", "vector"})
        self.assertEqual(set(self.catalog["packageRules"]["terrain"]), {"raster-dem"})


if __name__ == "__main__":
    unittest.main()
