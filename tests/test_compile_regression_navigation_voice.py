import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt"
GRADLE = ROOT / "app/build.gradle.kts"


class NavigationVoiceCompileRegressionTest(unittest.TestCase):
    def test_navigation_voice_is_declared_once_and_guarded(self):
        source = MAIN.read_text(encoding="utf-8")
        declarations = re.findall(r"\bval\s+navigationVoice\b", source)
        self.assertEqual(len(declarations), 1)
        self.assertIn("val navigationVoice: (String) -> Unit", source)
        self.assertIn("if (voiceEnabled && voiceAvailable) onSpeak(message)", source)
        self.assertIn('navigationVoice("تم تفعيل الإرشاد الصوتي")', source)
        self.assertLess(
            source.index("val navigationVoice"),
            source.index('Text("الإرشاد الصوتي"'),
        )

    def test_version_is_1610(self):
        gradle = GRADLE.read_text(encoding="utf-8")
        self.assertIn("versionCode = 123", gradle)
        self.assertIn('versionName = "1.122.0"', gradle)


if __name__ == "__main__":
    unittest.main()
