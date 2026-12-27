package com.samshua.offlineroadtracker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.system.Os
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.tan

/**
 * Clear satellite areas downloaded by the user, like the Guardian packs.
 *
 * The whole-country base packs stay the lawful open 10 m imagery. This
 * manager only fetches a limited area around a centre the user chooses,
 * tile by tile onto the phone, for offline use in the satellite and
 * hybrid layers. Nothing here is merged into or redistributed with the
 * public country download pack.
 */
internal data class ClearAreaInfo(
    val id: String,
    val name: String,
    val centerLat: Double,
    val centerLon: Double,
    val radiusKm: Double,
    val minZoom: Int,
    val maxZoom: Int,
    val tileCount: Long,
    val bytes: Long,
    val createdAt: Long,
    val complete: Boolean,
    val west: Double = 0.0,
    val south: Double = 0.0,
    val east: Double = 0.0,
    val north: Double = 0.0,
    val widthKm: Double = 0.0,
    val missingTiles: Long = 0,
    val planVersion: Int = 0,
    val placeName: String = "",
    val customName: String = ""
) {
    /** User name first, then nearest named place, then generic. */
    val displayName: String
        get() = customName.ifBlank { placeName.ifBlank { name } }
}

internal class ClearAreaImageryManager(context: Context) {
    private val appContext = context.applicationContext
    private val cancelled: Boolean get() = downloadCancelled
    fun cancelDownload() { downloadCancelled = true }
    private val root = File(context.applicationContext.filesDir, "clear-areas")

    companion object {
        const val MIN_ZOOM = 10
        const val MAX_ZOOM = 18
        // Plan 2 widens the deep centre (zoom 17 to about 20 km and
        // zoom 18 to about 10 km for boxes up to 120 km). Older
        // complete areas upgrade in place, fetching missing only.
        const val PLAN_VERSION = 2
        const val MAX_TILES = 25_000
        const val MAX_SIDE_KM = 500.0
        const val ATTRIBUTION =
            "Esri, Maxar, Earthstar Geographics, and the GIS User Community"
        // True per-pixel alpha feather baked into boundary tiles.
        // The previous inset-source stack did not clip raster tiles
        // in MapLibre, so every step drew the same rectangle and the
        // edge stayed hard on Hilal's phone. Feather width is wide:
        // 18% of the side, at least 0.8 km, at most 4 km.
        const val FEATHER_VERSION = 2
        fun featherKm(sideKm: Double): Double =
            (sideKm * 0.18).coerceIn(0.8, 4.0)
        private val feathering = mutableSetOf<String>()
        // Per-area ids: every downloaded clear area is drawn at
        // once, with no enable toggle (Hilal's order), so each
        // area's feather stack needs its own source/layer ids.
        fun featherSourceId(areaId: String, step: Int) =
            "clear-area-imagery-" + areaId.replace(Regex("[^A-Za-z0-9._-]"), "_") + "-$step"
        fun featherLayerId(areaId: String, step: Int) =
            "clear-area-imagery-layer-" + areaId.replace(Regex("[^A-Za-z0-9._-]"), "_") + "-$step"
        // 32 parallel tile connections: tile download is latency-bound
        // (about 13 KB a tile), so width, not bandwidth, is what a fast
        // Wi-Fi needs. The adaptive gate below still backs off hard on
        // 429/503 so this never hammers the tile server.
        const val PARALLEL_TILES = 32
        // fetchTile sentinel for 429/503 (distinct from -1 failure and
        // 0 missing-at-source): retried in a later pass, gate capped.
        private const val RATE_LIMITED = -2L
        // One shared client: connection pool and HTTP/2 multiplexing are
        // reused for every tile instead of a fresh TLS handshake each.
        private val tileClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .dispatcher(Dispatcher().apply {
                    maxRequests = PARALLEL_TILES * 2
                    maxRequestsPerHost = PARALLEL_TILES
                })
                .connectionPool(ConnectionPool(PARALLEL_TILES, 5, TimeUnit.MINUTES))
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build()
        }
        private const val TILE_URL =
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile"

