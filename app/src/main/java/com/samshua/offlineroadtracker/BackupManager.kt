package com.samshua.offlineroadtracker

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.math.BigDecimal
import java.security.MessageDigest

/**
 * Optional user-data backup. The map packs and clear-area tile trees are
 * deliberately excluded: they are large downloads, while this file carries
 * the user's own names, edits, routes, directions, clear-area metadata and
 * settings. Nothing in here needs an account or a network connection.
 */
internal enum class BackupRestoreMode { MERGE, REPLACE }

internal data class BackupSummary(
    val createdAt: Long,
    val savedPlaces: Int,
    val nameOverrides: Int,
    val savedDirections: Int,
    val savedRoutes: Int,
    val clearAreas: Int
)

internal data class ParsedBackup(
    val data: JSONObject,
    val summary: BackupSummary
)

internal data class BackupRestoreResult(
    val summary: BackupSummary,
    val mode: BackupRestoreMode,
    val updatedOverrides: Int,
    val clearAreasRestored: Int
)

internal class BackupManager(context: Context) {
    private val appContext = context.applicationContext

    companion object {
        const val FORMAT = "offline-road-tracker-backup"
        const val FORMAT_VERSION = 1
        const val MAX_BACKUP_BYTES = 50 * 1024 * 1024
        private const val MAX_PLACES = 100_000
        private const val MAX_OVERRIDES = 100_000
        private const val MAX_DIRECTIONS = 10_000
        private const val MAX_ROUTES = 10_000
        private const val MAX_ROUTE_POINTS = 2_000_000
        private const val MAX_CLEAR_AREAS = 1_000
        private val SETTING_KEYS = setOf(
            "voice_enabled", "travel_mode", "map_appearance",
            "distance_unit", "speed_unit", "recording_accuracy",
            "route_visible", "active_offline_map_layer_type"
        )
    }

    private fun prefs(name: String): SharedPreferences =
        appContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    data class CreatedBackup(val json: String, val createdAt: Long)

    fun createBackup(appVersion: String): CreatedBackup {
        val createdAt = System.currentTimeMillis()
        val data = currentData()
        val root = JSONObject()
            .put("format", FORMAT)
            .put("formatVersion", FORMAT_VERSION)
            .put("createdAt", createdAt)
            .put("appVersion", appVersion)
            .put("tilesIncluded", false)
            .put("data", data)
            .put("checksumSha256", sha256(canonical(data)))
        return CreatedBackup(root.toString(2), createdAt)
    }

    fun createBackupJson(appVersion: String): String =
        createBackup(appVersion).json

    fun parse(bytes: ByteArray): ParsedBackup {
        require(bytes.isNotEmpty()) { "ملف النسخة الاحتياطية فارغ" }
        require(bytes.size <= MAX_BACKUP_BYTES) {
            "ملف النسخة الاحتياطية أكبر من الحد المسموح"
        }
        val root = runCatching {
            JSONObject(String(bytes, Charsets.UTF_8))
        }.getOrElse {
            throw IllegalArgumentException("هذا الملف ليس نسخة احتياطية صالحة")
        }
        require(root.optString("format") == FORMAT) {
            "هذا الملف ليس نسخة احتياطية لهذا التطبيق"
        }
        val version = root.optInt("formatVersion", -1)
        require(version == FORMAT_VERSION) {
            if (version > FORMAT_VERSION) {
                "النسخة الاحتياطية أحدث من هذا الإصدار؛ حدّث التطبيق أولًا"
            } else {
                "إصدار النسخة الاحتياطية غير مدعوم"
            }
        }
        val createdAt = root.optLong("createdAt", 0L)
        require(createdAt > 0L) { "تاريخ النسخة الاحتياطية غير صالح" }
        val rawData = root.optJSONObject("data")
            ?: throw IllegalArgumentException("بيانات النسخة الاحتياطية مفقودة")
        val data = sanitizeData(rawData)
        val expectedChecksum = root.optString("checksumSha256")
        require(expectedChecksum.matches(Regex("[0-9a-fA-F]{64}"))) {
            "بصمة النسخة الاحتياطية مفقودة أو غير صالحة"
        }
        // Backups made before per-name font size/colour (and other
        // optional fields) carry a checksum over the raw data as
        // written then. Sanitising adds today's defaults, so verify
        // against the raw data first and the sanitised form second;
        // otherwise every older backup is rejected as "damaged" and
        // its names never restore (field report, manager showed 0).
        val checksumOk =
            sha256(canonical(rawData)).equals(expectedChecksum, ignoreCase = true) ||
                sha256(canonical(data)).equals(expectedChecksum, ignoreCase = true)
        require(checksumOk) {
            "النسخة الاحتياطية تالفة أو معدّلة؛ لم يتم تغيير أي بيانات"
        }
        return ParsedBackup(data, summary(createdAt, data))
    }

