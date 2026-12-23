import json
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
REGISTRY = ROOT / "data" / "sources" / "oman-geographic-sources.json"


class OmanGeographicRegistryPolicyTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.registry = json.loads(REGISTRY.read_text(encoding="utf-8"))
        cls.sources = {item["id"]: item for item in cls.registry["sources"]}

    def test_waterway_source_preserves_real_geometry_and_name_fields(self):
        source = self.sources["hot-osm-oman-waterways"]
        self.assertEqual(source["collectionId"], "hotosm_omn_waterways")
        self.assertTrue({"name", "name_ar", "name_en"}.issubset(set(source["nameFields"])))
        geometry = source["geometryPolicy"]
        self.assertTrue(geometry["retainOriginalGeometry"])
        self.assertTrue({"LineString", "MultiLineString", "Polygon", "MultiPolygon"}.issubset(
            set(geometry["allow"])
        ))
        self.assertIn("Do not relabel streams as wadis", geometry["note"])

    def test_geonames_points_are_never_promoted_to_lines_or_areas(self):
        source = self.sources["geonames-oman"]
        self.assertEqual(source["geometryPolicy"]["sourceGeometry"], "Point")
        self.assertIn("Do not fabricate lines or polygons",
                      source["geometryPolicy"]["note"])
        self.assertIn("H.WAD", source["featureClasses"]["hydrography"])
        self.assertIn("T.MT", source["featureClasses"]["mountains"])

    def test_official_names_remain_unresolved_until_redistribution_is_verified(self):
        unresolved = {item["id"]: item for item in self.registry["unresolvedSources"]}
        official = unresolved["oman-official-geographic-names"]
        self.assertEqual(official["status"], "not-yet-verified-for-redistribution")
        self.assertIn("official Arabic names", official["purpose"])
        self.assertTrue(self.registry["policy"]["neverInventArabicNames"])
        self.assertTrue(self.registry["policy"]["onlyDisplaySourceBackedNames"])


if __name__ == "__main__":
    unittest.main()
