"""1.52.0 build #346 compile regression must not return.

CameraUpdateFactory.zoomBy(delta, focus) takes an integer
android.graphics.Point focus, not the PointF that projection uses.
Stable square, world zoom and all other features stay as built.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class CompileRegressions346Test(unittest.TestCase):
    def test_zoom_by_focus_is_integer_point(self):
        self.assertIn("android.graphics.Point(\n                                                        anchorPoint.x.toInt(),", MAIN)
        self.assertIn("anchorPoint.y.toInt()", MAIN)
        zoom_by = MAIN.split(".zoomBy(", 1)[1].split(")", 3)[0]
        self.assertNotIn("anchorPoint\n", zoom_by)

    def test_version_unchanged(self):
        self.assertIn("versionCode = 150", GRADLE)
        self.assertIn('versionName = "1.149.0"', GRADLE)

if __name__ == "__main__":
    unittest.main()
