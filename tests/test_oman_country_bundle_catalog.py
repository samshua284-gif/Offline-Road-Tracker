import unittest
from scripts.merge_oman_country_bundle_catalog import merge_catalog
from scripts.build_oman_country_bundle import validate_hybrid_provenance

class CountryBundleCatalogTests(unittest.TestCase):
    def setUp(self):
        self.catalog={"schemaVersion":1,"region":"OM","packages":[
            {"layerType":layer,"packageId":"oman-"+layer} for layer in ("road","satellite","hybrid","terrain")
        ]}
        self.metadata={"region":"OM","bundleId":"oman-complete-offline-map","version":"1+2+3+4",
            "url":"https://github.com/example/release/oman-country-bundle.zip","sha256":"a"*64,
            "sizeBytes":300000000,"packages":[{"layerType":x} for x in ("road","satellite","hybrid","terrain")]}
    def test_accepts_hybrid_built_from_current_road_and_satellite(self):
        manifests={
            "road":{"packageId":"oman-road"},
            "satellite":{"packageId":"oman-satellite"},
            "hybrid":{"dataQuality":{"roadPackageId":"oman-road","satellitePackageId":"oman-satellite"}}
        }
        validate_hybrid_provenance(manifests)
    def test_rejects_stale_hybrid_source_package(self):
        manifests={
            "road":{"packageId":"oman-road-new"},
            "satellite":{"packageId":"oman-satellite"},
            "hybrid":{"dataQuality":{"roadPackageId":"oman-road-old","satellitePackageId":"oman-satellite"}}
        }
        with self.assertRaisesRegex(ValueError,"Hybrid package is stale"):
            validate_hybrid_provenance(manifests)
    def test_adds_bundle_without_replacing_layer_catalog(self):
        result=merge_catalog(self.catalog,self.metadata)
        self.assertEqual({x["layerType"] for x in result["packages"]},{"road","satellite","hybrid","terrain"})
        self.assertEqual(result["countryBundle"]["sha256"],"a"*64)
    def test_rejects_missing_layer(self):
        self.metadata["packages"].pop()
        with self.assertRaises(ValueError): merge_catalog(self.catalog,self.metadata)
    def test_rejects_invalid_checksum(self):
        self.metadata["sha256"]="bad"
        with self.assertRaises(ValueError): merge_catalog(self.catalog,self.metadata)
if __name__=="__main__": unittest.main()
