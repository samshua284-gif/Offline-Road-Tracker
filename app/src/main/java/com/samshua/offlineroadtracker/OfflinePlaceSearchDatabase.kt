package com.samshua.offlineroadtracker

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PushbackInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

private val whitespaceRegex = Regex("\\s+")

internal data class UserMapName(val name: String, val latitude: Double, val longitude: Double)
internal data class UserNameOverride(
    val key: String, val originalName: String, val customName: String,
    val hidden: Boolean, val latitude: Double, val longitude: Double,
    // Line labels (waterway/road/railway names drawn along geometry in
    // the vector packs) need their own identity: sourceLayer plus either
    // one featureId (chosen segment) or scope=all-name (every matching
    // segment). Blank fields are legacy place overrides; a legacy
    // waterway/road key still carries its feature id and is honoured.
    val sourceLayer: String = "", val scope: String = "",
    val featureId: String = ""
)


/**
 * Hilal's correction: the built-in generic word قنات/قناة (Qanat) is
 * not a wadi name and must not appear anywhere on the map. A compound
 * such as قنات بهلاء becomes وادي بهلاء; a bare generic label is
 * dropped rather than inventing a proper name. A documented wadi
 * whose source name lacks the generic keeps its proper name with
 * وادي beside it (وادي بهلاء، وادي عندام). User-added and
 * user-edited names are never passed through this cleaner.
 */
internal fun isWadiCategory(category: String): Boolean =
    category in setOf(
        "waterway:wadi", "waterway:river",
        "waterway:H.WAD", "waterway:H.WADX",
        "waterway:H.WADJ", "waterway:H.WADM", "waterway:H.WADB"
    )

/**
 * Hilal's correction: the source road name طيرق جبرين is a typo;
 * the road word is طريق. Correct the standalone generic token
 * wherever a built-in road name carries it. User-added and
 * user-edited names are never passed through this.
 */
internal fun correctRoadNameTypo(name: String): String =
    name.replace(Regex("(?<!\\S)الطيرق(?=\\s|-|–|—|$)"), "الطريق")
        .replace(Regex("(?<!\\S)طيرق(?=\\s|-|–|—|$)"), "طريق")

