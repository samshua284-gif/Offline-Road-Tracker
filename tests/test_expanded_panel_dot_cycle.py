"""1.178.0: Hilal wants the same deliberate dot cycle with the
panel OPEN - the circle moves above the panel up to before the
top map strip, goes down to the same place above the panel, and
keeps moving up to before the strip, repeated. The collapsed
cycle (bottom -> above centre -> down) is preserved."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
FOLLOW = MAIN[MAIN.index("// Heading-up follow"):
              MAIN.index("val locationPermission")]


def expanded_anchor(map_h, panel_h, margin):
    # Mirrors tripDotScreenYPx: clear margin above the panel,
    # ahead-first at 58%, never above 35% unless panel is tall.
    above_panel = map_h - panel_h - margin
    ahead_first = min(map_h * 0.58, above_panel)
    if above_panel >= map_h * 0.35:
        return max(map_h * 0.35, ahead_first)
    return above_panel


def expanded_reset_due(dot_y, map_h):
    return dot_y <= map_h * 0.16


class ExpandedPanelDotCycleTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.178.0"', GRADLE)
        self.assertIn("versionCode = 179", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.178.0", MAIN)

    def test_expanded_cycle_above_panel_to_top_strip_repeat(self):
        # 2400px screen, open panel ~900px, 56dp ~= 154px margin.
        anchor = expanded_anchor(2400, 900, 154)
        self.assertAlmostEqual(anchor, 1346)  # just above panel
        self.assertGreaterEqual(2400 - 900 - anchor, 154)
        # Walking with a fixed camera carries the dot up screen;
        # no reset until before the top strip (<=16% = 384px).
        walk = [1346, 1100, 850, 600, 450]
        self.assertFalse(any(expanded_reset_due(y, 2400) for y in walk))
        self.assertTrue(expanded_reset_due(380, 2400))
        self.assertTrue(expanded_reset_due(300, 2400))
        # Reset returns it to the same place above the panel and
        # the cycle repeats identically to the route end.
        cycles = []
        y = anchor
        for _ in range(3):
            while not expanded_reset_due(y, 2400):
                y -= 120
            cycles.append(y)
            y = anchor
        self.assertEqual(len(cycles), 3)
        self.assertTrue(all(c <= 384 for c in cycles))
        # Tall panel: anchor rises only enough to stay above it.
        tall = expanded_anchor(2400, 1400, 154)
        self.assertAlmostEqual(tall, 846)
        self.assertGreater(tall, 384)

    def test_cycle_wiring_both_panel_states(self):
        self.assertIn("fun expandedDotAnchorYPx(", MAIN)
        self.assertIn("fun expandedCycleResetDue(", MAIN)
        self.assertIn("dotScreenYPx <= mapHeightPx * 0.16", MAIN)
        self.assertIn("val cycleAnchorY = if (tripPanelExpanded) {", FOLLOW)
        self.assertIn("expandedDotAnchorYPx(", FOLLOW)
        self.assertIn("collapsedDotAnchorYPx(", FOLLOW)
        self.assertIn("expandedCycleResetDue(dotScreenY", FOLLOW)
        self.assertIn("collapsedCycleResetDue(dotScreenY", FOLLOW)
        self.assertIn("walkedToCycleTop", FOLLOW)
        self.assertIn("belowCycleAnchor", FOLLOW)
        # Toggling the panel starts that state's cycle at once.
        self.assertIn("var dotCyclePanelExpanded", MAIN)
        self.assertIn("if (dotCyclePanelExpanded != tripPanelExpanded) {",
                      FOLLOW)
        # Between resets the camera is left exactly where it is,
        # and a reset is one smooth 700 ms recentre.
        self.assertIn("leave the camera exactly where it is", FOLLOW)
        self.assertIn("map.animateCamera(cameraUpdateFor(aheadPixels), 700)",
                      FOLLOW)
        # Instant placement only on start/panel toggle; walked
        # cycle reset still animates 700 ms (1.197.0 field fix).
        self.assertIn("if (instantReset)", FOLLOW)
        # Route ahead front, opposing/stable/progress preserved.
        self.assertIn(".target(headingUpCameraTarget(", FOLLOW)
        self.assertIn("fun returnHeadingBearing(", MAIN)
        self.assertIn("StableLocationFilter", MAIN)
        self.assertIn("fun routeProgressOnLine(", MAIN)


if __name__ == "__main__":
    unittest.main()
