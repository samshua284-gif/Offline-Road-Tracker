import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
DRIVE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/GoogleDriveBackupClient.kt").read_text(encoding="utf-8")


class HangAfterCompletePackTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 137", GRADLE)
        self.assertIn('versionName = "1.136.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.136.0")', MAIN)
        self.assertIn("minSdk = 23", GRADLE)

    def test_style_cache_thread_safe(self):
        # Background prewarming writes from IO threads while the UI
        # reads/prunes: a plain HashMap can corrupt and spin.
        self.assertIn("java.util.concurrent.ConcurrentHashMap<String, String>()", MAIN)
        self.assertNotIn("val layerStyleCache = remember { mutableMapOf", MAIN)

    def test_place_labels_scan_once_and_pack_independent(self):
        self.assertIn("synchronized(placeLabelsFileLock)", MAIN)
        start = MAIN.index("fun placeLabelsFileUrl()")
        seg = MAIN[start:start + 2600]
        # Key must not carry the installed-pack signature: pack
        # completion invalidated the remembered labels file and all
        # four layer builds rescanned the places database together.
        key_part = seg.split("val remembered")[0]
        self.assertNotIn("installedPackagesSignature", key_part)
        self.assertIn("PLACES_SEED_VERSION", key_part)

    def test_prewarm_capped_and_yields_to_user_switch(self):
        self.assertIn("Sequential, not one async waiter", MAIN)
        self.assertIn("for (pack in packs.filter", MAIN)
        self.assertIn("while (mapStyleLoadInProgress &&", MAIN)

    def test_email_display_preserved(self):
        self.assertIn("الحساب المتصل", MAIN)
        self.assertIn("drive.appdata", DRIVE)


if __name__ == "__main__":
    unittest.main()