internal fun cleanBuiltInMapName(raw: String, category: String = ""): String {
    var name = raw.replace(whitespaceRegex, " ").trim()
    if (category.startsWith("road") || category.startsWith("highway") ||
        name.startsWith("طيرق ") || name.startsWith("الطيرق ")) {
        name = correctRoadNameTypo(name)
    }
    if (name.isEmpty()) return ""
    val generic = listOf("قنات", "قناة", "qanat")
    if (name.lowercase(java.util.Locale.ROOT) in generic) return ""
    var hadQanat = false
    for (word in generic) {
        val lower = name.lowercase(java.util.Locale.ROOT)
        when {
            lower.startsWith("$word ") -> {
                name = name.substring(word.length).trim(); hadQanat = true
            }
            lower.endsWith(" $word") -> {
                name = name.dropLast(word.length).trim(); hadQanat = true
            }
            lower.contains(" $word ") -> {
                val index = lower.indexOf(" $word ")
                name = (name.substring(0, index) + " " +
                    name.substring(index + word.length + 2))
                    .replace(whitespaceRegex, " ").trim()
                hadQanat = true
            }
        }
        if (hadQanat) break
    }
    if (name.isEmpty() ||
        name.lowercase(java.util.Locale.ROOT) in generic) return ""
    val lower = name.lowercase(java.util.Locale.ROOT)
    for (prefix in listOf("wadi ", "wady ", "wādī ", "wadi-")) {
        if (lower.startsWith(prefix)) {
            val proper = name.substring(prefix.length).trim()
            return if (proper.isEmpty()) "" else "وادي $proper"
        }
    }
    val waterway = category.startsWith("waterway")
    if ((hadQanat && waterway) || isWadiCategory(category)) {
        val genericStarters = listOf(
            "وادي ", "الوادي ", "شعب ", "شعبة ", "عين ", "فلج ",
            "سد ", "خور ", "بطحاء ", "سيح ", "طوي ", "حبل ",
            "جبل ", "رملة ", "بندر ", "رأس ", "جزيرة ",
            "ain ", "falaj ", "jabal ", "bandar ", "khawr ",
            "sayh ", "tawi ", "sadd ", "dam "
        )
        if (genericStarters.none { lower.startsWith(it) }) {
            return "وادي $name"
        }
    }
    return name
}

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

            val chosen = if (deviceLanguage == "ar") {
                nameArabic?.takeIf { it.isNotBlank() }
                    ?: preferredAlias("ar")
                    // A documented Arabic alternate is the wadi's
                    // real name even when the source marks it
                    // "other"; it must agree with the map label.
                    ?: alternateNameRecords.asSequence()
                        .map { it.name }
                        .firstOrNull { alt ->
                            isWadiCategory(category) &&
                                alt.any { ch -> ch in '\u0600'..'\u06FF' } &&
                                cleanBuiltInMapName(alt, category).isNotBlank()
                        }
                    ?: name
            } else if (nameLanguage.substringBefore('-')
                    .equals(deviceLanguage, ignoreCase = true) ||
                nameLanguage.isBlank()) {
                name
            } else {
                preferredAlias(deviceLanguage) ?: name
            }
            // Hilal's own added/edited names are his: never cleaned.
            return if (nameSource == "user" || nameSource == "user-override" ||
                nameSource == "coordinate") chosen
            else cleanBuiltInMapName(chosen, category)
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


    private data class SupplementalPlace(
        val name: String, val nameArabic: String,
        val latitude: Double, val longitude: Double,
        val category: String, val source: String, val sourceId: String,
        val variants: List<String>
    )

    /**
     * Verified places the bundled OSM index misses, added without
     * re-downloading any map pack: At-Tahayim in the Sharqiyah
     * Sands (Hilal's field report; village and its school are
     * documented by the governorate and the Ministry of
     * Education, representative point at the village school),
     * the census localities of Ja'alan Bani Bu Hassan and Adam audited
     * against the census list, and the small named sites in and
     * around At-Tahayim. Coordinates and spellings are source
     * values (GeoNames CC-BY where noted); nothing is invented.
     * Idempotent: a place already present under any spelling
     * near the same spot is left alone, so no duplicate label
     * or search row ever appears. Returns how many were added.
     */
    fun ensureSupplementalPlaces(): Int {
        val places = listOf(
        SupplementalPlace("At Tahayim", "الطحايم", 21.610626, 58.873399, "place:village", "oman-verified-supplement", "at-tahayim", listOf("الطحايم", "الطحائم", "Tahayem", "Al Tahayem", "Al Tahayam", "At-Tahayim")),
        // Census localities of Ja'alan Bani Bu Hassan missing from
        // the OSM index (audited against the census locality list;
        // coordinates and spellings from GeoNames, CC-BY).
        SupplementalPlace("Al Ghamlul", "الغملول", 22.10669, 59.3551, "place:village", "geonames-oman", "11982227", listOf("Al Ghamlul", "الغملول", "Al Ghamlūl", "alghmlwl")),
        SupplementalPlace("Al Ghaynah", "الغينة", 21.53813, 59.24014, "place:village", "geonames-oman", "11970746", listOf("Al Ghaynah", "الغينة", "Al Ghinah", "Al Ghīnah", "alghynt")),
        SupplementalPlace("Al Khuwayrah", "الخويرة", 22.08669, 59.20327, "place:village", "geonames-oman", "11982209", listOf("Al Khuwayrah", "الخويرة", "alkhwyrt")),
        SupplementalPlace("Al Mintajjah", "المنتجه", 22.16961, 59.29396, "place:village", "geonames-oman", "11982230", listOf("Al Mintajjah", "المنتجه", "Al Mantajah", "Al Muntijah", "almntjt", "المنتجة")),
        SupplementalPlace("Al Uqdah", "العقدة", 22.13694, 59.27407, "place:village", "geonames-oman", "11982229", listOf("Al Uqdah", "العقدة", "Al `Uqdah", "Al ‘Uqdah")),
        SupplementalPlace("Al Uwad", "العواد", 22.09355, 59.31139, "place:village", "geonames-oman", "11982226", listOf("Al Uwad", "العواد", "Al `Uwad", "Al ‘Uwād")),
        SupplementalPlace("As Sabit", "السبيط", 21.51226, 59.18476, "place:village", "geonames-oman", "11969209", listOf("As Sabit", "السبيط", "As Subayt", "As Subayţ", "alsbyt")),
        SupplementalPlace("As Suraymah", "الصريمة", 22.08295, 59.20642, "place:village", "geonames-oman", "11982210", listOf("As Suraymah", "الصريمة", "Aş Şuraymah", "alsrymt")),
        SupplementalPlace("At Tawi", "الطوي", 22.33647, 59.59919, "place:village", "geonames-oman", "11982039", listOf("At Tawi", "الطوي", "Aţ Ţawī", "altwy")),
        SupplementalPlace("Ayn al Masharfah", "عين المشارفة", 22.35588, 59.55191, "place:village", "geonames-oman", "11982038", listOf("Ayn al Masharfah", "عين المشارفة", "`Ayn al Masharfah", "`Ayn al Masharifah", "‘Ayn al Mashārfah", "‘Ayn al Mashārifah")),
        SupplementalPlace("Hamdah", "حمدة", 22.15328, 59.15762, "place:village", "geonames-oman", "11982224", listOf("Hamdah", "حمدة", "hmdt", "Ḩamdah")),
        SupplementalPlace("Marafis", "مرافس", 22.31183, 59.52712, "place:village", "geonames-oman", "11982041", listOf("Marafis", "مرافس", "Marāfis", "Murafis", "Murāfis", "mrafs")),
        SupplementalPlace("Musalla al Mashayikh", "مصلى المشايخ", 22.08269, 59.34169, "place:village", "geonames-oman", "11982233", listOf("Musalla al Mashayikh", "مصلى المشايخ", "Muşallá al Mashāyikh", "msly almshaykh")),
        SupplementalPlace("Qilayah", "قليعة", 22.12493, 59.47065, "place:village", "geonames-oman", "11982194", listOf("Qilayah", "قليعة", "Qilay`ah", "Qilay‘ah")),
        SupplementalPlace("Tawi Amur Muhammad", "طوي عامر محمد", 22.11316, 59.3152, "place:village", "geonames-oman", "11982232", listOf("Tawi Amur Muhammad", "طوي عامر محمد", "Tawi `Amir Muhammad", "Tawi `Amur Muhammad", "Ţawī ‘Āmir Muḩammad", "Ţawī ‘Āmur Muḩammad")),
        SupplementalPlace("Tawi Khamis", "طوي خميس", 22.10256, 59.19161, "place:village", "geonames-oman", "11982207", listOf("Tawi Khamis", "طوي خميس", "twy khmys", "Ţawi Khamīs", "Ţawī Khamīs")),
        SupplementalPlace("Tawi Salim", "طوي سالم", 22.12012, 59.1907, "place:village", "geonames-oman", "11982219", listOf("Tawi Salim", "طوي سالم", "twy salm", "Ţawī Sālim")),
        // Small named sites in and around At-Tahayim (GeoNames,
        // CC-BY), drawn only at deep zoom so they never crowd
        // the zoomed-out map.
        SupplementalPlace("Ghuwayfāt al Ḩabb", "غويفات الحب", 21.6058, 58.65641, "place:isolated_dwelling", "geonames-oman", "288223", listOf("Ghuaifat al Habb", "Ghuwayfat al Hab", "Ghuwayfat al Habb", "Ghuwayfat al Ḩabb", "Ghuwayfāt al Ḩab", "Ghuwayfāt al Ḩabb", "ghwyfat alhb", "غويفات الحب")),
        SupplementalPlace("Umm Yumūm", "أم يموم", 21.35484, 58.84662, "place:isolated_dwelling", "geonames-oman", "11969187", listOf("Um Yimum", "Um Yimūm", "Umm Yumum", "Umm Yumūm", "am ymwm", "أم يموم")),
        SupplementalPlace("Murayr", "مرير", 21.45519, 58.67077, "place:isolated_dwelling", "geonames-oman", "11960614", listOf("Mirayr", "Murayr", "mryr", "مرير")),
        SupplementalPlace("Umm Qashrab", "أم قشرب", 21.66299, 58.63494, "place:isolated_dwelling", "geonames-oman", "11970734", listOf("Um Qashrab", "Umm Qashrab", "am qshrb", "أم قشرب")),
        SupplementalPlace("Qaḩad al Ḩayy", "قحد الحي", 21.70819, 58.96939, "place:isolated_dwelling", "geonames-oman", "11982272", listOf("Qahad al Hay", "Qahad al Hayy", "Qaḩad al Ḩay", "Qaḩad al Ḩayy", "qhd alhy", "قحد الحي")),
        SupplementalPlace("Al Gharīfah", "الغريفة", 21.69973, 58.91262, "place:isolated_dwelling", "geonames-oman", "11982273", listOf("Al Gharifah", "Al Gharīfah", "alghryft", "الغريفة")),
        SupplementalPlace("Sayḩ an Nimr", "سيح النمر", 21.52657, 58.82355, "place:isolated_dwelling", "geonames-oman", "11970738", listOf("Sayh an Nimar", "Sayh an Nimr", "Sayḩ an Nimar", "Sayḩ an Nimr", "syh alnmr", "سيح النمر")),
        SupplementalPlace("Ţawī Makmash", "طوي مكمش", 21.57517, 58.66665, "place:isolated_dwelling", "geonames-oman", "11970757", listOf("Tawi Makmash", "twy mkmsh", "Ţawī Makmash", "طوي مكمش")),
        SupplementalPlace("Ţawī ‘Āmir", "طوي عامر", 21.88003, 58.88138, "place:isolated_dwelling", "geonames-oman", "11832029", listOf("Tawi `Amir", "Tawi `Amur", "Ţawī ‘Āmir", "طوي عامر", "Ṭawī ‘Āmur")),
        SupplementalPlace("Ţawī Dahmash", "طوي دهمش", 21.89649, 58.7571, "place:isolated_dwelling", "geonames-oman", "11832028", listOf("Tawi Dahmash", "twy dhmsh", "Ţawī Dahmash", "طوي دهمش", "Ṭawī Dahmash")),
        SupplementalPlace("Ḩibāl Umm Ḩalq", "حبال أم حلق", 21.81312, 58.79449, "place:isolated_dwelling", "geonames-oman", "11832030", listOf("Hibal Um Halq", "Hibal Umm Halq", "hbal am hlq", "حبال أم حلق", "Ḥibāl Um Ḥalq", "Ḩibāl Umm Ḩalq")),
        SupplementalPlace("Rakbat al Arānib", "ركبة الأرانب", 21.79354, 58.82364, "place:isolated_dwelling", "geonames-oman", "11832031", listOf("Rakbat al Aranib", "Rakbat al Arānib", "rkbt alaranb", "ركبة الأرانب")),
        SupplementalPlace("Jibhāt Umm Yimūm", "جبهات أم يموم", 21.776, 58.96189, "place:isolated_dwelling", "geonames-oman", "11832032", listOf("Jibhat Um Yimum", "Jibhat Umm Yimum", "Jibhāt Um Yimūm", "Jibhāt Umm Yimūm", "jbhat am ymwm", "جبهات أم يموم")),
        SupplementalPlace("Ḩabl al Markhāt", "حبل المرخات", 21.81062, 58.921, "place:isolated_dwelling", "geonames-oman", "11832033", listOf("Habl al Markhat", "hbl almrkhat", "حبل المرخات", "Ḥabl al Markhāt", "Ḩabl al Markhāt")),
        SupplementalPlace("Arāţī Qaḩad al Ḩayy", "أراطي قحد الحي", 21.84296, 58.98177, "place:isolated_dwelling", "geonames-oman", "11832034", listOf("Arati Qahad al Hay", "Arati Qahad al Hayy", "Arāţī Qaḩad al Ḩayy", "Arāṭī Qaḥad al Ḥay", "araty qhd alhy", "أراطي قحد الحي")),
        SupplementalPlace("Budayrat al Markhāt", "بديرة المرخات", 21.85042, 58.93437, "place:isolated_dwelling", "geonames-oman", "11832035", listOf("Bidayrat al Markhat", "Bidayrat al Markhāt", "Budayrat al Markhat", "Budayrat al Markhāt", "bdyrt almrkhat", "بديرة المرخات")),
        SupplementalPlace("Shāghī al Ghadīr", "شاغي الغدير", 21.8492, 58.90129, "place:isolated_dwelling", "geonames-oman", "11832036", listOf("Shaghi al Ghadir", "Shāghī al Ghadīr", "shaghy alghdyr", "شاغي الغدير")),
        SupplementalPlace("‘Urf al Arţá", "عرف الأرطى", 21.882, 58.9216, "place:isolated_dwelling", "geonames-oman", "11832040", listOf("`Urf al Arta", "عرف الأرطى", "‘Urf al Arţá", "‘Urf al Arṭá")),
        SupplementalPlace("Masāyifat al ‘Alam", "مسايفة العلم", 21.88727, 58.99181, "place:isolated_dwelling", "geonames-oman", "11832038", listOf("Masayfat al `Alam", "Masayifat al `Alam", "Masāyfat al ‘Alam", "Masāyifat al ‘Alam", "مسايفة العلم")),
        SupplementalPlace("Al Lasik", "اللسك", 21.40602, 58.90105, "place:isolated_dwelling", "geonames-oman", "11969188", listOf("Al Lasak", "Al Lasik", "allsk", "اللسك")),
        SupplementalPlace("Al Khaysah", "", 21.58333, 58.61667, "place:isolated_dwelling", "geonames-oman", "289187", listOf("Al Khaisa", "Al Khaysah")),
        // Adam-area villages from Hilal's field report and the
        // Adam census locality audit (coordinates/spellings
        // GeoNames CC-BY; Al Wadim and Al Habbi are in Bahla
        // near Adam). Hilal's spellings are kept as variants.
        SupplementalPlace("Al Mana'if ash Shamaliyah", "المنائف الشمالية", 22.52223, 57.53306, "place:village", "geonames-oman", "11835138", listOf("المنائف الشمالي", "المنائف الشمالية", "Al Manayif ash-Shamaliyah", "Al Mana'if ash Shamaliyah", "Al Manā’if ash Shamālīyah", "almnayf alshmalyt")),
        SupplementalPlace("Al Mana'if al Janubiyah", "المنائف الجنوبية", 22.48341, 57.53817, "place:village", "geonames-oman", "11845231", listOf("المنائف الجنوبي", "المنائف الجنوبية", "Al Manayif al-Janubiyah", "Al Mana'if al Janubiyah", "Al Manā’if al Janūbīyah", "almnayf aljnwbyt")),
        SupplementalPlace("Al Wadim", "الوديم", 22.66802, 57.34863, "place:village", "geonames-oman", "286002", listOf("الوديم", "Al-Wadim", "Al Wadīm", "Wadim", "alwdym")),
        SupplementalPlace("Al Habbi", "الحبي", 22.6475, 57.33815, "place:village", "geonames-oman", "289242", listOf("الحبي", "Al-Habbi", "Al Hubi", "Al Ḩabbī", "Al Ḩubī", "alhby")),
        SupplementalPlace("Abu Tuwaynah", "أبو طوينة", 21.747, 57.9482, "place:village", "geonames-oman", "11982285", listOf("أبو طوينه", "أبو طوينة", "Abū Ţuwaynah", "abw twynt")),
        SupplementalPlace("Al Hadithah", "الحديثة", 22.25749, 57.58697, "place:village", "geonames-oman", "11845242", listOf("الحديثة", "Al-Hadithah", "Al Ḩadīthah", "alhdytht")),
        SupplementalPlace("Al Huwayjir", "الحويجر", 21.82478, 57.89474, "place:village", "geonames-oman", "11980575", listOf("الحويجر", "Al-Huwayjir", "Al Ḩuwayjir", "alhwyjr")),
        SupplementalPlace("Al Kharr", "الخر", 21.78091, 57.94506, "place:village", "geonames-oman", "11982284", listOf("الخر", "Al-Kharr", "Al Khar", "alkhr")),
        SupplementalPlace("Al Ushaysh", "العشيش", 22.16635, 57.61919, "place:village", "geonames-oman", "11845353", listOf("العشيش", "Al-Ushaysh", "Al ‘Ushaysh")),
        SupplementalPlace("Ar Raki", "الراكي", 22.29366, 57.44147, "place:village", "geonames-oman", "11845005", listOf("الراكي", "Ar-Raki", "Ar Rākī", "alraky")),
        SupplementalPlace("As Samti", "الصامتي", 22.40049, 57.42859, "place:village", "geonames-oman", "11845008", listOf("الصامتي", "As-Samti", "As Samiti", "Aş Şāmitī", "alsamty")),
        SupplementalPlace("Qutaynah", "قطينة", 22.30776, 57.09822, "place:village", "geonames-oman", "11844988", listOf("قطينة", "Qitaynah", "Qataynah", "Quţaynah", "qtynt")),
        SupplementalPlace("Ruban", "روبان", 22.33593, 57.54726, "place:village", "geonames-oman", "11845238", listOf("روبان", "Rūbān", "rwban")),
        SupplementalPlace("Tawi al Ud", "طوي العود", 22.4514, 57.37451, "place:village", "geonames-oman", "11845001", listOf("طوي العود", "Tawi al-Ud", "Ţawī al ‘Ūd")),
        SupplementalPlace("Al Qari al Janubiyah", "القري الجنوبية", 22.5027, 57.59425, "place:village", "geonames-oman", "11835166", listOf("القري", "القري الجنوبية", "Al Qarī al Janūbīyah", "alqry aljnwbyt")),
        SupplementalPlace("Al Qari ash Shamaliyah", "القري الشمالية", 22.52892, 57.59382, "place:village", "geonames-oman", "11835168", listOf("القري الشمالية", "Al Qarī ash Shamālīyah", "alqry alshmalyt")),
        SupplementalPlace("Al Qaah ash Shamaliyah", "القاعة الشمالية", 22.31136, 57.53535, "place:village", "geonames-oman", "11845239", listOf("القاعة", "القاعة الشمالية", "Al-Qaah", "Al Qā‘ah ash Shamālīyah")),
        SupplementalPlace("Al Qaah al Janubiyah", "القاعة الجنوبية", 22.30552, 57.53722, "place:village", "geonames-oman", "11845240", listOf("القاعة الجنوبية", "Al Qā‘ah al Janūbīyah")),
        SupplementalPlace("Al Ghubaytah ash Shamaliyah", "الغبيطة الشمالية", 22.49383, 57.3254, "place:village", "geonames-oman", "11844999", listOf("الغبيطة", "الغبيطة الشمالية", "Al-Ghabitah", "Al Ghubayţah ash Shamālīyah", "alghbytt alshmalyt")),
        SupplementalPlace("Al Ghubaytah al Janubiyah", "الغبيطة الجنوبية", 22.46191, 57.31789, "place:village", "geonames-oman", "11845000", listOf("الغبيطة الجنوبية", "Al Ghubayţah al Janūbīyah", "alghbytt aljnwbyt")),
        SupplementalPlace("Ghadīr Mu‘arras", "", 21.63552, 58.65854, "place:isolated_dwelling", "geonames-oman", "287181", listOf("Ghadir Mu`arras", "Ghadīr Mu‘arras")),
        )
        val db = writableDatabase
        var added = 0
        db.beginTransaction()
        try {
            for (place in places) {
                val already = db.rawQuery(
                    "SELECT id FROM places WHERE name_source = ? AND source_id = ? LIMIT 1",
                    arrayOf(place.source, place.sourceId)
                ).use { it.moveToFirst() }
                if (already) continue
                // Dedupe against every existing spelling near the spot.
                val names = (listOf(place.name, place.nameArabic) + place.variants)
                    .map { normalize(it) }.filter { it.isNotBlank() }.distinct()
                val duplicate = db.rawQuery(
                    "SELECT normalized_name FROM places WHERE latitude BETWEEN ? AND ? AND longitude BETWEEN ? AND ?",
                    arrayOf(
                        (place.latitude - 0.05).toString(), (place.latitude + 0.05).toString(),
                        (place.longitude - 0.05).toString(), (place.longitude + 0.05).toString()
                    )
                ).use { cursor ->
                    var found = false
                    while (!found && cursor.moveToNext()) {
                        val existing = cursor.getString(0) ?: ""
                        found = names.any { name ->
                            existing == name || existing.startsWith("$name ") ||
                                existing.contains(" $name ") || existing.endsWith(" $name")
                        }
                    }
                    found
                }
                if (duplicate) continue
                val alternateNames = place.variants.distinct().joinToString("|")
                val normalized = normalize(
                    "${place.name} ${place.nameArabic} ${alternateNames.replace('|', ' ')}"
                )
                val values = ContentValues().apply {
                    put("name", place.name)
                    put("name_ar", place.nameArabic)
                    put("normalized_name", normalized)
                    put("latitude", place.latitude)
                    put("longitude", place.longitude)
                    put("category", place.category)
                    put("country_code", "OM")
                    put("name_source", place.source)
                    put("source_id", place.sourceId)
                    put("alternate_names", alternateNames)
                    put("name_language", "en")
                }
                val id = db.insertOrThrow("places", null, values)
                insertAlternateNameRecords(
                    db, id,
                    place.variants.distinct().map { variant ->
                        OfflineAlternateName(
                            variant,
                            if (variant.any { it in '\u0600'..'\u06FF' }) "ar" else "en",
                            "local", place.source, place.sourceId
                        )
                    }
                )
                val fts = ContentValues().apply {
                    put("docid", id)
                    put("name", place.name)
                    put("name_ar", place.nameArabic)
                    put("normalized_name", normalized)
                    put("category", place.category)
                    put("country_code", "OM")
                    put("alternate_names", alternateNames)
                }
                db.insertOrThrow("places_fts", null, fts)
                added++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return added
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
                """SELECT name, name_ar, alternate_names, category FROM places
                   WHERE $where
                   ORDER BY ((latitude - ?) * (latitude - ?)) +
                            ((longitude - ?) * ? * (longitude - ?) * ?)
                   LIMIT 20""".trimIndent(),
                arrayOf(
                    latitude.toString(), latitude.toString(),
                    longitude.toString(), lonScale.toString(),
                    longitude.toString(), lonScale.toString()
                )
            ).use { cursor ->
                var found: String? = null
                while (found == null && cursor.moveToNext()) {
                    val category = cursor.getString(3) ?: ""
                    val arabicAlternate = (cursor.getString(2) ?: "").split('|')
                        .map { it.trim() }.firstOrNull { alt ->
                            alt.any { ch -> ch in '\u0600'..'\u06FF' } &&
                                cleanBuiltInMapName(alt, category).isNotBlank()
                        }
                    val chosen = cursor.getString(1)?.takeIf { it.isNotBlank() }
                        ?: arabicAlternate
                        ?: cursor.getString(0)?.takeIf { it.isNotBlank() }
                    found = chosen?.let { cleanBuiltInMapName(it, category) }
                        ?.takeIf { it.isNotBlank() }
                }
                found
            }
        }.getOrNull()
        return query(
            "category IN ('place:city','place:town','place:suburb'," +
                "'place:village','place:hamlet','place:locality')"
        ) ?: query("name <> ''")
    }

    fun search(query: String, limit: Int = 12): List<OfflinePlaceResult> {
        // قنات is no longer a map name: قنات بهلاء searches as
        // وادي بهلاء, and the bare generic word finds nothing.
        val rawTokens = normalize(query).split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (rawTokens.isEmpty() ||
            rawTokens.all { it in setOf("قنات", "قناه", "qanat") }) {
            return emptyList()
        }
        val tokens = rawTokens.map { token ->
            if (token in setOf("قنات", "قناه", "qanat")) "وادي" else token
        }
        val normalized = tokens.joinToString(" ")
        val fetchLimit = (limit.coerceIn(1, 50) * 5).coerceAtMost(250)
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
            arrayOf(normalized, normalized, fetchLimit.toString())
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
            arrayOf(matchExpression, fetchLimit.toString())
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
                    (variants + fetchLimit.toString()).toTypedArray()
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
        val alternateNamesByPlace = readAlternateNameRecords(
            db, matchedPlaces.map { it.first })
        return matchedPlaces.map { (placeId, place) ->
            place.copy(alternateNameRecords = alternateNamesByPlace[placeId].orEmpty())
        }.filter { it.displayName.isNotBlank() }
            .take(limit.coerceIn(1, 50))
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
    /** Nearest built-in named place to a long-press, for local edit/hide. */
    fun nearestPlace(latitude: Double, longitude: Double): OfflinePlaceResult? {
        val lonScale = kotlin.math.cos(Math.toRadians(latitude)).coerceAtLeast(0.2)
        return runCatching {
            readableDatabase.rawQuery(
                """SELECT name, latitude, longitude, category, country_code,
                          name_ar, name_source, source_id, alternate_names, name_language
                   FROM places
                   WHERE latitude BETWEEN ? AND ? AND longitude BETWEEN ? AND ?
                   ORDER BY ((latitude - ?) * (latitude - ?)) +
                            ((longitude - ?) * ? * (longitude - ?) * ?)
                   LIMIT 20""".trimIndent(),
                arrayOf(
                    (latitude - 0.08).toString(), (latitude + 0.08).toString(),
                    (longitude - 0.08).toString(), (longitude + 0.08).toString(),
                    latitude.toString(), latitude.toString(),
                    longitude.toString(), lonScale.toString(),
                    longitude.toString(), lonScale.toString()
                )
            ).use { cursor ->
                var found: OfflinePlaceResult? = null
                while (found == null && cursor.moveToNext()) {
                    val candidate = OfflinePlaceResult(
                        cursor.getString(0) ?: "", cursor.getDouble(1),
                        cursor.getDouble(2), cursor.getString(3) ?: "",
                        cursor.getString(4) ?: "",
                        cursor.getString(5)?.takeIf { it.isNotBlank() },
                        cursor.getString(6) ?: "", cursor.getString(7) ?: "",
                        cursor.getString(8) ?: "",
                        nameLanguage = cursor.getString(9) ?: ""
                    )
                    if (candidate.displayName.isNotBlank()) found = candidate
                }
                found
            }
        }.getOrNull()
    }

    /**
     * Nearest documented wadi name to a pressed waterway segment or
     * end, cleaned to وادي + proper name (قنات never returns). Used
     * only as the original-branch fallback when the connected line
     * geometry carries no other name; bounded to about 3 km so a
     * far wadi is never claimed as this branch's origin.
     */
    fun nearestWadiName(latitude: Double, longitude: Double): String? {
        if (!latitude.isFinite() || !longitude.isFinite()) return null
        val lonScale = kotlin.math.cos(Math.toRadians(latitude)).coerceAtLeast(0.2)
        return runCatching {
            readableDatabase.rawQuery(
                """SELECT name, name_ar, alternate_names, category,
                          latitude, longitude FROM places
                   WHERE category LIKE 'waterway:%'
                     AND latitude BETWEEN ? AND ?
                     AND longitude BETWEEN ? AND ?
                   ORDER BY ((latitude - ?) * (latitude - ?)) +
                            ((longitude - ?) * ? * (longitude - ?) * ?)
                   LIMIT 20""".trimIndent(),
                arrayOf(
                    (latitude - 0.03).toString(), (latitude + 0.03).toString(),
                    (longitude - 0.04).toString(), (longitude + 0.04).toString(),
                    latitude.toString(), latitude.toString(),
                    longitude.toString(), lonScale.toString(),
                    longitude.toString(), lonScale.toString()
                )
            ).use { cursor ->
                var found: String? = null
                while (found == null && cursor.moveToNext()) {
                    val category = cursor.getString(3) ?: ""
                    if (!isWadiCategory(category)) continue
                    val arabicAlternate = (cursor.getString(2) ?: "").split('|')
                        .map { it.trim() }.firstOrNull { alt ->
                            alt.any { ch -> ch in '\u0600'..'\u06FF' } &&
                                cleanBuiltInMapName(alt, category).isNotBlank()
                        }
                    val chosen = cursor.getString(1)?.takeIf { it.isNotBlank() }
                        ?: arabicAlternate
                        ?: cursor.getString(0)?.takeIf { it.isNotBlank() }
                    found = chosen?.let { cleanBuiltInMapName(it, category) }
                        ?.takeIf { it.isNotBlank() }
                }
                found
            }
        }.getOrNull()
    }

    fun mapLabelFeaturesJson(
        limit: Int = 30000,
        userNames: List<UserMapName> = emptyList(),
        overrides: List<UserNameOverride> = emptyList()
    ): String {
        val out = java.io.StringWriter()
        writeMapLabelFeatures(out, limit, userNames, overrides)
        return out.toString()
    }

    /** Streamed to disk at startup; never one giant heap string. */
    fun writeMapLabelFeaturesJson(out: OutputStream): Boolean {
        val writer = out.bufferedWriter(Charsets.UTF_8)
        val count = writeMapLabelFeatures(writer, 30000, emptyList(), emptyList())
        writer.flush()
        return count > 0
    }

    private fun writeMapLabelFeatures(
        writer: Writer,
        limit: Int,
        userNames: List<UserMapName>,
        overrides: List<UserNameOverride>
    ): Int {
        val diacritics = Regex("[\\u064B-\\u0652\\u0670\\u0640]")
        val punctuation = Regex("[\\p{Punct}]+")
        val whitespace = Regex("\\s+")
        fun nameKey(raw: String): String {
            // One key per real place however sources spell it: Arabic
            // hamza/alef and ya/ta-marbuta variants, diacritics and
            // tatweel fold together, and an administrative prefix
            // (wilaya/governorate/city) does not make a second label
            // beside the town itself (field screenshot).
            var key = raw.lowercase(java.util.Locale.ROOT)
                .replace(diacritics, "")
                .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
                .replace('ى', 'ي').replace('ة', 'ه')
                .replace(punctuation, " ")
                .replace(whitespace, " ").trim()
            for (prefix in listOf("wadi ", "wady ", "jabal ", "jebel ", "mount ",
                    "وادي ", "قنات ", "قناه ", "qanat ", "شعب ", "جبل ",
                    "ولايه ", "محافظه ", "مدينه ", "ال")) {
                if (key.startsWith(prefix)) { key = key.removePrefix(prefix).trim(); break }
            }
            return key
        }
        data class Row(val name: String, val altName: String, val category: String,
                       val source: String, val lat: Double, val lon: Double,
                       val alternateNames: String = "",
                       val sourceId: String = "",
                       val userEdited: Boolean = false)
        val rows = mutableListOf<Row>()
        readableDatabase.rawQuery(
            // Every searchable name also draws on the map in all four
            // layers — names must not live only in search results
            // (field report). No category filter here.
            """SELECT name, name_ar, latitude, longitude, category, name_source, alternate_names, source_id FROM places
               ORDER BY name""".trimIndent(), null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val lat = cursor.getDouble(2); val lon = cursor.getDouble(3)
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) continue
                // Arabic first: name_ar, then any real Arabic-script
                // alternate from the source. Where no Arabic name
                // exists in any source, Hilal's order: the English
                // is dubbed into Arabic letters by pronunciation,
                // offline, with no translation needed. His own
                // written names are added below, never dubbed.
                val category = cursor.getString(4) ?: ""
                val arabicAlternate = (cursor.getString(6) ?: "").split('|')
                    .map { it.trim() }.firstOrNull { alt ->
                        alt.any { ch -> ch in '\u0600'..'\u06FF' } &&
                            cleanBuiltInMapName(alt, category).isNotBlank()
                    }
                val chosen = cursor.getString(1)?.takeIf { it.isNotBlank() }
                    ?: arabicAlternate
                    ?: cursor.getString(0)?.takeIf { it.isNotBlank() }
                        ?.let { transliterateEnglishNameToArabic(it) }
                    ?: continue
                val display = cleanBuiltInMapName(chosen, category)
                if (display.isBlank()) continue
                rows.add(Row(display, cursor.getString(0) ?: "",
                    category, cursor.getString(5) ?: "", lat, lon,
                    cursor.getString(6) ?: "",
                    cursor.getString(7) ?: ""))
            }
        }
        // User names win over built-ins at the same spot; overrides
        // rename/hide built-ins locally only, source rows stay intact
        // and restore simply removes the override.
        fun overrideFor(row: Row): UserNameOverride? = overrides.firstOrNull { o ->
            val family = row.category.substringBefore(':')
            val layerFamily = when (o.sourceLayer) {
                "waterways" -> "waterway"; "roads" -> "road"
                "railways" -> "railway"; else -> ""
            }
            (o.key.isNotBlank() && o.key == row.source + "|" + row.sourceId) ||
            (o.scope == "feature" && o.featureId.isNotBlank() &&
                o.featureId == row.sourceId && layerFamily == family) ||
            (o.scope == "all-name" && layerFamily == family &&
                nameKey(o.originalName) in (listOf(row.name, row.altName) + row.alternateNames.split('|').map { cleanBuiltInMapName(it.trim(), row.category) })
                    .map { nameKey(it) }) ||
            (o.scope.isBlank() &&
                nameKey(o.originalName) in (listOf(row.name, row.altName) + row.alternateNames.split('|').map { cleanBuiltInMapName(it.trim(), row.category) })
                    .map { nameKey(it) } &&
                kotlin.math.abs(o.latitude - row.lat) <= 0.30 &&
                kotlin.math.abs(o.longitude - row.lon) <= 0.30)
        }
        if (overrides.isNotEmpty() || userNames.isNotEmpty()) {
        val effectiveRows = rows.mapNotNull { row ->
            val o = overrideFor(row)
            when {
                o == null -> row
                o.hidden -> null
                o.customName.isNotBlank() -> row.copy(
                    name = o.customName, userEdited = true,
                    alternateNames = row.alternateNames + "|" + row.name + "|" + o.originalName)
                else -> row
            }
        }.toMutableList()
        userNames.filter { it.name.isNotBlank() }.forEach { user ->
            effectiveRows.add(Row(user.name.trim(), "", "user:place", "user",
                user.latitude, user.longitude))
        }
        rows.clear(); rows.addAll(effectiveRows)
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
        var featureCount = 0
        writer.write("{\"type\":\"FeatureCollection\",\"features\":[")
        rows.sortWith(compareBy<Row> { row ->
            when {
                row.userEdited -> -2
                row.category == "user:place" -> -1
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
        for (row in rows) {
            if (featureCount >= limit.coerceIn(1, 50000)) break
            val family = row.category.substringBefore(':')
            if (family == "waterway" && row.source != "geonames-oman") continue
            val cellLat = kotlin.math.round(row.lat * 20).toInt()
            val cellLon = kotlin.math.round(row.lon * 20).toInt()
            if (family == "waterway" &&
                (nameKey(row.name) to (cellLat to cellLon)) in vectorWaterwayKeys) continue
            // Every spelling a source carries for this place claims
            // the same spot, so a second source naming it in Arabic,
            // English or an alternate cannot draw it again nearby.
            val keys = (listOf(row.name, row.altName) + row.alternateNames.split('|').map { cleanBuiltInMapName(it.trim(), row.category) })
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
                row.category == "user:place" -> Triple(8, 0, 13.0)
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
            val color = when {
                row.category == "user:place" -> "#6A1B9A"
                family == "waterway" || family == "valley" -> "#1D5F7A"
                family == "mountain" || family == "relief" -> "#6B4A2A"
                else -> "#1F2A33"
            }
            if (featureCount > 0) writer.write(",")
            writer.write(
                "{\"type\":\"Feature\",\"properties\":{" +
                    "\"name\":" + JSONObject.quote(row.name) +
                    ",\"nameKey\":" + JSONObject.quote(nameKey(row.name)) +
                    ",\"lat\":" + row.lat + ",\"lon\":" + row.lon +
                    ",\"category\":" + JSONObject.quote(row.category) +
                    ",\"minZoom\":" + minZoom + ",\"priority\":" + priority +
                    ",\"textSize\":" + textSize +
                    ",\"color\":" + JSONObject.quote(color) +
                    ",\"anchor\":" + JSONObject.quote(anchor) +
                    "},\"geometry\":{\"type\":\"Point\",\"coordinates\":[" +
                    row.lon + "," + row.lat + "]}}"
            )
            featureCount++
        }
        writer.write("]}")
        return featureCount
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
