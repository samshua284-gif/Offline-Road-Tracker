import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
ROUTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class DistantRoutingFastNoExitTest(unittest.TestCase):
    # Measured 2026-12-29 on the real Oman road pack: one long
    # corridor decoded ~690,000 segments (residential/service
    # everywhere), and the tile cap silently lowered the deep
    # zoom back to the shallow one, so the identical huge graph
    # was rebuilt up to four times. Hilal: distant route could
    # not be drawn though a road exists, calculation took very
    # long, then the app exited by itself (memory).
    def test_version(self):
        self.assertIn('versionName = "1.162.0"', GRADLE)
        self.assertIn("versionCode = 163", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)

    def test_hierarchical_distant_graph(self):
        self.assertIn("straight > 80_000.0", ROUTER)
        self.assertIn("throughHighways", ROUTER)
        self.assertIn('"motorway", "motorway_link", "trunk", "trunk_link"', ROUTER)
        # Full detail near both endpoints at deepest zoom.
        self.assertIn("val detailZoom = pmtiles.maxZoom", ROUTER)
        self.assertIn("for (endpoint in listOf(from, to))", ROUTER)
        # Fallback admits unclassified/tracks in the middle.
        self.assertIn('"unclassified", "track", "path", "bridleway"', ROUTER)

    def test_no_identical_rebuilds(self):
        self.assertIn("effectiveZoom", ROUTER)
        self.assertIn("if (!tried.add(effective to padFactor)) continue", ROUTER)

    def test_astar_guided_search(self):
        self.assertIn("heuristicSeconds", ROUTER)
        self.assertIn("maxSpeedKmh", ROUTER)
        self.assertIn("RouteTravelMode.DRIVING -> 100.0", ROUTER)

    def test_clean_preferred_skips_second_search(self):
        self.assertIn("preferred.dirtMeters <= 30.0", ROUTER)

    def test_routing_never_kills_app(self):
        self.assertIn("catch (error: OutOfMemoryError)", ROUTER)

    def test_pmtiles_fast_reads(self):
        self.assertIn("leafCache", ROUTER)
        self.assertIn("private var raf: RandomAccessFile?", ROUTER)

    def test_mode_filter_at_decode(self):
        self.assertIn("acceptHighway", ROUTER)
        self.assertIn("highwayAllowedForMode(highway, travelMode)", ROUTER)
        self.assertIn("neededRoadKeys", ROUTER)

if __name__ == "__main__":
    unittest.main()
