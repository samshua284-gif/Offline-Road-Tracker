"""1.43.0: last-zoom blur. Tiles ended at zoom 17 in the centre
15 km while display stretched to 18. Now zoom 18 in the centre
7.5 km, display capped at true downloaded detail by position,
whole box covered at lower zooms, old complete areas upgrade by
fetching only the missing deep tiles."""
import math, pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

def tile_count(lat, lon, side_km, max_zoom):
    lat_d = side_km / 2 / 111.32
    lon_d = side_km / 2 / (111.32 * max(math.cos(math.radians(lat)), 0.2))
    widths = {13:300,14:120,15:60,16:30,17:15,18:7.5}
    total = 0
    for zoom in range(10, max_zoom + 1):
        max_w = side_km if zoom <= 12 else min(side_km, widths[zoom])
        frac = max_w / side_km
        hl, ht = lon_d * frac, lat_d * frac
        n = 2 ** zoom
        def tx(lo): return min(max(math.floor((lo + 180) / 360 * n), 0), n - 1)
        def ty(la):
            rad = math.radians(max(min(la, 85.0511), -85.0511))
            return min(max(math.floor((1 - math.asinh(math.tan(rad)) / math.pi) / 2 * n), 0), n - 1)
        total += (tx(lon + hl) - tx(lon - hl) + 1) * (ty(lat - ht) - ty(lat + ht) + 1)
    return total

class Zoom18Test(unittest.TestCase):
    def test_measured_61km_impact(self):
        # Generic Oman latitude, Hilal's typical 61 km box.
        before = tile_count(23.0, 58.0, 61.0, 17)
        after = tile_count(23.0, 58.0, 61.0, 18)
        self.assertEqual(before, 9926)
        self.assertEqual(after, 12842)
        self.assertEqual(after - before, 2916)
        # 500 km box still under the 25,000 tile cap.
        self.assertLessEqual(tile_count(23.0, 58.0, 500.0, 18), 25000)

    def test_deep_centre_whole_box_lower(self):
        self.assertIn("const val MAX_ZOOM = 18", MGR)
        self.assertIn("zoom <= 12 -> widthKm", MGR)
        self.assertIn("else -> minOf(widthKm, 7.5)", MGR)
        self.assertIn("fun deepWidthKm", MGR)
        self.assertIn("fun deepestZoomAt", MGR)

    def test_display_capped_at_true_detail(self):
        self.assertIn("deepestZoomAt(", MAIN)
        self.assertIn("lastAppliedMaxZoom", MAIN)
        self.assertNotIn("map.setMaxZoomPreference(18.0)", MAIN)
        self.assertIn("standaloneClearArea.maxZoom.toDouble()", MAIN)

    def test_upgrade_old_complete_area(self):
        self.assertIn("area.maxZoom < MAX_ZOOM", MGR)
        self.assertIn("val upgrading", MGR)
        self.assertIn("ترقية الوضوح إلى 18", MAIN)
        self.assertIn("تكبير 18 في وسط المربع", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 45", GRADLE)
        self.assertIn('versionName = "1.44.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.44.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
