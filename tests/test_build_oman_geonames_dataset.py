import io
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from scripts.build_oman_geonames_dataset import SOURCE_ID, build_package, records_to_rows


def row(gid, name, feature_class, feature_code, country="OM", aliases=""):
    fields = [
        gid, name, name, aliases, "22.0", "58.0", feature_class, feature_code,
        country, "", "", "", "", "", "0", "", "", "Asia/Muscat", "2026-12-01"
    ]
    return "\t".join(fields)


class GeoNamesOmanDatasetTests(unittest.TestCase):
    def test_selects_named_mountains_and_hydrography_without_fabricating_geometry(self):
        text = "\n".join([
            row("100", "Jabal Example", "T", "MT", aliases="Jebel Example,جبل المثال"),
            row("101", "Wadi Example", "H", "WAD", aliases="Wadi Alias"),
            row("102", "Town Example", "P", "P.PPL"),
            row("103", "Foreign Peak", "T", "PK", country="AE"),
        ])
        rows = records_to_rows(text)
        self.assertEqual({item[1] for item in rows}, {"Jabal Example", "Wadi Example"})
        self.assertTrue(all(item[7] == SOURCE_ID for item in rows))
        self.assertEqual({item[4] for item in rows}, {"mountain:T.MT", "waterway:H.WAD"})
        jabal = next(item for item in rows if item[1] == "Jabal Example")
        self.assertEqual(jabal[6], "جبل المثال")  # Arabic source name verbatim
        aliases = json.loads(jabal[11])
        self.assertEqual([a["name"] for a in aliases], ["Jebel Example"])

    def test_dedupes_same_name_same_place_keeps_far_namesake(self):
        rows = records_to_rows("\n".join([
            row("200", "Same Name", "T", "PK"),
            row("201", "Same Name", "T", "PK"),
            row("202", "Same Name", "T", "PK").replace("22.0", "24.0"),
        ]))
        self.assertEqual(len(rows), 2)

    def test_rejects_duplicate_source_ids_and_invalid_coordinates(self):
        with self.assertRaisesRegex(ValueError, "Duplicate GeoNames"):
            records_to_rows("\n".join([
                row("300", "One", "T", "PK"),
                row("300", "Two", "T", "PK"),
            ]))
        invalid = row("301", "Bad", "H", "WAD").replace("22.0", "nan")
        with self.assertRaisesRegex(ValueError, "coordinates"):
            records_to_rows(invalid)

    def test_limits_aliases_and_preserves_unknown_language(self):
        aliases = ",".join(f"Alias {index}" for index in range(30))
        records = records_to_rows(row("400", "Primary", "T", "HLL", aliases=aliases))
        alias_records = json.loads(records[0][11])
        self.assertEqual(len(alias_records), 20)
        self.assertTrue(all(item["language"] == "" and item["type"] == "other" for item in alias_records))

    def test_builds_verified_importer_compatible_package(self):
        source_text = row("500", "Wadi Test", "H", "WAD", aliases="Alternate")
        archive_buffer = io.BytesIO()
        with zipfile.ZipFile(archive_buffer, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            archive.writestr("OM.txt", source_text + "\n")
            archive.writestr("readme.txt", "GeoNames test fixture")
        with tempfile.TemporaryDirectory() as tmp:
            output = Path(tmp) / "geonames.zip"
            manifest = build_package(output, archive_buffer.getvalue(), "Mon, 01 Dec 2026 00:00:00 GMT")
            self.assertEqual(manifest["featureCount"], 1)
            with zipfile.ZipFile(output) as package:
                self.assertEqual(set(package.namelist()), {"manifest.json", "places.tsv"})
                self.assertEqual(json.loads(package.read("manifest.json"))["sources"][0]["license"], "CC-BY")

    def test_rejects_unexpected_archive_inventory(self):
        archive_buffer = io.BytesIO()
        with zipfile.ZipFile(archive_buffer, "w") as archive:
            archive.writestr("OM.txt", row("600", "Wadi", "H", "WAD"))
            archive.writestr("../evil.txt", "bad")
        with tempfile.TemporaryDirectory() as tmp:
            with self.assertRaisesRegex(ValueError, "inventory"):
                build_package(Path(tmp) / "bad.zip", archive_buffer.getvalue())


if __name__ == "__main__":
    unittest.main()
