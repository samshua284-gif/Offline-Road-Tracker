"""1.80.0: saved route return with Arabic voice guidance, offline (Hilal)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class SavedRouteReturnVoiceTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 137", GRADLE)
        self.assertIn('versionName = "1.136.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.136.0")', MAIN)

    def test_return_button_in_saved_route_details(self):
        dialog = MAIN.split("selectedTrip?.let")[1].split("if (showSavedTrips)")[0]
        self.assertIn('Text("الرجوع بالمسار مع الإرشاد الصوتي"', dialog)
        self.assertIn("startReturnGuidance(trip)", dialog)
        self.assertIn('Text("فتح المسار")', dialog)
        self.assertIn('Text("إغلاق")', dialog)
        self.assertIn('Text("حذف المسار"', dialog)

    def test_route_is_followed_in_reverse_offline(self):
        self.assertIn("returnFullRoutePoints = points.asReversed()", MAIN)
        self.assertIn("returnWaypoints = returnRouteWaypoints(points)", MAIN)
        self.assertIn("DisposableEffect(returnGuidanceTrip)", MAIN)
        self.assertIn("manager.requestLocationUpdates(provider, 1000L, 2f", MAIN)
        self.assertIn("onDispose { runCatching { manager.removeUpdates(listener) } }", MAIN)

    def test_voice_turn_offroute_arrival_and_stop(self):
        self.assertIn('navigationVoice("بدأ الرجوع بالمسار المحفوظ مع الإرشاد الصوتي")', MAIN)
        self.assertIn('"turn-$targetIndex"', MAIN)
        self.assertIn('"off-route"', MAIN)
        self.assertIn('navigationVoice("وصلت إلى بداية المسار المحفوظ")', MAIN)
        self.assertIn('Text("إيقاف الرجوع"', MAIN)
        self.assertIn("onClick = { stopReturnGuidance() }", MAIN)

    def test_recording_and_delete_stop_guidance(self):
        self.assertGreaterEqual(MAIN.count("stopReturnGuidance(speak = false)"), 3)
        self.assertIn("أوقف التسجيل أولًا لبدء الرجوع بالمسار", MAIN)


if __name__ == "__main__":
    unittest.main()
