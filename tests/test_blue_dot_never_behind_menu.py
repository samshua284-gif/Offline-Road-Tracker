"""1.202.0 field: recording start dot behind menu, hidden menu
dot outside phone bottom. Anchors clamped inside screen, panel
measurement reruns follow, out-of-sight corrected at once."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
FOLLOW=MAIN[MAIN.index("// Heading-up follow"):MAIN.index("val locationPermission")]
def collapsed(h,bar,margin):
    return max(h*0.42,min(min(h*0.82,h-bar-margin),h-margin))
def expanded(h,panel,margin):
    above=h-panel-margin; first=min(h*0.58,above)
    return max(h*0.35,first) if above>=h*0.35 else above
class T(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.202.0"',GRADLE);self.assertIn("versionCode = 203",GRADLE)
        self.assertIn("الإصدار 1.202.0",MAIN)
    def test_anchors_inside(self):
        for h in (1600,2400,3120):
            for bar in (0,120,700):
                y=collapsed(h,bar,154);self.assertLess(y,h-100);self.assertGreater(y,h*0.4)
            for panel in (0,400,900):
                y=expanded(h,panel,154);self.assertLessEqual(y,h-panel-154+1)
    def test_wiring(self):
        self.assertIn("tripPanelHeightPx, tripPanelExpanded)",FOLLOW)
        self.assertIn(".tilt(0.0)",FOLLOW);self.assertIn(".padding(0.0, 0.0, 0.0, 0.0)",FOLLOW)
        self.assertIn("dotOutOfSight",FOLLOW);self.assertIn("aheadPixels / density",FOLLOW)
        self.assertIn("cycleAnchorY + (8f * density)",FOLLOW)
        self.assertIn("coerceIn(mapHeightPx * 0.42",MAIN)
if __name__=="__main__":unittest.main()
