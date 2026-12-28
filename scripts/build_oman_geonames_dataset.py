#!/usr/bin/env python3
"""Build a provenance-verified GeoNames Oman natural-features search package."""
from __future__ import annotations

import argparse
import csv
import datetime as dt
import hashlib
import io
import json
import math
import urllib.error
import urllib.request
import zipfile
from pathlib import Path
from typing import Any
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
SOURCE_ID = "geonames-oman"
SOURCE_URL = "https://download.geonames.org/export/dump/OM.zip"
ALLOWED_HOST = "download.geonames.org"
MAX_ARCHIVE_BYTES = 32 * 1024 * 1024
MAX_TEXT_BYTES = 64 * 1024 * 1024
# Real source feature codes only; no name or geometry is invented.
# T: mountains/hills/peaks/ranges/ridges/spurs/slopes/passes and the
# valleys/gorges/ravines (shaab) between them. H: wadis (incl. mouth,
# sections and junctions), streams, ravines, canals, springs, falls, lakes.
MOUNTAIN_CODES = {"MT", "MTS", "HLL", "HLLS", "PK", "PKS", "RNG", "RDGE", "SPUR", "SLP", "PASS", "SDL", "BUTE", "PROM", "HDLD"}
VALLEY_CODES = {"VAL", "VALS", "GRGE", "CNYN"}
RELIEF_CODES = {"DSRT", "PLN", "PLAT", "PLATX", "ERG", "DUNE", "SAND", "REG", "HMDA"}
WATER_CODES = {"STM", "STMA", "STMB", "STMC", "STMD", "STMH", "STMI", "STMIX",
               "STMM", "STMQ", "STMR", "STMS", "STMX", "RVN",
               "WAD", "WADB", "WADM", "WADS", "WADX", "WADJ",
               "CNL", "CNLA", "CNLB", "CNLD", "CNLI", "CNLN", "CNLQ", "CNLS", "CNLX",
               "DTCH", "DTCHD", "DTCHI", "SPNG", "SPNS", "FLLS", "FLLSX",
               "LK", "LKS", "LKC", "LKI", "LKN", "LKO", "LKSB", "LKSC", "LKX",
               "RSV", "RSVI", "RSVT", "BAY", "BAYS", "GULF"}
HEADER = [
    "id", "name", "latitude", "longitude", "category", "country_code",
    "name_ar", "name_source", "source_id", "name_language",
    "alternate_names", "alternate_name_records",
]


