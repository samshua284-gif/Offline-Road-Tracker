"""1.172.0: stopping return leaves recording-start panel clean (Hilal)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class StopReturnPanelCleanTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 176", GRADLE)
        self.assertIn('versionName = "1.175.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.175.0")', MAIN)
        self.assertIn("minSdk = 23", GRADLE)

    def test_stop_return_clears_displayed_saved_route(self):
        stop = MAIN.split("fun stopReturnGuidance", 1)[1].split(
            "fun startReturnGuidance", 1)[0]
        self.assertIn("displayedSavedTrip = null", stop)
        self.assertIn("selectedTrip = null", stop)
        self.assertIn("routePoints = emptyList()", stop)
        self.assertIn("returnGuidanceTrip = null", stop)

    def test_panel_buttons_require_opened_saved_trip(self):
        self.assertIn(
            "if (!tripRecording && returnGuidanceTrip == null && "
            "goToTargetPoint == null && displayedSavedTrip != null && "
            "routePoints.size >= 2)", MAIN)
        self.assertIn('Text(if (routeVisible) "إخفاء المسار" else "إظهار المسار", maxLines = 1)', MAIN)
        self.assertIn('Text("حذف المسار", maxLines = 1)', MAIN)

    def test_opening_saved_route_still_sets_displayed_trip(self):
        self.assertIn("displayedSavedTrip = trip", MAIN)
        self.assertIn('Text("فتح المسار")', MAIN)
        self.assertIn('Text("الرجوع بالمسار مع الإرشاد الصوتي", maxLines = 1)', MAIN)
        self.assertIn('Text("إيقاف الرجوع", maxLines = 1)', MAIN)

    def test_delete_captures_route_before_stop_clears_it(self):
        delete = MAIN.split("fun deleteDisplayedRoute", 1)[1].split(
            "// Written, edited and hidden names", 1)[0]
        self.assertLess(
            delete.index("val saved = tripPendingDelete ?: displayedSavedTrip"),
            delete.index("stopReturnGuidance(speak = false)"))


if __name__ == "__main__":
    unittest.main()