    fun restore(parsed: ParsedBackup, mode: BackupRestoreMode): BackupRestoreResult {
        val current = currentData()
        val imported = parsed.data
        var updatedOverrides = 0

        val finalPlaces: JSONArray
        val finalOverrides: JSONArray
        val finalDirections: JSONArray
        val finalRoutes: JSONArray
        val finalSettings: JSONObject

        if (mode == BackupRestoreMode.REPLACE) {
            finalPlaces = copyArray(imported.getJSONArray("savedPlaces"))
            finalOverrides = copyArray(imported.getJSONArray("nameOverrides"))
            finalDirections = copyArray(imported.getJSONArray("savedDirections"))
            finalRoutes = copyArray(imported.getJSONArray("savedRoutes"))
            finalSettings = copyObject(imported.getJSONObject("settings"))
        } else {
            finalPlaces = mergeById(
                current.getJSONArray("savedPlaces"),
                imported.getJSONArray("savedPlaces")
            )
            val overrideMerge = mergeOverrides(
                current.getJSONArray("nameOverrides"),
                imported.getJSONArray("nameOverrides")
            )
            finalOverrides = overrideMerge.first
            updatedOverrides = overrideMerge.second
            finalDirections = mergeDirections(
                current.getJSONArray("savedDirections"),
                imported.getJSONArray("savedDirections")
            )
            finalRoutes = mergeRoutes(
                current.getJSONArray("savedRoutes"),
                imported.getJSONArray("savedRoutes")
            )
            finalSettings = copyObject(current.getJSONObject("settings"))
            val importedSettings = imported.getJSONObject("settings")
            importedSettings.keys().forEach { key ->
                finalSettings.put(key, importedSettings.get(key))
            }
        }

        val dedupedPlaces = dedupePlaces(finalPlaces)
        val dedupedDirections = dedupeDirections(finalDirections)
        val dedupedRoutes = dedupeRoutes(finalRoutes)
        val clearPlan = prepareClearAreas(imported.getJSONArray("clearAreas"))
        applyAtomically(
            dedupedPlaces, finalOverrides, dedupedDirections, dedupedRoutes,
            finalSettings, mode, clearPlan
        )
        return BackupRestoreResult(
            summary = parsed.summary,
            mode = mode,
            updatedOverrides = updatedOverrides,
            clearAreasRestored = clearPlan.size
        )
    }

    private fun currentData(): JSONObject {
        val placesPrefs = prefs("saved_places")
        val settings = JSONObject()
        val appPrefs = prefs("app_settings")
        SETTING_KEYS.forEach { key ->
            if (appPrefs.contains(key)) {
                val value = appPrefs.all[key]
                if (value is Boolean || value is String) settings.put(key, value)
            }
        }
        val clearAreas = JSONArray()
        ClearAreaImageryManager(appContext).list().forEach { area ->
            clearAreas.put(
                JSONObject()
                    .put("id", area.id)
                    .put("name", area.name)
                    .put("placeName", area.placeName)
                    .put("customName", area.customName)
                    .put("centerLat", area.centerLat)
                    .put("centerLon", area.centerLon)
                    .put("radiusKm", area.radiusKm)
                    .put("minZoom", area.minZoom)
                    .put("maxZoom", area.maxZoom)
                    .put("createdAt", area.createdAt)
                    .put("west", area.west)
                    .put("south", area.south)
                    .put("east", area.east)
                    .put("north", area.north)
                    .put("widthKm", area.widthKm)
                    .put("planVersion", area.planVersion)
            )
        }
        return sanitizeData(
            JSONObject()
                .put("savedPlaces", readArray(placesPrefs, "items"))
                .put("nameOverrides", readArray(placesPrefs, "overrides"))
                .put(
                    "savedDirections",
                    readArray(prefs("saved_directions"), "items")
                )
                .put("savedRoutes", readArray(prefs("trip_history"), "items"))
                .put("clearAreas", clearAreas)
                .put("settings", settings)
        )
    }

    private fun readArray(preferences: SharedPreferences, key: String): JSONArray {
        val raw = preferences.getString(key, "[]") ?: "[]"
        return runCatching { JSONArray(raw) }.getOrElse {
            throw IllegalStateException(
                "البيانات الحالية غير قابلة للقراءة؛ لم يتم تغيير أي شيء"
            )
        }
    }

    private fun summary(createdAt: Long, data: JSONObject) = BackupSummary(
        createdAt = createdAt,
        savedPlaces = data.getJSONArray("savedPlaces").length(),
        nameOverrides = data.getJSONArray("nameOverrides").length(),
        savedDirections = data.getJSONArray("savedDirections").length(),
        savedRoutes = data.getJSONArray("savedRoutes").length(),
        clearAreas = data.getJSONArray("clearAreas").length()
    )

    private fun sanitizeData(raw: JSONObject): JSONObject {
        val places = sanitizePlaces(requiredArray(raw, "savedPlaces", MAX_PLACES))
        val overrides = sanitizeOverrides(
            requiredArray(raw, "nameOverrides", MAX_OVERRIDES)
        )
        val directions = sanitizeDirections(
            requiredArray(raw, "savedDirections", MAX_DIRECTIONS)
        )
        val routes = sanitizeRoutes(requiredArray(raw, "savedRoutes", MAX_ROUTES))
        val clearAreas = sanitizeClearAreas(
            requiredArray(raw, "clearAreas", MAX_CLEAR_AREAS)
        )
        val settings = sanitizeSettings(
            raw.optJSONObject("settings")
                ?: throw IllegalArgumentException("إعدادات النسخة الاحتياطية مفقودة")
        )
        return JSONObject()
            .put("savedPlaces", dedupePlaces(places))
            .put("nameOverrides", overrides)
            .put("savedDirections", dedupeDirections(directions))
            .put("savedRoutes", dedupeRoutes(routes))
            .put("clearAreas", clearAreas)
            .put("settings", settings)
    }

