"""1.10.0: accuracy settings same shape as inspiration, real measurement.

The three profiles shown in the dialog (3s/5m, 5s/10m, 15s/30m) must be the
exact values handed to LocationManager, the fix-acceptance filter and the
route-point storage rule; the dialog must show the device's measured
accuracy radius from live GPS updates.
"""
import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
SERVICE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text()
PROFILE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/RecordingAccuracy.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class RecordingAccuracyTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 176", GRADLE)
        self.assertIn('versionName = "1.175.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.175.0")', MAIN)

    def test_profile_numbers_are_the_shown_numbers(self):
        self.assertIn('HIGH("high", 3_000L, 5f, 25f)', PROFILE)
        self.assertIn('BALANCED("balanced", 5_000L, 10f, 50f)', PROFILE)
        self.assertIn('BATTERY_SAVER("battery_saver", 15_000L, 30f, 100f)', PROFILE)

    def test_dialog_shape(self):
        for text in ["إعدادات التسجيل", "اختر دقة المسار واستخدام البطارية.",
                     "دقة عالية", "متوازن", "مُستحسن", "توفير البطارية",
                     "أفضل التفاصيل، المزيد من البطارية", "يوصى به لمعظم الطرق",
                     "للرحلات الطويلة", "RadioButton"]:
            self.assertIn(text, MAIN)
        # Numbers in the cards come from the profile, not literals.
        self.assertIn("${profile.intervalSeconds} ثوانٍ • ${profile.minDistanceMeters.toInt()} م", MAIN)

    def test_dialog_measures_live_gps(self):
        self.assertIn("DisposableEffect(recordingAccuracy)", MAIN)
        self.assertIn("recordingAccuracy.intervalMs", MAIN)
        self.assertIn("recordingAccuracy.minDistanceMeters", MAIN)
        self.assertIn("liveAccuracyMeters = location.accuracy", MAIN)
        self.assertIn("الدقة المقاسة الآن من الجهاز", MAIN)
        self.assertIn("removeUpdates(listener)", MAIN)

    def test_selection_persists_and_applies_mid_recording(self):
        self.assertIn("putString(RecordingAccuracy.KEY, profile.id)", MAIN)
        self.assertIn("ACTION_UPDATE_PROFILE", MAIN)
        self.assertIn("ACTION_UPDATE_PROFILE", SERVICE)
        self.assertIn("removeUpdates(this)", SERVICE)

    def test_service_uses_profile_for_real(self):
        self.assertIn("active.intervalMs, active.minDistanceMeters", SERVICE)
        self.assertIn("locationFilter.maxAccuracyMeters = profile.maxAccuracyMeters", SERVICE)
        self.assertIn("previous.distanceTo(location) >= 2f", SERVICE)  # dense walking line (1.73.0)
        self.assertIn("now - lastRouteSaveAt >= profile.intervalMs", SERVICE)
        self.assertIn('putFloat("accuracy_meters"', SERVICE)
        # Old decorative fixed values are gone.
        self.assertNotIn("1000L, 0f", SERVICE)
        self.assertNotIn("accuracy > 50f", SERVICE)

    def test_bottom_button_opens_dialog_and_shows_measurement(self):
        self.assertIn("onClick = { showAccuracySettings = true }", MAIN)
        self.assertIn("دقة • ±%.0f م", MAIN)


if __name__ == "__main__":
    unittest.main()
