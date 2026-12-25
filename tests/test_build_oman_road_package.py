import hashlib, json, tempfile, unittest, zipfile
from pathlib import Path
from scripts.build_oman_road_package import (
    build_package, make_manifest, validate_pmtiles_layout, validate_vector_inspection,
    write_package, GLYPH_RANGES, EXPECTED_COLLECTIONS
)

def fake_pmtiles(layer, fields):
    import gzip, struct
    metadata = gzip.compress(json.dumps({"vector_layers":[{"id":layer,"fields":{f:"String" for f in fields}}]}).encode())
    header=bytearray(127); header[:7]=b"PMTiles"; header[7]=3
    struct.pack_into("<Q",header,8,127); struct.pack_into("<Q",header,16,1)
    struct.pack_into("<Q",header,24,128); struct.pack_into("<Q",header,32,len(metadata))
    struct.pack_into("<Q",header,40,128+len(metadata)); struct.pack_into("<Q",header,48,0)
    struct.pack_into("<Q",header,56,128+len(metadata)); struct.pack_into("<Q",header,64,0)
    struct.pack_into("<Q",header,72,1); header[97]=2; header[99]=1
    header[100]=0; header[101]=12
    return bytes(header)+b"x"+metadata

def fixture(collection_id, size):
    expected=EXPECTED_COLLECTIONS[collection_id]
    classification=expected["classification"]
    return {"collectionId":collection_id,"license":"ODbL-1.0",
        "availabilityStatus":"published_assets_found","itemId":collection_id+"-osm",
        "itemDatetime":"2026-11-04T00:00:00Z","assets":{"pmtiles":{
            "href":"https://production-raw-data-api.s3.amazonaws.com/"+expected["file"],"fileSize":size}}}

def inspection(collection_id):
    expected=EXPECTED_COLLECTIONS[collection_id]
    classification=expected["classification"]
    return {"format":"PMTiles","version":3,"tileType":"mvt","minZoom":0,"maxZoom":12,
        "vectorLayers":[{"id":expected["layer"],"fields":["id",classification,"name","name_ar","name_en"]}],
        "metadata":{"tilestats":{"layers":[{"layer":expected["layer"],"count":123}]}}}