    private fun requiredArray(raw: JSONObject, key: String, max: Int): JSONArray {
        val array = raw.optJSONArray(key)
            ?: throw IllegalArgumentException("قسم $key مفقود من النسخة الاحتياطية")
        require(array.length() <= max) { "قسم $key أكبر من الحد المسموح" }
        return array
    }

    private fun sanitizePlaces(raw: JSONArray): JSONArray {
        val out = JSONArray()
        val usedIds = mutableSetOf<Long>()
        var nextId = 1L
        for (index in 0 until raw.length()) {
            val item = raw.optJSONObject(index)
                ?: throw IllegalArgumentException("اسم محفوظ غير صالح في النسخة")
            val rawId = longValue(item, "id", 0L)
            val name = stringValue(item, "name", 200)
            require(name.isNotBlank()) { "اسم محفوظ غير صالح في النسخة" }
            // Older names may carry id 0 or a repeated id; assign a
            // fresh positive id instead of rejecting the whole backup
            // and losing every restored name with it.
            val id = if (rawId > 0L && usedIds.add(rawId)) rawId else {
                while (!usedIds.add(nextId)) nextId++
                nextId++
            }
            nextId = maxOf(nextId, id + 1)
            out.put(
                JSONObject()
                    .put("id", id)
                    .put("name", name)
                    .put("latitude", latitude(item, "latitude"))
                    .put("longitude", longitude(item, "longitude"))
                    .put("hidden", booleanValue(item, "hidden", false))
                    // Per-name font size/colour chosen in the name
                    // manager ride the backup; old backups without
                    // them restore the previous default look.
                    .put("textSizeSp", writtenNameSize(item))
                    .put("colorHex", writtenNameColor(item))
            )
        }
        return out
    }

    private fun writtenNameSize(item: JSONObject): Double {
        val value = doubleValue(item, "textSizeSp", 14.0)
        // Supported sizes; a former 28 in an old backup restores as 22.
        return listOf(14.0, 16.0, 18.0, 22.0)
            .minByOrNull { kotlin.math.abs(it - value) } ?: 14.0
    }

    private fun writtenNameColor(item: JSONObject): String {
        val value = stringValue(item, "colorHex", 20)
        return listOf("#4A148C", "#B71C1C", "#0D47A1",
            "#1B5E20", "#E65100", "#1F2A33")
            .firstOrNull { it.equals(value, ignoreCase = true) } ?: "#4A148C"
    }

    private fun sanitizeOverrides(raw: JSONArray): JSONArray {
        val out = JSONArray()
        for (index in 0 until raw.length()) {
            val item = raw.optJSONObject(index)
                ?: throw IllegalArgumentException("تعديل اسم غير صالح في النسخة")
            val key = stringValue(item, "key", 500)
            val original = stringValue(item, "originalName", 200)
            val custom = stringValue(item, "customName", 200)
            val hidden = booleanValue(item, "hidden", false)
            val sourceLayer = stringValue(item, "sourceLayer", 40)
            val scope = stringValue(item, "scope", 40)
            require(key.isNotBlank() && original.isNotBlank()) {
                "تعديل اسم غير صالح في النسخة"
            }
            require(hidden || custom.isNotBlank()) {
                "تعديل اسم فارغ في النسخة"
            }
            require(sourceLayer in setOf("", "waterways", "roads", "railways")) {
                "طبقة تعديل الاسم غير صالحة"
            }
            require(scope in setOf("", "feature", "all-name")) {
                "نطاق تعديل الاسم غير صالح"
            }
            out.put(
                JSONObject()
                    .put("key", key)
                    .put("originalName", original)
                    .put("customName", custom)
                    .put("hidden", hidden)
                    .put("latitude", latitude(item, "latitude"))
                    .put("longitude", longitude(item, "longitude"))
                    .put("sourceLayer", sourceLayer)
                    .put("scope", scope)
                    .put("featureId", stringValue(item, "featureId", 200))
            )
        }
        return out
    }

