import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

class RouteEndpointMarkers(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.201.0"', GRADLE)
        self.assertIn("versionCode = 202", GRADLE)
        self.assertIn("الإصدار 1.201.0", KT)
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
    def test_square_clearly_visible(self):
        # Route line is 5 wide; square marker draws 12 wide
        # (36px bitmap at iconSize 0.333), attached at the end.
        self.assertIn("route-endpoint-square-", KT)
        self.assertIn("iconSize(0.333f)", KT)
        self.assertIn("createBitmap(\n                    36, 36", KT)
        self.assertIn("lineWidth(5f)", KT)
        # Old circle layer under same id is replaced.
        self.assertIn("style.getLayer(id)?.let { style.removeLayer(it) }", KT)
        self.assertIn("style.removeImage(imageId)", KT)
        self.assertIn("canvas.drawRect(4f, 4f, 32f, 32f, paint)", KT)
    def test_square_outside_tip(self):
        # Centre offset 6.5px outward (19.5 * iconSize 0.333),
        # rotated to the outward bearing at each tip, so the
        # square is attached just outside the line end.
        self.assertIn('addNumberProperty("outwardBearing"', KT)
        self.assertIn("routeBearingDegrees(startInner!!, points.first())", KT)
        self.assertIn("routeBearingDegrees(endInner!!, points.last())", KT)
        self.assertIn('iconRotationAlignment("map")', KT)
        self.assertIn("iconOffset(arrayOf(0f, -19.5f))", KT)
        self.assertAlmostEqual(19.5 * 0.333, 6.5, places=1)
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
