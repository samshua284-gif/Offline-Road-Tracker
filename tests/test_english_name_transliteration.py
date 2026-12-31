"""Hilal reverted English-name transliteration 2026-12-31.

The dubbed Arabic rendering was mismatched/distorted and the huge
per-label style expression chain hung the app. English names stay
exactly as written when no documented Arabic source name exists;
Arabic source names still win first.
"""
import pathlib

ROOT = pathlib.Path(__file__).resolve().parent.parent
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/"
           "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
PLACES = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/"
          "OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


def test_transliteration_fully_removed():
    assert not (ROOT / "app/src/main/java/com/samshua/"
                "offlineroadtracker/NameTransliteration.kt").exists()
    assert "transliterateLabelExpression" not in MANAGER
    assert "transliterateEnglishNameToArabic" not in PLACES
    assert "TRANSLITERATION_" not in MANAGER


def test_english_kept_as_written_arabic_source_first():
    assert "cursor.getString(1)?.takeIf { it.isNotBlank() }" in PLACES
    assert "?: arabicAlternate" in PLACES
    assert "?: cursor.getString(0)?.takeIf { it.isNotBlank() }" in PLACES
    assert "out.put(value)" in MANAGER
    assert "translated.put(base())" in MANAGER


def test_version_and_rules_bumped():
    assert 'versionName = "1.187.0"' in GRADLE
    assert "versionCode = 188" in GRADLE
    assert "MAP_LABEL_RULES_VERSION = 213" in MANAGER