    private fun sanitizeDirections(raw: JSONArray): JSONArray {
        val out = JSONArray()
        val usedIds = mutableSetOf<Long>()
        var nextId = 1L
        for (index in 0 until raw.length()) {
            val item = raw.optJSONObject(index)
                ?: throw IllegalArgumentException("اتجاه محفوظ غير صالح في النسخة")
            val rawId = longValue(item, "id", 0L)
            val name = stringValue(item, "name", 200)
            val distance = doubleValue(item, "distanceMeters", 0.0)
            val estimated = longValue(item, "estimatedSeconds", 0L)
            val mode = stringValue(item, "travelMode", 40)
                .ifBlank { "walking" }
            require(name.isNotBlank()) {
                "اتجاه محفوظ غير صالح في النسخة"
            }
            val id = if (rawId > 0L && usedIds.add(rawId)) rawId else {
                while (!usedIds.add(nextId)) nextId++
                nextId++
            }
            nextId = maxOf(nextId, id + 1)
            require(distance in 0.0..10_000_000.0) {
                "مسافة اتجاه غير صالحة في النسخة"
            }
            require(estimated in 0L..1_000_000_000L) {
                "وقت اتجاه غير صالح في النسخة"
            }
            require(mode in setOf("walking", "driving", "cycling")) {
                "نمط سفر غير صالح في النسخة"
            }
            out.put(
                JSONObject()
                    .put("id", id)
                    .put("name", name)
                    .put("latitude", latitude(item, "latitude"))
                    .put("longitude", longitude(item, "longitude"))
                    .put("routeKind", stringValue(item, "routeKind", 100))
                    .put("distanceMeters", distance)
                    .put("travelMode", mode)
                    .put("estimatedSeconds", estimated)
            )
        }
        return out
    }

    private fun sanitizeRoutes(raw: JSONArray): JSONArray {
        val out = JSONArray()
        var totalPoints = 0
        for (index in 0 until raw.length()) {
            val item = raw.optJSONObject(index)
                ?: throw IllegalArgumentException("مسار محفوظ غير صالح في النسخة")
            val duration = longValue(item, "duration", 0L)
            val distance = doubleValue(item, "distance", 0.0)
            val average = doubleValue(item, "averageSpeed", 0.0)
            require(duration in 0L..100_000_000L) {
                "مدة مسار غير صالحة في النسخة"
            }
            require(distance in 0.0..100_000_000.0) {
                "مسافة مسار غير صالحة في النسخة"
            }
            require(average in 0.0..1_000.0) {
                "سرعة مسار غير صالحة في النسخة"
            }
            val rawPoints = item.optJSONArray("routePoints") ?: JSONArray()
            totalPoints += rawPoints.length()
            require(totalPoints <= MAX_ROUTE_POINTS) {
                "نقاط المسارات أكبر من الحد المسموح"
            }
            val points = JSONArray()
            for (pointIndex in 0 until rawPoints.length()) {
                val point = rawPoints.optJSONObject(pointIndex)
                    ?: throw IllegalArgumentException("نقطة مسار غير صالحة في النسخة")
                points.put(
                    JSONObject()
                        .put("lat", latitude(point, "lat"))
                        .put("lon", longitude(point, "lon"))
                )
            }
            out.put(
                JSONObject()
                    .put("duration", duration)
                    .put("distance", distance)
                    .put("averageSpeed", average)
                    .put("savedAt", stringValue(item, "savedAt", 100))
                    .put("name", stringValue(item, "name", 200))
                    // Saved-route coding rides the backup and the
                    // Google Drive copy (same file); older backups
                    // without it derive the speed suggestion.
                    .put("travelMode", validSavedRouteMode(
                        stringValue(item, "travelMode", 20),
                        average.toFloat()))
                    .put("routePoints", points)
            )
        }
        return out
    }

    private fun sanitizeClearAreas(raw: JSONArray): JSONArray {
        val out = JSONArray()
        for (index in 0 until raw.length()) {
            val item = raw.optJSONObject(index)
                ?: throw IllegalArgumentException("منطقة واضحة غير صالحة في النسخة")
            val id = stringValue(item, "id", 80)
            require(id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) {
                "معرّف منطقة واضحة غير صالح"
            }
            val centerLat = latitude(item, "centerLat")
            val centerLon = longitude(item, "centerLon")
            val radius = doubleValue(item, "radiusKm", 0.0)
            val width = doubleValue(item, "widthKm", radius * 2.0)
            val west = doubleValue(item, "west", 0.0)
            val south = doubleValue(item, "south", 0.0)
            val east = doubleValue(item, "east", 0.0)
            val north = doubleValue(item, "north", 0.0)
            val minZoom = longValue(item, "minZoom", 10L)
            val maxZoom = longValue(item, "maxZoom", 18L)
            require(radius in 0.0..250.0 && width in 0.0..500.0) {
                "حجم منطقة واضحة غير صالح"
            }
            require(
                (west == 0.0 && south == 0.0 && east == 0.0 && north == 0.0) ||
                    (west in -180.0..180.0 && east in -180.0..180.0 &&
                        south in -90.0..90.0 && north in -90.0..90.0 &&
                        east > west && north > south)
            ) { "حدود منطقة واضحة غير صالحة" }
            require(minZoom in 0L..22L && maxZoom in minZoom..22L) {
                "تكبير منطقة واضحة غير صالح"
            }
            out.put(
                JSONObject()
                    .put("id", id)
                    .put("name", stringValue(item, "name", 200))
                    .put("placeName", stringValue(item, "placeName", 200))
                    .put("customName", stringValue(item, "customName", 200))
                    .put("centerLat", centerLat)
                    .put("centerLon", centerLon)
                    .put("radiusKm", radius)
                    .put("minZoom", minZoom)
                    .put("maxZoom", maxZoom)
                    .put("createdAt", longValue(item, "createdAt", 0L))
                    .put("west", west)
                    .put("south", south)
                    .put("east", east)
                    .put("north", north)
                    .put("widthKm", width)
                    .put("planVersion", longValue(item, "planVersion", 0L))
            )
        }
        return out
    }

