import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
FILT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/StableLocationFilter.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

class NoRubberDance(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.204.0"', GRADLE)
        self.assertIn("versionCode = 205", GRADLE)
        self.assertIn("الإصدار 1.204.0", MAIN)
    def test_single_writer_recording_dot(self):
        # Instant listener owns the dot; service poll is fallback
        # only after 3 s of silence, never snapping it back.
        self.assertIn("lastInstantDotAtMs = System.currentTimeMillis()", MAIN)
        self.assertIn("System.currentTimeMillis() - lastInstantDotAtMs > 3_000L", MAIN)
        self.assertEqual(MAIN.count("currentLocationPoint = LatLng(liveLat"), 1)
    def test_smoother_all_modes(self):
        self.assertIn("class DisplayLocationSmoother", FILT)
        self.assertIn("currentLocationPoint = dotSmoother.update(fix)", MAIN)
        self.assertIn("returnLocationPoint = returnDotSmoother.update(fix)", MAIN)
        self.assertIn("goToLocationPoint = goToDotSmoother.update(fix)", MAIN)
        # Alpha by accuracy, capped correction, standing deadband.
        self.assertIn("(4.5 / (4.5 + fix.accuracyMeters))", FILT)
        self.assertIn(".coerceIn(0.22, 0.45)", FILT)
        self.assertIn("val maxCorrection = 3.0 + dt * 20.0", FILT)
        self.assertIn("if (speed < 0.4 && residual < 1.2) return previous", FILT)
    def test_network_not_alternating_with_gps(self):
        self.assertIn('candidate.provider == "network"', FILT)
        self.assertIn("candidate.timeMs - previous.timeMs < 4_000L", FILT)
        self.assertIn("location.provider", FILT)
    def test_triangle_flags_preserved(self):
        self.assertIn("route-endpoint-flag-", MAIN)
        self.assertIn("canvas.drawPath(flag, flagPaint)", MAIN)

if __name__ == "__main__":
    unittest.main()
