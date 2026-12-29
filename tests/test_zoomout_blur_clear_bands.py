"""1.139.0: blur at zoom-out, clear only at maximum zoom (Hilal).

Cause: clear-area underlay bands declared tileSize 512 while their
tiles are really 256px, so MapLibre covered the camera with tiles
one zoom shallower and stretched them double; only the deepest
band (256) stayed clear at maximum zoom. The clear grade also
tapered contrast/saturation down by zoom 18, washing intermediate
zooms out. Base imagery taper past native zoom 14 was likewise
deeper than needed.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
CLEAR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
PKG = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class ZoomOutBlurClearBandsTest(unittest.TestCase):
    def test_every_clear_band_true_tile_size(self):
        self.assertIn('.put("tileSize", 256)', CLEAR)
        self.assertNotIn("512 else 256", CLEAR)
        self.assertNotIn('.put("tileSize", 512)', CLEAR)

    def test_clear_grade_no_wash_taper(self):
        # Real tiles at every band zoom: grade stays at the proven
        # medium values at intermediate and maximum zoom alike.
        self.assertIn("val contrast: Any = 0.04", CLEAR)
        self.assertIn(
            'val saturation: Any = if (layerType == "hybrid") -0.10 else -0.06',
            CLEAR,
        )
        self.assertIn("0.79 else 0.81", CLEAR)
        self.assertIn('.put("raster-resampling", "linear")', CLEAR)

    def test_base_medium_preserved_gentle_taper(self):
        # Medium distance (to native zoom 14) unchanged; gentler
        # taper past it so zoom-out overzoom does not wash out.
        self.assertIn(".put(14.0).put(0.06).put(18.0).put(-0.10)", PKG)
        self.assertIn(".put(14.0).put(-0.08).put(18.0).put(-0.16)", PKG)
        self.assertIn(".put(14.0).put(-0.04).put(18.0).put(-0.14)", PKG)
        self.assertIn('if (role == "raster") source.put("tileSize", 256)', PKG)
        # Terrain grade untouched.
        self.assertIn('if (installed.layerType == "terrain") 0.0', PKG)

    def test_cached_styles_invalidated(self):
        # Old saved/disk styles carry the 512 bands and wash taper;
        # the rules version bump rebuilds them.
        self.assertIn("MAP_LABEL_RULES_VERSION = 193", PKG)

    def test_version(self):
        self.assertIn("versionCode = 140", GRADLE)
        self.assertIn('versionName = "1.139.0"', GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn('Text("الإصدار 1.139.0")', MAIN)


if __name__ == "__main__":
    unittest.main()
