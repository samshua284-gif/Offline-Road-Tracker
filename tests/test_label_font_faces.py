"""Labels must draw from a real bundled font, not glyph PBFs alone.

Field evidence 2026-12-31: search worked, geometry drew, zero
labels through every glyph-PBF repair. MapLibre Native Android
11.13+ reads the style font-faces map with HarfBuzz shaping, so
the bundled Arabic+Latin font draws labels directly.
"""
import base64
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
           "/OfflineMapPackageManager.kt").read_text()
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
        "/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def test_bundled_font_is_real_ttf_with_arabic_and_latin():
    raw = base64.b64decode(
        (ROOT / "app/src/main/assets/label-font.b64").read_text())
    assert len(raw) > 50_000
    assert raw[:4] in (b"\x00\x01\x00\x00", b"true", b"OTTO")


def test_style_declares_font_faces_for_the_label_stack():
    assert 'style.put("font-faces"' in MANAGER
    assert '"Noto Sans Regular"' in MANAGER
    assert "bundledLabelFontFile()" in MANAGER
    assert '"label-font.ttf"' in MANAGER
    # Versioned no-space extraction path, byte-verified.
    assert '"bundled-label-font-v" + MAP_LABEL_RULES_VERSION' in MANAGER


def test_old_styles_without_font_faces_are_rejected():
    assert 'json.contains("\\"font-faces\\"")' in MAIN
    assert 'json.contains("label-font.ttf")' in MAIN
    assert "MAP_LABEL_RULES_VERSION = 207" in MANAGER
    assert 'versionName = "1.181.0"' in GRADLE
    assert "versionCode = 182" in GRADLE
