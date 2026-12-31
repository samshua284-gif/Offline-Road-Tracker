import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SAT = (ROOT / "scripts/build_oman_satellite_package.py").read_text()
CLEAR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
         "/ClearAreaImageryManager.kt").read_text()
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
        "/MainActivity.kt").read_text()


class CloudFreeV7Field(unittest.TestCase):
    def test_revision_and_strip_cache(self):
        self.assertIn('".7"', SAT)
        self.assertIn("STRIP_CACHE_VERSION = 7", SAT)

    def test_core_candidates_need_two_agreeing_scenes(self):
        # Hilal 2026-12-31: white cumulus + black shadows remained
        # in .6; two cloudy acquisitions can agree in white.
        self.assertIn("cand_core", SAT)
        self.assertIn("cand_agree[slot] >= 2", SAT)
        self.assertIn("core = spectral_cloud(values) | shadow_cloud(values)", SAT)

    def test_unverified_holes_never_black(self):
        # JPEG tiles carry no alpha; rgb=0 holes rendered black.
        self.assertIn("verified-clear", SAT)
        self.assertIn("mean colour", SAT)
        self.assertIn("do not count as clear", SAT)

    def test_clear_area_shadow_screen_and_rebuild(self):
        self.assertIn("FEATHER_VERSION = 5", CLEAR)
        self.assertIn("val shadow = brightest <= 55", CLEAR)

    def test_installed_pack_revision_visible(self):
        self.assertIn("it.layerType + \" \" + it.version", MAIN)


if __name__ == "__main__":
    unittest.main()
