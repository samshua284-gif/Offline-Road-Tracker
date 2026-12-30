import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class AllLabelsRestored(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 172", GRADLE)
        self.assertIn('versionName = "1.171.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.171.0")', MAIN)
        self.assertIn("MAP_LABEL_RULES_VERSION = 204", MANAGER)

    def test_label_less_style_never_served_or_cached(self):
        self.assertIn("fun styleHasAllLabels", MAIN)
        for marker in ('glyphs', 'offline-place-labels',
                       'offline-place-labels-" + bucket'):
            self.assertIn(marker, MAIN)
        # saved, memory and disk caches all validate; disk write gated
        self.assertGreaterEqual(MAIN.count("styleHasAllLabels("), 5)
        self.assertIn("styleHasAllLabels(it) && styleFileReferencesExist(it)", MAIN)
        self.assertIn("built == null || !styleHasAllLabels(built)", MAIN)

    def test_labels_file_persistent_and_complete(self):
        self.assertIn("fun labelsFileComplete", MAIN)
        self.assertIn("file.length() < 100_000", MAIN)
        self.assertIn('endsWith("]}")', MAIN)
        self.assertIn("context.filesDir,\n            \"place-labels-\"", MAIN)
        self.assertNotIn("context.cacheDir,\n            \"place-labels-\"", MAIN)

    def test_glyphs_complete_and_borrowed(self):
        self.assertIn("Noto Sans Regular/1536-1791.pbf", MANAGER)
        self.assertIn("Noto Sans Regular/0-255.pbf", MANAGER)
        self.assertIn("!it.name.startsWith(\".\")", MANAGER)
        self.assertIn("localGlyphsDirectory()?.let { glyphsDir ->", MANAGER)
        self.assertIn("glyphsComplete", MAIN)

    def test_rotation_reapplies_written_names(self):
        self.assertIn("applyLiveNames(it, force = true)", MAIN)
        self.assertIn("configChanges", (ROOT / "app/src/main/AndroidManifest.xml").read_text())

if __name__ == "__main__":
    unittest.main()