class OmanRoadPackageTests(unittest.TestCase):
    def test_validates_both_source_layers_and_name_fields(self):
        for collection_id in EXPECTED_COLLECTIONS:
            self.assertEqual(validate_vector_inspection(inspection(collection_id),collection_id)["id"],
                EXPECTED_COLLECTIONS[collection_id]["layer"])

    def test_rejects_wrong_layer_classification_and_missing_names(self):
        for collection_id in EXPECTED_COLLECTIONS:
            x=inspection(collection_id); x["vectorLayers"][0]["id"]="wrong"
            with self.assertRaisesRegex(ValueError,"source layer"): validate_vector_inspection(x,collection_id)
            x=inspection(collection_id); x["vectorLayers"][0]["fields"]=["id"]
            with self.assertRaisesRegex(ValueError,"classification"): validate_vector_inspection(x,collection_id)

    def test_manifest_records_all_licensed_sources_and_distinct_label_layers(self):
        collections={}; data={}
        for key in EXPECTED_COLLECTIONS:
            raw=fake_pmtiles(EXPECTED_COLLECTIONS[key]["layer"],
                ["id",EXPECTED_COLLECTIONS[key]["classification"],"name","name_ar","name_en"])
            c=fixture(key,len(raw)); a=c["assets"]["pmtiles"]
            collections[key]=c; data[key]=(a,raw,inspection(key))
        glyph={r:b"glyph-"+r.encode() for r in GLYPH_RANGES}
        manifest=make_manifest(collections,data,glyph)
        self.assertEqual(len(manifest["assets"]),len(EXPECTED_COLLECTIONS))
        self.assertEqual({a["sourceLayer"] for a in manifest["assets"]},
            {e["layer"] for e in EXPECTED_COLLECTIONS.values()})
        self.assertEqual({s["license"] for s in manifest["sources"]},{"ODbL-1.0","SIL Open Font License 1.1"})
        water=next(a for a in manifest["assets"] if a["sourceLayer"]=="waterways")
        labels = {label["geometryType"]: label for label in water["labelLayers"]}
        self.assertEqual(set(labels), {"LineString", "Point", "Polygon"})
        self.assertEqual(labels["LineString"]["placement"], "line-center")
        self.assertEqual(labels["Point"]["placement"], "point")
        self.assertEqual(labels["Polygon"]["placement"], "point")
        for label in labels.values():
            self.assertEqual(label["field"], "name_ar")
            self.assertEqual(label["fallbackField"], "name_en")
            self.assertEqual(label["maxZoom"], 22)
        self.assertEqual(len(manifest["glyphs"]["files"]),len(GLYPH_RANGES))

    def test_writes_all_vector_assets_to_importer_compatible_zip(self):
        collections={}; data={}
        for key in EXPECTED_COLLECTIONS:
            raw=fake_pmtiles(EXPECTED_COLLECTIONS[key]["layer"],
                ["id",EXPECTED_COLLECTIONS[key]["classification"],"name","name_ar","name_en"])
            c=fixture(key,len(raw)); collections[key]=c
            data[key]=(c["assets"]["pmtiles"],raw,inspection(key))
        glyph={r:b"glyph-"+r.encode() for r in GLYPH_RANGES}
        manifest=make_manifest(collections,data,glyph)
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/"package.zip"; write_package(p,manifest,data,glyph)
            with zipfile.ZipFile(p) as z:
                self.assertIn("assets/oman-roads.pmtiles",z.namelist())
                self.assertIn("assets/oman-waterways.pmtiles",z.namelist())
                self.assertEqual({a["sourceLayer"] for a in json.loads(z.read("manifest.json"))["assets"]},
                {e["layer"] for e in EXPECTED_COLLECTIONS.values()})

    def test_build_downloads_only_the_verified_releases(self):
        raws={key:fake_pmtiles(EXPECTED_COLLECTIONS[key]["layer"],
            ["id",EXPECTED_COLLECTIONS[key]["classification"],"name","name_ar","name_en"])
            for key in EXPECTED_COLLECTIONS}
        collections=[fixture(key,len(raws[key])) for key in EXPECTED_COLLECTIONS]
        urls=[]
        def download(url,*_):
            urls.append(url)
            return next(raws[key] for key in raws if EXPECTED_COLLECTIONS[key]["file"] in url)
        with tempfile.TemporaryDirectory() as tmp:
            result=build_package({"sources":[],"region":{"id":"OMN"}},Path(tmp)/"p.zip",
                discover=lambda _ : collections,downloader=download,
                glyph_downloader=lambda url,*_:b"glyph-"+url.rsplit("/",1)[-1].encode())
            self.assertEqual(set(result["collections"]),set(EXPECTED_COLLECTIONS))
            self.assertEqual(len(urls),len(EXPECTED_COLLECTIONS))
            with zipfile.ZipFile(Path(tmp)/"p.zip") as archive:
                self.assertIn("assets/oman-waterways.pmtiles",archive.namelist())

    def test_package_writer_verifies_stored_asset_and_glyph_hashes(self):
        collections = {}; data = {}
        for key in EXPECTED_COLLECTIONS:
            raw = fake_pmtiles(EXPECTED_COLLECTIONS[key]["layer"],
                ["id", "highway" if key == "hotosm_omn_roads" else "waterway", "name", "name_ar", "name_en"])
            c = fixture(key, len(raw)); collections[key] = c
            data[key] = (c["assets"]["pmtiles"], raw, inspection(key))
        glyph = {r: b"glyph-" + r.encode() for r in GLYPH_RANGES}
        manifest = make_manifest(collections, data, glyph)
        with tempfile.TemporaryDirectory() as tmp:
            output = Path(tmp) / "package.zip"
            output.write_bytes(b"previous-valid-package")
            broken = json.loads(json.dumps(manifest))
            broken["assets"][0]["sha256"] = "0" * 64
            with self.assertRaisesRegex(ValueError, "asset hash mismatch"):
                write_package(output, broken, data, glyph)
            self.assertEqual(output.read_bytes(), b"previous-valid-package")
            self.assertFalse(output.with_suffix(".zip.tmp").exists())

            broken_glyph = json.loads(json.dumps(manifest))
            broken_glyph["glyphs"]["files"][0]["sha256"] = "f" * 64
            with self.assertRaisesRegex(ValueError, "glyph hash mismatch"):
                write_package(output, broken_glyph, data, glyph)
            self.assertEqual(output.read_bytes(), b"previous-valid-package")

    def test_rejects_invalid_pmtiles_section_ranges(self):
        h=bytearray(127); h[:7]=b"PMTiles"; h[7]=3
        with self.assertRaisesRegex(ValueError,"ranges"): validate_pmtiles_layout(bytes(h))

if __name__=="__main__": unittest.main()
