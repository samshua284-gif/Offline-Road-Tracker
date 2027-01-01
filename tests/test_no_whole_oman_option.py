from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
MGR=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
def test_whole_oman_option_removed_square_only():
    assert 'عُمان كاملة واضحة (احتياط اختياري)' not in MAIN
    assert 'تنزيل عُمان كاملة احتياطًا' not in MAIN
    assert 'wholeOmanConfirm' not in MAIN
    assert 'plannedWholeOmanTileCount' not in MGR
    assert 'planWholeOman' not in MGR
    assert 'استخدم مربع التحديد لتنزيل منطقة واضحة' in MGR
    assert 'تحديد مربع على الخريطة وتنزيله' in MAIN
def test_legacy_tiles_not_rendered_or_deleted_forced():
    assert '!isWholeOman(it) && it.tileCount > 0' in MGR
    assert 'if (isWholeOman(area)) return sources' in MGR
    assert 'if (isWholeOman(area)) return emptyList()' in MGR
    assert 'Existing legacy tiles are not deleted here' in MGR
    assert 'clearAreaPendingDelete = area' in MAIN
def test_version_bumped():
    assert 'versionCode = 227' in GRADLE
    assert 'versionName = "1.226.0"' in GRADLE
    assert 'الإصدار 1.226.0' in MAIN
