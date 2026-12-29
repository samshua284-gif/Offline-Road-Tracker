"""1.138.0: written/restored name halo attached evenly, not scattered."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text(encoding='utf-8')
BACKUP=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text(encoding='utf-8')
class HaloAttachedTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 139',GRADLE)
        self.assertIn('versionName = "1.138.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.138.0")',MAIN)
        self.assertIn('minSdk = 23',GRADLE)
    def test_no_blur_scattering_halo(self):
        block=MAIN.split('val overlay =')[1].split('val suppressed')[0]
        self.assertIn('textHaloColor("rgba(255,255,255,0.90)")',block)
        self.assertIn('textHaloWidth(1.35f)',block)
        self.assertIn('textHaloBlur(0.0f)',block)
        self.assertNotIn('textHaloBlur(0.5f)',MAIN)
    def test_restored_and_written_share_one_layer(self):
        # Restore writes savedPlaces; the same live overlay draws
        # written and restored names in every layer, so the halo
        # fix reaches restored names with no separate path.
        self.assertIn('savedPlaces.filter { it.name.isNotBlank() && !it.hidden }',MAIN)
        self.assertIn('existingOverlay.setGeoJson(collection)',MAIN)
        self.assertIn('overlay.setProperties(',MAIN)
        self.assertIn('textSize(Expression.get("textSize"))',MAIN)
        self.assertIn('textColor(Expression.get("color"))',MAIN)
        self.assertIn('WRITTEN_NAME_SIZES = listOf(14f, 16f, 18f, 22f)',MAIN)
    def test_backup_preserved(self):
        self.assertIn('.put("textSizeSp", writtenNameSize(item))',BACKUP)
        self.assertIn('.put("colorHex", writtenNameColor(item))',BACKUP)
if __name__=='__main__': unittest.main()