def download_archive(url: str = SOURCE_URL) -> tuple[bytes, str]:
    parsed = urlparse(url)
    if parsed.scheme != "https" or parsed.hostname != ALLOWED_HOST or parsed.path != "/export/dump/OM.zip":
        raise ValueError("Refusing untrusted GeoNames archive URL")
    request = urllib.request.Request(url, headers={"User-Agent": "OfflineRoadTracker-GeoNames/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        final = urlparse(response.geturl())
        if final.scheme != "https" or final.hostname != ALLOWED_HOST:
            raise ValueError("GeoNames archive redirected to an untrusted host")
        raw = response.read(MAX_ARCHIVE_BYTES + 1)
        modified = response.headers.get("Last-Modified", "")
    if len(raw) > MAX_ARCHIVE_BYTES:
        raise ValueError("GeoNames archive exceeds the 32 MiB safety limit")
    return raw, modified


def _release_date(last_modified: str) -> str:
    if last_modified:
        try:
            from email.utils import parsedate_to_datetime
            value = parsedate_to_datetime(last_modified)
            if value.tzinfo is None:
                value = value.replace(tzinfo=dt.timezone.utc)
            return value.astimezone(dt.timezone.utc).date().isoformat()
        except (TypeError, ValueError, OverflowError):
            pass
    return dt.datetime.now(dt.timezone.utc).date().isoformat()


def _parse_alternates(raw: str, primary: str, geoname_id: str) -> list[dict[str, str]]:
    result = []
    seen = {primary.casefold()}
    for value in raw.split(","):
        name = " ".join(value.split())
        if not name or name.casefold() in seen:
            continue
        seen.add(name.casefold())
        result.append({
            "name": name, "language": "", "type": "other",
            "source": SOURCE_ID, "sourceId": geoname_id,
        })
        if len(result) == 20:
            break
    return result


def records_to_rows(text: str) -> list[list[str]]:
    rows: list[list[str]] = []
    seen_ids: set[int] = set()
    seen_names: set[tuple[str, str, int, int]] = set()
    for line_number, line in enumerate(text.splitlines(), 1):
        if not line:
            continue
        fields = line.split("\t")
        if len(fields) != 19:
            raise ValueError(f"GeoNames row {line_number} must contain 19 fields")
        geoname_id, name, _ascii, alternate, latitude, longitude, feature_class, feature_code, country = fields[:9]
        if country != "OM" or not name.strip():
            continue
        if not ((feature_class == "T" and feature_code in
                 MOUNTAIN_CODES | VALLEY_CODES | RELIEF_CODES) or
                (feature_class == "H" and feature_code in WATER_CODES)):
            continue
        if not geoname_id.isdigit() or int(geoname_id) <= 0:
            raise ValueError(f"Invalid GeoNames feature ID at row {line_number}")
        numeric_id = int(geoname_id)
        if numeric_id in seen_ids:
            raise ValueError(f"Duplicate GeoNames feature ID: {geoname_id}")
        seen_ids.add(numeric_id)
        try:
            lat, lon = float(latitude), float(longitude)
        except ValueError as exc:
            raise ValueError(f"Invalid GeoNames coordinates at row {line_number}") from exc
        if not math.isfinite(lat) or not math.isfinite(lon) or not -90 <= lat <= 90 or not -180 <= lon <= 180:
            raise ValueError(f"Invalid GeoNames coordinates at row {line_number}")
        primary = " ".join(name.split())
        # Non-duplicated: same source name + family in the same ~1 km cell
        # is one feature for search/labels, however many records repeat it.
        family = ("mountain" if feature_code in MOUNTAIN_CODES else
                  "valley" if feature_code in VALLEY_CODES else
                  "relief" if feature_code in RELIEF_CODES else "waterway")
        name_key = (family, primary.casefold(), round(lat * 100), round(lon * 100))
        if name_key in seen_names:
            continue
        seen_names.add(name_key)
        stable = int.from_bytes(hashlib.sha256(f"{SOURCE_ID}\0{geoname_id}".encode()).digest()[:8], "big") & 0x7fffffffffffffff
        if stable == 0:
            stable = 1
        aliases = _parse_alternates(alternate, primary, geoname_id)
        # An Arabic-script alternate is a real source name, kept verbatim as
        # the Arabic display name; nothing is transliterated or translated.
        name_ar = ""
        if not any("\u0600" <= ch <= "\u06ff" for ch in primary):
            for alias in list(aliases):
                if any("\u0600" <= ch <= "\u06ff" for ch in alias["name"]):
                    name_ar = alias["name"]
                    aliases.remove(alias)
                    break
        elif any("\u0600" <= ch <= "\u06ff" for ch in primary):
            name_ar = primary
        category = family + ":" + feature_class + "." + feature_code
        rows.append([
            str(stable), primary, format(lat, ".8f"), format(lon, ".8f"),
            category, "OM", name_ar, SOURCE_ID, geoname_id, "",
            "|".join(item["name"] for item in aliases),
            json.dumps(aliases, ensure_ascii=False, separators=(",", ":")),
        ])
    rows.sort(key=lambda row: (row[1].casefold(), row[0]))
    return rows


def make_tsv(rows: list[list[str]]) -> bytes:
    output = io.StringIO(newline="")
    writer = csv.writer(output, delimiter="\t", lineterminator="\n", quoting=csv.QUOTE_MINIMAL)
    writer.writerow(HEADER)
    for row in rows:
        if len(row) != 12:
            raise ValueError("GeoNames output row must have 12 columns")
        writer.writerow(row)
    return output.getvalue().encode("utf-8")


def make_manifest(tsv: bytes, archive: bytes, release_date: str) -> dict[str, Any]:
    return {
        "packageSchemaVersion": 1,
        "datasetId": "oman-geonames-natural-features",
        "datasetVersion": release_date,
        "region": "OM",
        "dataFile": "places.tsv",
        "featureCount": sum(1 for line in tsv.decode("utf-8").splitlines()[1:] if line),
        "sha256": hashlib.sha256(tsv).hexdigest(),
        "sources": [{
            "id": SOURCE_ID,
            "name": "GeoNames Oman country dump — named mountains and hydrography",
            "url": SOURCE_URL,
            "release": release_date,
            "license": "CC-BY",
            "attribution": "GeoNames",
        }],
        "sourceArchiveSha256": hashlib.sha256(archive).hexdigest(),
        "notes": (
            "Point features only: mountains/hills/peaks/ranges/ridges/passes, "
            "valleys/gorges/ravines (shaab), desert/plain relief, and wadis/streams/"
            "canals/springs/falls/lakes. Same name+family within ~1 km is kept once. "
            "Arabic-script source alternates are kept verbatim as the Arabic name; "
            "no name is translated, transliterated or inferred, and no line or "
            "polygon geometry is fabricated."
        ),
    }


def build_package(output: Path, archive: bytes, last_modified: str = "") -> dict[str, Any]:
    if len(archive) > MAX_ARCHIVE_BYTES:
        raise ValueError("GeoNames archive exceeds the 32 MiB safety limit")
    with zipfile.ZipFile(io.BytesIO(archive)) as source:
        entries = source.infolist()
        names = [entry.filename for entry in entries]
        if len(names) != len(set(names)) or set(names) - {"OM.txt", "readme.txt"} or "OM.txt" not in names:
            raise ValueError("GeoNames archive has an unexpected file inventory")
        member = next(entry for entry in entries if entry.filename == "OM.txt")
        if member.file_size > MAX_TEXT_BYTES:
            raise ValueError("GeoNames Oman text file exceeds the 64 MiB safety limit")
        if source.testzip() is not None:
            raise ValueError("GeoNames archive failed ZIP CRC validation")
        text = source.read("OM.txt").decode("utf-8")
    rows = records_to_rows(text)
    if not rows:
        raise ValueError("GeoNames Oman dump contains no supported named natural features")
    tsv = make_tsv(rows)
    manifest = make_manifest(tsv, archive, _release_date(last_modified))
    # Reuse the app-compatible row validator used by the HOT package builder.
    try:
        from .build_oman_places_dataset import _validate_places_tsv
    except ImportError:
        from build_oman_places_dataset import _validate_places_tsv
    _validate_places_tsv(tsv, len(rows))
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = output.with_suffix(output.suffix + ".tmp")
    try:
        with zipfile.ZipFile(temporary, "w", compression=zipfile.ZIP_DEFLATED) as target:
            target.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8"))
            target.writestr("places.tsv", tsv)
        with zipfile.ZipFile(temporary) as check:
            if set(check.namelist()) != {"manifest.json", "places.tsv"} or check.testzip() is not None:
                raise ValueError("Generated GeoNames package failed ZIP validation")
            stored = check.read("places.tsv")
            stored_manifest = json.loads(check.read("manifest.json"))
            if hashlib.sha256(stored).hexdigest() != stored_manifest["sha256"]:
                raise ValueError("Generated GeoNames package checksum mismatch")
            _validate_places_tsv(stored, stored_manifest["featureCount"])
        temporary.replace(output)
    finally:
        temporary.unlink(missing_ok=True)
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", default="dist/oman-geonames-natural-features.zip")
    args = parser.parse_args()
    try:
        archive, modified = download_archive()
        manifest = build_package(Path(args.output), archive, modified)
        print(f"Built {manifest['featureCount']} GeoNames Oman natural-feature records")
        return 0
    except (OSError, ValueError, zipfile.BadZipFile, UnicodeDecodeError, urllib.error.URLError) as exc:
        print(f"GeoNames package build failed: {exc}")
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
