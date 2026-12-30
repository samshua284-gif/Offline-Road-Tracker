import hashlib, json, tempfile, unittest, zipfile
from pathlib import Path
from scripts.build_oman_hybrid_package import build, read_package

def pmtiles(kind):
    b=bytearray(130); b[:7]=b"PMTiles"; b[7]=3
    for off,val in ((8,127),(16,1),(24,128),(32,1),(40,129),(48,0),(56,129),(64,1),(72,1)):
        b[off:off+8]=val.to_bytes(8,"little")
    b[99]=kind; b[100]=5; b[101]=11
    return bytes(b)

def make(path,layer):
    role="vector" if layer=="road" else "raster"
    fname="oman-roads.pmtiles" if layer=="road" else "oman-satellite.pmtiles"
    data=pmtiles(1 if layer=="road" else 2)
    source={"id":"roads" if layer=="road" else "sat","name":"Source","url":"https://example.org/data",
      "release":"2026-12-25","license":"Open","attribution":"Source"}
    manifest={"packageSchemaVersion":1,"packageId":"oman-"+layer,"version":"2026.12.25",
      "region":"OM","layerType":layer,"sources":[source],
      "assets":[{"file":fname,"role":role,"sourceId":source["id"],"sha256":hashlib.sha256(data).hexdigest()}]}
    files={"manifest.json":json.dumps(manifest).encode(),"assets/"+fname:data}
    if layer=="road":
        water=pmtiles(1)
        manifest["assets"].append({"file":"oman-waterways.pmtiles","role":"vector","sourceId":"roads",
            "sourceLayer":"waterways","sha256":hashlib.sha256(water).hexdigest()})
        files["manifest.json"]=json.dumps(manifest).encode()
        files["assets/oman-waterways.pmtiles"]=water
        glyph=b"glyph"; manifest["glyphs"]={"template":"glyphs/{fontstack}/{range}.pbf",
          "fontStack":"Noto Sans Regular","sourceId":"roads","files":[{"file":"glyphs/Noto Sans Regular/0-255.pbf","sha256":hashlib.sha256(glyph).hexdigest()}]}
        files["manifest.json"]=json.dumps(manifest).encode(); files["glyphs/Noto Sans Regular/0-255.pbf"]=glyph
    with zipfile.ZipFile(path,"w") as z:
        for n,d in files.items(): z.writestr(n,d)

class HybridTests(unittest.TestCase):
    def test_builds_hybrid_package(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t); make(p/"r.zip","road"); make(p/"s.zip","satellite")
            result=build(p/"r.zip",p/"s.zip",p/"h.zip")
            self.assertEqual({x["role"] for x in result["assets"]},{"vector","raster"})
            with zipfile.ZipFile(p/"h.zip") as z:
                m=json.loads(z.read("manifest.json")); self.assertEqual(m["layerType"],"hybrid")
                self.assertEqual(len(m["assets"]),3); self.assertTrue(any(n.startswith("glyphs/") for n in z.namelist()))
                self.assertEqual(m["dataUpdatedAt"],"2026.12.25")
    def test_consume_sources_frees_downloaded_zips(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t); make(p/"r.zip","road"); make(p/"s.zip","satellite")
            build(p/"r.zip",p/"s.zip",p/"h.zip",consume_sources=True)
            self.assertFalse((p/"r.zip").exists())
            self.assertFalse((p/"s.zip").exists())
            self.assertTrue((p/"h.zip").exists())
    def test_rejects_wrong_layer(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t)/"x.zip"; make(p,"satellite")
            with self.assertRaises(ValueError): read_package(p,"road")
    def test_rejects_tampered_asset(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t)/"x.zip"; make(p,"road")
            with zipfile.ZipFile(p,"a") as z: z.writestr("assets/oman-roads.pmtiles",b"tampered")
            with self.assertRaises((ValueError,KeyError)): read_package(p,"road")
    def test_conflicting_shared_source_is_namespaced_without_breaking_assets(self):
        with tempfile.TemporaryDirectory() as t:
            p=Path(t); make(p/"r.zip","road"); make(p/"s.zip","satellite")
            with zipfile.ZipFile(p/"s.zip") as z:
                files={name:z.read(name) for name in z.namelist()}
            m=json.loads(files["manifest.json"])
            m["sources"][0]["id"]="roads"
            m["assets"][0]["sourceId"]="roads"
            m["sources"][0]["license"]="Different license"
            files["manifest.json"]=json.dumps(m).encode()
            with zipfile.ZipFile(p/"s-rebuilt.zip","w") as z:
                for name,data in files.items(): z.writestr(name,data)
            (p/"s.zip").unlink()
            (p/"s-rebuilt.zip").rename(p/"s.zip")
            result=build(p/"r.zip",p/"s.zip",p/"h.zip")
            with zipfile.ZipFile(p/"h.zip") as z:
                m=json.loads(z.read("manifest.json"))
                self.assertIn("satellite-roads",{x["id"] for x in m["sources"]})
                self.assertEqual(m["assets"][-1]["sourceId"],"satellite-roads")
if __name__=="__main__": unittest.main()
