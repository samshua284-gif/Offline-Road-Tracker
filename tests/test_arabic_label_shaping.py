"""Arabic labels must not be shaped twice.

Field screenshot 2026-12-31 11:50 (1.181.0): labels appeared
but Arabic words were reversed/garbled/cut. MapLibre Native
BiDi converts Arabic to reversed presentation forms for glyph
PBFs; the bundled font-face then HarfBuzz-shaped that again.
Fix: font-face covers Latin only, Arabic/presentation forms
use bundled glyph PBFs, stack name has no spaces so the
file:// glyph URL fetches cleanly.
"""
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
MANAGER = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

def test_font_face_latin_only_arabic_uses_glyphs():
    assert '"unicode-range", "U+0000-024F"' in MANAGER
    assert 'json.contains("U+0000-024F")' in MAIN

def test_stack_name_has_no_spaces_everywhere():
    assert "Noto Sans Regular" not in MANAGER
    assert "Noto Sans Regular" not in MAIN
    assert 'val newName = "NotoSansRegular"' in MANAGER
    assert 'File(rootDir, "NotoSansRegular")' in MANAGER
    assert '.replace(" ", "")' in MANAGER  # pack fontStack normalized

def test_version_and_rules_bumped():
    assert "MAP_LABEL_RULES_VERSION = 209" in MANAGER
    assert 'versionName = "1.183.0"' in GRADLE
    assert "versionCode = 184" in GRADLE
