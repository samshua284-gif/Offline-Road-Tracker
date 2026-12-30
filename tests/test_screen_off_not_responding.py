import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class ScreenOffNotRespondingTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 151", GRADLE)
        self.assertIn('versionName = "1.150.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.150.0")', MAIN)

    def test_ui_polling_sleeps_when_paused(self):
        self.assertIn("var appResumed by remember", MAIN)
        self.assertIn("Lifecycle.Event.ON_RESUME -> { appResumed = true", MAIN)
        self.assertEqual(MAIN.count("appResumed = false"), 2)
        self.assertIn("if (!appResumed) { delay(5000); continue }", MAIN)
        self.assertIn("if (!appResumed) { delay(5000L); continue }", MAIN)

    def test_heavy_parsing_off_main_and_cached(self):
        self.assertIn("withContext(Dispatchers.Default) { loadTripHistory() }", MAIN)
        self.assertIn("routeRaw != lastRouteRaw", MAIN)
        self.assertIn("historyRaw != lastHistoryRaw", MAIN)

    def test_no_commit_on_main_thread_paths(self):
        self.assertIn("Thread { runCatching { editor().commit() } }.start()", MAIN)
        self.assertNotIn("if (commitNow) editor.commit()", MAIN)
        self.assertIn('.edit().putString("route_points", "[]").apply()', MAIN)

    def test_remaining_distance_precomputed(self):
        self.assertIn("fun cumulativeRouteMeters", MAIN)
        self.assertIn("remainingRouteMeters(", MAIN)
        self.assertNotIn("remaining += routeDistanceMeters(route[index]", MAIN)


if __name__ == "__main__":
    unittest.main()
