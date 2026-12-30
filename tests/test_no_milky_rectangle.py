"""1.46.0: milky rectangle around Oman (field screenshot).

Low-zoom raster tiles drawn far beyond Oman showed their opaque
pale fill as a rectangle. Raster/DEM sources now declare the pack's
true PMTiles bounds so imagery stops at the pack edge, the
outside-Oman mask outer ring is a regional rectangle MapLibre
reliably fills (not a world polygon), and mask/background/land
colours match the world base exactly so no edge shows.
"""
import json
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
       / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
ASSET = ROOT / "app/src/main/assets/world-base.geojson"


class NoMilkyRectangleTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 161", GRADLE)
        self.assertIn('versionName = "1.160.0"', GRADLE)

    def test_raster_clipped_to_pack_bounds(self):
        self.assertIn('if (role == "raster" || role == "raster-dem")', MGR)
        self.assertIn('source.put("bounds", JSONArray(bounds))', MGR)

    def test_mask_regional_and_colours_match_base(self):
        fc = json.loads(ASSET.read_text(encoding="utf-8"))
        mask = [f for f in fc["features"]
                if f["properties"]["kind"] == "outside-oman-mask"][0]
        outer = mask["geometry"]["coordinates"][0]
        lons = [c[0] for c in outer]
        lats = [c[1] for c in outer]
        # Regional, covering Oman and its pack tiles, not world-size.
        self.assertLessEqual(min(lons), 52)
        self.assertGreaterEqual(max(lons), 60)
        self.assertLess(max(lons) - min(lons), 90)
        self.assertGreaterEqual(len(mask["geometry"]["coordinates"]), 3)
        # Mask sea colour equals background sea colour; land fill is
        # the same below and above imagery: seamless edges.
        self.assertEqual(MGR.count('"#A9C9DA"'), 2)
        self.assertEqual(MGR.count('"fill-color", "#EDE6D6"'), 1)
        self.assertIn('worldBaseLayers(aboveImagery = true)', MGR)
        self.assertIn('worldBaseLayers(aboveImagery = false)', MGR)


if __name__ == "__main__":
    unittest.main()
