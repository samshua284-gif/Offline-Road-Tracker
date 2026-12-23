package com.samshua.offlineroadtracker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.InputStream
import org.json.JSONArray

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
                            db.insertOrThrow("place_alternate_names", null, values)
                        }
                }
            }
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE places ADD COLUMN name_language TEXT NOT NULL DEFAULT ''")
        }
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
                    matchedPlaces.add(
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
        val alternateNamesByPlace = readAlternateNameRecords(db, matchedPlaces.map { it.first })
        return matchedPlaces.map { (placeId, place) ->
            place.copy(alternateNameRecords = alternateNamesByPlace[placeId].orEmpty())
        }
    }

    /**
     * Replaces the index from UTF-8 TSV rows:
     * id, name, latitude, longitude, category, country code[, Arabic name, name source, source ID, language, legacy alternate names, structured alternate names JSON].
     * Column 11 retains legacy pipe-separated aliases; optional column 12 stores name/language/type/source/sourceId objects.
     * Arabic names are never generated from English; an optional Arabic field is accepted only
     * when it contains Arabic-script characters.
     * The entire replacement is transactional: malformed or empty datasets leave
     * the previously installed index untouched.
     */
    fun importTsv(input: InputStream): Int {
        val db = writableDatabase
        var imported = 0
        db.beginTransaction()
        try {
            db.delete("places_fts", null, null)
            db.delete("place_alternate_names", null, null)
            db.delete("places", null, null)
            input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEachIndexed { index, rawLine ->
                    // Accept UTF-8 files with or without a BOM and ignore blank/comment rows.
                    val line = if (index == 0) rawLine.removePrefix("\uFEFF") else rawLine
                    if (line.isBlank() || line.trimStart().startsWith("#")) return@forEachIndexed
                    val columns = line.split('\t')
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
            db.insertOrThrow("place_alternate_names", null, values)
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
