"""1.73.0: recording line draws while walking, above layers (Hilal)."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
SERVICE=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class RecordingLineVisibleTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 160",GRADLE);self.assertIn('versionName = "1.159.0"',GRADLE);self.assertIn('Text("الإصدار 1.159.0")',MAIN)
    def test_top_geojson_line_not_legacy_annotation(self):
        self.assertNotIn("addPolyline",MAIN);self.assertIn('LineLayer("recording-route-line", "recording-route")',MAIN)
        self.assertIn('style.addLayerBelow(layer, "current-location-glow")',MAIN)
        self.assertIn('lineColor("#1565FF")',MAIN);self.assertIn('lineWidth(5f)',MAIN)
    def test_visible_forced_and_head_follows_dot(self):
        self.assertGreaterEqual(MAIN.count('putBoolean("route_visible", true)'),2)
        self.assertIn("routePoints + head",MAIN)
        self.assertIn("routeVisible || tripRecording",MAIN)
        self.assertIn("mapStyleTick",MAIN)
    def test_dense_walking_points_and_preserved_buttons(self):
        self.assertIn("previous.distanceTo(location) >= 2f",SERVICE)
        dialog=MAIN.split("selectedTrip?.let")[1].split("if (showSavedTrips)")[0]
        self.assertIn('Text("فتح المسار")',dialog);self.assertIn('Text("إغلاق")',dialog);self.assertNotIn("إخفاء المسار",dialog)
        self.assertIn('"إيقاف مؤقت"',MAIN)
if __name__=="__main__":unittest.main()
