import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

class RouteEndpointMarkers(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.196.0"', GRADLE)
        self.assertIn("versionCode = 197", GRADLE)
        self.assertIn("الإصدار 1.196.0", KT)
    def test_markers_both_lines(self):
        self.assertIn("fun addRouteEndpointMarkers", KT)
        self.assertIn('"recording-route-endpoints"', KT)
        self.assertIn('"go-to-endpoints"', KT)
        self.assertIn('addStringProperty("endpoint", "start")', KT)
        self.assertIn('addStringProperty("endpoint", "end")', KT)
        self.assertIn('"#2E7D32"', KT); self.assertIn('"#C62828"', KT)
    def test_tap_notice_three_seconds(self):
        for layer in ("recording-route-endpoints-start","recording-route-endpoints-end",
                      "go-to-endpoints-start","go-to-endpoints-end"):
            self.assertIn(layer, KT)
        self.assertIn('if (endpoint == "start") "بداية" else "نهاية"', KT)
        self.assertIn("delay(3000)", KT)
        self.assertIn('routeEndpointNotice = ""', KT)

if __name__ == "__main__":
    unittest.main()
