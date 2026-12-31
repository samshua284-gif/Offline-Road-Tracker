import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class T(unittest.TestCase):
 def test_version(self):
  self.assertIn('versionName = "1.206.0"',GRADLE);self.assertIn("versionCode = 207",GRADLE);self.assertIn("الإصدار 1.206.0",MAIN)
 def test_smooth_metre_counter(self):
  self.assertIn("tripDistanceTargetMeters",MAIN)
  self.assertIn("delay(100L)",MAIN)
  self.assertIn("tripDistanceMeters += minOf(gap, step)",MAIN)
  # service batch only feeds target while instant silent
  self.assertIn("lastInstantDotAtMs > 3_000L",MAIN)
  # simulation: batch target +5m, ticker 0.12m/100ms walking
  shown=0.0; seq=[]
  for _ in range(50):
   shown+=min(5.0-shown,0.12);seq.append(round(shown))
  self.assertLessEqual(max(b-a for a,b in zip(seq,seq[1:])),1)
  self.assertEqual(seq[-1],5)
 def test_return_arrival_only_at_start(self):
  self.assertIn("remaining <= 6.0",MAIN)
  self.assertIn("routeDistanceMeters(point, full.last()) <= 10.0",MAIN)
  self.assertNotIn("remaining <= 25.0",MAIN)
 def test_saved_route_stays_hide_from_settings(self):
  self.assertIn("savedRouteKeptOnMap = routePoints.size >= 2",MAIN)
  self.assertIn("إخفاء المسار من الخريطة",MAIN)
  self.assertIn("إظهار المسار على الخريطة",MAIN)
  # only one hide/show control remains (Settings)
  self.assertEqual(MAIN.count("routeVisible = !routeVisible"),1)
 def test_flags_no_dance_preserved(self):
  self.assertIn("route-endpoint-flag-",MAIN)
  self.assertIn("savedRouteKeptOnMap))",MAIN)
if __name__=="__main__":unittest.main()
