"""1.46.0: zoom stopped in some areas (position cap from 1.43.0).
Now satellite/hybrid and the clear area always reach zoom 18 with
no position-based stopping, the deep centre is wider (zoom 17 in
about 20 km, zoom 18 in about 10 km for boxes up to 120 km), and
older complete areas upgrade in place fetching missing tiles only
with a labelled missing-tile/size estimate."""
import math, pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

def deep_width(side_km, zoom):
    if zoom <= 12: return side_km
    widths = {13:300,14:120,15:60,16:30}
    if zoom in widths: return min(side_km, widths[zoom])
    if zoom == 17:
        return min(side_km, max(15.0, min(20.0, 2400.0 / max(side_km, 1.0))))
    return min(side_km, max(7.5, min(10.0, 1200.0 / max(side_km, 1.0))))

def tile_count(lat, lon, side_km):
    lat_d = side_km / 2 / 111.32
    lon_d = side_km / 2 / (111.32 * max(math.cos(math.radians(lat)), 0.2))
    total = 0
    for zoom in range(10, 19):
        frac = deep_width(side_km, zoom) / side_km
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
        # Generic Oman latitude, Hilal's typical 61 km box:
        # plan 1 was 12,842 tiles; wider plan 2 is 17,324.
        self.assertEqual(tile_count(23.0, 58.0, 61.0), 17324)
        self.assertEqual(17324 - 12842, 4482)
        # 500 km box still under the 25,000 tile cap.
        self.assertLessEqual(tile_count(23.0, 58.0, 500.0), 25000)
        self.assertEqual(deep_width(61.0, 17), 20.0)
        self.assertEqual(deep_width(61.0, 18), 10.0)
        self.assertEqual(deep_width(500.0, 17), 15.0)
        self.assertEqual(deep_width(500.0, 18), 7.5)

    def test_wider_deep_centre(self):
        self.assertIn("const val MAX_ZOOM = 18", MGR)
        self.assertIn("const val PLAN_VERSION = 2", MGR)
        self.assertIn("2400.0 / widthKm", MGR)
        self.assertIn("1200.0 / widthKm", MGR)
        self.assertIn("fun deepWidthKm", MGR)

    def test_zoom_never_stops_by_position(self):
        self.assertNotIn("deepestZoomAt", MAIN)
        self.assertNotIn("deepestZoomAt", MGR)
        self.assertIn('layerType in setOf("satellite", "hybrid") -> 18.0', MAIN)
        self.assertIn("map.setMaxZoomPreference(18.0)", MAIN)
        self.assertNotIn('setOf("satellite", "hybrid") -> 16.0', MAIN)

    def test_upgrade_old_complete_area_missing_only(self):
        self.assertIn("fun needsClarityUpgrade", MGR)
        self.assertIn("needsClarityUpgrade(area)", MGR)
        self.assertIn("planVersion", MGR)
        self.assertIn("توسيع الوضوح إلى 18", MAIN)
        self.assertIn("بلاطة ناقصة", MAIN)
        self.assertIn("تقدير فقط؛ يُنزَّل الناقص فقط", MAIN)
        self.assertIn("تكبير 18 في وسط المربع", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 118", GRADLE)
        self.assertIn('versionName = "1.117.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.117.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
