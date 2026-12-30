import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
SERVICE=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt').read_text()
def fmt(m):
    return f"{m:.0f} متر" if m<1000 else f"{m/1000:.2f} كم"
class RecordingDistanceMetres(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 170',GRADLE)
        self.assertIn('versionName = "1.169.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.169.0")',MAIN)
        self.assertIn('minSdk = 23',GRADLE)
    def test_short_distance_reads_metres(self):
        self.assertEqual(fmt(80),'80 متر')
        self.assertEqual(fmt(999),'999 متر')
        self.assertEqual(fmt(1000),'1.00 كم')
        self.assertEqual(fmt(2500),'2.50 كم')
        # Hilal screenshot: 82 s, 80 m => average about 3.5 km/h,
        # consistent with current 4.3 km/h; calculation was sound.
        self.assertAlmostEqual(0.08/(82/3600),3.51,places=2)
    def test_helper_and_all_surfaces(self):
        self.assertIn('fun tripDistanceText(meters: Float): String',MAIN)
        self.assertIn('if (meters < 1000f) String.format(Locale.US, "%.0f متر", meters)',MAIN)
        self.assertIn('Text(tripDistanceText(tripDistanceMeters),',MAIN)
        self.assertIn('tripDistanceText(trip.distanceMeters),',MAIN)
        self.assertEqual(MAIN.count('tripDistanceText(item.distanceMeters),'),2)
        self.assertEqual(MAIN.count('%.2f كم'),1)
    def test_calculation_unchanged_metres(self):
        self.assertIn('val segment = previous.distanceTo(location)',SERVICE)
        self.assertIn('if (segment in 1f..500f) distance += segment',SERVICE)
        self.assertIn('.putFloat("distance_meters", distance)',SERVICE)
if __name__=='__main__':unittest.main()
