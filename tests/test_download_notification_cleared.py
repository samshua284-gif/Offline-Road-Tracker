import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
def read(p): return (ROOT/p).read_text()
class DownloadNotificationCleared(unittest.TestCase):
    def test_clear_area_terminal_removes_notification(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaDownloadService.kt')
        # Never detach: a detached notification lingers with a spinner
        # after the download has finished.
        self.assertNotIn('STOP_FOREGROUND_DETACH',s)
        self.assertIn('finishAndClearNotification',s)
        self.assertIn('stopForeground(STOP_FOREGROUND_REMOVE)',s)
        self.assertIn('.cancel(NOTIFICATION_ID)',s)
        self.assertIn('if (terminal) return',s)
        # Stale notification cleared on app open when nothing pending.
        self.assertIn('clear any notification left',s)
    def test_pack_worker_clears_notification_on_every_exit(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt')
        self.assertNotIn('override fun onStopped()',s)
        self.assertIn('} finally {',s)
        self.assertIn('finished = true',s)
        self.assertIn('if (!finished) runCatching',s)
        self.assertIn('fun clearNotification(context: Context)',s)
        self.assertIn('NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)',s)
    def test_ui_clears_pack_notification_on_terminal_states(self):
        s=read('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt')
        self.assertEqual(s.count('OfflineAssetDownloadWorker.clearNotification(context)'),2)
        self.assertIn('WorkInfo.State.FAILED, WorkInfo.State.CANCELLED',s)
if __name__=='__main__': unittest.main()