    private fun sanitizeSettings(raw: JSONObject): JSONObject {
        val out = JSONObject()
        raw.keys().forEach { key ->
            require(key in SETTING_KEYS) { "إعداد غير معروف في النسخة: $key" }
            when (key) {
                "voice_enabled", "route_visible" -> {
                    val value = raw.get(key)
                    require(value is Boolean) { "قيمة إعداد غير صالحة: $key" }
                    out.put(key, value)
                }
                "travel_mode" -> out.put(
                    key,
                    enumSetting(raw, key, setOf("walking", "driving", "cycling"))
                )
                "map_appearance" -> out.put(
                    key,
                    enumSetting(raw, key, setOf("day", "night", "auto"))
                )
                "distance_unit" -> out.put(
                    key,
                    enumSetting(raw, key, setOf("km", "mi"))
                )
                "speed_unit" -> out.put(
                    key,
                    enumSetting(raw, key, setOf("kmh", "mph"))
                )
                "recording_accuracy" -> out.put(
                    key,
                    enumSetting(
                        raw, key,
                        setOf("high", "balanced", "battery_saver")
                    )
                )
                "active_offline_map_layer_type" -> out.put(
                    key,
                    enumSetting(
                        raw, key,
                        setOf("road", "satellite", "hybrid", "terrain")
                    )
                )
            }
        }
        return out
    }

    private fun enumSetting(
        raw: JSONObject,
        key: String,
        allowed: Set<String>
    ): String {
        val value = raw.optString(key)
        require(value in allowed) { "قيمة إعداد غير صالحة: $key" }
        return value
    }

    private fun stringValue(item: JSONObject, key: String, maxLength: Int): String {
        if (!item.has(key) || item.isNull(key)) return ""
        val value = item.get(key)
        require(value is String && value.length <= maxLength) {
            "نص غير صالح في النسخة: $key"
        }
        return value
    }

    private fun booleanValue(
        item: JSONObject,
        key: String,
        default: Boolean
    ): Boolean {
        if (!item.has(key) || item.isNull(key)) return default
        val value = item.get(key)
        require(value is Boolean) { "قيمة منطقية غير صالحة في النسخة: $key" }
        return value
    }

    private fun longValue(
        item: JSONObject,
        key: String,
        default: Long = Long.MIN_VALUE
    ): Long {
        if (!item.has(key) || item.isNull(key)) {
            require(default != Long.MIN_VALUE) { "رقم مفقود في النسخة: $key" }
            return default
        }
        val value = item.get(key)
        require(value is Number) { "رقم غير صالح في النسخة: $key" }
        val double = value.toDouble()
        require(double.isFinite() && double == kotlin.math.floor(double)) {
            "رقم غير صالح في النسخة: $key"
        }
        return value.toLong()
    }

    private fun doubleValue(
        item: JSONObject,
        key: String,
        default: Double = Double.NaN
    ): Double {
        if (!item.has(key) || item.isNull(key)) {
            require(!default.isNaN()) { "رقم مفقود في النسخة: $key" }
            return default
        }
        val value = item.get(key)
        require(value is Number) { "رقم غير صالح في النسخة: $key" }
        val double = value.toDouble()
        require(double.isFinite()) { "رقم غير صالح في النسخة: $key" }
        return double
    }

    private fun latitude(item: JSONObject, key: String): Double {
        val value = doubleValue(item, key)
        require(value in -90.0..90.0) { "خط عرض غير صالح في النسخة" }
        return value
    }

    private fun longitude(item: JSONObject, key: String): Double {
        val value = doubleValue(item, key)
        require(value in -180.0..180.0) { "خط طول غير صالح في النسخة" }
        return value
    }

    // Same written name restored under a different id is one
    // name, not two stacked copies (dotted halo, field report).
    private fun dedupePlaces(places: JSONArray): JSONArray {
        val out = JSONArray()
        val seen = mutableSetOf<String>()
        for (index in 0 until places.length()) {
            val item = places.getJSONObject(index)
            val key = item.optString("name").trim() + "|" +
                item.optDouble("latitude") + "|" +
                item.optDouble("longitude") + "|" +
                item.optBoolean("hidden", false) + "|" +
                item.optDouble("textSizeSp", 14.0) + "|" +
                item.optString("colorHex")
            if (seen.add(key)) out.put(copyObject(item))
        }
        return out
    }

    private fun mergeById(current: JSONArray, imported: JSONArray): JSONArray {
        val out = copyArray(current)
        val byId = mutableMapOf<Long, JSONObject>()
        var nextId = 0L
        for (index in 0 until out.length()) {
            val item = out.getJSONObject(index)
            val id = item.getLong("id")
            byId[id] = item
            nextId = maxOf(nextId, id)
        }
        for (index in 0 until imported.length()) {
            val item = copyObject(imported.getJSONObject(index))
            val existing = byId[item.getLong("id")]
            when {
                existing == null -> {
                    out.put(item)
                    byId[item.getLong("id")] = item
                    nextId = maxOf(nextId, item.getLong("id"))
                }
                canonical(existing) == canonical(item) -> Unit
                else -> {
                    // Same id but different user data: keep both. A merge
                    // must never silently erase either copy.
                    item.put("id", ++nextId)
                    out.put(item)
                    byId[nextId] = item
                }
            }
        }
        return out
    }

