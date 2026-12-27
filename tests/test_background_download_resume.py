import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
def read(p): return (ROOT/p).read_text()
class BackgroundDownloadResume(unittest.TestCase):
    def test_clear_area_foreground_service_auto_resume(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaDownloadService.kt')
        for needle in ['startForeground','START_STICKY','savePending','loadPending','resumeIfPending','إلغاء التنزيل','استئناف تلقائي','waitSeconds']:
            self.assertIn(needle,s)
        m=read('app/src/main/AndroidManifest.xml')
        self.assertIn('ClearAreaDownloadService',m); self.assertIn('FOREGROUND_SERVICE_DATA_SYNC',m); self.assertIn('POST_NOTIFICATIONS',m)
    def test_ui_uses_service_not_raw_thread(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt')
        self.assertIn('ClearAreaDownloadService.start',s); self.assertIn('ClearAreaDownloadService.cancel',s)
        self.assertNotIn('clearAreaManager.downloadBounds',s)
    def test_pack_worker_expedited_foreground(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt')
        self.assertIn('setExpedited',s); self.assertIn('getForegroundInfo',s); self.assertIn('DownloadCancelReceiver',s)
    def test_workmanager_foreground_service_type_declared(self):
        # Android 15 crash: SystemForegroundService started with dataSync
        # (0x1) while merged manifest declared no type (0x0).
        m=read('app/src/main/AndroidManifest.xml')
        self.assertIn('xmlns:tools=',m)
        self.assertIn('androidx.work.impl.foreground.SystemForegroundService',m)
        self.assertIn('tools:node="merge"',m)
        self.assertGreaterEqual(m.count('android:foregroundServiceType="dataSync"'),2)
        self.assertIn('android.permission.FOREGROUND_SERVICE_DATA_SYNC',m)
        s=read('app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt')
        self.assertIn('FOREGROUND_SERVICE_TYPE_DATA_SYNC',s)
    def test_gentler_retry_passes(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt')
        self.assertIn('for (pass in 0..5)',s); self.assertIn('private var limit = 12',s)
if __name__=='__main__': unittest.main()
