"""Regression tests for the 1.1.0 field faults fixed in 1.2.0.

1. Re-importing the bundled place packages over an existing index failed
   with UNIQUE constraint places.id because replacement deleted by the
   per-feature source_id column instead of name_source.
2. Geometry, landmarks and labels vanished when zooming past the tile
   maximum because style sources declared no maxzoom, so MapLibre
   requested tiles the package does not contain instead of overzooming.
"""
import pathlib
import sqlite3
import unittest
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
DB_KT = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
         / "OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
MANAGER_KT = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
              / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
MAIN_KT = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
           / "MainActivity.kt").read_text(encoding="utf-8")


def import_rows(db, rows, replace_sources):
    """Mirror the Kotlin importTsv replacement + conflict guard."""
    placeholders = ",".join("?" for _ in replace_sources)
    db.execute(
        f"DELETE FROM places WHERE name_source IN ({placeholders})",
        replace_sources)
    for row_id, name, name_source, source_id in rows:
        db.execute("DELETE FROM places WHERE id = ?", (row_id,))
        db.execute(
            "INSERT INTO places(id,name,name_source,source_id) VALUES(?,?,?,?)",
            (row_id, name, name_source, source_id))


class ReimportTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.execute(
            "CREATE TABLE places(id INTEGER PRIMARY KEY, name TEXT,"
            " name_source TEXT, source_id TEXT)")

    def test_reimport_same_package_twice(self):
        rows = [(1, "a", "hot-osm-oman-populated-places", "node/1"),
                (2, "b", "hot-osm-oman-waterways", "way/2")]
        sources = ["hot-osm-oman-populated-places",
                   "hot-osm-oman-waterways"]
        import_rows(self.db, rows, sources)
        import_rows(self.db, rows, sources)  # must not raise UNIQUE
        self.assertEqual(
            self.db.execute("SELECT COUNT(*) FROM places").fetchone()[0], 2)

    def test_cross_package_id_collision_replaces(self):
        import_rows(self.db, [(1, "old", "geonames-oman", "g1")],
                    ["geonames-oman"])
        import_rows(self.db, [(1, "new", "hot-osm-oman-waterways", "w1")],
                    ["hot-osm-oman-waterways"])
        self.assertEqual(
            self.db.execute("SELECT name FROM places").fetchall(),
            [("new",)])

    def test_kotlin_deletes_by_name_source_not_source_id(self):
        self.assertIn('db.delete("places", "name_source IN', DB_KT)
        self.assertNotIn('db.delete("places", "source_id IN', DB_KT)
        self.assertIn('db.delete("places", "id = ?"', DB_KT)


class OverzoomTest(unittest.TestCase):
    def test_style_source_declares_pmtiles_zoom_range(self):
        self.assertIn("pmtilesZoomRange(file)", MANAGER_KT)
        self.assertIn('source.put("minzoom", if (role == "raster-dem") 0 else tileMinZoom)', MANAGER_KT)
        self.assertIn('.put("maxzoom", tileMaxZoom)', MANAGER_KT)
        self.assertIn("header[100]", MANAGER_KT)
        self.assertIn("header[101]", MANAGER_KT)

    def test_label_layers_visible_to_zoom_24(self):
        self.assertIn('maxOf(label.getDouble("maxZoom"), 24.0)', MANAGER_KT)
        self.assertIn('.put("maxzoom", 24.0)', MAIN_KT)
        self.assertIn('.put("maxzoom", 24)', MAIN_KT)  # GeoJSON source

    def test_road_package_tiles_end_at_zoom_12(self):
        package = ROOT / "dist" / "oman-road-package.zip"
        if not package.exists():
            self.skipTest("built road package not present locally")
        with zipfile.ZipFile(package) as archive:
            for name in archive.namelist():
                if name.endswith(".pmtiles"):
                    header = archive.read(name)[:127]
                    self.assertEqual(header[:7], b"PMTiles")
                    self.assertEqual(header[101], 12, name)


class SeedOnceTest(unittest.TestCase):
    def test_seed_guard_and_no_raw_error(self):
        self.assertIn("PLACES_SEED_VERSION", MAIN_KT)
        self.assertIn("seedNeeded", MAIN_KT)
        self.assertNotIn("تعذر تحديث فهرس الأماكن دون إنترنت: ${", MAIN_KT)


if __name__ == "__main__":
    unittest.main()