    private fun mergeOverrides(
        current: JSONArray,
        imported: JSONArray
    ): Pair<JSONArray, Int> {
        val byKey = linkedMapOf<String, JSONObject>()
        for (index in 0 until current.length()) {
            val item = copyObject(current.getJSONObject(index))
            byKey[item.getString("key")] = item
        }
        var updated = 0
        for (index in 0 until imported.length()) {
            val item = copyObject(imported.getJSONObject(index))
            val key = item.getString("key")
            val existing = byKey[key]
            if (existing != null && canonical(existing) != canonical(item)) {
                updated++
            }
            // One override can exist for one original name. Restoring the
            // backup therefore updates that same original, while every
            // unrelated local edit remains untouched.
            byKey[key] = item
        }
        val out = JSONArray()
        byKey.values.forEach { out.put(it) }
        return out to updated
    }

    // A restored route is the same route when its recorded content
    // matches, even if a derived field (average speed or coding)
    // differs between the phone copy and the backup copy. Comparing
    // whole JSON duplicated Hilal's identical route on restore.
    private fun routeContentKey(item: JSONObject): String =
        item.optString("name").trim() + "|" +
            item.optString("savedAt").trim() + "|" +
            item.optLong("duration") + "|" +
            item.optDouble("distance") + "|" +
            canonical(item.optJSONArray("routePoints") ?: JSONArray())

    private fun dedupeRoutes(routes: JSONArray): JSONArray {
        val out = JSONArray()
        val seen = mutableSetOf<String>()
        for (index in 0 until routes.length()) {
            val item = routes.getJSONObject(index)
            if (seen.add(routeContentKey(item))) out.put(copyObject(item))
        }
        return out
    }

    private fun mergeRoutes(current: JSONArray, imported: JSONArray): JSONArray {
        val out = dedupeRoutes(current)
        val seen = mutableSetOf<String>()
        for (index in 0 until out.length()) {
            seen.add(routeContentKey(out.getJSONObject(index)))
        }
        for (index in 0 until imported.length()) {
            val item = copyObject(imported.getJSONObject(index))
            if (seen.add(routeContentKey(item))) out.put(item)
        }
        return out
    }

    // Same flaw for directions: identity is the saved content, not
    // the id a restore happened to assign it.
    private fun directionContentKey(item: JSONObject): String =
        item.optString("name").trim() + "|" +
            item.optDouble("latitude") + "|" +
            item.optDouble("longitude") + "|" +
            item.optString("routeKind") + "|" +
            item.optDouble("distanceMeters") + "|" +
            item.optString("travelMode") + "|" +
            item.optLong("estimatedSeconds")

    private fun dedupeDirections(directions: JSONArray): JSONArray {
        val out = JSONArray()
        val seen = mutableSetOf<String>()
        for (index in 0 until directions.length()) {
            val item = directions.getJSONObject(index)
            if (seen.add(directionContentKey(item))) out.put(copyObject(item))
        }
        return out
    }

    private fun mergeDirections(current: JSONArray, imported: JSONArray): JSONArray {
        val out = dedupeDirections(current)
        val seen = mutableSetOf<String>()
        val usedIds = mutableSetOf<Long>()
        var nextId = 0L
        for (index in 0 until out.length()) {
            val item = out.getJSONObject(index)
            seen.add(directionContentKey(item))
            usedIds.add(item.optLong("id"))
            nextId = maxOf(nextId, item.optLong("id"))
        }
        for (index in 0 until imported.length()) {
            val item = copyObject(imported.getJSONObject(index))
            if (!seen.add(directionContentKey(item))) continue
            if (!usedIds.add(item.optLong("id"))) {
                // Same id but genuinely different direction: keep both.
                item.put("id", ++nextId)
                usedIds.add(nextId)
            } else {
                nextId = maxOf(nextId, item.optLong("id"))
            }
            out.put(item)
        }
        return out
    }

    private data class ClearAreaWrite(
        val directory: File,
        val meta: JSONObject,
        val existed: Boolean
    )

