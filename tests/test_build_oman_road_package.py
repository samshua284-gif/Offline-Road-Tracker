import hashlib, json, tempfile, unittest, zipfile
from pathlib import Path
from scripts.build_oman_road_package import (
    build_package, make_manifest, validate_pmtiles_layout, validate_road_inspection, write_package,
    GLYPH_RANGES
)

def fake_pmtiles():
    import gzip, struct
    metadata = gzip.compress(json.dumps({"vector_layers":[{"id":"roads","fields":{
        "id":"String","highway":"String","name":"String","name_ar":"String","name_en":"String"}}]}).encode())
    header=bytearray(127); header[:7]=b"PMTiles"; header[7]=3
    struct.pack_into("<Q",header,8,127); struct.pack_into("<Q",header,16,1)
    struct.pack_into("<Q",header,24,128); struct.pack_into("<Q",header,32,len(metadata))
    struct.pack_into("<Q",header,40,128+len(metadata)); struct.pack_into("<Q",header,48,0)
    struct.pack_into("<Q",header,56,128+len(metadata)); struct.pack_into("<Q",header,64,0)
    struct.pack_into("<Q",header,72,1); header[97]=2; header[99]=1
    header[100]=0; header[101]=12
    return bytes(header)+b"x"+metadata

class OmanRoadPackageTests(unittest.TestCase):
    def collection(self,size):
        return {"collectionId":"hotosm_omn_roads","license":"ODbL-1.0",
            "availabilityStatus":"published_assets_found","itemId":"hotosm_omn_roads-osm",
            "itemDatetime":"2026-11-04T00:00:00Z","assets":{"pmtiles":{
                "href":"https://production-raw-data-api.s3.amazonaws.com/roads.pmtiles","fileSize":size}}}
    def inspection(self):
        return {"format":"PMTiles","version":3,"tileType":"mvt","minZoom":0,"maxZoom":12,
            "vectorLayers":[{"id":"roads","fields":["id","highway","name","name_ar","name_en"]}],
            "metadata":{"tilestats":{"layers":[{"count":123}]}}}
    def test_validates_roads_layer_and_name_fields(self):
        self.assertEqual(validate_road_inspection(self.inspection())["id"],"roads")
    def test_rejects_wrong_layer_and_missing_names(self):
        x=self.inspection(); x["vectorLayers"][0]["id"]="transport"
        with self.assertRaisesRegex(ValueError,"roads"): validate_road_inspection(x)
        x=self.inspection(); x["vectorLayers"][0]["fields"]=["id","highway"]
        with self.assertRaisesRegex(ValueError,"name fields"): validate_road_inspection(x)
    def test_manifest_has_provenance_and_digest(self):
        data=b"verified PMTiles bytes"; m=make_manifest(self.collection(len(data)),{
            "href":"https://production-raw-data-api.s3.amazonaws.com/roads.pmtiles","fileSize":len(data)},
            data,self.inspection(),{r:b"glyph-"+r.encode() for r in GLYPH_RANGES})
        self.assertEqual(m["layerType"],"road"); self.assertEqual(m["assets"][0]["sourceLayer"],"roads")
        self.assertEqual(m["assets"][0]["sha256"],hashlib.sha256(data).hexdigest())
        self.assertEqual(m["sources"][0]["license"],"ODbL-1.0")
        self.assertIn("name_ar",m["dataQuality"]["availableNameFields"])
        self.assertEqual(m["assets"][0]["labelLayers"][0]["field"],"name_ar")
        self.assertEqual(m["assets"][0]["labelLayers"][0]["fallbackField"],"name_en")
        self.assertEqual(m["assets"][0]["labelLayers"][0]["placement"],"line-center")
        self.assertEqual(len(m["glyphs"]["files"]),len(GLYPH_RANGES))
    def test_rejects_wrong_license_and_size(self):
        data=b"abc"; c=self.collection(4)
        with self.assertRaisesRegex(ValueError,"size"): make_manifest(c,{"href":"https://x","fileSize":4},data,self.inspection(),{r:b"glyph-"+r.encode() for r in GLYPH_RANGES})
        c=self.collection(3); c["license"]="unknown"
        with self.assertRaisesRegex(ValueError,"licence"): make_manifest(c,{"href":"https://x"},data,self.inspection(),{r:b"glyph-"+r.encode() for r in GLYPH_RANGES})
    def test_writes_importer_compatible_zip(self):
        data=b"pmtiles-placeholder"; m={"packageSchemaVersion":1,"packageId":"oman-roads-osm",
            "version":"2026.11.04","region":"OM","layerType":"road",
            "sources":[{"id":"hot","name":"HOT roads","url":"https://example.org/roads","release":"r1",
                "license":"ODbL-1.0","attribution":"© OpenStreetMap contributors"}],
            "assets":[{"file":"oman-roads.pmtiles","role":"vector","sourceId":"hot","sourceLayer":"roads",
                "sha256":hashlib.sha256(data).hexdigest()}]}
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/"package.zip"; write_package(p,m,data,{})
            with zipfile.ZipFile(p) as z:
                self.assertEqual(set(z.namelist()),{"manifest.json","assets/oman-roads.pmtiles"})
                self.assertEqual(json.loads(z.read("manifest.json"))["packageId"],"oman-roads-osm")
                self.assertEqual(z.read("assets/oman-roads.pmtiles"),data)
    def test_build_downloads_only_verified_road_release(self):
        data=fake_pmtiles(); c=self.collection(len(data))
        with tempfile.TemporaryDirectory() as tmp:
            result=build_package({"sources":[],"region":{"id":"OMN"}},Path(tmp)/"p.zip",
                discover=lambda _:[c],downloader=lambda *_:data,
                glyph_downloader=lambda url,*_:b"glyph-"+url.rsplit("/",1)[-1].encode())
            self.assertEqual(result["sourceLayer"],"roads"); self.assertTrue(Path(tmp,"p.zip").is_file())
            with zipfile.ZipFile(Path(tmp)/"p.zip") as archive:
                self.assertEqual(archive.read("assets/oman-roads.pmtiles"),data)
                self.assertEqual(len([n for n in archive.namelist() if n.endswith(".pbf")]),len(GLYPH_RANGES))
    def test_rejects_invalid_pmtiles_section_ranges(self):
        h=bytearray(127); h[:7]=b"PMTiles"; h[7]=3
        with self.assertRaisesRegex(ValueError,"ranges"): validate_pmtiles_layout(bytes(h))

if __name__=="__main__": unittest.main()
