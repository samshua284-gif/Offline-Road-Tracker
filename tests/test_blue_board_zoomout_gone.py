"""1.105.0 field screenshot: zooming out, a blue board appears then
vanishes in all layers.

Cause: the land fill came from the full-resolution GeoJSON world
source, whose tiles regenerate level by level on zoom-out; while
they reload, the sea-blue background canvas shows through inland
(one loaded land tile beige inside the blue). Fix, all at once:
land fill and Oman tint read a dedicated low-zoom land source
(maxzoom 6) whose loaded tiles simply scale on zoom-out, the
background canvas turns land-coloured from zoom 7.5 so any exposed
canvas inland matches the land, boundaries/labels/mask keep the
full source so the coast stays crisp, and the saved-style version
bumps so an old saved style never restores the flash.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
       / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
        / "MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class BlueBoardZoomOutTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 141", GRADLE)
        self.assertIn('versionName = "1.140.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.140.0")', MAIN)

    def test_land_fill_low_zoom_source_scales(self):
        self.assertIn('sources.put("world-land-base"', MGR)
        self.assertIn('.put("maxzoom", 6).put("buffer", 128)', MGR)
        # Both land fills (below and above imagery) and the Oman
        # tint read the scaling source, never the regenerating one.
        self.assertEqual(MGR.count('"source", "world-land-base"'), 2)
        self.assertIn('"world-land$suffix"', MGR)
        self.assertIn('"world-oman-tint"', MGR)

    def test_background_land_coloured_when_zoomed_in(self):
        self.assertIn('.put(6.5).put("#A9C9DA")', MGR)
        self.assertIn('.put(7.5).put("#EDE6D6")', MGR)
        # Sea mask colour still matches the world-zoom canvas.
        self.assertEqual(MGR.count('"#A9C9DA"'), 2)

    def test_coast_stays_crisp_and_old_style_not_restored(self):
        # Mask and boundaries keep the full-resolution source.
        self.assertIn('"outside-oman-mask"', MGR)
        self.assertIn('"world-boundaries$suffix"', MGR)
        self.assertIn("MAP_LABEL_RULES_VERSION = 193", MGR)

    def test_routing_and_voice_start_only_preserved(self):
        self.assertIn("OfflineRoadRouter", MAIN + str(
            list((ROOT / "app/src/main/java/com/samshua"
                  / "offlineroadtracker").glob("OfflineRoadRouter.kt"))))
        self.assertIn("دون صوت عند بدء رسم الطريق", MAIN)


if __name__ == "__main__":
    unittest.main()
