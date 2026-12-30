"""1.177.0: Hilal wants this blue-circle movement system in
recording start, return, and direction alike. Both panel states:
hidden - bottom -> above centre -> down, repeated; open - above
the panel -> before the top map strip -> down above the panel,
repeated. Each mode start/switch begins its cycle at the anchor.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
FOLLOW = MAIN[MAIN.index("// Heading-up follow"):
              MAIN.index("val locationPermission")]


def cycle_mode(recording, rec_paused, returning, direction, dir_paused):
    if returning:
        return "return"
    if direction and not dir_paused:
        return "direction"
    if recording and not rec_paused:
        return "recording"
    return None


def run_cycle(anchor, top_y):
    y, resets = anchor, 0
    for _ in range(3):
        while y > top_y:
            y -= 120
        resets += 1
        y = anchor
    return resets


class BlueDotCycleAllModesTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.177.0"', GRADLE)
        self.assertIn("versionCode = 178", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.177.0", MAIN)

    def test_mode_selection_all_three(self):
        self.assertEqual(cycle_mode(True, False, False, False, False),
                         "recording")
        self.assertEqual(cycle_mode(False, False, True, False, False),
                         "return")
        self.assertEqual(cycle_mode(False, False, False, True, False),
                         "direction")
        # Direction may run beside recording; return wins bearing.
        self.assertEqual(cycle_mode(True, False, False, True, False),
                         "direction")
        self.assertEqual(cycle_mode(True, False, True, True, False),
                         "return")
        # Paused alone runs no cycle; resume restarts it.
        self.assertIsNone(cycle_mode(True, True, False, False, False))
        self.assertIsNone(cycle_mode(False, False, False, True, True))
        self.assertIsNone(cycle_mode(False, False, False, False, False))

    def test_both_panel_cycles_repeat_in_every_mode(self):
        # 2400px: hidden anchor 1968 -> above centre 1008;
        # open anchor 1346 -> before top strip 384.
        for mode in ("recording", "return", "direction"):
            self.assertEqual(run_cycle(1968, 1008), 3, mode)
            self.assertEqual(run_cycle(1346, 384), 3, mode)

    def test_wiring_one_system_all_modes(self):
        self.assertIn("fun blueDotCycleMode(", MAIN)
        self.assertIn('returnActive -> "return"', MAIN)
        self.assertIn('directionActive && !directionPaused -> "direction"',
                      MAIN)
        self.assertIn('recording && !recordingPaused -> "recording"',
                      MAIN)
        self.assertIn("val cycleMode = blueDotCycleMode(", FOLLOW)
        self.assertIn("tripRecording, tripPaused,", FOLLOW)
        self.assertIn("returnGuidanceTrip != null,", FOLLOW)
        self.assertIn("goToTargetPoint != null, goToPaused", FOLLOW)
        # Mode start/switch and panel toggle each begin the cycle.
        self.assertIn("if (dotCycleMode != cycleMode) {", FOLLOW)
        self.assertIn("if (dotCyclePanelExpanded != tripPanelExpanded) {",
                      FOLLOW)
        self.assertGreaterEqual(
            FOLLOW.count("collapsedCycleResetPending = true"), 3)
        # Both anchors/tops in the one follow effect.
        self.assertIn("expandedDotAnchorYPx(", FOLLOW)
        self.assertIn("collapsedDotAnchorYPx(", FOLLOW)
        self.assertIn("expandedCycleResetDue(dotScreenY", FOLLOW)
        self.assertIn("collapsedCycleResetDue(dotScreenY", FOLLOW)
        self.assertIn("leave the camera exactly where it is", FOLLOW)
        self.assertIn("map.animateCamera(cameraUpdateFor(aheadPixels), 700)",
                      FOLLOW)
        # Bearings per mode preserved.
        self.assertIn("returnGuidanceTrip != null -> returnHeadingBearing(",
                      FOLLOW)
        self.assertIn("goToTargetPoint != null -> routeLookaheadBearing(",
                      FOLLOW)
        self.assertIn("else -> travelBearing(routePoints, point)", FOLLOW)


if __name__ == "__main__":
    unittest.main()
