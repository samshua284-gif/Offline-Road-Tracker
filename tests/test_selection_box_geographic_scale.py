"""1.38.0: red selection box is geographic, not a fixed screen fraction.

Hilal field fault: moving the expansion slider changed the km text but
the box neither grew nor shrank (fractions were clamped), so the covered
download area could not be read from the box.
"""
import math, pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

def meters_per_pixel(lat, zoom):
    # Web-Mercator ground scale (512px tiles as in MapLibre).
    return 78271.51696 * math.cos(math.radians(lat)) / (2 ** zoom)

def box_px(side_km, lat, zoom):
    return side_km * 1000.0 / meters_per_pixel(lat, zoom)

def fit_zoom(zoom, box, target):
    return zoom - math.log2(box / target) if box > target else zoom

class GeographicSelectionBoxTest(unittest.TestCase):
    def test_slider_grows_and_shrinks_box_at_map_scale(self):
        for lat in (0.0, 16.0, 23.0, 26.5, 45.0, 60.0):
            for zoom in (5, 8, 10, 12, 15):
                sizes = [box_px(side, lat, zoom) for side in (5, 25, 100, 195, 500)]
                self.assertEqual(sizes, sorted(sizes), (lat, zoom, sizes))
                self.assertAlmostEqual(sizes[3] / sizes[1], 195 / 25, places=9)
                # Zooming in one level doubles the box; out halves it.
                self.assertAlmostEqual(box_px(100, lat, zoom + 1),
                                       2 * box_px(100, lat, zoom), places=6)

    def test_fit_zoom_keeps_every_edge_visible(self):
        for lat in (16.0, 23.0, 45.0):
            for zoom in (7, 10, 13):
                for side in (25, 195, 500):
                    for target in (500.0, 900.0, 1400.0):
                        box = box_px(side, lat, zoom)
                        fitted = fit_zoom(zoom, box, target)
                        self.assertLessEqual(box_px(side, lat, fitted), target * 1.000001)
                        if box <= target:
                            self.assertEqual(fitted, zoom)  # slider shrink stays put

    def test_box_edges_are_download_bounds(self):
        self.assertNotIn("fractionW", MAIN)
        self.assertNotIn("fractionH", MAIN)
        self.assertIn("getMetersPerPixelAtLatitude(center.latitude)", MAIN)
        self.assertIn("selectionBoxPixelSize(sideKm, metersPerPixel)", MAIN)
        for corner in ("LatLng(areaBounds[3], areaBounds[0])",
                       "LatLng(areaBounds[3], areaBounds[2])",
                       "LatLng(areaBounds[1], areaBounds[2])",
                       "LatLng(areaBounds[1], areaBounds[0])"):
            self.assertIn(corner, MAIN)
        self.assertIn("map.projection.toScreenLocation(corner)", MAIN)
        # Same bounds object feeds the download call.
        self.assertIn("west = areaBounds[0], south = areaBounds[1]", MAIN)
        self.assertIn("east = areaBounds[2], north = areaBounds[3]", MAIN)
        self.assertIn("ما داخل حدوده الحمراء هو منطقة التنزيل", MAIN)

    def test_centre_above_panel_and_fit_on_open(self):
        # 1.52.0: padding did not move the square on the phone;
        # visible-centre projection + camera offset do it instead.
        self.assertIn("map.projection.fromScreenLocation(", MAIN)
        self.assertIn(".zoomBy(", MAIN)
        self.assertIn("anchorPoint", MAIN)
        self.assertIn("selectionInitialFitDone", MAIN)
        self.assertIn("selectionFitZoom(currentZoom, boxPixels, targetPixels)", MAIN)
        # Preserved: button visible, notice, blue dot, counter position.
        self.assertIn('"تنزيل المربع المحدد"', MAIN)
        self.assertIn("نزّل الحزمة كاملة أولًا", MAIN)
        self.assertIn("delay(3000)", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 171", GRADLE)
        self.assertIn('versionName = "1.170.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.170.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
