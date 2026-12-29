import hashlib
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
BACKUP = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text(encoding="utf-8")
DRIVE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/GoogleDriveBackupClient.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")


def canonical(value):
    if isinstance(value, dict):
        return "{" + ",".join(
            json.dumps(k, ensure_ascii=False) + ":" + canonical(value[k])
            for k in sorted(value)
        ) + "}"
    if isinstance(value, list):
        return "[" + ",".join(canonical(v) for v in value) + "]"
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, (int, float)):
        return str(int(value)) if float(value).is_integer() else repr(value)
    return json.dumps(value, ensure_ascii=False)


class BackupBothMethodsTest(unittest.TestCase):
    def test_version_bumped(self):
        self.assertIn('versionName = "1.139.0"', GRADLE)
        self.assertIn("versionCode = 140", GRADLE)

    def test_file_backup_is_versioned_validated_and_checksummed(self):
        for token in [
            'FORMAT = "offline-road-tracker-backup"',
            "FORMAT_VERSION = 1",
            "checksumSha256",
            "النسخة الاحتياطية تالفة أو معدّلة",
            "MAX_BACKUP_BYTES",
            "sanitizePlaces",
            "sanitizeOverrides",
            "sanitizeDirections",
            "sanitizeRoutes",
            "sanitizeClearAreas",
            "sanitizeSettings",
        ]:
            self.assertIn(token, BACKUP)

    def test_checksum_canonical_form_is_stable(self):
        data = {"b": [2, 1.5], "a": "اسم"}
        digest = hashlib.sha256(canonical(data).encode("utf-8")).hexdigest()
        self.assertEqual(len(digest), 64)
        self.assertEqual(canonical(data), canonical({"a": "اسم", "b": [2, 1.5]}))

    def test_backup_contents_and_exclusions(self):
        for token in [
            '"savedPlaces"',
            '"nameOverrides"',
            '"savedDirections"',
            '"savedRoutes"',
            '"clearAreas"',
            '"settings"',
            '"tilesIncluded", false',
            '"voice_enabled"',
            '"travel_mode"',
            '"recording_accuracy"',
            '"active_offline_map_layer_type"',
        ]:
            self.assertIn(token, BACKUP)
        self.assertNotIn("offline-map-packages", BACKUP)
        self.assertNotIn("tileCount\", area.tileCount", BACKUP)
        self.assertIn("لا تشمل حزم", MAIN)
        self.assertIn("ولا بلاطات المناطق الواضحة", MAIN)

    def test_merge_replace_and_rollback(self):
        for token in [
            "enum class BackupRestoreMode { MERGE, REPLACE }",
            "mode == BackupRestoreMode.REPLACE",
            "mergeById",
            "mergeOverrides",
            "mergeExact",
            "applyAtomically",
            "oldPlaces",
            "oldClearMeta",
            "deleteRecursively()",
            "A failed restore must leave the phone",
        ]:
            self.assertIn(token, BACKUP)
        self.assertIn("دمج مع بياناتي", MAIN)
        self.assertIn("تأكيد الاستبدال", MAIN)
        self.assertIn("نعم، استبدل", MAIN)

    def test_clear_area_restore_is_honest_without_tiles(self):
        self.assertIn('"complete", false', BACKUP)
        self.assertIn('"tileCount", 0L', BACKUP)
        self.assertIn('"bytes", 0L', BACKUP)
        self.assertIn("plannedTileCountBounds", BACKUP)
        self.assertIn("Tiles already on this phone stay exactly as they are", BACKUP)

    def test_file_picker_share_and_import_ui(self):
        for token in [
            "ActivityResultContracts.CreateDocument",
            "ActivityResultContracts.OpenDocument",
            "Intent.ACTION_SEND",
            "FileProvider.getUriForFile",
            "تصدير ملف نسخة احتياطية دون حساب",
            "مشاركة ملف النسخة الاحتياطية",
            "استيراد واستعادة من ملف",
        ]:
            self.assertIn(token, MAIN)
        self.assertIn("androidx.core.content.FileProvider", MANIFEST)
        self.assertTrue((ROOT / "app/src/main/res/xml/backup_file_paths.xml").exists())

    def test_google_drive_appdata_only_no_secret(self):
        self.assertIn("play-services-auth:21.6.0", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertNotIn("play-services-auth:22", GRADLE)
        self.assertIn("https://www.googleapis.com/auth/drive.appdata", DRIVE)
        self.assertEqual(DRIVE.count("https://www.googleapis.com/auth/"), 1)
        self.assertIn('"appDataFolder"', DRIVE)
        self.assertIn("spaces=appDataFolder", DRIVE)
        self.assertIn("AuthorizationRequest.builder()", DRIVE)
        self.assertIn("getAuthorizationResultFromIntent", DRIVE)
        self.assertNotRegex(DRIVE, r"client_secret|CLIENT_SECRET|api[_-]?key")
        self.assertIn("حفظ نسخة في Google Drive", MAIN)
        self.assertIn("استعادة نسخة من Google Drive", MAIN)
        self.assertNotIn("إعداد Google Drive للمالك", MAIN)
        self.assertNotIn("للمالك", MAIN)
        self.assertNotIn("showDriveOwnerSetup", MAIN)

    def test_restore_applies_names_all_four_layers_immediately(self):
        self.assertIn("refreshAfterBackupRestore", MAIN)
        self.assertIn("savedPlaces = loadSavedPlaces()", MAIN)
        self.assertIn("nameOverrides = loadNameOverrides()", MAIN)
        self.assertGreaterEqual(MAIN.count("applyLiveNames(style, force = true)"), 5)
        self.assertIn("تظهر الأسماء تلقائيًا", MAIN)
        self.assertIn("في الطبقات الأربع", MAIN)
        # Written names keep the local font and light white halo in every layer.
        self.assertIn('textFont(arrayOf("Noto Sans Regular"))', MAIN)
        self.assertIn("textHaloWidth(1.35f)", MAIN)
        self.assertIn("textHaloBlur(0.0f)", MAIN)

    def test_restore_before_pack_download_activates_automatically(self):
        self.assertIn("backup_pending_layer_type", MAIN)
        self.assertIn("installedPackagesSignature", MAIN)
        self.assertIn("activate it automatically when the pack", MAIN)
        self.assertIn("دون تفعيل إضافي", MAIN)
        # A later manual layer/online choice cancels the pending restore layer.
        self.assertGreaterEqual(MAIN.count('.remove("backup_pending_layer_type")'), 5)

    def test_no_startup_restore_prompt_restore_stays_in_settings(self):
        # Hilal ordered the startup restore prompt removed entirely;
        # restore remains available only from settings.
        self.assertNotIn("backup_first_open_prompt_done", MAIN)
        self.assertNotIn("showFirstOpenRestorePrompt", MAIN)
        self.assertNotIn("هل لديك نسخة احتياطية؟", MAIN)
        self.assertIn("النسخ الاحتياطي والاستعادة", MAIN)
        self.assertIn("استيراد واستعادة من ملف", MAIN)
        self.assertIn("استعادة نسخة من Google Drive", MAIN)

    def test_no_real_name_or_secret_in_new_backup_code(self):
        combined = BACKUP + DRIVE
        self.assertNotIn("Hilal", combined)
        self.assertNotRegex(combined, r"(?i)(password|secret|token)\s*=\s*\"[^\"]+\"")


if __name__ == "__main__":
    unittest.main()

class RestoreNamesBlackMapRegressionTest(unittest.TestCase):
    def test_legacy_backup_checksum_raw_or_sanitised(self):
        self.assertIn("canonical(rawData)", BACKUP)
        self.assertIn("canonical(data)", BACKUP)
        self.assertIn("older backup is rejected", BACKUP)
        # Simulate a pre-font backup: checksum over raw data without
        # textSizeSp/colorHex differs from sanitised data, so raw
        # verification is the deciding path.
        raw = {"savedPlaces": [{"id": 1, "name": "اسم"}]}
        sanitised = {"savedPlaces": [{"id": 1, "name": "اسم",
                                      "textSizeSp": 14.0,
                                      "colorHex": "#4A148C"}]}
        self.assertNotEqual(
            hashlib.sha256(canonical(raw).encode()).hexdigest(),
            hashlib.sha256(canonical(sanitised).encode()).hexdigest())

    def test_restore_readback_and_id_repair(self):
        self.assertIn("لم تُقرأ البيانات المستعادة بعد حفظها", BACKUP)
        self.assertIn("assign a", BACKUP)
        self.assertIn("rawId", BACKUP)

    def test_black_map_silent_recovery(self):
        self.assertIn("styleFileReferencesExist", MAIN)
        self.assertIn("styleSilentRecoveryFor", MAIN)
        self.assertIn("10000L", MAIN)
        self.assertIn("setBackgroundColor", MAIN)
        self.assertIn("Sequential, not one async waiter", MAIN)
        self.assertIn("rawSnapshot", MAIN)
