package com.samshua.offlineroadtracker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.InputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PushbackInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

internal data class OfflineAlternateName(
    val name: String,
    val language: String = "",
    val type: String = "other",
    val source: String = "",
    val sourceId: String = ""
)

internal data class OfflinePlaceResult(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val category: String,
    val countryCode: String,
    val nameArabic: String? = null,
    val nameSource: String = "",
    val sourceId: String = "",
    val alternateNames: String = "",
    val alternateNameRecords: List<OfflineAlternateName> = emptyList(),
    val nameLanguage: String = ""
) {
    /**
     * Select one source-backed display name for the device language.
     * Official and local aliases may be displayed; historic and transliterated
     * forms remain searchable but are never promoted to the primary label.
     */
    val displayName: String
        get() {
            val deviceLanguage = java.util.Locale.getDefault().language
                .lowercase(java.util.Locale.ROOT)
            fun preferredAlias(language: String): String? =
                alternateNameRecords.asSequence()
                    .filter { it.language.substringBefore('-').equals(language, ignoreCase = true) }
                    .filter { it.type == "official" || it.type == "local" }
                    .sortedBy { if (it.type == "official") 0 else 1 }
                    .map { it.name }
                    .firstOrNull { it.isNotBlank() }

            if (deviceLanguage == "ar") {
                return nameArabic?.takeIf { it.isNotBlank() }
                    ?: preferredAlias("ar")
                    ?: name
            }
            if (nameLanguage.substringBefore('-').equals(deviceLanguage, ignoreCase = true) ||
                nameLanguage.isBlank()) {
                return name
            }
            return preferredAlias(deviceLanguage) ?: name
        }
}

/**
 * Local-only place index. It never performs network requests.
 * Place records are populated by the verified offline dataset importer.
 */
