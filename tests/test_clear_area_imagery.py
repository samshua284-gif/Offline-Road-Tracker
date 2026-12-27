"""1.29.0: clear downloaded areas like Guardian, from offline settings."""
import math, pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

def tile_count(lat, lon, radius_km):
    total = 0
    for zoom in range(12, 18):
        r = min(radius_km, 10.0) if zoom >= 17 else min(radius_km, 15.0) if zoom == 16 else radius_km
        lat_d = r / 111.32
        lon_d = r / (111.32 * max(math.cos(math.radians(lat)), 0.2))
        n = 2 ** zoom
        def tx(lo): return min(max(math.floor((lo + 180) / 360 * n), 0), n - 1)
        def ty(la):
            rad = math.radians(max(min(la, 85.0511), -85.0511))
            return min(max(math.floor((1 - math.asinh(math.tan(rad)) / math.pi) / 2 * n), 0), n - 1)
        total += (tx(lon + lon_d) - tx(lon - lon_d) + 1) * (ty(lat - lat_d) - ty(lat + lat_d) + 1)
    return total

class ClearAreaTest(unittest.TestCase):
    def test_tile_plan_under_cap(self):
        # Generic Oman latitude; deep zoom tapers so 25 km stays downloadable.
        for radius in (5.0, 10.0, 25.0):
            count = tile_count(23.0, 58.0, radius)
            self.assertGreater(count, 100)
            self.assertLessEqual(count, 12000, (radius, count))
        self.assertGreater(tile_count(23.0, 58.0, 10.0), tile_count(23.0, 58.0, 5.0))

    def test_user_initiated_area_only(self):
        self.assertIn("World_Imagery/MapServer/tile", MGR)
        self.assertIn("MAX_ZOOM = 17", MGR)
        self.assertIn("MAX_TILES = 12_000", MGR)
        self.assertIn("Esri, Maxar, Earthstar Geographics", MGR)
        self.assertIn("clear-areas", MGR)
        # Never merged into the public country pack.
        self.assertNotIn("clear-areas", (ROOT/"scripts/build_oman_satellite_package.py").read_text(encoding="utf-8"))

    def test_settings_and_layers(self):
        self.assertIn("مناطق واضحة كالحارس", MAIN)
        self.assertIn("تنزيل منطقة واضحة حول مركز الخريطة", MAIN)
        self.assertIn("عرض المنطقة", MAIN)
        self.assertIn('layerType in setOf("satellite", "hybrid")', MAIN)
        self.assertIn('"clear-area-imagery"', MAIN)
        self.assertIn("active_clear_area_id", MAIN)
        # 1.28.0 fixes preserved.
        self.assertIn("20_000L", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 30", GRADLE)
        self.assertIn('versionName = "1.29.0"', GRADLE)

if __name__ == "__main__":
    unittest.main()
