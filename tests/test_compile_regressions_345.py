"""1.52.0 build #345 compile regressions must not return.

- CameraUpdateFactory.zoomTo takes the zoom only; zooming around the
  fixed square anchor point uses zoomBy(delta, anchorPoint).
- The reserved panel height multiplies an explicit Float conversion,
  never a bare numeric times that the compiler rejected.
Stable square, world zoom and all other features stay as built.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class CompileRegressions345Test(unittest.TestCase):
    def test_zoom_around_anchor_uses_zoom_by_delta(self):
        self.assertIn(".zoomBy(", MAIN)
        self.assertIn("fitZoom.coerceIn(2.0, 20.0) -", MAIN)
        self.assertIn("currentZoom,", MAIN)
        self.assertIn("anchorPoint", MAIN)
        self.assertNotIn(".zoomTo(", MAIN)

    def test_panel_reserve_explicit_float_times(self):
        self.assertIn("(mapHeightPx.toFloat() * 0.55f).toInt()", MAIN)
        self.assertNotIn("(mapHeightPx * 0.55f)", MAIN)

    def test_version_unchanged(self):
        self.assertIn("versionCode = 150", GRADLE)
        self.assertIn('versionName = "1.149.0"', GRADLE)

if __name__ == "__main__":
    unittest.main()
