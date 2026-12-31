"""1.193.0: clear-area downloads must not repeat or split in two.

Field report 2026-12-31: the same place listed twice, one complete
108 km area and one incomplete 73 km copy with 0 tiles. Exact-bounds
matching created a second entry whenever the box size differed, on
download and on restore.
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PKG = ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
MAIN = (PKG / "MainActivity.kt").read_text(encoding="utf-8")
CLEAR = (PKG / "ClearAreaImageryManager.kt").read_text(encoding="utf-8")
BACKUP = (PKG / "BackupManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
MANAGER = (PKG / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")


def overlap_share(a, b):
    w = min(a[2], b[2]) - max(a[0], b[0])
    h = min(a[3], b[3]) - max(a[1], b[1])
    if w <= 0 or h <= 0:
        return 0.0
    smaller = min((a[2] - a[0]) * (a[3] - a[1]),
                  (b[2] - b[0]) * (b[3] - b[1]))
    return (w * h) / smaller if smaller > 0 else 0.0


# Same centre, 108 km complete vs 73 km empty copy (screenshot shape,
# synthetic coordinates only).
BIG = (0.0, 0.0, 1.08, 1.08)
SMALL_INSIDE = (0.175, 0.175, 0.905, 0.905)
NEIGHBOUR = (1.0, 0.0, 2.08, 1.08)
FAR = (5.0, 5.0, 6.0, 6.0)


class ClearAreaNoSplitTest(unittest.TestCase):
    def test_version_bumped(self):
        self.assertIn('versionName = "1.194.0"', GRADLE)
        self.assertIn("versionCode = 195", GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 219", MANAGER)
        self.assertIn("الإصدار 1.194.0", MAIN)

    def test_overlap_simulation(self):
        # Smaller copy inside the complete area: duplicate.
        self.assertGreaterEqual(overlap_share(BIG, SMALL_INSIDE), 0.8)
        # Neighbouring area merely touching at the edge: kept.
        self.assertLess(overlap_share(BIG, NEIGHBOUR), 0.8)
        self.assertEqual(overlap_share(BIG, FAR), 0.0)

    def test_list_collapses_duplicates_preserving_tiles(self):
        self.assertIn("mergeOverlappingDuplicates(deduped)", CLEAR)
        self.assertIn("overlapShare(a, b) >= 0.8", CLEAR)
        # Keeper: complete first, then most real tiles.
        self.assertIn("compareBy<ClearAreaInfo> { it.complete }", CLEAR)
        self.assertIn(".thenBy { it.tileCount }", CLEAR)
        # Duplicate tiles move into keeper before folder removal.
        self.assertIn("tile.renameTo(target)", CLEAR)
        self.assertIn("duplicateDirs.forEach { it.deleteRecursively() }", CLEAR)
        # Downloading / feathering area is never merged underfoot.
        self.assertIn("a.id in feathering || b.id in feathering", CLEAR)

    def test_download_reuses_overlapping_area(self):
        self.assertIn("union = unionBounds(union, existing)", CLEAR)
        self.assertIn(
            ".filter { sameOrOverlapping(boundsOf(it), areaBounds) }", CLEAR)
        # Old exact-bounds-only resume matching is gone.
        self.assertNotIn("abs(area.west - areaBounds[0])", CLEAR)

    def test_restore_merges_overlapping(self):
        self.assertIn(
            "manager.sameOrOverlapping(manager.boundsOf(area), importedBounds)",
            BACKUP)
        self.assertIn("duplicateInBackup", BACKUP)
        # Keeper bounds never shrink on restore.
        self.assertIn("val unionWest = minOf(matchBounds[0], west)", BACKUP)

    def test_delete_button_never_wraps(self):
        self.assertIn(
            'Text("حذف", color = MaterialTheme.colorScheme.error, '
            "maxLines = 1, softWrap = false)", MAIN)
        self.assertIn(
            'Text("استئناف تنزيل الناقص", maxLines = 1, softWrap = false)',
            MAIN)


if __name__ == "__main__":
    unittest.main()
