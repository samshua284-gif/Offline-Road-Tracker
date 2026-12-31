import base64, io, re, unittest, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()

def read_varint(b, i):
    shift = value = 0
    while True:
        value |= (b[i] & 0x7F) << shift; i += 1
        if not b[i-1] & 0x80: return value, i
        shift += 7

def stack_name(b):
    assert b[0] == 0x0A
    _, i = read_varint(b, 1)
    assert b[i] == 0x0A
    n, j = read_varint(b, i+1)
    return b[j:j+n].decode()

class GlyphFontstackMatch(unittest.TestCase):
    def test_bundled_pbf_internal_name_mismatch_is_patched(self):
        z = zipfile.ZipFile(io.BytesIO(base64.b64decode(
            (ROOT / "app/src/main/assets/glyphs.b64").read_bytes())))
        self.assertEqual(len(z.namelist()), 9)
        for name in z.namelist():
            # Proven evidence: internal name is not the requested stack.
            self.assertEqual(stack_name(z.read(name)), "Sans Regular", name)
        self.assertIn("patchGlyphStackName", MANAGER)
        self.assertIn('val newName = "Noto Sans Regular"', MANAGER)

    def test_every_text_font_is_the_patched_stack(self):
        fonts = set(re.findall(r'text-font"\)\.put\(JSONArray\(\)\.put\("([^"]+)"\)', MANAGER + MAIN))
        fonts |= set(re.findall(r'textFont\(arrayOf\("([^"]+)"\)\)', MAIN))
        self.assertEqual(fonts, {"Noto Sans Regular"})

    def test_ambient_cache_not_disabled_or_cleared(self):
        self.assertNotIn("setMaximumAmbientCacheSize", MAIN)
        self.assertNotIn("clearAmbientCache", MAIN)

    def test_rules_and_version_bumped(self):
        self.assertIn("MAP_LABEL_RULES_VERSION = 206", MANAGER)
        gradle = (ROOT / "app/build.gradle.kts").read_text()
        self.assertIn('versionName = "1.180.0"', gradle)
        self.assertIn("versionCode = 181", gradle)

if __name__ == "__main__":
    unittest.main()
