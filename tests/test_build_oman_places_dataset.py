import hashlib, json, tempfile, unittest, zipfile
from pathlib import Path
from shapely.geometry import LineString, Point, Polygon
from shapely import wkb

from scripts.build_oman_places_dataset import (
    SOURCE_ID, make_manifest, make_tsv, records_to_rows, write_package,
)


def feature(fid, name, geometry, **extra):
    return {"id": fid, "name": name, "name_en": extra.get("name_en", ""),
            "name_ar": extra.get("name_ar", ""), "name_latin": extra.get("name_latin", ""),
            "waterway": extra.get("waterway", "wadi"), "geom": wkb.dumps(geometry)}


class OmanPlacesDatasetTests(unittest.TestCase):
    def test_extracts_search_coordinates_without_replacing_source_geometry(self):
        rows = records_to_rows([
            feature("way/1", "Wadi Example", LineString([(55, 20), (57, 22)])),
            feature("node/2", "Ain Example", Point(56, 21)),
            feature("relation/3", "Khawr Example", Polygon([(55,20),(57,20),(57,22),(55,22),(55,20)])),
        ])
        self.assertEqual(len(rows), 3)
        by_name = {row[1]: row for row in rows}
        self.assertEqual((float(by_name["وادي Example"][2]), float(by_name["وادي Example"][3])), (21.0, 56.0))
        self.assertEqual((float(by_name["Ain Example"][2]), float(by_name["Ain Example"][3])), (21.0, 56.0))
        self.assertEqual((float(by_name["Khawr Example"][2]), float(by_name["Khawr Example"][3])), (21.0, 56.0))

    def test_clips_search_geometry_to_verified_country_polygon(self):
        boundary = Polygon([(55, 19), (56, 19), (56, 21), (55, 21), (55, 19)])
        rows = records_to_rows([
            feature("way/in", "Inside Wadi", LineString([(55.2, 19.5), (55.8, 20.5)])),
            feature("way/cross", "Crossing Wadi", LineString([(54.5, 20), (55.5, 20)])),
            feature("way/out", "Outside Wadi", LineString([(57, 20), (58, 20)])),
        ], boundary=boundary)
        by_name = {row[1]: row for row in rows}
        self.assertEqual(set(by_name), {"وادي Inside Wadi", "وادي Crossing Wadi"})
        self.assertGreaterEqual(float(by_name["وادي Crossing Wadi"][3]), 55.0)
        self.assertLessEqual(float(by_name["وادي Crossing Wadi"][3]), 56.0)

    def test_uses_stable_source_identity_not_name_for_deduplication(self):
        records = [
            feature("way/11", "Same Name", LineString([(55,20),(56,21)])),
            feature("way/12", "Same Name", LineString([(57,22),(58,23)])),
            feature("way/11", "Same Name", LineString([(55,20),(56,21)])),
        ]
        rows = records_to_rows(records)
        self.assertEqual(len(rows), 2)
        self.assertNotEqual(rows[0][0], rows[1][0])

    def test_arabic_name_and_aliases_are_source_backed(self):
        rows = records_to_rows([
            feature("way/22", "Wadi Name", LineString([(55,20),(56,21)]),
                    name_en="Wadi Name", name_ar="وادي المثال", name_latin="Wadi Al Mithal")
        ])
        self.assertEqual(rows[0][6], "وادي المثال")
        self.assertEqual(rows[0][7], SOURCE_ID)
        aliases = json.loads(rows[0][11])
        self.assertEqual({item["name"] for item in aliases}, {"وادي Al Mithal"})
        self.assertTrue(all(item["source"] == SOURCE_ID and item["sourceId"] == "way/22" for item in aliases))

    def test_ignores_unnamed_features_and_rejects_missing_identity_or_geometry(self):
        self.assertEqual(records_to_rows([feature("way/31", "", LineString([(55,20),(56,21)]))]), [])
        with self.assertRaisesRegex(ValueError, "source feature ID"):
            records_to_rows([feature("", "Named", Point(55,20))])
        with self.assertRaisesRegex(ValueError, "WKB geometry"):
            records_to_rows([{"id":"way/32","name":"Named","geom":None}])

    def test_package_manifest_hash_and_importer_compatible_shape(self):
        rows = records_to_rows([feature("way/44", "Wadi Test", LineString([(55,20),(56,21)]))])
        tsv = make_tsv(rows)
        manifest = make_manifest(tsv, len(rows), "hot-waterways (2026-11-04)", "2026-11-04")
        self.assertEqual(manifest["sha256"], hashlib.sha256(tsv).hexdigest())
        self.assertEqual(manifest["sources"][0]["license"], "ODbL-1.0")
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "places.zip"
            write_package(path, manifest, tsv)
            with zipfile.ZipFile(path) as archive:
                self.assertEqual(set(archive.namelist()), {"manifest.json", "places.tsv"})
                self.assertEqual(json.loads(archive.read("manifest.json"))["featureCount"], 1)
                self.assertEqual(len(archive.read("places.tsv").decode("utf-8").splitlines()[1].split("\t")), 12)

    def test_package_writer_verifies_stored_tsv_hash_and_preserves_previous_package(self):
        rows = records_to_rows([feature("way/45", "Wadi Integrity", LineString([(55,20),(56,21)]))])
        tsv = make_tsv(rows)
        manifest = make_manifest(tsv, len(rows), "hot-waterways (2026-11-04)", "2026-11-04")
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "places.zip"
            path.write_bytes(b"previous-valid-package")
            invalid = dict(manifest, sha256="0" * 64)
            with self.assertRaisesRegex(ValueError, "TSV hash"):
                write_package(path, invalid, tsv)
            self.assertEqual(path.read_bytes(), b"previous-valid-package")
            self.assertFalse(path.with_suffix(".zip.tmp").exists())

    def test_package_writer_checks_actual_row_count_and_duplicate_ids(self):
        rows = records_to_rows([feature("way/47", "Wadi Count", LineString([(55,20),(56,21)]))])
        tsv = make_tsv(rows)
        manifest = make_manifest(tsv, len(rows) + 1, "hot-waterways", "2026-11-04")
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "places.zip"
            with self.assertRaisesRegex(ValueError, "row count"):
                write_package(path, manifest, tsv)
            duplicate_tsv = make_tsv(rows + [rows[0]])
            duplicate_manifest = make_manifest(duplicate_tsv, 2, "hot-waterways", "2026-11-04")
            with self.assertRaisesRegex(ValueError, "duplicate place ID"):
                write_package(path, duplicate_manifest, duplicate_tsv)

    def test_package_writer_rejects_invalid_search_coordinates(self):
        rows = records_to_rows([feature("way/48", "Wadi Coordinates", LineString([(55,20),(56,21)]))])
        rows[0][2] = "nan"
        tsv = make_tsv(rows)
        manifest = make_manifest(tsv, 1, "hot-waterways", "2026-11-04")
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(ValueError, "invalid coordinates"):
                write_package(Path(tmp) / "places.zip", manifest, tsv)

    def test_package_writer_rejects_invalid_manifest_feature_count(self):
        rows = records_to_rows([feature("way/46", "Wadi Count", LineString([(55,20),(56,21)]))])
        tsv = make_tsv(rows)
        manifest = make_manifest(tsv, len(rows), "hot-waterways (2026-11-04)", "2026-11-04")
        manifest["featureCount"] = -1
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(ValueError, "feature count"):
                write_package(Path(tmp) / "places.zip", manifest, tsv)


if __name__ == "__main__":
    unittest.main()