    private fun prepareClearAreas(imported: JSONArray): List<ClearAreaWrite> {
        val manager = ClearAreaImageryManager(appContext)
        val existing = manager.list()
        val root = manager.storageRoot()
        val writes = mutableListOf<ClearAreaWrite>()
        val usedIds = existing.map { it.id }.toMutableSet()

        for (index in 0 until imported.length()) {
            val item = imported.getJSONObject(index)
            var west = item.getDouble("west")
            var south = item.getDouble("south")
            var east = item.getDouble("east")
            var north = item.getDouble("north")
            val widthKm = item.getDouble("widthKm")
                .takeIf { it > 0.0 }
                ?: (item.getDouble("radiusKm") * 2.0).coerceAtLeast(1.0)
            if (!(east > west && north > south)) {
                val bounds = manager.boundsForSquare(
                    item.getDouble("centerLat"),
                    item.getDouble("centerLon"),
                    widthKm
                )
                west = bounds[0]; south = bounds[1]
                east = bounds[2]; north = bounds[3]
            }
            // Same/overlapping place merges into the area already
            // on the phone (tiles preserved) instead of splitting
            // into a second, empty entry (Hilal 2026-12-31).
            val importedBounds = doubleArrayOf(west, south, east, north)
            var duplicateInBackup = false
            val match = existing.firstOrNull { area ->
                manager.sameOrOverlapping(manager.boundsOf(area), importedBounds)
            } ?: existing.firstOrNull { it.id == item.getString("id") }
                ?: writes.firstOrNull { write ->
                    manager.sameOrOverlapping(
                        doubleArrayOf(
                            write.meta.optDouble("west"),
                            write.meta.optDouble("south"),
                            write.meta.optDouble("east"),
                            write.meta.optDouble("north")
                        ),
                        importedBounds
                    )
                }?.let { write ->
                    // Duplicate inside the backup itself: keep the
                    // first write, widened to the union, no second
                    // entry is created.
                    val unionWest = minOf(write.meta.optDouble("west"), west)
                    val unionSouth = minOf(write.meta.optDouble("south"), south)
                    val unionEast = maxOf(write.meta.optDouble("east"), east)
                    val unionNorth = maxOf(write.meta.optDouble("north"), north)
                    write.meta.put("west", unionWest).put("south", unionSouth)
                        .put("east", unionEast).put("north", unionNorth)
                    duplicateInBackup = true
                    null
                }

            if (duplicateInBackup) {
                continue
            } else if (match != null) {
                // Tiles already on this phone stay exactly as they are;
                // only the restored name and metadata are merged in.
                val directory = match.storagePath.takeIf { it.isNotBlank() }
                    ?.let { File(it) } ?: File(root, match.id)
                val metaFile = File(directory, "meta.json")
                val meta = if (metaFile.isFile) {
                    JSONObject(metaFile.readText(Charsets.UTF_8))
                } else {
                    JSONObject()
                }
                val matchBounds = manager.boundsOf(match)
                val unionWest = minOf(matchBounds[0], west)
                val unionSouth = minOf(matchBounds[1], south)
                val unionEast = maxOf(matchBounds[2], east)
                val unionNorth = maxOf(matchBounds[3], north)
                val unionWidthKm = (unionEast - unionWest) * 111.32 *
                    kotlin.math.cos(
                        Math.toRadians((unionSouth + unionNorth) / 2.0)
                    ).coerceAtLeast(0.2)
                meta.put("name", item.optString("name").ifBlank { match.name })
                    .put("placeName", item.optString("placeName")
                        .ifBlank { match.placeName })
                    .put("customName", item.optString("customName")
                        .ifBlank { match.customName })
                    .put("centerLat", (unionSouth + unionNorth) / 2.0)
                    .put("centerLon", (unionWest + unionEast) / 2.0)
                    .put("radiusKm", unionWidthKm / 2.0)
                    .put("west", unionWest).put("south", unionSouth)
                    .put("east", unionEast).put("north", unionNorth)
                    .put("widthKm", unionWidthKm)
                    .put("planVersion", item.optLong("planVersion"))
                    .put("attribution", ClearAreaImageryManager.ATTRIBUTION)
                writes.add(ClearAreaWrite(directory, meta, existed = true))
            } else {
                var id = item.getString("id")
                var suffix = 2
                while (!usedIds.add(id)) {
                    id = item.getString("id").take(72) + "-restore-" + suffix++
                }
                val directory = File(root, id)
                val planned = runCatching {
                    manager.plannedTileCountBounds(west, south, east, north)
                }.getOrDefault(0)
                // Honest restore: the name, bounds and settings return,
                // but no tile is claimed present. The area is incomplete
                // and resumable, so only its missing tiles download again.
                val meta = JSONObject()
                    .put(
                        "name",
                        item.optString("name").ifBlank {
                            "منطقة واضحة • مربع ${widthKm.toInt()} كم"
                        }
                    )
                    .put("placeName", item.optString("placeName"))
                    .put("customName", item.optString("customName"))
                    .put("centerLat", item.getDouble("centerLat"))
                    .put("centerLon", item.getDouble("centerLon"))
                    .put("radiusKm", item.getDouble("radiusKm"))
                    .put("minZoom", item.optLong("minZoom", 10L))
                    .put("maxZoom", item.optLong("maxZoom", 18L))
                    .put("tileCount", 0L)
                    .put("bytes", 0L)
                    .put(
                        "createdAt",
                        item.optLong("createdAt").takeIf { it > 0L }
                            ?: System.currentTimeMillis()
                    )
                    .put("complete", false)
                    .put("west", west).put("south", south)
                    .put("east", east).put("north", north)
                    .put("widthKm", widthKm)
                    .put("missingTiles", planned.toLong())
                    .put("planVersion", item.optLong("planVersion"))
                    .put("attribution", ClearAreaImageryManager.ATTRIBUTION)
                writes.add(ClearAreaWrite(directory, meta, existed = false))
            }
        }
        return writes
    }

