import pathlib,unittest,math
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class T(unittest.TestCase):
 def test_version(self):
  self.assertIn('versionName = "1.209.0"',GRADLE);self.assertIn("versionCode = 210",GRADLE);self.assertIn("الإصدار 1.209.0",MAIN)
 def test_initial_heading_true_direction(self):
  self.assertIn("internal fun recordingHeadingBearing(",MAIN)
  self.assertIn("courseBearing ?: travelBearing(travelPoints, point, 6.0)",MAIN)
  self.assertIn("location.hasBearing() && location.hasSpeed()",MAIN)
  self.assertIn("location.speed >= 0.5f",MAIN)
  # stale saved route points never feed recording heading
  self.assertNotIn("else -> travelBearing(routePoints, point)",MAIN)
  self.assertIn("recordingHeadingBearing(\n                liveCourseBearing, recordingTravelPoints, point)",MAIN)
  # first frame not consumed blind
  self.assertIn("if (firstHeadingFrame && desiredBearing != null)",MAIN)
  # history cleared at new recording
  self.assertIn("liveCourseBearing = null; recordingTravelPoints = emptyList()",MAIN)
 def test_dot_moves_after_return_arrival(self):
  self.assertIn("liveDotAfterReturn = true",MAIN)
  self.assertIn("DisposableEffect(liveDotAfterReturn)",MAIN)
  self.assertIn("currentLocationPoint = smoother.update(fix)",MAIN)
  # cleared when a new trip mode starts
  self.assertGreaterEqual(MAIN.count("liveDotAfterReturn = false"),3)
 def test_no_delete_in_recording_panel(self):
  panel=MAIN[MAIN.index('Text(if (tripRecording) "إيقاف" else "يبدأ"'):]
  panel=panel[:panel.index("سرعة")]
  self.assertNotIn("حذف المسار",panel)
  # delete remains in details/settings
  self.assertGreaterEqual(MAIN.count('Text("حذف المسار"'),2)
  self.assertIn("إخفاء المسار من الخريطة",MAIN)
 def test_preserved(self):
  self.assertIn("tripDistanceTargetMeters",MAIN)
  self.assertIn("route-endpoint-flag-",MAIN)
  self.assertIn("savedRouteKeptOnMap = routePoints.size >= 2",MAIN)
if __name__=="__main__":unittest.main()
class LeftoverMetre(unittest.TestCase):
 def test_start_panel_zero_when_not_recording(self):
  self.assertNotIn("else if (displayedSavedTrip == null && !savedRouteKeptOnMap) {\n                tripDistanceMeters = 0f",MAIN)
  self.assertIn("tripDistanceMeters = 0f; tripDistanceTargetMeters = 0f\n                tripSpeedKmh = 0f; tripSeconds = 0",MAIN)
