"""1.70.0: فتح المسار button replaces إخفاء المسار, إغلاق stays; tapping a saved route opens its details and shows it (Hilal)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class SavedRouteOpensTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 129", GRADLE)
        self.assertIn('versionName = "1.128.0"', GRADLE)

    def test_tapping_saved_route_closes_settings_first(self):
        self.assertIn("fun openSavedTrip(item: TripSummary)", MAIN)
        body = MAIN.split("fun openSavedTrip")[1].split("}")[0]
        self.assertIn("showSettings = false", body)
        self.assertIn("showSavedTrips = false", body)
        self.assertIn("selectedTrip = item", body)
        self.assertGreaterEqual(MAIN.count("openSavedTrip(item)"), 2)

    def test_panel_saved_routes_opens_list(self):
        self.assertIn("showSavedTrips = true", MAIN)
        self.assertIn("الطرق المحفوظة (${tripHistory.size})", MAIN)

    def test_show_route_fits_whole_route_with_fallback(self):
        self.assertIn("trip.routePoints.ifEmpty { routePoints }", MAIN)
        self.assertIn("newLatLngBounds(bounds, 80)", MAIN)
        self.assertIn("displayedSavedTrip = trip", MAIN)

    def test_hide_and_delete_preserved(self):
        self.assertIn("إخفاء المسار", MAIN)
        self.assertIn("حذف المسار؟", MAIN)
        self.assertIn("fun deleteDisplayedRoute()", MAIN)


if __name__ == "__main__":
    unittest.main()

class OpenRouteButtonTest(unittest.TestCase):
    def test_open_route_button_in_place_of_hide(self):
        dialog = MAIN.split("selectedTrip?.let")[1].split("if (showSavedTrips)")[0]
        self.assertIn('Text("فتح المسار")', dialog)
        self.assertIn('Text("إغلاق")', dialog)
        self.assertNotIn("إخفاء المسار", dialog)
        self.assertIn("حذف المسار", dialog)
