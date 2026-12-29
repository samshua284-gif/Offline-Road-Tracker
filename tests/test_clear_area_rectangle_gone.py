"""1.80.0: downloaded square must not print as a rectangle (Hilal
2026-12-28 screenshot). Root causes: feather only at the outer
square while deeper bands cover smaller central rectangles with
hard edges, and a colour grade that overcorrected grey-brown
against the base desert."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class RectangleGoneTest(unittest.TestCase):
    def test_per_band_feather(self):
        self.assertIn("const val FEATHER_VERSION = 3",MGR)
        self.assertIn("(sideKm * 0.25).coerceIn(1.0, 5.0)",MGR)
        self.assertIn("fun bandBounds(area: ClearAreaInfo, bandZoom: Int)",MGR)
        self.assertIn('"band$band/$z/$x/${tileFile.name}"',MGR)
        self.assertIn("featherKm(deepWidthKm(sideKm, band))",MGR)
        self.assertIn("maskTile(\n                            tileFile, out, b, feather,",MGR)
    def test_existing_area_migrates(self):
        # Old tree keeps drawing during migration, never opaque
        # originals; ready marker only after verified completeness.
        self.assertIn('File(areaDir, "feathered-v$FEATHER_VERSION")',MGR)
        self.assertIn('it.name.startsWith(".ready-")',MGR)
        self.assertIn("return if (oldReady) old else areaDir",MGR)
        self.assertIn('check(written == expected && expected > 0)',MGR)
        self.assertIn('File(areaDir, "feathered").deleteRecursively()',MGR)
        self.assertIn("for (attempt in 1..3)",MGR)
        self.assertIn("ensureFeatheredAsync(areas)",MAIN)
    def test_colour_tracks_base(self):
        self.assertIn("0.79 else 0.81",MGR)
        self.assertIn('if (layerType == "hybrid") -0.10 else -0.06',MGR)
        self.assertIn('"raster-hue-rotate", -2.0',MGR)
        self.assertNotIn("0.72 else 0.74",MGR)
        self.assertIn('opacity = if (layerType == "hybrid") 0.94 else 1.0',MGR)
    def test_fast_switch_cache_check_real_band(self):
        self.assertIn("selectedPackageId + \"|\" + areasSignature",MAIN)
        self.assertNotIn("featherLayerId(area.id, 0)",MAIN)
    def test_preserved(self):
        self.assertIn("sourcesJson(downloadedAreas)",MAIN)
        self.assertIn("layersJson(layerType, downloadedAreas)",MAIN)
    def test_version(self):
        self.assertIn("versionCode = 147",GRADLE)
        self.assertIn('versionName = "1.146.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.146.0")',MAIN)
if __name__=="__main__": unittest.main()
