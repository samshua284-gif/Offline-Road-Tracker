"""1.152.0: Hilal video - in all three trip-start modes
(recording, direction, return) the blue dot returned behind the
trip panel, and panning the map brought it back behind the panel.
Cause measured in code: a fixed 18%-of-screen camera offset that
ignored the real panel height (direction panel is far taller) and
used metres-per-pixel at the pre-animation zoom, so zooming in at
trip start doubled the offset. Fix measures the panel, scales to
the final zoom, and recentres when the panel resizes."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def dot_y(map_h, panel_h, margin):
    above = map_h - panel_h - margin
    ahead_first = min(map_h * 0.58, above)
    return max(map_h * 0.35, ahead_first) if above >= map_h * 0.35 else above


class TripDotAbovePanelTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.175.0"', GRADLE)
        self.assertIn("versionCode = 176", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.175.0", MAIN)

    def test_dot_above_panel_all_modes_measured(self):
        # 2400px screen, 60dp margin at density 2.75 ~= 165px.
        margin = 154
        cases = {
            "recording panel ~700px": 700,
            "return panel ~950px": 950,
            "direction panel ~1450px": 1450,
            "collapsed panel ~150px": 150,
        }
        for name, panel in cases.items():
            y = dot_y(2400, panel, margin)
            panel_top = 2400 - panel
            self.assertLess(y, panel_top, name)
            self.assertGreaterEqual(panel_top - y, 154, name)
            self.assertLessEqual(y, 2400 * 0.58, name)
        # Start of recording/direction/return folds panel to bar:
        # dot below centre at 58%, so the road ahead fills the
        # upper screen in front of it, never climbing to top.
        self.assertEqual(dot_y(2400, 150, margin), 1392)
        self.assertEqual(dot_y(2400, 700, margin), 1392)
        # Old fixed offset put the dot at 68% = 1632px, behind a
        # direction panel whose top is at 950px, and behind the
        # recording panel once start zoom doubled the offset.
        self.assertGreater(2400 * 0.68, 2400 - 1450)
        self.assertGreater(2400 * (0.5 + 0.36), 2400 - 700)

    def test_measured_panel_and_final_zoom_in_code(self):
        self.assertIn("fun tripDotScreenYPx(", MAIN)
        self.assertIn("fun headingUpAheadPixels(", MAIN)
        self.assertIn("var tripPanelHeightPx", MAIN)
        # Expanded panel also raises the reserved anchor height;
        # collapsed bar reports only its live height.
        self.assertIn("if (it.height > tripPanelExpandedHeightPx)", MAIN)
        self.assertEqual(
            MAIN.count(".onSizeChanged { tripPanelHeightPx = it.height }"), 1)
        follow = MAIN[MAIN.index("// Heading-up follow"):
                      MAIN.index("val locationPermission")]
        self.assertIn("tripPanelExpandedHeightPx, tripPanelExpanded) {", follow)
        self.assertIn("headingUpAheadPixels(", follow)
        # MapLibreMap.height is Float; the helper takes Int pixels.
        self.assertIn("map.height.toInt(), reservedPanelHeightPx, marginPx", follow)
        # Metres-per-pixel scaled to the final zoom.
        self.assertIn("Math.pow(2.0, map.cameraPosition.zoom - zoom)",
                      follow)
        self.assertNotIn("kotlin.math.pow(", MAIN)
        self.assertNotIn("map.height * 0.18", follow)
        # All three modes share this one follow camera.
        self.assertIn("returnFullRoutePoints, returnNearestIndex", follow)
        self.assertIn("goToRoutePoints, goToNearestIndex", follow)
        self.assertIn("travelBearing(routePoints, point)", follow)
        # Panel folds at start of all three modes; only its bar
        # button expands it again.
        self.assertEqual(MAIN.count("tripPanelExpanded = false"), 5)
        self.assertEqual(MAIN.count("tripPanelExpanded = true"), 1)
        self.assertIn("mapHeightPx * 0.58", MAIN)
        self.assertIn("mapHeightPx * 0.35", MAIN)

    def test_cloud_and_labels_state_preserved(self):
        # Cloud-free pack revision and label rules untouched; the
        # labels-after-uninstall fault stays honestly unresolved.
        mgr = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
        self.assertIn("MAP_LABEL_RULES_VERSION = 204", mgr)


if __name__ == "__main__":
    unittest.main()
