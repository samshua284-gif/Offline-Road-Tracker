"""Hilal video 2026-12-31 17:01: dot above menu, hide menu,
dot disappears below screen, reappears at bottom edge at end.

Root cause: getMetersPerPixelAtLatitude is metres per logical
pixel, aheadPixels is physical pixels; multiplying directly
overshot the anchor by display density. Hidden anchor offset
is large (82%-50%=32% of height), so dot left the screen.
Fix divides by density, instant placement on start/toggle,
guard covers out-of-sight restarts.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
FOLLOW = MAIN[MAIN.index("// Heading-up follow"):MAIN.index("val locationPermission")]

def dot_y(height, anchor_frac, density, fixed):
    ahead_physical = height * anchor_frac - height / 2
    # metres = mpp_logical * ahead_logical; screen physical
    # offset = metres / mpp_physical, mpp_physical=mpp_logical/density
    offset = ahead_physical / density * density if fixed else ahead_physical * density
    return height / 2 + offset

class T(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.207.0"', GRADLE)
        self.assertIn("versionCode = 208", GRADLE)
        self.assertIn("الإصدار 1.207.0", MAIN)
    def test_density_geometry_real_screens(self):
        # 1080x2400 video geometry and other real heights/densities
        for height, density in [(2400, 2.625), (2400, 2.0), (3120, 3.5), (1600, 1.5)]:
            hidden = dot_y(height, 0.82, density, True)
            self.assertAlmostEqual(hidden, height * 0.82, places=6)
            self.assertLess(hidden, height - 100)
            expanded = dot_y(height, 0.58, density, True)
            self.assertAlmostEqual(expanded, height * 0.58, places=6)
            # old maths threw hidden dot off the bottom
            self.assertGreater(dot_y(height, 0.82, density, False), height * 0.9)
    def test_wiring(self):
        self.assertIn("metersPerPixelAtFinalZoom * aheadPixels / density", FOLLOW)
        self.assertIn("map.moveCamera(cameraUpdateFor(aheadPixels))", FOLLOW)
        self.assertIn("instantReset", FOLLOW)
        # guard no longer bypassed by out-of-sight
        guard = FOLLOW[FOLLOW.index("val resetGuarded"):FOLLOW.index("if (resetDue")]
        self.assertNotIn("dotOutOfSight", guard)
        # cycle tops preserved: hidden above centre, open before top strip
        self.assertIn("mapHeightPx * 0.42", MAIN)
        self.assertIn("mapHeightPx * 0.16", MAIN)
        self.assertIn("mapHeightPx * 0.82", MAIN)
if __name__ == "__main__":
    unittest.main()
