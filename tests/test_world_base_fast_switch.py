"""1.46.0: Oman alone in black on satellite/hybrid/terrain, and
layer switching delayed a little.

Road showed neighbouring countries and sea; the other layers showed
Oman alone surrounded by black because their JPEG raster tiles are
opaque outside Oman and the style background was dark. Now a bundled
Natural Earth 1:110m world base (public domain, offline, no extra
download) sits under every layer, a sea-coloured mask with an
Oman-shaped hole covers the opaque rectangle outside Oman with
neighbouring land over it, and country/sea labels draw above.
Layer styles are cached and preloaded so switching does not rebuild
manifests, road overlay and place labels on every tap.
"""
import json
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
        / "MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
       / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
ASSET = ROOT / "app/src/main/assets/world-base.geojson"


class WorldBaseTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 148", GRADLE)
        self.assertIn('versionName = "1.147.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.147.0")', MAIN)

    def test_asset_neighbours_sea_and_mask(self):
        self.assertLess(ASSET.stat().st_size, 400_000)
        fc = json.loads(ASSET.read_text(encoding="utf-8"))
        kinds = {}
        for f in fc["features"]:
            kinds.setdefault(f["properties"]["kind"], []).append(f)
        countries = {f["properties"]["name"] for f in kinds["country"]}
        for name in ("Oman", "United Arab Emirates", "Saudi Arabia",
                     "Yemen", "Iran", "Qatar", "Pakistan", "India"):
            self.assertIn(name, countries)
        labels = {f["properties"]["name"]: f["properties"]
                  for f in kinds["country-label"]}
        self.assertEqual(labels["Oman"]["name_ar"], "عُمان")
        self.assertIn("name_ar", labels["United Arab Emirates"])
        seas = {f["properties"]["name"] for f in kinds["sea-label"]}
        self.assertIn("Arabian Sea", seas)
        self.assertIn("Gulf of Oman", seas)
        mask = kinds["outside-oman-mask"][0]
        # World rectangle plus Oman-shaped hole(s): mainland + Musandam.
        self.assertGreaterEqual(len(mask["geometry"]["coordinates"]), 3)

    def test_no_black_background_world_under_and_mask_above(self):
        self.assertNotIn('"#20242A"', MGR)
        self.assertIn('.put(6.5).put("#A9C9DA")', MGR)
        self.assertIn('sources.put("world-base"', MGR)
        self.assertIn("worldBaseLayers(aboveImagery = false)", MGR)
        self.assertIn("worldBaseLayers(aboveImagery = true)", MGR)
        self.assertIn('"outside-oman-mask"', MGR)
        # Mask fades by zoom 12 so the simplified border never cuts
        # real coastal imagery zoomed in.
        self.assertIn(".put(9.0).put(1.0).put(12.0).put(0.0)", MGR)
        # Road overlay copy of the world base must not paint over imagery.
        self.assertIn('layer.optString("id").startsWith("world-")', MGR)

    def test_clear_area_above_mask_below_labels(self):
        self.assertIn('"world-boundaries-above"', MAIN)
        self.assertIn("insertAt = i + 1; break", MAIN)


class FastSwitchTest(unittest.TestCase):
    def test_styles_cached_and_preloaded(self):
        self.assertIn("private val styleCache = ConcurrentHashMap", MGR)
        self.assertIn("styleCache[key]?.let { return it }", MGR)
        self.assertIn("val layerStyleCache = remember", MAIN)
        self.assertIn("suspend fun buildLayerStyle", MAIN)
        # Restored active layer first; every Oman layer preloads
        # as soon as it is ready, without the eight second wait.
        self.assertIn("delay(1200L)", MAIN)
        self.assertIn("while (!appResumed || !mapStyleReady) delay(200L)", MAIN)
        # Blue dot added to loaded style, no whole-style re-parse.
        self.assertNotIn("withCurrentLocationDot(offlineStyleJson", MAIN)
        self.assertIn("addCurrentLocationDot(style, it)", MAIN)


if __name__ == "__main__":
    unittest.main()