internal class OfflinePlaceSearchDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE places (
                id INTEGER PRIMARY KEY,
                name TEXT NOT NULL,
                normalized_name TEXT NOT NULL,
                latitude REAL NOT NULL,
                longitude REAL NOT NULL,
                category TEXT NOT NULL DEFAULT '',
                country_code TEXT NOT NULL DEFAULT '',
                name_ar TEXT NOT NULL DEFAULT '',
                name_source TEXT NOT NULL DEFAULT '',
                source_id TEXT NOT NULL DEFAULT '',
                alternate_names TEXT NOT NULL DEFAULT '',
                name_language TEXT NOT NULL DEFAULT ''
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX places_name_idx ON places(normalized_name)")
        createAlternateNamesTable(db)
        db.execSQL(
            """CREATE VIRTUAL TABLE places_fts USING fts4(
                name,
                name_ar,
                normalized_name,
                category,
                country_code,
                alternate_names,
                tokenize=unicode61
            )""".trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE places ADD COLUMN name_ar TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE places ADD COLUMN name_source TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE places ADD COLUMN source_id TEXT NOT NULL DEFAULT ''")
            db.execSQL("DROP TABLE IF EXISTS places_fts")
            db.execSQL(
                """CREATE VIRTUAL TABLE places_fts USING fts4(
                    name, name_ar, normalized_name, category, country_code,
                    tokenize=unicode61
                )""".trimIndent()
            )
            db.rawQuery("SELECT id, name, name_ar, normalized_name, category, country_code FROM places", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val values = ContentValues().apply {
                        put("docid", cursor.getLong(0))
                        put("name", cursor.getString(1))
                        put("name_ar", cursor.getString(2))
                        put("normalized_name", cursor.getString(3))
                        put("category", cursor.getString(4))
                        put("country_code", cursor.getString(5))
                    }
                    db.insertOrThrow("places_fts", null, values)
                }
            }
        }
        if (oldVersion < 3) {
            db.execSQL("DROP TABLE IF EXISTS places_fts")
            db.execSQL(
                """CREATE VIRTUAL TABLE places_fts USING fts4(
                    name, name_ar, normalized_name, category, country_code,
                    tokenize=unicode61
                )""".trimIndent()
            )
            db.rawQuery(
                "SELECT id, name, name_ar, normalized_name, category, country_code FROM places",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val values = ContentValues().apply {
                        put("docid", cursor.getLong(0))
                        put("name", cursor.getString(1))
                        put("name_ar", cursor.getString(2) ?: "")
                        put("normalized_name", normalize(
                            cursor.getString(1) + " " + (cursor.getString(2) ?: "")
                        ))
                        put("category", cursor.getString(4) ?: "")
                        put("country_code", cursor.getString(5) ?: "")
                    }
                    db.insertOrThrow("places_fts", null, values)
                }
            }
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE places ADD COLUMN alternate_names TEXT NOT NULL DEFAULT ''")
            db.execSQL("DROP TABLE IF EXISTS places_fts")
            db.execSQL(
                """CREATE VIRTUAL TABLE places_fts USING fts4(
                    name, name_ar, normalized_name, category, country_code, alternate_names,
                    tokenize=unicode61
                )""".trimIndent()
            )
            db.rawQuery(
                "SELECT id, name, name_ar, normalized_name, category, country_code, alternate_names FROM places",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val values = ContentValues().apply {
                        put("docid", cursor.getLong(0))
                        put("name", cursor.getString(1))
                        put("name_ar", cursor.getString(2) ?: "")
                        put("normalized_name", cursor.getString(3) ?: "")
                        put("category", cursor.getString(4) ?: "")
                        put("country_code", cursor.getString(5) ?: "")
                        put("alternate_names", cursor.getString(6) ?: "")
                    }
                    db.insertOrThrow("places_fts", null, values)
                }
            }
        }
        if (oldVersion < 5) {
            createAlternateNamesTable(db)
            db.rawQuery("SELECT id, alternate_names FROM places WHERE alternate_names <> ''", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val placeId = cursor.getLong(0)
                    cursor.getString(1).orEmpty().split('|').map { it.trim() }
                        .filter { it.isNotEmpty() }.distinct().forEach { legacyName ->
                            val values = ContentValues().apply {
                                put("place_id", placeId)
                                put("name", legacyName)
                                put("language", "")
                                put("name_type", "other")
                            }
                            db.insertWithOnConflict("place_alternate_names", null, values, SQLiteDatabase.CONFLICT_REPLACE)
                        }
                }
            }
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE places ADD COLUMN name_language TEXT NOT NULL DEFAULT ''")
        }
    }

    fun placeCount(): Int = readableDatabase.rawQuery(
        "SELECT COUNT(*) FROM places", null
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    /**
     * Nearest named populated place to a point, Arabic name first.
     * Used as the default name of a downloaded clear area, so the
     * settings list reads as a real place instead of a generic box.
     * Falls back to the nearest named feature of any kind.
     */
    fun nearestPlaceName(latitude: Double, longitude: Double): String? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        val lonScale = kotlin.math.cos(Math.toRadians(latitude)).coerceAtLeast(0.2)
        fun query(where: String): String? = runCatching {
            readableDatabase.rawQuery(
                """SELECT name, name_ar, alternate_names FROM places
                   WHERE $where
                   ORDER BY ((latitude - ?) * (latitude - ?)) +
                            ((longitude - ?) * ? * (longitude - ?) * ?)
                   LIMIT 1""".trimIndent(),
                arrayOf(
                    latitude.toString(), latitude.toString(),
                    longitude.toString(), lonScale.toString(),
                    longitude.toString(), lonScale.toString()
                )
            ).use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val arabicAlternate = (cursor.getString(2) ?: "").split('|')
                    .map { it.trim() }.firstOrNull { alt ->
                        alt.any { ch -> ch in '\u0600'..'\u06FF' }
                    }
                cursor.getString(1)?.takeIf { it.isNotBlank() }
                    ?: arabicAlternate
                    ?: cursor.getString(0)?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
        return query(
            "category IN ('place:city','place:town','place:suburb'," +
                "'place:village','place:hamlet','place:locality')"
        ) ?: query("name <> ''")
    }

    fun search(query: String, limit: Int = 12): List<OfflinePlaceResult> {
        val normalized = normalize(query)
        val tokens = normalized.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        val matchExpression = tokens.joinToString(" AND ") { token ->
            "\"" + token.replace("\"", "") + "\"*"
        }
        val db = readableDatabase
        val matchedPlaces = mutableListOf<Pair<Long, OfflinePlaceResult>>()
        // Exact normalized phrase first, always: a label that exists on
        // the map must appear in results ahead of loose full-text matches
        // (field report: the exact name was missing while other places
        // showed). Full-text matches follow, de-duplicated by id.
        db.rawQuery(
            """SELECT p.name, p.latitude, p.longitude, p.category, p.country_code,
                      p.name_ar, p.name_source, p.source_id, p.alternate_names, p.id, p.name_language
               FROM places p
               WHERE p.normalized_name LIKE '%' || ? || '%'
               ORDER BY CASE WHEN p.normalized_name LIKE ? || '%' THEN 0 ELSE 1 END,
                        length(p.name), p.name
               LIMIT ?""".trimIndent(),
            arrayOf(normalized, normalized, limit.coerceIn(1, 50).toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val lat = cursor.getDouble(1); val lon = cursor.getDouble(2)
                if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    matchedPlaces.add(cursor.getLong(9) to OfflinePlaceResult(
                        cursor.getString(0), lat, lon,
                        cursor.getString(3) ?: "", cursor.getString(4) ?: "",
                        cursor.getString(5)?.takeIf { it.isNotBlank() },
                        cursor.getString(6) ?: "", cursor.getString(7) ?: "",
                        cursor.getString(8) ?: "",
                        nameLanguage = cursor.getString(10) ?: ""))
                }
            }
        }
        db.rawQuery(
            """SELECT p.name, p.latitude, p.longitude, p.category, p.country_code,
                      p.name_ar, p.name_source, p.source_id, p.alternate_names, p.id, p.name_language
               FROM places_fts f
               JOIN places p ON p.id = f.docid
               WHERE places_fts MATCH ?
               ORDER BY length(p.name), p.name
               LIMIT ?""".trimIndent(),
            arrayOf(matchExpression, limit.coerceIn(1, 50).toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val lat = cursor.getDouble(1)
                val lon = cursor.getDouble(2)
                if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    if (matchedPlaces.none { it.first == cursor.getLong(9) }) matchedPlaces.add(
                        cursor.getLong(9) to OfflinePlaceResult(
                            cursor.getString(0), lat, lon,
                            cursor.getString(3) ?: "", cursor.getString(4) ?: "",
                            cursor.getString(5)?.takeIf { it.isNotBlank() },
                            cursor.getString(6) ?: "", cursor.getString(7) ?: "",
                            cursor.getString(8) ?: "",
                            nameLanguage = cursor.getString(10) ?: ""
                        )
                    )
                }
            }
        }
        if (matchedPlaces.isEmpty()) {
            // Fallback: partial match on the normalized name (Arabic and
            // Latin), trying each token and its form without the definite
            // article, so a real place is found even when the full-text
            // index or exact token form misses it.
            val variants = tokens.flatMap { token ->
                listOf(token, token.removePrefix("ال")).filter { it.length >= 2 }
            }.distinct()
            if (variants.isNotEmpty()) {
                val where = variants.joinToString(" OR ") {
                    "p.normalized_name LIKE '%' || ? || '%'"
                }
                db.rawQuery(
                    """SELECT p.name, p.latitude, p.longitude, p.category, p.country_code,
                              p.name_ar, p.name_source, p.source_id, p.alternate_names, p.id, p.name_language
                       FROM places p WHERE $where
                       ORDER BY length(p.name), p.name LIMIT ?""".trimIndent(),
                    (variants + limit.coerceIn(1, 50).toString()).toTypedArray()
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val lat = cursor.getDouble(1); val lon = cursor.getDouble(2)
                        if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                            matchedPlaces.add(cursor.getLong(9) to OfflinePlaceResult(
                                cursor.getString(0), lat, lon,
                                cursor.getString(3) ?: "", cursor.getString(4) ?: "",
                                cursor.getString(5)?.takeIf { it.isNotBlank() },
                                cursor.getString(6) ?: "", cursor.getString(7) ?: "",
                                cursor.getString(8) ?: "",
                                nameLanguage = cursor.getString(10) ?: ""))
                        }
                    }
                }
            }
        }
        val capped = matchedPlaces.take(limit.coerceIn(1, 50))
        val alternateNamesByPlace = readAlternateNameRecords(db, capped.map { it.first })
        return capped.map { (placeId, place) ->
            place.copy(alternateNameRecords = alternateNamesByPlace[placeId].orEmpty())
        }
    }

    /**
     * GeoJSON point labels drawn on every offline layer (road, satellite,
     * hybrid, terrain): populated places, mountains, valleys/gorges
     * (shaab), relief, and wadi/waterway names that the vector packages do
     * not already label. Road/street and HOT waterway line labels come from
     * the vector packages themselves (label-only overlay on satellite), so
     * they are not repeated here. Names are verbatim source names, Arabic
     * first where the source carries it; the same name+family near the same
     * place from two sources is drawn once (HOT geometry-backed first).
     * Each feature carries minZoom, priority, textSize and colour.
     */
    fun mapLabelFeaturesJson(limit: Int = 30000): String {
        fun nameKey(raw: String): String {
            // One key per real place however sources spell it: Arabic
            // hamza/alef and ya/ta-marbuta variants, diacritics and
            // tatweel fold together, and an administrative prefix
            // (wilaya/governorate/city) does not make a second label
            // beside the town itself (field screenshot).
            var key = raw.lowercase(java.util.Locale.ROOT)
                .replace(Regex("[\\u064B-\\u0652\\u0670\\u0640]"), "")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ى', 'ي').replace('ة', 'ه')
                .replace(Regex("[\\p{Punct}]+"), " ")
                .replace(Regex("\\s+"), " ").trim()
            for (prefix in listOf("wadi ", "wady ", "jabal ", "jebel ", "mount ",
                    "وادي ", "شعب ", "جبل ", "ولايه ", "محافظه ", "مدينه ", "ال")) {
                if (key.startsWith(prefix)) { key = key.removePrefix(prefix).trim(); break }
            }
            return key
        }
        data class Row(val name: String, val altName: String, val category: String,
                       val source: String, val lat: Double, val lon: Double,
                       val alternateNames: List<String> = emptyList())
        val rows = mutableListOf<Row>()
        readableDatabase.rawQuery(
            // Every searchable name also draws on the map in all four
            // layers — names must not live only in search results
            // (field report). No category filter here.
            """SELECT name, name_ar, latitude, longitude, category, name_source, alternate_names FROM places
               ORDER BY name""".trimIndent(), null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val lat = cursor.getDouble(2); val lon = cursor.getDouble(3)
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                // Arabic first: name_ar, then any real Arabic-script
                // alternate from the source, then the verbatim name.
                // English remains only where no Arabic name exists in
                // any source; nothing is translated or invented.
                val arabicAlternate = (cursor.getString(6) ?: "").split('|')
                    .map { it.trim() }.firstOrNull { alt ->
                        alt.any { ch -> ch in '\u0600'..'\u06FF' }
                    }
                val display = cursor.getString(1)?.takeIf { it.isNotBlank() }
                    ?: arabicAlternate
                    ?: cursor.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                rows.add(Row(display, cursor.getString(0) ?: "",
                    cursor.getString(4) ?: "", cursor.getString(5) ?: "", lat, lon,
                    (cursor.getString(6) ?: "").split('|')
                        .map { it.trim() }.filter { it.isNotBlank() }))
            }
        }
        // HOT waterways already carry line labels in every vector package;
        // remember them only to suppress a duplicate GeoNames point label.
        val vectorWaterwayKeys = rows
            .filter { it.category.startsWith("waterway:") && it.source != "geonames-oman" }
            .map { nameKey(it.name) to (kotlin.math.round(it.lat * 20).toInt() to
                    kotlin.math.round(it.lon * 20).toInt()) }.toSet()
        // One name, one label per area — across ALL families and sources.
        // The same area arrived as place + mountain + valley + waterway and
        // each family drew its own copy; family must not be part of the key.
        val keptByName = mutableMapOf<String, MutableList<Pair<Double, Double>>>()
        val features = JSONArray()
        val ordered = rows.sortedWith(compareBy<Row> { row ->
            when {
                row.category == "place:city" -> 0
                row.category == "place:town" -> 1
                row.category.startsWith("mountain:") -> 2
                row.category.startsWith("valley:") -> 3
                row.category == "place:village" -> 4
                row.category.startsWith("waterway:") -> 5
                row.category == "place:hamlet" -> 6
                else -> 7
            }
        }.thenBy { it.name })
        for (row in ordered) {
            if (features.length() >= limit.coerceIn(1, 50000)) break
            val family = row.category.substringBefore(':')
            if (family == "waterway" && row.source != "geonames-oman") continue
            val cellLat = kotlin.math.round(row.lat * 20).toInt()
            val cellLon = kotlin.math.round(row.lon * 20).toInt()
            if (family == "waterway" &&
                (nameKey(row.name) to (cellLat to cellLon)) in vectorWaterwayKeys) continue
            // Every spelling a source carries for this place claims
            // the same spot, so a second source naming it in Arabic,
            // English or an alternate cannot draw it again nearby.
            val keys = (listOf(row.name, row.altName) + row.alternateNames)
                .map { nameKey(it) }.filter { it.isNotBlank() }.distinct()
            val duplicate = keys.any { key ->
                keptByName[key]?.any { (keptLat, keptLon) ->
                    kotlin.math.abs(keptLat - row.lat) <= 0.30 &&
                        kotlin.math.abs(keptLon - row.lon) <= 0.30
                } == true
            }
            if (duplicate) continue
            keys.forEach { key ->
                keptByName.getOrPut(key) { mutableListOf() }.add(row.lat to row.lon)
            }
            // Zoom-gated density (field screenshot: names stacked
            // unreadably when zoomed out). Only cities/towns label the
            // zoomed-out map; mountains, villages, wadis and relief
            // enter as the user zooms in, and collision placement
            // (allow-overlap=false) thins the rest by priority.
            val (minZoom, priority, textSize) = when {
                row.category == "place:city" -> Triple(5, 1, 15.0)
                row.category == "place:town" -> Triple(7, 2, 13.0)
                row.category.startsWith("mountain:") -> Triple(9, 3, 11.5)
                row.category.startsWith("valley:") -> Triple(10, 8, 11.0)
                row.category == "place:village" -> Triple(9, 4, 12.0)
                row.category.startsWith("waterway:") -> Triple(10, 9, 11.0)
                row.category == "place:hamlet" -> Triple(11, 6, 11.0)
                row.category == "place:isolated_dwelling" -> Triple(12, 7, 10.0)
                row.category.startsWith("relief:") -> Triple(10, 10, 11.0)
                else -> Triple(11, 11, 11.0)
            }
            // Keep edge labels inside the land they name (field
            // screenshot: the Ja'alan label sat outside the coast).
            // East-coast names anchor right so the text extends inland
            // to the west; north-coast names anchor top so the text
            // sits below the point; west and south edges mirror this.
            // Interior labels keep the centred anchor, so density and
            // dedupe are unchanged.
            val anchor = when {
                row.lon >= 58.8 && row.lat in 16.0..23.9 -> "right"
                row.lat >= 24.0 && row.lon in 51.5..56.8 -> "top"
                row.lon <= 52.8 && row.lat in 16.0..26.5 -> "left"
                row.lat <= 17.2 && row.lon in 52.0..59.9 -> "bottom"
                else -> "center"
            }
            val color = when (family) {
                "waterway", "valley" -> "#1D5F7A"
                "mountain", "relief" -> "#6B4A2A"
                else -> "#1F2A33"
            }
            features.put(
                JSONObject().put("type", "Feature")
                    .put("properties", JSONObject()
                        .put("name", row.name).put("category", row.category)
                        .put("minZoom", minZoom).put("priority", priority)
                        .put("textSize", textSize).put("color", color).put("anchor", anchor))
                    .put("geometry", JSONObject().put("type", "Point")
                        .put("coordinates", JSONArray().put(row.lon).put(row.lat)))
            )
        }
        return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
    }

    /**
     * Imports a legacy UTF-8 TSV file or a checksum-verified ZIP dataset package.
     * ZIP validation completes before the existing index is transactionally replaced.
     */
    fun importDataset(input: InputStream): Int {
        val probe = PushbackInputStream(input, 4)
        val first = probe.read()
        val second = probe.read()
        if (second >= 0) probe.unread(second)
        if (first >= 0) probe.unread(first)
        val isZip = first == 0x50 && second == 0x4b
        return if (isZip) importDatasetPackage(probe) else importTsv(probe)
    }

    private fun importDatasetPackage(input: InputStream, wrapperDepth: Int = 0): Int {
        var manifestBytes: ByteArray? = null
        var dataBytes: ByteArray? = null
        var nestedPackageBytes: ByteArray? = null
        ZipInputStream(input).use { zip ->
            val seen = mutableSetOf<String>()
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory && entry.name in setOf(
                    "manifest.json", "places.tsv", "oman-places-index.zip"
                )) {
                    "الحزمة تحتوي ملفاً غير مسموح: ${entry.name}"
                }
                require(seen.add(entry.name)) { "ملف مكرر داخل الحزمة: ${entry.name}" }
                val limit = when (entry.name) {
                    "manifest.json" -> MAX_MANIFEST_BYTES
                    else -> MAX_DATASET_BYTES
                }
                val bytes = readZipEntryLimited(zip, limit)
                when (entry.name) {
                    "manifest.json" -> manifestBytes = bytes
                    "places.tsv" -> dataBytes = bytes
                    "oman-places-index.zip" -> {
                        require(wrapperDepth == 0) { "لا يُسمح بتداخل حزم البحث أكثر من مستوى واحد" }
                        nestedPackageBytes = bytes
                    }
                }
                zip.closeEntry()
            }
        }
        if (nestedPackageBytes != null) {
            require(manifestBytes == null && dataBytes == null && wrapperDepth == 0) {
                "غلاف حزمة البحث يجب أن يحتوي ملف ZIP داخلياً واحداً فقط"
            }
            return importDatasetPackage(ByteArrayInputStream(nestedPackageBytes), wrapperDepth + 1)
        }
        val manifestPayload = manifestBytes ?: throw IllegalArgumentException("ملف manifest.json مفقود")
        val dataPayload = dataBytes ?: throw IllegalArgumentException("ملف places.tsv مفقود")
        val manifest = JSONObject(String(manifestPayload, Charsets.UTF_8))
        require(manifest.optInt("packageSchemaVersion", -1) == 1) {
            "إصدار تنسيق حزمة البيانات غير مدعوم"
        }
        require(manifest.optString("datasetId").isNotBlank() &&
            manifest.optString("datasetId").length <= 120) { "معرّف مجموعة البيانات غير صالح" }
        require(manifest.optString("datasetVersion").isNotBlank() &&
            manifest.optString("region").isNotBlank()) { "إصدار البيانات أو المنطقة غير محدد" }
        require(manifest.optString("dataFile") == "places.tsv") {
            "اسم ملف البيانات داخل الحزمة غير معتمد"
        }
        val expectedHash = manifest.optString("sha256").lowercase(java.util.Locale.ROOT)
        require(expectedHash.matches(Regex("[a-f0-9]{64}"))) { "قيمة SHA-256 غير صالحة" }
        val actualHash = MessageDigest.getInstance("SHA-256")
            .digest(dataPayload).joinToString("") { "%02x".format(it) }
        require(actualHash == expectedHash) { "فشل التحقق من سلامة ملف places.tsv (SHA-256)" }

        val sources = manifest.optJSONArray("sources")
            ?: throw IllegalArgumentException("قائمة مصادر البيانات مفقودة")
        require(sources.length() in 1..100) { "عدد مصادر البيانات غير صالح" }
        val sourceIds = mutableSetOf<String>()
        for (index in 0 until sources.length()) {
            val source = sources.getJSONObject(index)
            val id = source.optString("id").trim()
            require(id.isNotBlank() && sourceIds.add(id)) { "معرّف مصدر مفقود أو مكرر" }
            listOf("name", "url", "release", "license", "attribution").forEach { field ->
                require(source.optString(field).isNotBlank()) {
                    "بيانات المصدر $id ناقصة: $field"
                }
            }
            require(source.optString("url").startsWith("https://", ignoreCase = true)) {
                "رابط المصدر $id يجب أن يستخدم HTTPS"
            }
        }

        val rowCount = countDatasetRows(dataPayload)
        require(rowCount > 0 && rowCount == manifest.optInt("featureCount", -1)) {
            "عدد السجلات لا يطابق featureCount في manifest"
        }
        validatePackageProvenance(dataPayload, sourceIds)
        return importTsv(ByteArrayInputStream(dataPayload), sourceIds)
    }

    private fun readZipEntryLimited(zip: ZipInputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val read = zip.read(buffer)
            if (read < 0) break
            require(output.size().toLong() + read <= limit.toLong()) {
                "أحد ملفات الحزمة يتجاوز الحد المسموح"
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    /**
     * Parse one TSV record using the CSV quoting rules used by the Python
     * dataset builders. JSON columns contain double quotes and are therefore
     * quoted by csv.writer even though the outer delimiter is a tab.
     */
    private fun parseTsvRow(line: String): List<String> {
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var afterQuote = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                quoted && char == '"' && index + 1 < line.length && line[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' && !quoted && field.isEmpty() && !afterQuote -> quoted = true
                char == '"' && quoted -> {
                    quoted = false
                    afterQuote = true
                }
                char == '\t' && !quoted -> {
                    fields += field.toString()
                    field.setLength(0)
                    afterQuote = false
                }
                else -> {
                    require(!afterQuote || char.isWhitespace()) {
                        "Invalid TSV quoting at character ${index + 1}"
                    }
                    if (!afterQuote) field.append(char)
                }
            }
            index++
        }
        require(!quoted) { "Unclosed quoted TSV field" }
        fields += field.toString()
        return fields
    }

    private fun countDatasetRows(bytes: ByteArray): Int {
        var count = 0
        ByteArrayInputStream(bytes).bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEachIndexed { index, raw ->
                val line = if (index == 0) raw.removePrefix("\uFEFF") else raw
                if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
                val columns = parseTsvRow(line)
                if (index == 0 && columns.size >= 2 &&
                    columns[0].trim().equals("id", true) &&
                    columns[1].trim().equals("name", true)) return@forEachIndexed
                count++
            }
        }
        return count
    }

    private fun validatePackageProvenance(bytes: ByteArray, sourceIds: Set<String>) {
        ByteArrayInputStream(bytes).bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEachIndexed { index, raw ->
                val line = if (index == 0) raw.removePrefix("\uFEFF") else raw
                if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
                val columns = parseTsvRow(line)
                if (index == 0 && columns.size >= 2 &&
                    columns[0].trim().equals("id", true) &&
                    columns[1].trim().equals("name", true)) return@forEachIndexed
                require(columns.size == 12) {
                    "حزم التوزيع تتطلب 12 عموداً مع بيانات المصدر المنظمة (السطر ${index + 1})"
                }
                val nameSource = columns[7].trim()
                val sourceFeatureId = columns[8].trim()
                require(nameSource in sourceIds && sourceFeatureId.isNotBlank()) {
                    "مصدر أو معرّف المعلم مفقود/غير معروف في السطر ${index + 1}"
                }
                val aliases = parseAlternateNamesJson(columns[11])
                aliases.forEach { alias ->
                    if (alias.type == "official" || alias.type == "local" ||
                        alias.language.substringBefore('-').equals("ar", true)) {
                        require(alias.source in sourceIds && alias.sourceId.isNotBlank()) {
                            "الاسم الرسمي/المحلي/العربي البديل بلا مصدر موثق في السطر ${index + 1}"
                        }
                    }
                }
            }
        }
    }

    /**
     * Replaces the index from UTF-8 TSV rows:
     * id, name, latitude, longitude, category, country code[, Arabic name, name source, source ID, language, legacy alternate names, structured alternate names JSON].
     * Column 11 retains legacy pipe-separated aliases; optional column 12 stores name/language/type/source/sourceId objects.
     * Arabic names are never generated from English; an optional Arabic field is accepted only
     * when it contains Arabic-script characters.
     * Packaged imports replace only records owned by the package's declared sources;
     * plain TSV imports retain the legacy full-index replacement behavior.
     * Each import is transactional: malformed or empty datasets leave the previous
     * records untouched.
     */
    fun importTsv(input: InputStream, replaceSourceIds: Set<String>? = null): Int {
        val db = writableDatabase
        var imported = 0
        db.beginTransaction()
        try {
            if (replaceSourceIds.isNullOrEmpty()) {
                db.delete("places_fts", null, null)
                db.delete("place_alternate_names", null, null)
                db.delete("places", null, null)
            } else {
                val placeholders = replaceSourceIds.joinToString(",") { "?" }
                val args = replaceSourceIds.toTypedArray()
                // Manifest source IDs are stored in name_source; source_id
                // holds the per-feature ID. Deleting by source_id matched
                // nothing, so re-importing over an existing index collided
                // with the old rows (UNIQUE constraint places.id).
                db.delete(
                    "places_fts",
                    "docid IN (SELECT id FROM places WHERE name_source IN ($placeholders))",
                    args
                )
                db.delete(
                    "place_alternate_names",
                    "place_id IN (SELECT id FROM places WHERE name_source IN ($placeholders))",
                    args
                )
                db.delete("places", "name_source IN ($placeholders)", args)
            }
            input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEachIndexed { index, rawLine ->
                    // Accept UTF-8 files with or without a BOM and ignore blank/comment rows.
                    val line = if (index == 0) rawLine.removePrefix("\uFEFF") else rawLine
                    if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
                    val columns = parseTsvRow(line)
                    require(columns.size == 6 || columns.size == 10 || columns.size == 11 || columns.size == 12) {
                        "Invalid place row at line ${index + 1}"
                    }
                    // Header rows are optional; the documented column order remains fixed.
                    if (index == 0 && columns[0].trim().equals("id", true) &&
                        columns[1].trim().equals("name", true)) return@forEachIndexed
                    val id = columns[0].trim().toLong()
                    val name = columns[1].trim()
                    val latitude = columns[2].trim().toDouble()
                    val longitude = columns[3].trim().toDouble()
                    val category = columns[4].trim()
                    val countryCode = columns[5].trim().uppercase(java.util.Locale.ROOT)
                    val nameArabic = columns.getOrNull(6)?.trim().orEmpty()
                    val nameSource = columns.getOrNull(7)?.trim().orEmpty()
                    val sourceId = columns.getOrNull(8)?.trim().orEmpty()
                    val nameLanguage = columns.getOrNull(9)?.trim().orEmpty()
                    val legacyAlternateNames = columns.getOrNull(10)?.split('|')
                        ?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
                    val alternateNameRecords = parseAlternateNamesJson(columns.getOrNull(11).orEmpty())
                    val alternateNames = (legacyAlternateNames + alternateNameRecords.map { it.name })
                        .distinct().joinToString("|")
                    require(alternateNames.length <= 2000 &&
                        alternateNames.split('|').size <= 20) {
                        "Too many or too-long alternate names at line ${index + 1}"
                    }
                    require(id > 0L && name.isNotEmpty()) { "Invalid id or name at line ${index + 1}" }
                    require(latitude.isFinite() && latitude in -90.0..90.0) {
                        "Invalid latitude at line ${index + 1}"
                    }
                    require(longitude.isFinite() && longitude in -180.0..180.0) {
                        "Invalid longitude at line ${index + 1}"
                    }
                    require(countryCode.isEmpty() || countryCode.matches(Regex("[A-Z]{2}"))) {
                        "Invalid country code at line ${index + 1}"
                    }
                    require(nameArabic.isEmpty() || nameArabic.any { it in '\u0600'..'\u06FF' }) {
                        "Arabic name must be supplied in Arabic script at line ${index + 1}"
                    }
                    require(nameArabic.isEmpty() || nameSource.isNotBlank()) {
                        "Arabic name requires a recorded source at line ${index + 1}"
                    }
                    require(nameLanguage.isEmpty() || nameLanguage.matches(Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})*"))) {
                        "Invalid language code at line ${index + 1}"
                    }
                    val normalized = normalize("$name $nameArabic ${alternateNames.replace('|', ' ')}")
                    val place = ContentValues().apply {
                        put("id", id)
                        put("name", name)
                        put("name_ar", nameArabic)
                        put("normalized_name", normalized)
                        put("latitude", latitude)
                        put("longitude", longitude)
                        put("category", category)
                        put("country_code", countryCode)
                        put("name_source", nameSource)
                        put("source_id", sourceId)
                        put("alternate_names", alternateNames)
                        put("name_language", nameLanguage)
                    }
                    // An ID may already exist from another package (or a
                    // duplicate row in this file); replace it instead of
                    // failing the whole import with a UNIQUE constraint.
                    db.delete("places_fts", "docid = ?", arrayOf(id.toString()))
                    db.delete("place_alternate_names", "place_id = ?", arrayOf(id.toString()))
                    db.delete("places", "id = ?", arrayOf(id.toString()))
                    db.insertOrThrow("places", null, place)
                    val recordsToInsert = (alternateNameRecords +
                        legacyAlternateNames.map { OfflineAlternateName(it) })
                        .distinctBy { listOf(it.name, it.language, it.type) }
                    insertAlternateNameRecords(db, id, recordsToInsert)
                    val fts = ContentValues().apply {
                        put("docid", id)
                        put("name", name)
                        put("name_ar", nameArabic)
                        put("normalized_name", normalized)
                        put("category", category)
                        put("country_code", countryCode)
                        put("alternate_names", alternateNames)
                    }
                    db.insertOrThrow("places_fts", null, fts)
                    imported++
                }
            }
            require(imported > 0) { "Dataset contains no place records" }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return imported
    }

    /** Inserts a place and its FTS row in one transaction. Intended for the dataset importer. */
    fun insertPlace(
        id: Long,
        name: String,
        latitude: Double,
        longitude: Double,
        category: String = "",
        countryCode: String = "",
        alternateNames: String = "",
        alternateNameRecords: List<OfflineAlternateName> = emptyList(),
        nameLanguage: String = ""
    ) {
        require(id > 0L && name.isNotBlank())
        require(latitude.isFinite() && latitude in -90.0..90.0)
        require(longitude.isFinite() && longitude in -180.0..180.0)
        val allAlternateNames = (alternateNames.split('|').map { it.trim() }.filter { it.isNotEmpty() } +
            alternateNameRecords.map { it.name }).distinct().joinToString("|")
        require(allAlternateNames.length <= 2000 && allAlternateNames.split('|').size <= 20)
        require(nameLanguage.isEmpty() || nameLanguage.matches(Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})*")))
        validateAlternateNameRecords(alternateNameRecords)
        val normalized = normalize("$name ${allAlternateNames.replace('|', ' ')}")
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("place_alternate_names", "place_id = ?", arrayOf(id.toString()))
            db.delete("places", "id = ?", arrayOf(id.toString()))
            val values = ContentValues().apply {
                put("id", id)
                put("name", name.trim())
                put("normalized_name", normalized)
                put("latitude", latitude)
                put("longitude", longitude)
                put("category", category)
                put("country_code", countryCode.uppercase())
                put("alternate_names", allAlternateNames)
                put("name_language", nameLanguage)
            }
            db.insertOrThrow("places", null, values)
            val recordsToInsert = (alternateNameRecords +
                alternateNames.split('|').map { it.trim() }.filter { it.isNotEmpty() }
                    .map { OfflineAlternateName(it) })
                .distinctBy { listOf(it.name, it.language, it.type) }
            insertAlternateNameRecords(db, id, recordsToInsert)
            db.delete("places_fts", "docid = ?", arrayOf(id.toString()))
            val fts = ContentValues().apply {
                put("docid", id)
                put("name", name.trim())
                put("name_ar", "")
                put("normalized_name", normalized)
                put("category", category)
                put("country_code", countryCode.uppercase())
                put("alternate_names", allAlternateNames)
            }
            db.insertOrThrow("places_fts", null, fts)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun createAlternateNamesTable(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS place_alternate_names (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                place_id INTEGER NOT NULL,
                name TEXT NOT NULL,
                language TEXT NOT NULL DEFAULT '',
                name_type TEXT NOT NULL DEFAULT 'other',
                source TEXT NOT NULL DEFAULT '',
                source_id TEXT NOT NULL DEFAULT '',
                UNIQUE(place_id, name, language, name_type)
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS place_alt_names_place_idx ON place_alternate_names(place_id)")
    }

    private fun parseAlternateNamesJson(raw: String): List<OfflineAlternateName> {
        if (raw.isBlank()) return emptyList()
        val array = JSONArray(raw)
        require(array.length() <= 20) { "Too many structured alternate names" }
        val records = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            OfflineAlternateName(
                name = item.optString("name").trim(),
                language = item.optString("language").trim(),
                type = item.optString("type", "other").trim().ifBlank { "other" },
                source = item.optString("source").trim(),
                sourceId = item.optString("sourceId").trim()
            )
        }
        validateAlternateNameRecords(records)
        return records
    }

    private fun validateAlternateNameRecords(records: List<OfflineAlternateName>) {
        require(records.size <= 20) { "Too many alternate names" }
        records.forEach { record ->
            require(record.name.isNotBlank() && record.name.length <= 200)
            require(record.language.isEmpty() ||
                record.language.matches(Regex("[a-z]{2,3}(-[A-Za-z0-9]{2,8})*")))
            require(record.type in setOf("official", "local", "historic", "transliteration", "other"))
            require(record.source.length <= 300 && record.sourceId.length <= 200)
        }
    }

    private fun insertAlternateNameRecords(db: SQLiteDatabase, placeId: Long, records: List<OfflineAlternateName>) {
        validateAlternateNameRecords(records)
        records.distinctBy { listOf(it.name, it.language, it.type) }.forEach { record ->
            val values = ContentValues().apply {
                put("place_id", placeId)
                put("name", record.name)
                put("language", record.language)
                put("name_type", record.type)
                put("source", record.source)
                put("source_id", record.sourceId)
            }
            db.insertWithOnConflict(
                "place_alternate_names", null, values, SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }

    private fun readAlternateNameRecords(
        db: SQLiteDatabase,
        placeIds: List<Long>
    ): Map<Long, List<OfflineAlternateName>> {
        if (placeIds.isEmpty()) return emptyMap()
        val recordsByPlace = linkedMapOf<Long, MutableList<OfflineAlternateName>>()
        val placeholders = placeIds.joinToString(",") { "?" }
        db.rawQuery(
            "SELECT place_id, name, language, name_type, source, source_id " +
                "FROM place_alternate_names WHERE place_id IN ($placeholders) ORDER BY place_id, id",
            placeIds.map { it.toString() }.toTypedArray()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val placeId = cursor.getLong(0)
                recordsByPlace.getOrPut(placeId) { mutableListOf() } += OfflineAlternateName(
                    cursor.getString(1), cursor.getString(2) ?: "",
                    cursor.getString(3) ?: "other", cursor.getString(4) ?: "",
                    cursor.getString(5) ?: ""
                )
            }
        }
        return recordsByPlace
    }

    companion object {
        private const val DATABASE_NAME = "offline_places.db"
        private const val DATABASE_VERSION = 6
        private const val MAX_MANIFEST_BYTES = 1 * 1024 * 1024
        private const val MAX_DATASET_BYTES = 128 * 1024 * 1024

        fun normalize(value: String): String {
            val withoutMarks = java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
            return withoutMarks
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ى', 'ي').replace('ة', 'ه')
                .lowercase(java.util.Locale.ROOT)
                .trim()
                .replace(Regex("\\s+"), " ")
        }
    }
}
