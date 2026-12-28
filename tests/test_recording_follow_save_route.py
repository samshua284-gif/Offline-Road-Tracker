"""1.70.0: recording follow, hide/delete route, blue dot, named route save (Hilal)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
SERVICE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class RecordingFollowSaveTest(unittest.TestCase):
    def test_service_publishes_every_fix(self):
        self.assertIn('putFloat("current_lat", location.latitude.toFloat())', SERVICE)
        self.assertIn('putFloat("current_lon", location.longitude.toFloat())', SERVICE)
        # Published before the accuracy rejection, so the dot moves
        # even when a fix is too coarse to store as a route point.
        self.assertLess(SERVICE.index("current_lat"), SERVICE.index("maxAccuracyMeters) return"))
        self.assertIn('remove("current_lat")', SERVICE)

    def test_ui_dot_and_camera_follow_recording(self):
        self.assertIn('live.getFloat("current_lat", Float.NaN)', MAIN)
        self.assertIn("currentLocationPoint = LatLng(liveLat.toDouble(), liveLon.toDouble())", MAIN)
        follow = MAIN[MAIN.index("// Recording follow:"):MAIN.index("val locationPermission")]
        self.assertIn("addCurrentLocationDot(style, point)", follow)
        self.assertIn("(!tripRecording && returnGuidanceTrip == null && goToTargetPoint == null) || tripPaused", follow)
        self.assertIn("zoom(maxOf(map.cameraPosition.zoom, 15.0))", follow)
        # Safe area above the trip panel; camera moves at the edge.
        self.assertIn("val safeBottom = map.height * 0.58f", follow)
        self.assertIn("map.projection.toScreenLocation(point)", follow)
        self.assertIn("map.projection.fromScreenLocation(", follow)

    def test_stop_names_and_saves_route(self):
        self.assertIn('Text("حفظ الطريق المسجل")', MAIN)
        self.assertIn('label = { Text("اسم الطريق") }', MAIN)
        self.assertIn("TripTrackingService.EXTRA_ROUTE_NAME", MAIN)
        self.assertIn('const val EXTRA_ROUTE_NAME = "route_name"', SERVICE)
        self.assertIn('put("name", routeName.ifBlank { "طريق $savedAt" })', SERVICE)
        self.assertIn('put("routePoints", points)', SERVICE)
        # Synchronous commit + UI refresh: count cannot stay at zero.
        self.assertIn('history.edit().putString("items", updated.toString()).commit()', SERVICE)
        self.assertIn("val freshHistory = withContext(Dispatchers.Default) { loadTripHistory() }", MAIN)
        self.assertIn("fun loadTripHistory(): List<TripSummary>", MAIN)
        # Final fix appended; short routes still save.
        self.assertIn("previousLocation?.let { last ->", SERVICE)
        self.assertIn("duration > 0 || distance > 0f || points.length() > 0", SERVICE)
        # Saved route can be shown again on the map.
        self.assertIn('"فتح المسار"', MAIN)
        self.assertIn("routePoints = points", MAIN)

    def test_pause_label_not_clipped(self):
        self.assertIn('if (tripPaused) "استئناف" else "إيقاف مؤقت"', MAIN)
        self.assertIn("maxLines = 1", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 118", GRADLE)
        self.assertIn('versionName = "1.117.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.117.0")', MAIN)


if __name__ == "__main__":
    unittest.main()


class DeleteRouteTest(unittest.TestCase):
    def test_hide_delete_controls_visible(self):
        self.assertIn('if (!tripRecording && returnGuidanceTrip == null && goToTargetPoint == null && routePoints.size >= 2)', MAIN)
        self.assertGreaterEqual(MAIN.count('"حذف المسار"'), 4)
        self.assertIn('"إخفاء المسار"', MAIN)
        self.assertIn('title = { Text("حذف المسار؟") }', MAIN)

    def test_delete_removes_line_and_saved_route(self):
        self.assertIn("fun deleteDisplayedRoute()", MAIN)
        self.assertIn('putString("route_points", "[]").apply()', MAIN)
        self.assertIn("routePoints = emptyList()", MAIN)
        self.assertIn("persistTripHistory(tripHistory.filterNot", MAIN)
        self.assertIn("displayedSavedTrip = trip", MAIN)
        # Poll must not overwrite a displayed saved route.
        self.assertIn("if ((active || displayedSavedTrip == null) && routeRaw != lastRouteRaw)", MAIN)
