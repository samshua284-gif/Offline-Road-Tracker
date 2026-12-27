"""1.36.0: duplicate visible-area section removed; notice on selection box."""
import math, pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

def tile_count(lat, lon, side_km):
    # Square selection box, Guardian-style taper toward the centre.
    lat_d = side_km / 2 / 111.32
    lon_d = side_km / 2 / (111.32 * max(math.cos(math.radians(lat)), 0.2))
    west, east, south, north = lon - lon_d, lon + lon_d, lat - lat_d, lat + lat_d
    width = (east - west) * 111.32 * max(math.cos(math.radians(lat)), 0.2)
    total = 0
    for zoom in range(10, 19):
        if zoom <= 12:
            max_w = width
        elif zoom == 17:
            max_w = min(width, max(15.0, min(20.0, 2400.0 / max(width, 1.0))))
        elif zoom == 18:
            max_w = min(width, max(7.5, min(10.0, 1200.0 / max(width, 1.0))))
        else:
            max_w = min(width, {13:300,14:120,15:60,16:30}[zoom])
        frac = max_w / width
        hl, ht = (east - west) / 2 * frac, (north - south) / 2 * frac
        n = 2 ** zoom
        def tx(lo): return min(max(math.floor((lo + 180) / 360 * n), 0), n - 1)
        def ty(la):
            rad = math.radians(max(min(la, 85.0511), -85.0511))
            return min(max(math.floor((1 - math.asinh(math.tan(rad)) / math.pi) / 2 * n), 0), n - 1)
        total += (tx(lon + hl) - tx(lon - hl) + 1) * (ty(lat - ht) - ty(lat + ht) + 1)
    return total

class ClearAreaTest(unittest.TestCase):
    def test_tile_plan_under_cap(self):
        # Generic Oman latitude; deep zoom tapers so 25 km stays downloadable.
        for side in (5.0, 25.0, 100.0, 500.0):
            count = tile_count(23.0, 58.0, side)
            self.assertGreater(count, 50)
            self.assertLessEqual(count, 25000, (side, count))
        self.assertGreater(tile_count(23.0, 58.0, 500.0), tile_count(23.0, 58.0, 25.0))

    def test_user_initiated_area_only(self):
        self.assertIn("World_Imagery/MapServer/tile", MGR)
        self.assertIn("MAX_ZOOM = 18", MGR)
        self.assertIn("MAX_TILES = 25_000", MGR)
        self.assertIn("MAX_SIDE_KM = 500.0", MGR)
        self.assertIn("Esri, Maxar, Earthstar Geographics", MGR)
        self.assertIn("clear-areas", MGR)
        # Never merged into the public country pack.
        self.assertNotIn("clear-areas", (ROOT/"scripts/build_oman_satellite_package.py").read_text(encoding="utf-8"))

    def test_settings_and_layers(self):
        self.assertIn("مناطق واضحة", MAIN)
        self.assertIn("تحديد مربع على الخريطة وتنزيله", MAIN)
        self.assertIn("مربع التحديد", MAIN)
        self.assertIn("valueRange = 5f..500f", MAIN)
        self.assertIn("تنبيه: منطقة كبيرة", MAIN)
        self.assertIn("أؤكد تنزيل المنطقة الكبيرة", MAIN)
        self.assertIn("عرض المنطقة", MAIN)
        self.assertIn('layerType in setOf("satellite", "hybrid")', MAIN)
        self.assertIn('"clear-area-imagery"', MAIN)
        self.assertIn("active_clear_area_id", MAIN)
        # 1.28.0 fixes preserved.
        self.assertIn("20_000L", MAIN)

    def test_selection_button_opens_selection_box(self):
        # Hilal: duplicate visible-area section deleted cleanly.
        self.assertNotIn("تنزيل المنطقة الظاهرة", MAIN)
        self.assertNotIn("offlineMapStatus", MAIN)
        start = MAIN.index('Text("تحديد مربع على الخريطة وتنزيله")')
        segment = MAIN[max(0, start - 900):start]
        self.assertIn("showSettings = false", segment)
        self.assertIn("showAreaSelection = true", segment)
        self.assertNotIn("offlineMapDownloader.download", segment)
        # Distance, area, exact tiles and labelled estimate on the map,
        # download button under the box.
        self.assertIn("المسافة:", MAIN)
        self.assertIn("المساحة:", MAIN)
        self.assertIn("حجم الحزمة التقديري:", MAIN)
        self.assertIn("تقدير فقط؛ الحجم الفعلي يُقاس أثناء التنزيل", MAIN)
        self.assertIn("estimatedPackageBytes(plannedTiles)", MAIN)
        self.assertIn("fun estimatedPackageBytes", MGR)
        self.assertIn('"تنزيل المربع المحدد"', MAIN)

    def test_complete_pack_notice_gates_selection(self):
        # Hilal: before the complete Oman pack (4 of 4) is installed,
        # pressing the selection-box button shows the notice for
        # 3 seconds under it and does not navigate to the box.
        self.assertIn("نزّل الحزمة كاملة أولًا", MAIN)
        self.assertIn("installedOmanLayers < 4", MAIN)
        self.assertIn("delay(3000)", MAIN)
        self.assertIn("showCompletePackNotice = false", MAIN)
        # Single selection-box entry point, notice after its button.
        self.assertEqual(MAIN.count("completePackNoticeTick++"), 2)
        self.assertGreater(MAIN.index("نزّل الحزمة كاملة أولًا"),
                           MAIN.index('Text("تحديد مربع على الخريطة وتنزيله")'))

    def test_version(self):
        self.assertIn("versionCode = 49", GRADLE)
        self.assertIn('versionName = "1.48.0"', GRADLE)

if __name__ == "__main__":
    unittest.main()
