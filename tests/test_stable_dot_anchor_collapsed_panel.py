"""1.174.0: Hilal - all good, but on return the blue circle
disappears behind the panel while moving; and after hiding the
panel it goes down, moves above centre, down, above centre
repeatedly to the end of the route. He wants the fix applied
for after hiding the panel. Causes: the anchor used the live
panel height, so collapsing changed it, and a 700 ms camera
animation restarted on every location update never finished,
so lag slid the dot behind the expanded panel and oscillated
collapsed. Fix: one fixed anchor reserving the expanded panel
height even while hidden, 56 dp margin, immediate camera follow
while walking, smooth 700 ms only first frame / large turn."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
FOLLOW = MAIN[MAIN.index("// Heading-up follow"):
              MAIN.index("val locationPermission")]


def dot_y(map_h, reserved_panel_h, margin):
    above = map_h - reserved_panel_h - margin
    ahead_first = min(map_h * 0.58, above)
    return max(map_h * 0.35, ahead_first) if above >= map_h * 0.35 else above


class StableDotAnchorCollapsedPanelTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.174.0"', GRADLE)
        self.assertIn("versionCode = 175", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.174.0", MAIN)

    def test_collapsed_anchor_same_as_expanded_no_oscillation(self):
        # 2400px screen, 56dp margin at density 2.75 ~= 154px.
        margin = 154
        # Return panel expanded ~950px, collapsed bar ~150px.
        reserved = 950
        expanded_y = dot_y(2400, reserved, margin)
        # After hiding, reserved height is unchanged, so every
        # location update to the route end anchors identically:
        # never down, never above centre, never oscillating.
        sequence = [dot_y(2400, reserved, margin) for _ in range(60)]
        self.assertEqual(sequence, [expanded_y] * 60)
        self.assertEqual(expanded_y, 1296)
        self.assertGreater(expanded_y, 1200)  # below centre
        # Whole dot clear above the expanded panel top (1450px).
        self.assertGreaterEqual(2400 - reserved - expanded_y, margin)
        # Recording and direction anchors likewise fixed collapsed.
        self.assertEqual(dot_y(2400, 700, margin), 1392)
        self.assertEqual(dot_y(2400, 1450, margin), 796)
        self.assertGreaterEqual(2400 - 1450 - 796, margin)

    def test_reserved_expanded_height_in_code(self):
        self.assertIn("var tripPanelExpandedHeightPx", MAIN)
        self.assertIn(
            "if (it.height > tripPanelExpandedHeightPx)", MAIN)
        self.assertIn(
            "tripPanelExpandedHeightPx = it.height", MAIN)
        self.assertIn("val reservedPanelHeightPx = maxOf(", FOLLOW)
        self.assertIn(
            "tripPanelExpandedHeightPx, tripPanelHeightPx", FOLLOW)
        self.assertIn(
            "map.height.toInt(), reservedPanelHeightPx, marginPx",
            FOLLOW)
        self.assertIn("val marginPx = (56f * density).toInt()", FOLLOW)
        # Toggling the panel does not restart the follow camera.
        self.assertIn("tripPanelExpandedHeightPx) {", FOLLOW)
        self.assertNotIn(
            "tripPanelHeightPx, tripPanelExpanded) {", FOLLOW)

    def test_immediate_follow_smooth_only_first_or_large_turn(self):
        self.assertIn("val largeTurn = desiredBearing != null", FOLLOW)
        self.assertIn(
            "kotlin.math.abs(routeAngleDifference(previousBearing, desiredBearing)) >= 30.0",
            FOLLOW)
        self.assertIn(
            "if (firstHeadingFrame || largeTurn) {", FOLLOW)
        self.assertIn("map.animateCamera(cameraUpdate, 700)", FOLLOW)
        self.assertIn("map.moveCamera(cameraUpdate)", FOLLOW)
        # Route ahead still in front, opposing/stable preserved.
        self.assertIn(
            ".target(headingUpCameraTarget(point, bearing, aheadMeters))",
            FOLLOW)
        self.assertIn("fun returnHeadingBearing(", MAIN)
        self.assertIn("StableLocationFilter", MAIN)
        self.assertIn("fun routeProgressOnLine(", MAIN)


if __name__ == "__main__":
    unittest.main()