    private fun applyAtomically(
        places: JSONArray,
        overrides: JSONArray,
        directions: JSONArray,
        routes: JSONArray,
        settings: JSONObject,
        mode: BackupRestoreMode,
        clearWrites: List<ClearAreaWrite>
    ) {
        val placesPrefs = prefs("saved_places")
        val directionsPrefs = prefs("saved_directions")
        val routesPrefs = prefs("trip_history")
        val appPrefs = prefs("app_settings")

        val oldPlaces = placesPrefs.getString("items", null)
        val oldOverrides = placesPrefs.getString("overrides", null)
        val oldDirections = directionsPrefs.getString("items", null)
        val oldRoutes = routesPrefs.getString("items", null)
        val oldSettings = SETTING_KEYS.associateWith { key ->
            if (appPrefs.contains(key)) appPrefs.all[key] else null
        }
        val oldClearMeta = clearWrites.associate { write ->
            val meta = File(write.directory, "meta.json")
            write.directory.absolutePath to
                if (meta.isFile) meta.readText(Charsets.UTF_8) else null
        }

        try {
            clearWrites.forEach { write ->
                write.directory.mkdirs()
                val meta = File(write.directory, "meta.json")
                val temp = File(write.directory, "meta.json.restore-tmp")
                temp.writeText(write.meta.toString(), Charsets.UTF_8)
                if (!temp.renameTo(meta)) {
                    temp.copyTo(meta, overwrite = true)
                    temp.delete()
                }
            }
            check(
                placesPrefs.edit()
                    .putString("items", places.toString())
                    .putString("overrides", overrides.toString())
                    .commit()
            ) { "تعذر حفظ الأسماء المستعادة" }
            check(
                directionsPrefs.edit()
                    .putString("items", directions.toString())
                    .commit()
            ) { "تعذر حفظ الاتجاهات المستعادة" }
            check(
                routesPrefs.edit()
                    .putString("items", routes.toString())
                    .commit()
            ) { "تعذر حفظ المسارات المستعادة" }

            val editor = appPrefs.edit()
            if (mode == BackupRestoreMode.REPLACE) {
                SETTING_KEYS.forEach { editor.remove(it) }
            }
            settings.keys().forEach { key ->
                when (val value = settings.get(key)) {
                    is Boolean -> editor.putBoolean(key, value)
                    is String -> editor.putString(key, value)
                    else -> throw IllegalArgumentException(
                        "قيمة إعداد غير صالحة: $key"
                    )
                }
            }
            check(editor.commit()) { "تعذر حفظ الإعدادات المستعادة" }
            // Read every store back before declaring success: a
            // restore that reports success while the name manager
            // still shows 0 must fail here and roll back instead.
            check(
                JSONArray(placesPrefs.getString("items", "[]") ?: "[]")
                    .length() == places.length() &&
                    JSONArray(placesPrefs.getString("overrides", "[]") ?: "[]")
                        .length() == overrides.length() &&
                    JSONArray(directionsPrefs.getString("items", "[]") ?: "[]")
                        .length() == directions.length() &&
                    JSONArray(routesPrefs.getString("items", "[]") ?: "[]")
                        .length() == routes.length()
            ) { "لم تُقرأ البيانات المستعادة بعد حفظها" }
        } catch (error: Throwable) {
            // Roll every store back. A failed restore must leave the phone
            // exactly as it was, including downloaded clear-area tiles.
            runCatching {
                restoreString(placesPrefs, "items", oldPlaces)
                restoreString(placesPrefs, "overrides", oldOverrides)
                restoreString(directionsPrefs, "items", oldDirections)
                restoreString(routesPrefs, "items", oldRoutes)
                val editor = appPrefs.edit()
                oldSettings.forEach { (key, value) ->
                    when (value) {
                        null -> editor.remove(key)
                        is Boolean -> editor.putBoolean(key, value)
                        is String -> editor.putString(key, value)
                    }
                }
                editor.commit()
            }
            clearWrites.forEach { write ->
                runCatching {
                    val old = oldClearMeta[write.directory.absolutePath]
                    if (!write.existed && old == null) {
                        write.directory.deleteRecursively()
                    } else if (old != null) {
                        File(write.directory, "meta.json")
                            .writeText(old, Charsets.UTF_8)
                    }
                }
            }
            throw error
        }
    }

    private fun restoreString(
        preferences: SharedPreferences,
        key: String,
        value: String?
    ) {
        val editor = preferences.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        editor.commit()
    }

    private fun copyArray(array: JSONArray): JSONArray =
        JSONArray(array.toString())

    private fun copyObject(value: JSONObject): JSONObject =
        JSONObject(value.toString())

    private fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            val keys = mutableListOf<String>()
            value.keys().forEach { keys.add(it) }
            keys.sorted().joinToString(",", "{", "}") { key ->
                JSONObject.quote(key) + ":" + canonical(value.get(key))
            }
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") {
            canonical(value.get(it))
        }
        is String -> JSONObject.quote(value)
        is Boolean -> value.toString()
        is Number -> {
            val decimal = BigDecimal(value.toString()).stripTrailingZeros()
            if (decimal.scale() <= 0) decimal.toBigInteger().toString()
            else decimal.toPlainString()
        }
        else -> JSONObject.quote(value.toString())
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
