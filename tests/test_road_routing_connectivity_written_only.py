"""1.105.0: street/dirt routing connects; voice is stopped only
at the beginning of route drawing (Hilal clarification), then
guides during travel, while saved-route return voice stays."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
ROUTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class RoadRoutingConnectivityTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.107.0"', GRADLE)
        self.assertIn("versionCode = 108", GRADLE)
        self.assertIn('Text("الإصدار 1.107.0")', MAIN)
    def test_manifest_asset_is_truth(self):
        self.assertIn('asset.optString("sourceLayer") != "roads"', ROUTER)
        self.assertIn('json.optString("layerType") == "road"', ROUTER)
    def test_node_merge_neighbour_cells(self):
        self.assertIn("for (dx in -1L..1L)", ROUTER)
        self.assertIn("distanceMeters(nodes[id], point) <= 30.0", ROUTER)
    def test_intersection_splitting(self):
        self.assertIn("fun buildEdges()", ROUTER)
        self.assertIn("segmentCrossing(", ROUTER)
        self.assertIn("crossingBlocked", ROUTER)
        self.assertIn('props["bridge"]', ROUTER)
        self.assertIn('props["tunnel"]', ROUTER)
    def test_segment_snap_many_candidates(self):
        self.assertIn("fun snapCandidates(", ROUTER)
        self.assertIn("connector <= 12_000.0", ROUTER)
        self.assertIn("take(40)", ROUTER)
        self.assertIn("Multi-source Dijkstra", ROUTER)
        self.assertNotIn("nearestNode", ROUTER)
    def test_corridor_widening_retry(self):
        self.assertIn("zoom to 0.35, zoom to 0.9", ROUTER)
        self.assertIn("routeInCorridor(", ROUTER)
    def test_street_first_then_dirt_honest(self):
        self.assertIn("allowDirt = false", ROUTER)
        self.assertIn("allowDirt = true", ROUTER)
        self.assertIn("لا يوجد طريق شارع ولا طريق ترابي/مختصر مرسوم إلى ", MAIN)
    def test_voice_only_stopped_at_route_drawing_start(self):
        self.assertIn("var goToVoiceArmed", MAIN)
        self.assertIn("fun speakGoTo(", MAIN)
        start = MAIN.index("fun startGoTo(")
        pause = MAIN.index("fun pauseGoTo()", start)
        self.assertNotIn("navigationVoice", MAIN[start:pause])
        self.assertIn("goToVoiceArmed = false", MAIN[start:pause])
        self.assertIn("دون صوت عند بدء رسم الطريق", MAIN)
        self.assertIn("updateGoTo(it, initialDraw = true)", MAIN)
        self.assertIn("if (goToTargetPoint != null) goToVoiceArmed = true", MAIN)
        self.assertIn('speakGoTo("turn-" + nextTurn.pointIndex', MAIN)
        self.assertIn('speakGoTo("off-route"', MAIN)
        self.assertIn("val speakArrival = goToVoiceArmed && !initialDraw", MAIN)
        self.assertIn('speakGoTo("pause"', MAIN)
        self.assertIn('speakGoTo("resume"', MAIN)
        self.assertNotIn("الإرشاد مكتوب دون صوت في هذه المرحلة", MAIN)
        # Saved-route return voice is a separate stage: preserved.
        self.assertIn("الرجوع بالمسار مع الإرشاد الصوتي", MAIN)
        self.assertIn("speakReturnGuidance", MAIN)
    def test_pause_stop_saved_preserved(self):
        self.assertIn("fun pauseGoTo()", MAIN)
        self.assertIn("fun resumeGoTo()", MAIN)
        self.assertIn("إيقاف الاتجاه", MAIN)
        self.assertIn("اتجاهات محفوظة (", MAIN)
if __name__ == "__main__":
    unittest.main()
