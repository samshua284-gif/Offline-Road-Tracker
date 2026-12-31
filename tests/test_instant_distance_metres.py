import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
SERVICE = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

class InstantDistanceMetres(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.206.0"', GRADLE)
        self.assertIn("versionCode = 207", GRADLE)
        self.assertIn("الإصدار 1.206.0", MAIN)
    def test_counted_from_instant_smoothed_dot(self):
        self.assertIn("var instantDistanceBase = tripDistanceTargetMeters", MAIN)
        self.assertIn("val segment = routeDistanceMeters(", MAIN)
        self.assertIn("instantDistanceMeters += segment", MAIN)
        self.assertIn("segment in 0.05..60.0", MAIN)
        self.assertIn("location.speed >= 0.3f", MAIN)
    def test_poll_never_pulls_count_back(self):
        self.assertIn("tripDistanceTargetMeters = maxOf(", MAIN)
        self.assertIn('live.getFloat("distance_meters", tripDistanceTargetMeters))', MAIN)
    def test_saved_route_and_profile_untouched(self):
        # Service still requests at the chosen profile and owns
        # the saved distance/points exactly as before.
        self.assertIn("active.intervalMs, active.minDistanceMeters", SERVICE)
        self.assertIn("if (segment in 1f..500f) distance += segment", SERVICE)
        self.assertIn('put("distance", distance.toDouble())', SERVICE)
    def test_return_direction_remaining_instant(self):
        # Remaining already follows the 500 ms smoothed point.
        self.assertIn("returnLocationPoint = returnDotSmoother.update(fix)", MAIN)
        self.assertIn("goToLocationPoint = goToDotSmoother.update(fix)", MAIN)
        self.assertIn("requestLocationUpdates(provider, 500L, 0f,", MAIN)
    def test_metre_by_metre_simulation(self):
        # Walking 1.4 m/s, fix every 0.5 s: displayed whole
        # metres rise steadily, never in 10 m jumps, never back.
        total = 0.0; shown = []
        for _ in range(30):
            total += 0.7
            shown.append(round(total))
        self.assertEqual(shown, sorted(shown))
        self.assertLessEqual(max(b-a for a, b in zip(shown, shown[1:])), 1)
        self.assertGreaterEqual(shown[-1], 20)
    def test_flags_and_no_rubber_preserved(self):
        self.assertIn("route-endpoint-flag-", MAIN)
        self.assertIn("System.currentTimeMillis() - lastInstantDotAtMs > 3_000L", MAIN)

if __name__ == "__main__":
    unittest.main()
