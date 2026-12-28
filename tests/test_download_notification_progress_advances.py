import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
def read(p): return (ROOT/p).read_text()
class DownloadNotificationProgressAdvances(unittest.TestCase):
    def test_segment_progress_is_synchronised_and_monotonic(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/AtomicFileDownloader.kt')
        # Eight segment threads raced the throttle: bursts passed
        # together, Android dropped excess notification updates and
        # an older value could overwrite a newer one.
        self.assertIn('synchronized(lock)',s)
        self.assertIn('shown > lastSentValue',s)
    def test_pack_notification_updates_directly_throttled(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt')
        # No per-callback re-entry into WorkManager foreground.
        self.assertNotIn('setForegroundAsync(',s)
        self.assertIn('NOTIFICATION_MIN_INTERVAL_MS = 1_000L',s)
        self.assertIn('percent != lastNotifiedPercent',s)
        self.assertIn('NotificationManagerCompat.from(applicationContext).notify(',s)
        self.assertIn('synchronized(progressLock)',s)
        # Counter, percent, measured speed and bar together.
        self.assertIn('MB • $percent%$speedText',s)
        self.assertIn('.setSubText(',s)
        self.assertIn('.setProgress(',s)
        # Installing stage updates the notification too, not frozen.
        self.assertIn('اكتمل التنزيل • جارٍ تثبيت الحزمة',s)
        self.assertIn('stage == STAGE_INSTALLING',s)
    def test_clear_area_notification_percent_and_throttle(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaDownloadService.kt')
        self.assertIn('بلاطة • $percent%',s)
        self.assertIn('percent != lastNotifiedPercent',s)
        self.assertIn('synchronized(notifyLock)',s)
        self.assertIn('.setProgress(100, percent.coerceIn(0, 100), false)',s)
if __name__=='__main__': unittest.main()
