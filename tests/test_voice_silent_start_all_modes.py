"""1.131.0: voice at the beginning worked in walking/cycling and
was stopped in cars only (Hilal). Cause: voice armed immediately
after the first written refresh, so the next location fix spoke
the remaining distance at the start. Fix, all three modes alike:
silent at route-drawing start, armed only after 30 m of actual
travel from the draw point, then turns/off-route/remaining/
arrival speak during travel. No mode condition anywhere.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
        / "MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class VoiceSilentStartAllModesTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 169", GRADLE)
        self.assertIn('versionName = "1.168.0"', GRADLE)

    def test_only_movement_arms_voice(self):
        self.assertEqual(MAIN.count("goToVoiceArmed = true"), 1)
        self.assertIn("routeDistanceMeters(point, drawnAt) >= 30.0", MAIN)
        self.assertIn("var goToDrawPoint", MAIN)
        # Draw, no-route, resume and mode change all start silent.
        self.assertGreaterEqual(MAIN.count("goToDrawPoint ="), 6)

    def test_no_mode_condition_on_voice(self):
        gate = MAIN.index("routeDistanceMeters(point, drawnAt) >= 30.0")
        self.assertNotIn("RouteTravelMode", MAIN[gate - 400:gate])
        speak = MAIN.index("fun speakGoTo(")
        self.assertNotIn("goToTravelMode", MAIN[speak:speak + 400])

    def test_travel_guidance_preserved(self):
        for text in ('speakGoTo("turn-" + nextTurn.pointIndex',
                     'speakGoTo("off-route"',
                     'speakGoTo("no-route"',
                     "val speakArrival = goToVoiceArmed && !initialDraw",
                     'speakGoTo("pause"', 'speakGoTo("resume"'):
            self.assertIn(text, MAIN)


if __name__ == "__main__":
    unittest.main()
