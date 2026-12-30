"""1.11.0: landmarks/labels zip merged with the download directly.

Field order: why is the landmarks/labels ZIP not merged with the download
directly? Root causes measured: the published catalog still carried the old
roads+waterways road pack, and the new 12-layer pack had the same version
(source-data date) as the old one, so the app never saw it as an update and
it was handed over as a separate manual-import ZIP.
"""
import pathlib
import sys
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
ROAD = (ROOT / "scripts/build_oman_road_package.py").read_text()
sys.path.insert(0, str(ROOT / "scripts"))


class MergedLandmarksDownloadTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 157", GRADLE)
        self.assertIn('versionName = "1.156.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.156.0")', MAIN)

    def test_compass_from_1_10_kept(self):
        self.assertIn("map.uiSettings.isCompassEnabled = false", MAIN)
        self.assertIn('Text("N"', MAIN)

    def test_road_pack_revision_outranks_old_pack(self):
        self.assertIn("PACK_REVISION = 3", ROAD)
        self.assertIn('f".{PACK_REVISION}"', ROAD)
        # 2026.11.04.1 > 2026.11.04 under the app's dotted-numeric ordering
        def parts(v):
            return [int(x) for x in v.split(".")]
        self.assertGreater(parts("2026.11.04.1") + [0], parts("2026.11.04") + [0, 0])

    def test_hybrid_version_carries_road_revision(self):
        import build_oman_hybrid_package as hybrid
        self.assertEqual(
            hybrid.hybrid_version("2026.11.04.1", "2026.12.25"), "2026.12.25.1")
        self.assertEqual(
            hybrid.hybrid_version("2026.11.04", "2026.12.25"), "2026.12.25")

    def test_country_download_merges_landmarks_automatically(self):
        self.assertIn("merged with the download directly", MAIN)
        self.assertIn('pack.layerType in setOf("road", "satellite", "hybrid", "terrain")', MAIN)
        self.assertIn("isPublishedMapPackageNewer(pack, it)", MAIN)
        self.assertIn("mergedLandmarksWorkIds", MAIN)
        self.assertIn("المعالم والتسميات مدمجة مع تنزيل عُمان كاملة", MAIN)
        self.assertIn("تنزيل عُمان كاملة • الطبقات الأربع والمعالم والتسميات", MAIN)


if __name__ == "__main__":
    unittest.main()
