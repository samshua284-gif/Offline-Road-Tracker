"""1.105.0: live-name originals keep Expression types (build 1.102 failed)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()
class LiveNamesTypes(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 157", GRADLE)
        self.assertIn('versionName = "1.156.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.156.0")', MAIN)
    def test_text_field_captured_as_expression_not_formatted_value(self):
        self.assertIn("layer.filter to layer.textField?.expression", MAIN)
        self.assertNotIn("layer.textField?.value", MAIN)
    def test_set_filter_never_nullable(self):
        self.assertNotIn("layer.setFilter(original)", MAIN)
        self.assertNotIn("if (hidden.isEmpty()) originals?.first\n", MAIN)
        self.assertIn("original ?: Expression.literal(true)", MAIN)
        self.assertIn("originals?.first ?: Expression.literal(true)", MAIN)
if __name__ == "__main__":
    unittest.main()
