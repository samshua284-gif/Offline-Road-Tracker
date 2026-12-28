"""1.100.0: street/dirt routing connects (Hilal field failure:
roads with a street and a dirt track all failed to route), and
route guidance is written only at this stage (his order), while
saved-route return voice stays."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
ROUTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class RoadRoutingConnectivityTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.100.0"', GRADLE)
        self.assertIn("versionCode = 101", GRADLE)
        self.assertIn('Text("الإصدار 1.100.0")', MAIN)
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
    def test_route_voice_stopped_written_only(self):
        self.assertNotIn("speakGoTo", MAIN)
        self.assertNotIn("goToLastSpoken", MAIN)
        start = MAIN.index("fun startGoTo(")
        end = MAIN.index("fun deleteDisplayedRoute()", start)
        self.assertNotIn("navigationVoice", MAIN[start:end])
        self.assertIn("الإرشاد مكتوب دون صوت في هذه المرحلة", MAIN)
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
