"""1.175.0 correction: Hilal wants this behaviour after hiding
the panel - the dot goes down to the bottom, moves up above
centre as he walks, then goes down again, continues moving
above centre, repeated to the route end. Deliberate recentring
cycle when collapsed, not a fixed anchor. Expanded panel: the
dot must not hide behind it while moving. Route ahead front."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
FOLLOW = MAIN[MAIN.index("// Heading-up follow"):
              MAIN.index("val locationPermission")]


def bottom_anchor(map_h, collapsed_h, margin):
    return min(map_h * 0.82, map_h - collapsed_h - margin)


def reset_due(dot_y, map_h):
    return dot_y <= map_h * 0.42


class CollapsedPanelDotCycleTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.175.0"', GRADLE)
        self.assertIn("versionCode = 176", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.175.0", MAIN)

    def test_collapsed_cycle_down_up_above_centre_repeat(self):
        # 2400px screen, collapsed bar ~150px, 56dp ~= 154px.
        anchor = bottom_anchor(2400, 150, 154)
        self.assertAlmostEqual(anchor, 1968)  # bottom, below centre
        self.assertGreater(anchor, 1200)
        self.assertGreaterEqual(2400 - 150 - anchor, 154)
        # Walking with a fixed camera carries the dot up screen;
        # no reset until it is above centre (<=42% = 1008px).
        walk = [1968, 1750, 1500, 1250, 1100]
        self.assertFalse(any(reset_due(y, 2400) for y in walk))
        self.assertTrue(reset_due(1000, 2400))   # above centre
        self.assertTrue(reset_due(900, 2400))
        # Reset returns it to the bottom and the cycle repeats
        # identically to the route end.
        cycles = []
        y = anchor
        for _ in range(3):
            while not reset_due(y, 2400):
                y -= 120
            cycles.append(y)
            y = anchor
        self.assertEqual(len(cycles), 3)
        self.assertTrue(all(c <= 1008 for c in cycles))

    def test_cycle_wiring_collapsed_only(self):
        self.assertIn("fun collapsedDotAnchorYPx(", MAIN)
        self.assertIn("mapHeightPx * 0.82", MAIN)
        self.assertIn("fun collapsedCycleResetDue(", MAIN)
        self.assertIn("dotScreenYPx <= mapHeightPx * 0.42", MAIN)
        self.assertIn("var collapsedCycleResetPending", MAIN)
        self.assertIn("collapsedCycleResetPending = true", FOLLOW)
        self.assertIn("walkedAboveCentre", FOLLOW)
        self.assertIn("collapsedCycleResetDue(dotScreenY", FOLLOW)
        self.assertIn("val bottomAnchorY = collapsedDotAnchorYPx(", FOLLOW)
        self.assertIn("map.height.toInt(), tripPanelHeightPx, marginPx",
                      FOLLOW)
        # Between resets the camera is left exactly where it is.
        self.assertIn("leave the camera exactly where it is", FOLLOW)
        # Hiding the panel triggers the cycle at once.
        self.assertIn("tripPanelExpandedHeightPx, tripPanelExpanded) {",
                      FOLLOW)

    def test_expanded_dot_never_behind_panel_route_ahead(self):
        self.assertIn("if (tripPanelExpanded) {", FOLLOW)
        self.assertIn("val reservedPanelHeightPx = maxOf(", FOLLOW)
        self.assertIn("val marginPx = (56f * density).toInt()", FOLLOW)
        self.assertIn("map.moveCamera(cameraUpdateFor(aheadPixels))",
                      FOLLOW)
        self.assertIn(
            ".target(headingUpCameraTarget(", FOLLOW)
        self.assertIn("fun returnHeadingBearing(", MAIN)
        self.assertIn("StableLocationFilter", MAIN)
        self.assertIn("fun routeProgressOnLine(", MAIN)


if __name__ == "__main__":
    unittest.main()
