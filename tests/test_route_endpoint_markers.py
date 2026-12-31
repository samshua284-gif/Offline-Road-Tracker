import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

class RouteEndpointMarkers(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.204.0"', GRADLE)
        self.assertIn("versionCode = 205", GRADLE)
        self.assertIn("الإصدار 1.204.0", KT)
    def test_markers_both_lines(self):
        self.assertIn("fun addRouteEndpointMarkers", KT)
        self.assertIn('"recording-route-endpoints"', KT)
        self.assertIn('"go-to-endpoints"', KT)
        self.assertIn('addStringProperty("endpoint", "start")', KT)
        self.assertIn('addStringProperty("endpoint", "end")', KT)
        self.assertIn('"#2E7D32"', KT); self.assertIn('"#C62828"', KT)
    def test_only_saved_route_and_return(self):
        # Not recording start, not direction.
        self.assertIn("!tripRecording", KT)
        self.assertIn("displayedSavedTrip != null || returnGuidanceTrip != null", KT)
        self.assertIn('addRouteEndpointMarkers(style, "go-to-endpoints", emptyList())', KT)
    def test_triangle_flag_medium_visible(self):
        # Medium triangular flag: 72px bitmap at iconSize 1,
        # pole plus green/red triangle with white outline.
        self.assertIn("route-endpoint-flag-", KT)
        self.assertIn("iconSize(1f)", KT)
        self.assertIn("createBitmap(\n                    72, 72", KT)
        self.assertIn("canvas.drawPath(flag, flagPaint)", KT)
        # Paint.style must be qualified: bare `style =` inside
        # Paint.apply binds to the outer MapLibre Style val and
        # fails compilation (run #528).
        self.assertNotIn("\n                    style = android.graphics.Paint", KT)
        self.assertEqual(KT.count("this.style = android.graphics.Paint.Style.FILL"), 2)
        self.assertEqual(KT.count("this.style = android.graphics.Paint.Style.STROKE"), 2)
        self.assertIn("canvas.drawLine(36f, 5f, 36f, 68f, pole)", KT)
        self.assertIn("lineWidth(5f)", KT)
        self.assertIn("style.getLayer(id)?.let { style.removeLayer(it) }", KT)
        self.assertIn("style.removeImage(imageId)", KT)
        self.assertNotIn("route-endpoint-square-\" + kind\n            // Replace", KT)
    def test_flag_outside_tip(self):
        self.assertIn('addNumberProperty("outwardBearing"', KT)
        self.assertIn("routeBearingDegrees(startInner!!, points.first())", KT)
        self.assertIn("routeBearingDegrees(endInner!!, points.last())", KT)
        self.assertIn('iconRotationAlignment("map")', KT)
        self.assertIn("iconOffset(arrayOf(0f, -18f))", KT)
    def test_blue_dot_instant_with_line(self):
        # Live 500ms/0m listener while recording moves dot and
        # line head at once; return/direction likewise instant.
        self.assertIn("DisposableEffect(tripRecording, tripPaused)", KT)
        self.assertIn("requestLocationUpdates(provider, 500L, 0f,", KT)
        self.assertIn("currentLocationPoint = dotSmoother.update(fix)", KT)
        self.assertNotIn("requestLocationUpdates(provider, 1000L, 2f,", KT)
    def test_notice_near_marker(self):
        self.assertIn("routeEndpointNoticeX = endpointScreenX", KT)
        self.assertIn("routeEndpointNoticeY = endpointScreenY", KT)
        self.assertIn("IntOffset(", KT)
        self.assertIn("routeEndpointNoticeY - 120f", KT)
    def test_tap_notice_three_seconds(self):
        for layer in ("recording-route-endpoints-start","recording-route-endpoints-end"):
            self.assertIn(layer, KT)
        self.assertIn('if (endpoint == "start") "بداية" else "نهاية"', KT)
        self.assertIn("delay(3000)", KT)
        self.assertIn('routeEndpointNotice = ""', KT)

if __name__ == "__main__":
    unittest.main()