        // Process-wide download state: closing the selection, opening
        // settings, returning to the map, reopening the selection or
        // switching layers recreates composables, and an activity
        // recreation must not lose or stop a running download. Only
        // the explicit cancel button stops it.
        @Volatile var downloadRunning = false
        @Volatile var downloadProgress = 0f
        @Volatile var downloadStatus = ""
        @Volatile var downloadCenterLat: Double? = null
        @Volatile var downloadCenterLon: Double? = null
        // Exact geographic bounds and camera zoom of the running
        // download, so reopening the selection via «الذهاب إلى الخريطة»
        // pins the square and the map to the same place every time
        // instead of recomputing the box from wherever the camera is.
        @Volatile var downloadWest: Double? = null
        @Volatile var downloadSouth: Double? = null
        @Volatile var downloadEast: Double? = null
        @Volatile var downloadNorth: Double? = null
        @Volatile var downloadSideKm: Double? = null
        @Volatile var downloadZoom: Double? = null
        @Volatile var downloadCancelled = false
        // Id of the area being downloaded, so settings can hide its
        // delete button and delete() can refuse it while tiles are
        // still being written into its folder.
        @Volatile var downloadAreaId: String? = null
        // Completed area id for the UI poller when the download
        // finishes inside the foreground service.
        @Volatile var completedAreaId: String? = null
    }

    /**
     * Width in km covered at each zoom for a square box: the whole
     * box at wide zooms, then narrowing toward the centre. Plan 2
     * widens the deep centre: zoom 17 covers about 20 km and zoom
     * 18 about 10 km for boxes up to 120 km, easing back to the old
     * 15 / 7.5 km by 160 km so even a 500 km box stays under the
     * tile cap. Lower zooms always cover the whole selected area.
     * Display zoom is never stopped by position; outside the deep
     * centre the deepest downloaded tile is enlarged to zoom 18.
     */
    fun deepWidthKm(widthKm: Double, zoom: Int): Double = when {
        zoom <= 12 -> widthKm
        zoom == 13 -> minOf(widthKm, 300.0)
        zoom == 14 -> minOf(widthKm, 120.0)
        zoom == 15 -> minOf(widthKm, 60.0)
        zoom == 16 -> minOf(widthKm, 30.0)
        zoom == 17 -> minOf(
            widthKm,
            maxOf(15.0, minOf(20.0, 2400.0 / widthKm.coerceAtLeast(1.0)))
        )
        else -> minOf(
            widthKm,
            maxOf(7.5, minOf(10.0, 1200.0 / widthKm.coerceAtLeast(1.0)))
        )
    }

    /** Complete older area whose wider/deeper plan is not downloaded yet. */
    fun needsClarityUpgrade(area: ClearAreaInfo): Boolean {
        if (!area.complete || area.east <= area.west || area.north <= area.south) {
            return false
        }
        if (area.maxZoom < MAX_ZOOM) return true
        val widthKm = if (area.widthKm > 0) area.widthKm else area.radiusKm * 2.0
        return area.planVersion < PLAN_VERSION && widthKm <= 160.0
    }

    /** Deep zoom reaches a smaller radius so a 25 km area stays downloadable. */
    private fun radiusForZoom(radiusKm: Double, zoom: Int): Double =
        minOf(radiusKm, deepWidthKm(radiusKm * 2.0, zoom) / 2.0)

    private data class Tile(val zoom: Int, val x: Int, val y: Int)

    private fun tileX(lon: Double, zoom: Int): Int {
        val n = 2.0.pow(zoom)
        return floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n.toInt() - 1)
    }

    private fun tileY(lat: Double, zoom: Int): Int {
        val n = 2.0.pow(zoom)
        val rad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return floor((1.0 - asinh(tan(rad)) / PI) / 2.0 * n).toInt()
            .coerceIn(0, n.toInt() - 1)
    }

    private fun bounds(centerLat: Double, centerLon: Double, radiusKm: Double):
        DoubleArray {
        val latDelta = radiusKm / 111.32
        val lonDelta = radiusKm / (111.32 * cos(Math.toRadians(centerLat)).coerceAtLeast(0.2))
        return doubleArrayOf(
            (centerLon - lonDelta).coerceAtLeast(-180.0),
            (centerLat - latDelta).coerceAtLeast(-85.0),
            (centerLon + lonDelta).coerceAtMost(180.0),
            (centerLat + latDelta).coerceAtMost(85.0)
        )
    }

    private fun plan(centerLat: Double, centerLon: Double, radiusKm: Double): List<Tile> {
        val tiles = mutableListOf<Tile>()
        for (zoom in MIN_ZOOM..MAX_ZOOM) {
            val b = bounds(centerLat, centerLon, radiusForZoom(radiusKm, zoom))
            val x0 = tileX(b[0], zoom); val x1 = tileX(b[2], zoom)
            val y0 = tileY(b[3], zoom); val y1 = tileY(b[1], zoom)
            for (x in x0..x1) for (y in y0..y1) tiles.add(Tile(zoom, x, y))
        }
        return tiles
    }

    fun plannedTileCount(centerLat: Double, centerLon: Double, radiusKm: Double): Int =
        plan(centerLat, centerLon, radiusKm).size

    /** Square selection box bounds around a centre, side capped at 500 km. */
    fun boundsForSquare(centerLat: Double, centerLon: Double, sideKm: Double): DoubleArray =
        bounds(centerLat, centerLon, sideKm.coerceIn(1.0, MAX_SIDE_KM) / 2.0)

    private fun planBounds(west: Double, south: Double, east: Double, north: Double): List<Tile> {
        val centerLat = (south + north) / 2.0
        val centerLon = (west + east) / 2.0
        val widthKm = (east - west) * 111.32 * cos(Math.toRadians(centerLat)).coerceAtLeast(0.2)
        val tiles = mutableListOf<Tile>()
        for (zoom in MIN_ZOOM..MAX_ZOOM) {
            val maxWidthKm = deepWidthKm(widthKm, zoom)
            val fraction = if (widthKm > 0) (maxWidthKm / widthKm).coerceIn(0.0, 1.0) else 1.0
            val halfLon = (east - west) / 2.0 * fraction
            val halfLat = (north - south) / 2.0 * fraction
            val x0 = tileX(centerLon - halfLon, zoom); val x1 = tileX(centerLon + halfLon, zoom)
            val y0 = tileY(centerLat + halfLat, zoom); val y1 = tileY(centerLat - halfLat, zoom)
            for (x in x0..x1) for (y in y0..y1) tiles.add(Tile(zoom, x, y))
        }
        return tiles
    }

    fun plannedTileCountBounds(west: Double, south: Double, east: Double, north: Double): Int =
        planBounds(west, south, east, north).size

    /**
     * Honest package-size estimate range in bytes, never a promise.
     * Refined from this phone's completed clear areas when present;
     * otherwise a rough measured tile-size range. The UI labels it an
     * estimate and the real size is measured during download.
     */
    fun estimatedPackageBytes(tileCount: Int): LongRange {
        if (tileCount <= 0) return 0L..0L
        val prior = list().filter { it.complete && it.tileCount > 0 && it.bytes > 0 }
        val lowPerTile: Long
        val highPerTile: Long
        if (prior.isNotEmpty()) {
            val average = prior.sumOf { it.bytes } / prior.sumOf { it.tileCount }
            lowPerTile = (average * 0.7).toLong().coerceAtLeast(1_000L)
            highPerTile = (average * 1.3).toLong().coerceAtLeast(lowPerTile)
        } else {
            lowPerTile = 8_000L
            highPerTile = 20_000L
        }
        return tileCount * lowPerTile..tileCount * highPerTile
    }

    fun list(): List<ClearAreaInfo> {
        if (!root.isDirectory) return emptyList()
        return root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .mapNotNull { dir ->
                runCatching {
                    val meta = JSONObject(File(dir, "meta.json").readText(Charsets.UTF_8))
                    ClearAreaInfo(
                        id = dir.name,
                        name = meta.optString("name"),
                        centerLat = meta.getDouble("centerLat"),
                        centerLon = meta.getDouble("centerLon"),
                        radiusKm = meta.getDouble("radiusKm"),
                        minZoom = meta.optInt("minZoom", MIN_ZOOM),
                        maxZoom = meta.optInt("maxZoom", MAX_ZOOM),
                        tileCount = meta.optLong("tileCount"),
                        bytes = meta.optLong("bytes"),
                        createdAt = meta.optLong("createdAt"),
                        complete = meta.optBoolean("complete"),
                        west = meta.optDouble("west"), south = meta.optDouble("south"),
                        east = meta.optDouble("east"), north = meta.optDouble("north"),
                        widthKm = meta.optDouble("widthKm"),
                        missingTiles = meta.optLong("missingTiles"),
                        planVersion = meta.optInt("planVersion", 0),
                        placeName = meta.optString("placeName"),
                        customName = meta.optString("customName")
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.createdAt }
    }

    fun find(id: String?): ClearAreaInfo? =
        id?.let { wanted -> list().firstOrNull { it.id == wanted && it.complete } }

    /** Every downloaded complete area: always drawn, never toggled. */
    fun completeAreas(): List<ClearAreaInfo> = list().filter { it.complete }

    private fun updateMetaName(id: String, key: String, value: String): Boolean {
        if (!id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) return false
        val dir = File(root, id).canonicalFile
        if (!dir.path.startsWith(root.canonicalPath + File.separator)) return false
        val metaFile = File(dir, "meta.json")
        if (!metaFile.isFile) return false
        return runCatching {
            val meta = JSONObject(metaFile.readText(Charsets.UTF_8))
            meta.put(key, value.trim().take(80))
            metaFile.writeText(meta.toString(), Charsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    /** Persist the user's own name for a downloaded area. */
    fun rename(id: String, customName: String): Boolean =
        updateMetaName(id, "customName", customName)

    /** Persist the nearest-place default name for an older area. */
    fun setPlaceName(id: String, placeName: String): Boolean =
        placeName.isNotBlank() && updateMetaName(id, "placeName", placeName)

    fun delete(id: String): Boolean {
        // Never delete the area currently downloading: its folder is
        // being written by the tile threads right now.
        if (downloadRunning && id == downloadAreaId) return false
        if (!id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) return false
        val dir = File(root, id).canonicalFile
        if (!dir.path.startsWith(root.canonicalPath + File.separator)) return false
        return dir.deleteRecursively()
    }

    /**
     * Raster source for one zoom band of the downloaded tiles.
     * Deep tiles cover only the centre (gradient plan), so a single
     * source declaring maxzoom 18 made MapLibre request missing
     * zoom-18 tiles outside the centre and fall back to blocky
     * parent squares at deep zoom (Hilal). Each band instead
     * declares its true maxzoom and its true covered bounds, so
     * outside the deep centre the deepest real tile overzooms
     * smoothly with linear interpolation. Medium-distance
     * appearance is unchanged.
     */
    fun sourceJson(area: ClearAreaInfo, bandZoom: Int = area.maxZoom): JSONObject {
        val areaDir = File(root, area.id)
        val feathered = File(areaDir, "feathered")
        val dir = if (File(feathered, ".ready-$FEATHER_VERSION").isFile) feathered else areaDir
        val raw = if (area.east > area.west && area.north > area.south) {
            doubleArrayOf(area.west, area.south, area.east, area.north)
        } else bounds(area.centerLat, area.centerLon, area.radiusKm)
        val widthKm = if (area.widthKm > 0) area.widthKm else area.radiusKm * 2.0
        val fraction = if (widthKm > 0) {
            (deepWidthKm(widthKm, bandZoom) / widthKm).coerceIn(0.0, 1.0)
        } else 1.0
        val centerLon = (raw[0] + raw[2]) / 2.0
        val centerLat = (raw[1] + raw[3]) / 2.0
        val halfLon = (raw[2] - raw[0]) / 2.0 * fraction
        val halfLat = (raw[3] - raw[1]) / 2.0 * fraction
        val b = doubleArrayOf(
            centerLon - halfLon, centerLat - halfLat,
            centerLon + halfLon, centerLat + halfLat
        )
        return JSONObject()
            .put("type", "raster")
            .put(
                "tiles",
                JSONArray().put(
                    "file://" + dir.absolutePath + "/{z}/{x}/{y}.jpg"
                )
            )
            .put("tileSize", 256)
            .put("minzoom", area.minZoom)
            .put("maxzoom", bandZoom)
            .put("bounds", JSONArray(b.toList()))
            .put("attribution", ATTRIBUTION)
    }

    /** Zoom bands drawn low-to-high; deeper bands sit on top. */
    private fun bandZooms(area: ClearAreaInfo): List<Int> =
        (12..area.maxZoom.coerceAtLeast(12)).toList()

    /**
     * Clear-area rasters per downloaded area, one per zoom band.
     * Boundary tiles carry a real alpha gradient (see
     * ensureFeatheredAsync), so no rectangle edge can appear at
     * any zoom; the core is full clarity and labels inserted
     * after it stay above. Colour is graded darker/less saturated
     * than the base: measured on Hilal's screenshot the clear
     * imagery read about 8% lighter and redder than the
     * surrounding base desert.
     */
    fun sourcesJson(area: ClearAreaInfo): JSONObject {
        val sources = JSONObject()
        bandZooms(area).forEach { band ->
            sources.put(featherSourceId(area.id, band), sourceJson(area, band))
        }
        return sources
    }

    /** Sources for every downloaded area at once. */
    fun sourcesJson(areas: List<ClearAreaInfo>): JSONObject {
        val sources = JSONObject()
        areas.forEach { area ->
            val areaSources = sourcesJson(area)
            areaSources.keys().forEach { key ->
                sources.put(key, areaSources.getJSONObject(key))
            }
        }
        return sources
    }

    fun layersJson(layerType: String?, area: ClearAreaInfo): List<JSONObject> =
        bandZooms(area).map { band ->
            layerJson(
                opacity = if (layerType == "hybrid") 0.97 else 1.0,
                layerType = layerType,
                id = featherLayerId(area.id, band),
                source = featherSourceId(area.id, band),
                bandZoom = band
            )
        }

    /** Clear layers for every downloaded area at once. */
    fun layersJson(
        layerType: String?, areas: List<ClearAreaInfo>
    ): List<JSONObject> = areas.flatMap { layersJson(layerType, it) }

    fun layerJson(
        opacity: Double,
        layerType: String? = "satellite",
        id: String = "clear-area-imagery",
        source: String = "clear-area-imagery",
        bandZoom: Int = MAX_ZOOM
    ): JSONObject {
        // Medium distance keeps the exact proven grade. Only when
        // a band is overzoomed deep past its real tiles do
        // contrast/saturation taper, so interpolation stays smooth
        // instead of blurry squares; real zoom-18 tiles keep full
        // detail and contrast in the centre.
        val taperStart = maxOf(bandZoom, 15).toDouble()
        val contrast: Any = if (bandZoom >= MAX_ZOOM) 0.02 else
            JSONArray().put("interpolate")
                .put(JSONArray().put("linear"))
                .put(JSONArray().put("zoom"))
                .put(taperStart).put(0.02).put(18.0).put(-0.20)
        val baseSaturation = if (layerType == "hybrid") -0.18 else -0.14
        val saturation: Any = if (bandZoom >= MAX_ZOOM) baseSaturation else
            JSONArray().put("interpolate")
                .put(JSONArray().put("linear"))
                .put(JSONArray().put("zoom"))
                .put(taperStart).put(baseSaturation).put(18.0).put(-0.30)
        return JSONObject()
            .put("id", id)
            .put("type", "raster")
            .put("source", source)
            .put("minzoom", if (bandZoom <= 12) 0.0 else (bandZoom - 1).toDouble())
            .put(
                "paint", JSONObject()
                    .put("raster-opacity", opacity)
                    .put("raster-resampling", "linear")
                    .put("raster-fade-duration", 300)
                    .put("raster-contrast", contrast)
                    .put("raster-saturation", saturation)
                    .put("raster-brightness-min", 0.0)
                    .put(
                        "raster-brightness-max",
                        if (layerType == "hybrid") 0.72 else 0.74
                    )
                    .put("raster-hue-rotate", -4.0)
            )
    }

    /**
     * Build the alpha-feathered tile tree for existing and new
     * areas in the background, once per area. Boundary tiles are
     * re-encoded as PNG data (the native tile decoder sniffs the
     * format) with per-pixel alpha rising smoothly from 0 at the
     * rectangle edge to 1 a feather-width inside; interior tiles
     * are hard-linked unchanged, so storage barely grows and the
     * core keeps full clarity. Originals stay untouched.
     */
    fun ensureFeatheredAsync(areas: List<ClearAreaInfo>, onReady: () -> Unit) {
        val todo = areas.filter { area ->
            area.complete && area.east > area.west && area.north > area.south &&
                !File(root, area.id + "/feathered/.ready-$FEATHER_VERSION").isFile
        }
        if (todo.isEmpty()) return
        synchronized(feathering) {
            val fresh = todo.filter { feathering.add(it.id) }
            if (fresh.isEmpty()) return
            Thread {
                var changed = false
                fresh.forEach { area ->
                    runCatching { buildFeathered(area); changed = true }
                    synchronized(feathering) { feathering.remove(area.id) }
                }
                if (changed) Handler(Looper.getMainLooper()).post { onReady() }
            }.start()
        }
    }

    private fun buildFeathered(area: ClearAreaInfo) {
        val areaDir = File(root, area.id)
        val outRoot = File(areaDir, "feathered")
        val sideKm = if (area.widthKm > 0) area.widthKm else area.radiusKm * 2
        val feather = featherKm(sideKm)
        val kmPerLon = 111.32 * cos(Math.toRadians(area.centerLat)).coerceAtLeast(0.2)
        val featherLon = feather / kmPerLon
        val featherLat = feather / 110.57
        areaDir.listFiles().orEmpty()
            .filter { it.isDirectory && it.name != "feathered" }
            .forEach { zoomDir ->
                val z = zoomDir.name.toIntOrNull() ?: return@forEach
                zoomDir.listFiles().orEmpty().filter { it.isDirectory }.forEach { xDir ->
                    val x = xDir.name.toIntOrNull() ?: return@forEach
                    xDir.listFiles().orEmpty()
                        .filter { it.name.endsWith(".jpg") }
                        .forEach { tileFile ->
                            val y = tileFile.name.removeSuffix(".jpg")
                                .toIntOrNull() ?: return@forEach
                            val out = File(outRoot, "$z/$x/${tileFile.name}")
                            if (out.isFile && out.length() > 100) return@forEach
                            out.parentFile?.mkdirs()
                            val n = 2.0.pow(z)
                            val tileWest = x / n * 360.0 - 180.0
                            val tileEast = (x + 1) / n * 360.0 - 180.0
                            fun latOf(yy: Double) = Math.toDegrees(
                                kotlin.math.atan(kotlin.math.sinh(PI * (1 - 2 * yy / n)))
                            )
                            val tileNorth = latOf(y.toDouble())
                            val tileSouth = latOf(y + 1.0)
                            val interior =
                                tileWest >= area.west + featherLon &&
                                tileEast <= area.east - featherLon &&
                                tileSouth >= area.south + featherLat &&
                                tileNorth <= area.north - featherLat
                            if (interior) {
                                runCatching { Os.link(tileFile.absolutePath, out.absolutePath) }
                                    .onFailure { tileFile.copyTo(out, overwrite = true) }
                            } else {
                                maskTile(
                                    tileFile, out, area, feather,
                                    tileWest, tileEast, tileSouth, tileNorth, kmPerLon
                                )
                            }
                        }
                }
            }
        File(outRoot, ".ready-$FEATHER_VERSION").writeText("ok")
    }

    private fun maskTile(
        src: File, out: File, area: ClearAreaInfo, featherKm: Double,
        tileWest: Double, tileEast: Double,
        tileSouth: Double, tileNorth: Double, kmPerLon: Double
    ) {
        val decoded = BitmapFactory.decodeFile(src.absolutePath) ?: run {
            src.copyTo(out, overwrite = true); return
        }
        val w = decoded.width; val h = decoded.height
        val pixels = IntArray(w * h)
        decoded.getPixels(pixels, 0, w, 0, 0, w, h)
        for (row in 0 until h) {
            val lat = tileNorth - (row + 0.5) / h * (tileNorth - tileSouth)
            val dLatKm = minOf(lat - area.south, area.north - lat) * 110.57
            for (col in 0 until w) {
                val lon = tileWest + (col + 0.5) / w * (tileEast - tileWest)
                val dLonKm = minOf(lon - area.west, area.east - lon) * kmPerLon
                val d = minOf(dLatKm, dLonKm)
                val t = (d / featherKm).coerceIn(0.0, 1.0)
                val alpha = (t * t * (3 - 2 * t) * 255).toInt()
                val i = row * w + col
                pixels[i] = Color.argb(
                    alpha, Color.red(pixels[i]),
                    Color.green(pixels[i]), Color.blue(pixels[i])
                )
            }
        }
        val masked = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        masked.setPixels(pixels, 0, w, 0, 0, w, h)
        val tmp = File(out.parentFile, out.name + ".tmp")
        tmp.outputStream().buffered().use { stream ->
            masked.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        if (out.exists()) out.delete()
        tmp.renameTo(out)
        decoded.recycle(); masked.recycle()
    }

    /**
     * Downloads the area on a background thread. Progress reports the real
     * tile count planned and the real bytes written so far; no size is
     * estimated before it is measured.
     */
    fun downloadBounds(
        west: Double, south: Double, east: Double, north: Double,
        cameraZoom: Double? = null,
        onProgress: (doneTiles: Int, totalTiles: Int, doneBytes: Long, bytesPerSecond: Long) -> Unit,
        onDone: (ClearAreaInfo) -> Unit,
        onError: (String) -> Unit
    ) {
        val centerLat = (south + north) / 2.0
        val centerLon = (west + east) / 2.0
        val widthKm = (east - west) * 111.32 *
            cos(Math.toRadians(centerLat)).coerceAtLeast(0.2)
        downloadInternal(
            centerLat, centerLon, widthKm / 2.0,
            planBounds(west, south, east, north),
            doubleArrayOf(west, south, east, north), widthKm,
            onProgress, onDone, onError, cameraZoom
        )
    }

    fun download(
        centerLat: Double,
        centerLon: Double,
        radiusKm: Double,
        onProgress: (doneTiles: Int, totalTiles: Int, doneBytes: Long, bytesPerSecond: Long) -> Unit,
        onDone: (ClearAreaInfo) -> Unit,
        onError: (String) -> Unit
    ) {
        downloadInternal(
            centerLat, centerLon, radiusKm,
            plan(centerLat, centerLon, radiusKm), null, radiusKm * 2.0,
            onProgress, onDone, onError
        )
    }

    private fun downloadInternal(
        centerLat: Double, centerLon: Double, radiusKm: Double,
        tiles: List<Tile>, areaBounds: DoubleArray?, widthKm: Double,
        onProgress: (doneTiles: Int, totalTiles: Int, doneBytes: Long, bytesPerSecond: Long) -> Unit,
        onDone: (ClearAreaInfo) -> Unit,
        onError: (String) -> Unit,
        cameraZoom: Double? = null
    ) {
        if (downloadRunning) {
            onError("تنزيل منطقة واضحة جارٍ بالفعل؛ انتظر اكتماله أو ألغه أولًا.")
            return
        }
        downloadCancelled = false
        completedAreaId = null
        downloadRunning = true
        downloadProgress = 0f
        downloadCenterLat = centerLat
        downloadCenterLon = centerLon
        downloadWest = areaBounds?.get(0)
        downloadSouth = areaBounds?.get(1)
        downloadEast = areaBounds?.get(2)
        downloadNorth = areaBounds?.get(3)
        downloadSideKm = widthKm
        downloadZoom = cameraZoom
        downloadStatus = "جارٍ تنزيل المربع المحدد: ${tiles.size} بلاطة..."
        // Resume a partial area with the same bounds instead of
        // restarting: tiles already on the phone are kept and only
        // the missing ones are fetched again. Determined before the
        // thread starts so downloadAreaId is known immediately.
        // A complete area from an older clarity plan is resumable
        // too: its tiles stay, only the missing wider/deeper centre
        // tiles are fetched, upgrading it in place.
        val resumableArea = list().firstOrNull { area ->
            (!area.complete || needsClarityUpgrade(area)) && areaBounds != null &&
                kotlin.math.abs(area.west - areaBounds[0]) < 1e-9 &&
                kotlin.math.abs(area.south - areaBounds[1]) < 1e-9 &&
                kotlin.math.abs(area.east - areaBounds[2]) < 1e-9 &&
                kotlin.math.abs(area.north - areaBounds[3]) < 1e-9
        }
        val downloadId = resumableArea?.id ?: "area-${System.currentTimeMillis()}"
        downloadAreaId = downloadId
        Thread {
            runCatching {
                require(tiles.size <= MAX_TILES) {
                    "المنطقة كبيرة: ${tiles.size} بلاطة، والحد $MAX_TILES. اختر نصف قطر أصغر."
                }
                val resumable = resumableArea
                val createdAt = resumable?.createdAt
                    ?: downloadId.removePrefix("area-").toLongOrNull()
                    ?: System.currentTimeMillis()
                val id = downloadId
                val dir = File(root, id)
                dir.mkdirs()
                // Default area name is the nearest named place from
                // the offline index; a user rename or an earlier
                // default survives resume and clarity upgrade.
                val areaPlaceName = resumable?.placeName?.takeIf { it.isNotBlank() }
                    ?: runCatching {
                        OfflinePlaceSearchDatabase(appContext)
                            .nearestPlaceName(centerLat, centerLon)
                    }.getOrNull().orEmpty()
                val areaCustomName = resumable?.customName.orEmpty()
                // Write meta.json at the START and refresh it during
                // the download, so the partial area is always saved
                // and listed and can resume even if the process dies
                // or the activity is recreated mid-download. Before
                // this, meta was written only at the end and a
                // stopped download vanished from settings entirely.
                fun writeMeta(
                    doneTiles: Long, doneBytes: Long, isComplete: Boolean,
                    missingCount: Long, metaMaxZoom: Int = MAX_ZOOM,
                    metaPlanVersion: Int = PLAN_VERSION
                ) {
                    runCatching {
                        File(dir, "meta.json").writeText(
                            JSONObject()
                                .put("name", "منطقة واضحة • مربع ${widthKm.toInt()} كم")
                                .put("centerLat", centerLat).put("centerLon", centerLon)
                                .put("radiusKm", radiusKm)
                                .put("minZoom", MIN_ZOOM).put("maxZoom", metaMaxZoom)
                                .put("tileCount", doneTiles).put("bytes", doneBytes)
                                .put("createdAt", createdAt).put("complete", isComplete)
                                .put("west", areaBounds?.get(0) ?: 0.0)
                                .put("south", areaBounds?.get(1) ?: 0.0)
                                .put("east", areaBounds?.get(2) ?: 0.0)
                                .put("north", areaBounds?.get(3) ?: 0.0)
                                .put("widthKm", widthKm)
                                .put("missingTiles", missingCount)
                                .put("planVersion", metaPlanVersion)
                                .put("placeName", areaPlaceName)
                                .put("customName", areaCustomName)
                                .put("attribution", ATTRIBUTION)
                                .toString(),
                            Charsets.UTF_8
                        )
                    }
                }
                // Upgrading a complete older area: keep it listed
                // complete on its old plan until the wider/deeper
                // tiles land, so cancelling never loses the area.
                val upgrading = resumable?.complete == true &&
                    needsClarityUpgrade(resumable)
                val keptMaxZoom = if (upgrading) resumable.maxZoom else MAX_ZOOM
                val keptPlanVersion = if (upgrading) {
                    resumable.planVersion
                } else PLAN_VERSION
                writeMeta(
                    resumable?.tileCount ?: 0, resumable?.bytes ?: 0,
                    upgrading, 0, keptMaxZoom, keptPlanVersion
                )
                val bytes = AtomicLong(0)
                val missing = AtomicInteger(0)
                val settled = AtomicInteger(0)
                tiles.mapTo(HashSet()) { File(dir, "${it.zoom}/${it.x}") }
                    .forEach { it.mkdirs() }
                val startedAt = System.currentTimeMillis()
                val lastProgressAt = AtomicLong(0)
                val lastMetaAt = AtomicLong(0)
                // Bytes already on the phone from a resumed area are not
                // download speed; measure only this session, over a
                // rolling window, so the shown speed is the real current
                // rate and not a cumulative average dragged down by the
                // start, retries or backoff pauses.
                val sessionStartBytes = AtomicLong(0)
                val speedSamples = java.util.ArrayDeque<Pair<Long, Long>>()
                fun reportProgress(force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    val last = lastProgressAt.get()
                    if (force || (now - last >= 250 &&
                            lastProgressAt.compareAndSet(last, now))
                    ) {
                        val elapsedMs = (now - startedAt).coerceAtLeast(1)
                        val sessionBytes = (bytes.get() - sessionStartBytes.get())
                            .coerceAtLeast(0)
                        val speedBps = synchronized(speedSamples) {
                            speedSamples.addLast(now to sessionBytes)
                            while (speedSamples.size > 2 &&
                                now - speedSamples.first().first > 5_000
                            ) speedSamples.removeFirst()
                            val first = speedSamples.first()
                            val windowMs = now - first.first
                            if (windowMs >= 1_000 && sessionBytes > first.second) {
                                (sessionBytes - first.second) * 1000 / windowMs
                            } else {
                                sessionBytes * 1000 / elapsedMs
                            }
                        }
                        downloadProgress = (settled.get().toFloat() / tiles.size)
                            .coerceIn(0f, 1f)
                        downloadStatus = "تم تنزيل ${settled.get()} من ${tiles.size} بلاطة • " +
                            "${bytes.get() / (1024 * 1024)} MB مقاسة فعليًا • " +
                            "السرعة المقاسة ${"%.1f".format(speedBps / 1048576.0)} MB/s"
                        val lastMeta = lastMetaAt.get()
                        if (now - lastMeta >= 5_000 &&
                            lastMetaAt.compareAndSet(lastMeta, now)
                        ) writeMeta(
                            settled.get().toLong(), bytes.get(), upgrading,
                            missing.get().toLong(), keptMaxZoom, keptPlanVersion
                        )
                        onProgress(
                            settled.get().coerceAtMost(tiles.size), tiles.size,
                            bytes.get(), speedBps
                        )
                    }
                }
                var pending = tiles.filter { tile ->
                    val file = File(dir, "${tile.zoom}/${tile.x}/${tile.y}.jpg")
                    if (isValidJpeg(file)) {
                        bytes.addAndGet(file.length()); settled.incrementAndGet(); false
                    } else true
                }
                sessionStartBytes.set(bytes.get())
                reportProgress(force = true)
                val gate = AdaptiveGate()
                for (pass in 0..5) {
                    if (pending.isEmpty() || cancelled) break
                    if (pass > 0) {
                        Thread.sleep(2_000L shl (pass - 1))
                        gate.capLimit(when (pass) { 1 -> 6; 2 -> 4; 3 -> 2; else -> 1 })
                    }
                    val failed = java.util.Collections.synchronizedList(mutableListOf<Tile>())
                    val pool = Executors.newFixedThreadPool(PARALLEL_TILES)
                    val futures = pending.map { tile ->
                        pool.submit {
                            if (cancelled) { failed.add(tile); return@submit }
                            // Shared 429/503 pause is waited out BEFORE
                            // taking a concurrency slot, so sleeping
                            // workers never stall the whole download.
                            while (!cancelled) {
                                val waitMs = serverBackoffUntil.get() -
                                    System.currentTimeMillis()
                                if (waitMs <= 0) break
                                Thread.sleep(minOf(waitMs, 500L))
                            }
                            if (cancelled) { failed.add(tile); return@submit }
                            gate.acquire { cancelled }
                            val file = File(dir, "${tile.zoom}/${tile.x}/${tile.y}.jpg")
                            try {
                                val fetched = fetchTile(tile, file)
                                when {
                                    fetched > 0 -> {
                                        gate.onSuccess()
                                        bytes.addAndGet(fetched)
                                        settled.incrementAndGet()
                                    }
                                    fetched == 0L -> {
                                        // Server has no such tile: count it
                                        // honestly, never retry, never fail.
                                        missing.incrementAndGet()
                                        settled.incrementAndGet()
                                    }
                                    fetched == RATE_LIMITED -> {
                                        gate.onRateLimited()
                                        failed.add(tile)
                                    }
                                    else -> {
                                        gate.onError()
                                        failed.add(tile)
                                    }
                                }
                            } finally { gate.release() }
                            reportProgress()
                        }
                    }
                    futures.forEach { it.get() }
                    pool.shutdown()
                    pending = failed
                }
                val failures = AtomicInteger(if (cancelled) 0 else pending.size)
                reportProgress(force = true)
                val complete = failures.get() == 0 && !cancelled
                val info = ClearAreaInfo(
                    id = id,
                    name = "منطقة واضحة • مربع ${widthKm.toInt()} كم",
                    centerLat = centerLat, centerLon = centerLon,
                    radiusKm = radiusKm,
                    minZoom = MIN_ZOOM, maxZoom = MAX_ZOOM,
                    tileCount = (tiles.size - missing.get() - failures.get()).toLong(),
                    bytes = bytes.get(),
                    createdAt = createdAt,
                    complete = complete,
                    west = areaBounds?.get(0) ?: 0.0, south = areaBounds?.get(1) ?: 0.0,
                    east = areaBounds?.get(2) ?: 0.0, north = areaBounds?.get(3) ?: 0.0,
                    widthKm = widthKm,
                    missingTiles = missing.get().toLong(),
                    planVersion = PLAN_VERSION,
                    placeName = areaPlaceName,
                    customName = areaCustomName
                )
                writeMeta(
                    info.tileCount, info.bytes, complete || upgrading,
                    info.missingTiles, if (complete) MAX_ZOOM else keptMaxZoom,
                    if (complete) PLAN_VERSION else keptPlanVersion
                )
                if (cancelled) {
                    throw IllegalStateException("أُلغي التنزيل؛ المنطقة الجزئية محفوظة، واضغط التنزيل من جديد لاستئناف الناقص فقط.")
                }
                if (!complete) {
                    throw IllegalStateException(
                        "تعذر تنزيل ${failures.get()} بلاطة من ${tiles.size} بعد إعادة المحاولة" +
                            (if (missing.get() > 0) "، و${missing.get()} بلاطة غير موجودة عند المصدر" else "") +
                            "؛ المنطقة الجزئية محفوظة، واضغط التنزيل من جديد لاستئناف الناقص فقط."
                    )
                }
                info
            }.fold(
                onSuccess = { area ->
                    downloadRunning = false
                    completedAreaId = area.id
                    downloadAreaId = null
                    downloadProgress = 1f
                    downloadStatus = "اكتمل المربع الواضح وفُعّل • ${area.tileCount} بلاطة"
                    onDone(area)
                },
                onFailure = { error ->
                    downloadRunning = false
                    downloadAreaId = null
                    downloadStatus = "تعذر إكمال المنطقة الواضحة: " +
                        (error.message ?: "تعذر تنزيل المنطقة الواضحة")
                    onError(error.message ?: "تعذر تنزيل المنطقة الواضحة")
                }
            )
        }.start()
    }

    private fun isValidJpeg(file: File): Boolean {
        if (!file.isFile || file.length() < 100) return false
        return runCatching {
            file.inputStream().use { input ->
                input.read() == 0xFF && input.read() == 0xD8
            }
        }.getOrDefault(false)
    }

    // fetchTile result: >0 bytes written, 0 missing at source,
    // -1 failed (retry in a later pass), RATE_LIMITED after 429/503.

    /**
     * Adaptive concurrency: starts at 16, grows by 2 toward 32 while
     * tiles succeed. A single sporadic error must not collapse it (that
     * kept the old gate at 2-4 and the download near 0.4 MB/s on fast
     * Wi-Fi); only repeated consecutive errors shrink it, by a quarter,
     * floor 8. A 429/503 caps it at 8 until successes grow it again.
     */
    private class AdaptiveGate {
        private val lock = Object()
        private var active = 0
        @Volatile private var limit = 12
        private val successStreak = AtomicInteger(0)
        private val errorStreak = AtomicInteger(0)
        fun capLimit(cap: Int) { synchronized(lock) { limit = minOf(limit, cap); lock.notifyAll() } }
        fun acquire(cancelled: () -> Boolean) {
            synchronized(lock) {
                while (active >= limit && !cancelled()) lock.wait(200)
                active++
            }
        }
        fun release() { synchronized(lock) { active--; lock.notifyAll() } }
        fun onSuccess() {
            errorStreak.set(0)
            if (successStreak.incrementAndGet() >= 32) {
                successStreak.set(0)
                synchronized(lock) {
                    if (limit < PARALLEL_TILES) limit = minOf(PARALLEL_TILES, limit + 2)
                    lock.notifyAll()
                }
            }
        }
        fun onError() {
            successStreak.set(0)
            if (errorStreak.incrementAndGet() >= 4) {
                errorStreak.set(0)
                synchronized(lock) {
                    limit = maxOf(6, limit * 3 / 4)
                    lock.notifyAll()
                }
            }
        }
        fun onRateLimited() {
            successStreak.set(0)
            synchronized(lock) { limit = minOf(limit, 8); lock.notifyAll() }
        }
    }

    // Shared pause after a 429/503: every worker waits it out together
    // instead of each retrying into the limit on its own.
    private val serverBackoffUntil = AtomicLong(0)

    private fun fetchTile(tile: Tile, file: File): Long {
        if (cancelled) return -1L
        // One attempt only: the outer passes retry failed tiles with
        // gentler concurrency, so an inner retry loop here only doubled
        // the attempts and slept after the last one for nothing.
        return runCatching {
            val request = Request.Builder()
                .url("$TILE_URL/${tile.zoom}/${tile.y}/${tile.x}")
                .header("User-Agent",
                    "OfflineRoadTracker (Android; com.samshua.offlineroadtracker)")
                .build()
            tileClient.newCall(request).execute().use { response ->
                when {
                    response.code == 429 || response.code == 503 -> {
                        val retryAfterSec = response.header("Retry-After")
                            ?.toLongOrNull()?.coerceIn(1, 30) ?: 2L
                        serverBackoffUntil.accumulateAndGet(
                            System.currentTimeMillis() + retryAfterSec * 1000
                        ) { a, b -> maxOf(a, b) }
                        RATE_LIMITED
                    }
                    response.code == 404 -> 0L
                    !response.isSuccessful -> -1L
                    else -> {
                        val body = response.body ?: return@use -1L
                        val tmp = File(file.parentFile, file.name + ".tmp")
                        var written = 0L
                        var first = -1
                        var second = -1
                        body.byteStream().buffered(64 * 1024).use { input ->
                            BufferedOutputStream(FileOutputStream(tmp), 64 * 1024)
                                .use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        if (first < 0 && count > 0) {
                                            first = buffer[0].toInt() and 0xFF
                                        }
                                        if (second < 0 && count > 1) {
                                            second = buffer[1].toInt() and 0xFF
                                        }
                                        output.write(buffer, 0, count)
                                        written += count
                                    }
                                }
                        }
                        if (first != 0xFF || second != 0xD8 || written < 100) {
                            tmp.delete(); -1L
                        } else {
                            if (file.exists()) file.delete()
                            if (tmp.renameTo(file)) written else -1L
                        }
                    }
                }
            }
        }.getOrDefault(-1L)
    }
}
