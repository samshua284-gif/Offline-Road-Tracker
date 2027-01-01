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
    val customName: String = "",
    val plannedTiles: Long = 0,
    val storagePath: String = ""
) {
    /** User name first, then nearest named place, then generic. */
    val displayName: String
        get() = customName.ifBlank { placeName.ifBlank { name } }
}

internal class ClearAreaImageryManager(context: Context) {
    private val appContext = context.applicationContext
    private val cancelled: Boolean get() = downloadCancelled
    fun cancelDownload() { downloadCancelled = true }
    // New downloads live in app-specific external storage and the
    // manifest asks Android to keep app data on uninstall
    // (hasFragileUserData), so downloaded tiles survive a
    // delete/reinstall when the user chooses to keep the data.
    // The legacy internal folder is still discovered and resumed.
    private val legacyRoot =
        File(context.applicationContext.filesDir, "clear-areas")
    private val root = context.applicationContext
        .getExternalFilesDir(null)?.let { File(it, "clear-areas") }
        ?: legacyRoot
    private val roots = listOf(root, legacyRoot)
        .distinctBy { it.absolutePath }

    fun storageRoot(): File = root

    // Meta is the index for ~968k whole-Oman tiles. A plain
    // writeText truncates first: process death or a concurrent
    // list() read then saw empty/corrupt JSON and the downloaded
    // map vanished from Settings (Hilal 2027-01-01). Write to a
    // temp file, keep the previous good copy as .bak, rename.
    private fun writeMetaAtomic(dir: File, meta: JSONObject) {
        runCatching {
            val target = File(dir, "meta.json")
            val tmp = File(dir, "meta.json.tmp")
            tmp.writeText(meta.toString(), Charsets.UTF_8)
            if (target.isFile) {
                runCatching { target.copyTo(File(dir, "meta.json.bak"), overwrite = true) }
            }
            if (!tmp.renameTo(target)) {
                target.writeText(meta.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun readMeta(dir: File): JSONObject? {
        for (name in listOf("meta.json", "meta.json.bak")) {
            val f = File(dir, name)
            if (f.isFile) runCatching {
                return JSONObject(f.readText(Charsets.UTF_8))
            }
        }
        // Index lost but tiles remain: whole-Oman folder is
        // recognisable by id alone; synthesise its index so the
        // download is listed and resumed, never re-downloaded.
        if (dir.name == WHOLE_OMAN_ID) {
            val b = WHOLE_OMAN_BOUNDS
            return JSONObject()
                .put("name", WHOLE_OMAN_NAME)
                .put("centerLat", (b[1] + b[3]) / 2.0)
                .put("centerLon", (b[0] + b[2]) / 2.0)
                .put("radiusKm", 450.0)
                .put("minZoom", MIN_ZOOM).put("maxZoom", WHOLE_OMAN_MAX_ZOOM)
                .put("tileCount", 0).put("bytes", 0)
                .put("createdAt", dir.lastModified())
                .put("complete", false)
                .put("west", b[0]).put("south", b[1])
                .put("east", b[2]).put("north", b[3])
                .put("widthKm", 900.0).put("missingTiles", 0)
                .put("planVersion", WHOLE_OMAN_PLAN_VERSION)
                .put("placeName", WHOLE_OMAN_NAME).put("customName", "")
                .put("attribution", ATTRIBUTION)
        }
        return null
    }

    companion object {
        const val MIN_ZOOM = 10
        const val MAX_ZOOM = 18
        // Plan 2 widens the deep centre (zoom 17 to about 20 km and
        // zoom 18 to about 10 km for boxes up to 120 km). Older
        // complete areas upgrade in place, fetching missing only.
        const val PLAN_VERSION = 2
        const val MAX_TILES = 25_000
        const val MAX_SIDE_KM = 500.0
        // Optional whole-Oman backup (Hilal 2027-01-01): square
        // selection stays the default; this is never forced. Every
        // tile of the Oman bounding box to zoom 15 (about 4 m),
        // drawn in satellite and hybrid alike. Zoom 18 for the
        // whole country would be tens of millions of tiles, so
        // the honest backup depth is 15 and the UI says so.
        const val WHOLE_OMAN_ID = "oman-whole-clear"
        const val WHOLE_OMAN_PLAN_VERSION = 3
        const val WHOLE_OMAN_MAX_ZOOM = 15
        val WHOLE_OMAN_BOUNDS = doubleArrayOf(51.8, 16.6, 60.0, 26.5)
        const val WHOLE_OMAN_NAME = "عُمان كاملة واضحة (احتياط)"
        const val ATTRIBUTION =
            "Esri, Maxar, Earthstar Geographics, and the GIS User Community"
        // True per-pixel alpha feather baked into boundary tiles,
        // per zoom band (version 4: cloud pixels in downloaded
        // clear-area tiles are also made transparent, so the
        // cloud-free Oman base shows through where the downloaded
        // imagery itself carries cloud - Hilal 2026-12-29).
        // Version 2 feathered only the
        // outer square, but every deeper band covers a smaller
        // central rectangle, so its hard edge printed on Hilal's
        // phone as a pale rectangle inside the map. Each band now
        // has its own tile tree feathered at that band's own
        // bounds. Feather width: 25% of the band width, at least
        // 1 km, at most 5 km, so no edge can read as a rectangle
        // at any zoom while the centre keeps full clarity.
        const val FEATHER_VERSION = 8
        fun featherKm(sideKm: Double): Double =
            (sideKm * 0.08).coerceIn(0.25, 1.5)
        private val feathering = mutableSetOf<String>()
        // One merge at a time: list() is polled from several places.
        private val mergeLock = Any()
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
        if (isWholeOman(area)) return false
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

    fun isWholeOmanBounds(west: Double, south: Double, east: Double, north: Double): Boolean {
        val b = WHOLE_OMAN_BOUNDS
        return kotlin.math.abs(west - b[0]) < 0.001 &&
            kotlin.math.abs(south - b[1]) < 0.001 &&
            kotlin.math.abs(east - b[2]) < 0.001 &&
            kotlin.math.abs(north - b[3]) < 0.001
    }

    fun isWholeOman(area: ClearAreaInfo): Boolean =
        area.id == WHOLE_OMAN_ID || area.planVersion == WHOLE_OMAN_PLAN_VERSION ||
            isWholeOmanBounds(area.west, area.south, area.east, area.north)

    /** Every Oman bounding-box tile, MIN_ZOOM..15, no gradient. */
    private fun planWholeOman(): List<Tile> {
        val b = WHOLE_OMAN_BOUNDS
        val tiles = ArrayList<Tile>(plannedWholeOmanTileCount())
        for (zoom in MIN_ZOOM..WHOLE_OMAN_MAX_ZOOM) {
            val x0 = tileX(b[0], zoom); val x1 = tileX(b[2], zoom)
            val y0 = tileY(b[3], zoom); val y1 = tileY(b[1], zoom)
            for (x in x0..x1) for (y in y0..y1) tiles.add(Tile(zoom, x, y))
        }
        return tiles
    }

    /** Labelled estimate only; real size measured in download. */
    fun estimatedWholeOmanBytes(): LongRange {
        val tiles = plannedWholeOmanTileCount().toLong()
        return tiles * 8_000L..tiles * 20_000L
    }

    fun plannedWholeOmanTileCount(): Int {
        val b = WHOLE_OMAN_BOUNDS
        var total = 0
        for (zoom in MIN_ZOOM..WHOLE_OMAN_MAX_ZOOM) {
            total += (tileX(b[2], zoom) - tileX(b[0], zoom) + 1) *
                (tileY(b[1], zoom) - tileY(b[3], zoom) + 1)
        }
        return total
    }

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

    /** Real tiles on disk: numeric zoom/x/y.jpg, never feathered copies. */
    private fun actualTiles(dir: File): Pair<Long, Long> {
        var count = 0L
        var bytes = 0L
        dir.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.toIntOrNull()?.let { z -> z in MIN_ZOOM..MAX_ZOOM } == true }
            .forEach { zoomDir ->
                zoomDir.listFiles().orEmpty().filter { it.isDirectory }
                    .forEach { xDir ->
                        xDir.listFiles().orEmpty()
                            .filter { it.isFile && it.name.endsWith(".jpg") && it.length() >= 100 }
                            .forEach { count++; bytes += it.length() }
                    }
            }
        return count to bytes
    }


    /** Geographic bounds of an area, deriving them for old records. */
    fun boundsOf(area: ClearAreaInfo): DoubleArray =
        if (area.east > area.west && area.north > area.south) {
            doubleArrayOf(area.west, area.south, area.east, area.north)
        } else bounds(area.centerLat, area.centerLon, area.radiusKm)

    /**
     * Overlap of two boxes as a share of the smaller box. The same
     * place downloaded again at a slightly different size (Hilal:
     * one complete area and one empty smaller copy of it) scores
     * near 1, while neighbouring areas that merely touch score low.
     */
    fun overlapShare(a: DoubleArray, b: DoubleArray): Double {
        val w = minOf(a[2], b[2]) - maxOf(a[0], b[0])
        val h = minOf(a[3], b[3]) - maxOf(a[1], b[1])
        if (w <= 0.0 || h <= 0.0) return 0.0
        val smaller = minOf((a[2] - a[0]) * (a[3] - a[1]),
            (b[2] - b[0]) * (b[3] - b[1]))
        return if (smaller > 0.0) (w * h) / smaller else 0.0
    }

    fun sameOrOverlapping(a: DoubleArray, b: DoubleArray): Boolean =
        overlapShare(a, b) >= 0.8

    private fun unionBounds(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        minOf(a[0], b[0]), minOf(a[1], b[1]),
        maxOf(a[2], b[2]), maxOf(a[3], b[3])
    )

    /**
     * Collapse same/overlapping areas into one entry (Hilal
     * 2026-12-31: selection downloads repeat and split in two).
     * The keeper is the complete copy with the most real tiles;
     * every tile of the duplicate moves into it before its folder
     * is removed, so no downloaded tile is lost. An empty
     * incomplete copy of a complete area simply disappears.
     * The area currently downloading is never touched.
     */
    private fun mergeOverlappingDuplicates(
        areas: List<ClearAreaInfo>
    ): Boolean {
        var mergedAny = false
        val remaining = areas.toMutableList()
        var i = 0
        while (i < remaining.size) {
            var j = i + 1
            while (j < remaining.size) {
                val a = remaining[i]
                val b = remaining[j]
                val busy = isWholeOman(a) || isWholeOman(b) ||
                    (downloadRunning &&
                    (a.id == downloadAreaId || b.id == downloadAreaId)) ||
                    a.id in feathering || b.id in feathering
                if (busy || !sameOrOverlapping(boundsOf(a), boundsOf(b))) {
                    j++
                    continue
                }
                val keeper = listOf(a, b).maxWithOrNull(
                    compareBy<ClearAreaInfo> { it.complete }
                        .thenBy { it.tileCount }
                        .thenBy { (it.east - it.west) * (it.north - it.south) }
                )!!
                val duplicate = if (keeper === a) b else a
                if (mergeInto(keeper, duplicate)) {
                    mergedAny = true
                    remaining.remove(duplicate)
                    // Keeper bounds grew to the union; restart its
                    // comparisons against the rest.
                    remaining[remaining.indexOf(keeper)] = keeper.copy(
                        west = minOf(a.west, b.west),
                        south = minOf(a.south, b.south),
                        east = maxOf(a.east, b.east),
                        north = maxOf(a.north, b.north)
                    )
                    j = i + 1
                } else {
                    j++
                }
            }
            i++
        }
        return mergedAny
    }

    private fun mergeInto(keeper: ClearAreaInfo, duplicate: ClearAreaInfo): Boolean {
        val keeperDir = keeper.storagePath.takeIf { it.isNotBlank() }
            ?.let { File(it) } ?: File(root, keeper.id)
        val duplicateDirs = areaDirs(duplicate.id)
        if (!keeperDir.isDirectory || duplicateDirs.isEmpty()) return false
        return runCatching {
            // Move every real tile the keeper does not already have.
            for (dupDir in duplicateDirs) {
                dupDir.listFiles().orEmpty()
                    .filter { it.isDirectory &&
                        it.name.toIntOrNull()?.let { z -> z in MIN_ZOOM..MAX_ZOOM } == true }
                    .forEach { zoomDir ->
                        zoomDir.listFiles().orEmpty()
                            .filter { it.isDirectory }
                            .forEach { xDir ->
                                val targetDir = File(
                                    keeperDir, "${zoomDir.name}/${xDir.name}"
                                )
                                xDir.listFiles().orEmpty()
                                    .filter { it.isFile && it.name.endsWith(".jpg") }
                                    .forEach { tile ->
                                        val target = File(targetDir, tile.name)
                                        if (!target.isFile) {
                                            targetDir.mkdirs()
                                            if (!tile.renameTo(target)) {
                                                tile.copyTo(target)
                                                tile.delete()
                                            }
                                        }
                                    }
                            }
                    }
            }
            val union = unionBounds(boundsOf(keeper), boundsOf(duplicate))
            val (actualCount, actualBytes) = actualTiles(keeperDir)
            val planned = plannedTileCountBounds(
                union[0], union[1], union[2], union[3]
            ).toLong()
            val meta = readMeta(keeperDir) ?: JSONObject()
            val centerLat = (union[1] + union[3]) / 2.0
            val widthKm = (union[2] - union[0]) * 111.32 *
                cos(Math.toRadians(centerLat)).coerceAtLeast(0.2)
            meta.put("west", union[0]).put("south", union[1])
                .put("east", union[2]).put("north", union[3])
                .put("centerLat", centerLat)
                .put("centerLon", (union[0] + union[2]) / 2.0)
                .put("radiusKm", widthKm / 2.0)
                .put("widthKm", widthKm)
                .put("tileCount", actualCount)
                .put("bytes", actualBytes)
                .put("complete", actualCount > 0 && actualCount >= planned)
                .put("missingTiles", (planned - actualCount).coerceAtLeast(0L))
            if (meta.optString("customName").isBlank()) {
                meta.put("customName", duplicate.customName)
            }
            if (meta.optString("placeName").isBlank()) {
                meta.put("placeName", duplicate.placeName)
            }
            writeMetaAtomic(keeperDir, meta)
            // Feathered trees were built for the old bounds; drop
            // them so they rebuild for the merged area. Original
            // tiles above are untouched.
            keeperDir.listFiles().orEmpty()
                .filter { it.isDirectory && it.name.startsWith("feathered") }
                .forEach { it.deleteRecursively() }
            duplicateDirs.forEach { it.deleteRecursively() }
            true
        }.getOrDefault(false)
    }

    fun list(): List<ClearAreaInfo> {
        val found = mutableListOf<ClearAreaInfo>()
        for (base in roots) {
            if (!base.isDirectory) continue
            base.listFiles().orEmpty().filter { it.isDirectory }.forEach { dir ->
                runCatching {
                    val meta = readMeta(dir) ?: return@forEach
                    val west = meta.optDouble("west"); val south = meta.optDouble("south")
                    val east = meta.optDouble("east"); val north = meta.optDouble("north")
                    val planned = runCatching {
                        if (meta.optInt("planVersion", 0) ==
                            WHOLE_OMAN_PLAN_VERSION ||
                            isWholeOmanBounds(west, south, east, north)
                        ) {
                            plannedWholeOmanTileCount().toLong()
                        } else if (east > west && north > south) {
                            plannedTileCountBounds(west, south, east, north).toLong()
                        } else {
                            plannedTileCount(
                                meta.getDouble("centerLat"), meta.getDouble("centerLon"),
                                meta.getDouble("radiusKm")
                            ).toLong()
                        }
                    }.getOrDefault(0L)
                    // Whole-Oman backup is indexed by its download
                    // metadata: scanning its ~968k tiles on every
                    // satellite/hybrid open froze the app (ANR,
                    // blank satellite, Hilal 2027-01-01). Small
                    // areas keep truth-from-disk counts.
                    val wholeOman = dir.name == WHOLE_OMAN_ID ||
                        meta.optInt("planVersion", 0) ==
                        WHOLE_OMAN_PLAN_VERSION ||
                        isWholeOmanBounds(west, south, east, north)
                    var metaTiles = meta.optLong("tileCount")
                    var metaBytes = meta.optLong("bytes")
                    // Index lost/stale (tileCount or bytes zero)
                    // but tiles on disk: recover the true count
                    // once, off the main thread, and rewrite the
                    // index so later opens stay indexed and fast.
                    if (wholeOman && (metaTiles <= 0L || metaBytes <= 0L) &&
                        Looper.myLooper() != Looper.getMainLooper() &&
                        !downloadRunning
                    ) {
                        val (counted, countedBytes) = actualTiles(dir)
                        if (counted > 0) {
                            metaTiles = counted; metaBytes = countedBytes
                            meta.put("tileCount", counted)
                                .put("bytes", countedBytes)
                                .put("complete", counted >= planned)
                                .put("missingTiles",
                                    (planned - counted).coerceAtLeast(0L))
                            writeMetaAtomic(dir, meta)
                        }
                    }
                    val (actualCount, actualBytes) = if (wholeOman) {
                        metaTiles to metaBytes
                    } else actualTiles(dir)
                    val verifiedComplete = meta.optBoolean("complete") &&
                        actualCount > 0 && metaTiles > 0 && actualCount >= metaTiles
                    found.add(
                        ClearAreaInfo(
                            id = dir.name,
                            name = meta.optString("name"),
                            centerLat = meta.getDouble("centerLat"),
                            centerLon = meta.getDouble("centerLon"),
                            radiusKm = meta.getDouble("radiusKm"),
                            minZoom = meta.optInt("minZoom", MIN_ZOOM),
                            maxZoom = meta.optInt("maxZoom", MAX_ZOOM),
                            tileCount = actualCount,
                            bytes = actualBytes,
                            createdAt = meta.optLong("createdAt"),
                            complete = verifiedComplete,
                            west = west, south = south, east = east, north = north,
                            widthKm = meta.optDouble("widthKm"),
                            missingTiles = if (verifiedComplete) {
                                meta.optLong("missingTiles")
                            } else {
                                (planned - actualCount).coerceAtLeast(0L)
                            },
                            planVersion = meta.optInt("planVersion", 0),
                            placeName = meta.optString("placeName"),
                            customName = meta.optString("customName"),
                            plannedTiles = planned,
                            storagePath = dir.absolutePath
                        )
                    )
                }
            }
        }
        // Same id in both roots: keep the copy with more real tiles.
        val deduped = found.groupBy { it.id }.values
            .map { copies -> copies.maxByOrNull { it.tileCount }!! }
            .sortedByDescending { it.createdAt }
        // Same/overlapping areas split in two (a second download or
        // a restore at a different size) collapse into one entry,
        // tiles preserved; then rescan so counts are the truth.
        val merged = synchronized(mergeLock) {
            mergeOverlappingDuplicates(deduped)
        }
        return if (merged) list() else deduped
    }

    fun find(id: String?): ClearAreaInfo? =
        id?.let { wanted -> list().firstOrNull { it.id == wanted && it.complete } }

    /** Every area with real downloaded tiles: always drawn, never
     * toggled. A partial area still replaces the base wherever its
     * tiles landed; requiring perfect completion left downloaded
     * tiles invisible and the old base unchanged (Hilal field
     * screenshot 2027-01-01). */
    fun completeAreas(): List<ClearAreaInfo> = list().filter {
        it.tileCount > 0 && it.east > it.west && it.north > it.south
    }

    private fun areaDirs(id: String): List<File> {
        if (!id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) return emptyList()
        return roots.mapNotNull { base ->
            val dir = File(base, id).canonicalFile
            if (dir.path.startsWith(base.canonicalPath + File.separator) &&
                dir.isDirectory
            ) dir else null
        }
    }

    private fun updateMetaName(id: String, key: String, value: String): Boolean {
        var updated = false
        for (dir in areaDirs(id)) {
            runCatching {
                val meta = readMeta(dir) ?: return@runCatching
                meta.put(key, value.trim().take(80))
                writeMetaAtomic(dir, meta)
                updated = true
            }
        }
        return updated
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
        val dirs = areaDirs(id)
        if (dirs.isEmpty()) return false
        return dirs.all { it.deleteRecursively() }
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
    // Geographic bounds one zoom band really covers.
    fun bandBounds(area: ClearAreaInfo, bandZoom: Int): DoubleArray {
        val raw = if (area.east > area.west && area.north > area.south) {
            doubleArrayOf(area.west, area.south, area.east, area.north)
        } else bounds(area.centerLat, area.centerLon, area.radiusKm)
        if (isWholeOman(area)) return raw
        val widthKm = if (area.widthKm > 0) area.widthKm else area.radiusKm * 2.0
        val fraction = if (widthKm > 0) {
            (deepWidthKm(widthKm, bandZoom) / widthKm).coerceIn(0.0, 1.0)
        } else 1.0
        val centerLon = (raw[0] + raw[2]) / 2.0
        val centerLat = (raw[1] + raw[3]) / 2.0
        val halfLon = (raw[2] - raw[0]) / 2.0 * fraction
        val halfLat = (raw[3] - raw[1]) / 2.0 * fraction
        return doubleArrayOf(
            centerLon - halfLon, centerLat - halfLat,
            centerLon + halfLon, centerLat + halfLat
        )
    }

    /**
     * Tile tree for one band: the migrated per-band feathered
     * tree once ready; until then the previous feathered tree
     * (never a fall back to opaque originals while migrating an
     * existing area), and only a brand-new area with no feather
     * yet draws its originals until the background build lands.
     */
    private fun featherDir(area: ClearAreaInfo, bandZoom: Int): File {
        if (isWholeOman(area)) {
            return area.storagePath.takeIf { it.isNotBlank() }
                ?.let { File(it) } ?: File(root, area.id)
        }
        val areaDir = area.storagePath.takeIf { it.isNotBlank() }
            ?.let { File(it) } ?: File(root, area.id)
        val current = File(areaDir, "feathered-v$FEATHER_VERSION")
        if (File(current, ".ready-$FEATHER_VERSION").isFile) {
            return File(current, "band$bandZoom")
        }
        // While the cloud-masked tree builds, keep drawing the
        // newest previous per-band tree instead of opaque
        // originals (v5 ignored the v4 tree, so existing areas
        // drew cloudy originals throughout migration).
        for (v in FEATHER_VERSION - 1 downTo 3) {
            val previous = File(areaDir, "feathered-v$v")
            if (File(previous, ".ready-$v").isFile) {
                return File(previous, "band$bandZoom")
            }
        }
        val old = File(areaDir, "feathered")
        val oldReady = old.listFiles().orEmpty()
            .any { it.name.startsWith(".ready-") }
        return if (oldReady) old else areaDir
    }

    fun sourceJson(
        area: ClearAreaInfo, bandZoom: Int = area.maxZoom,
        sharp: Boolean = false
    ): JSONObject {
        val dir = featherDir(area, bandZoom)
        val rawBounds = bandBounds(area, bandZoom)
        val wholeOman = isWholeOman(area)
        val tileDegrees = 360.0 / 2.0.pow(bandZoom)
        // Whole-Oman tiles exist for the exact bounds at every
        // zoom 10..15. Expanding bounds by a tile made MapLibre
        // request undownloaded edge tiles and fall back to a
        // blurry parent; exact bounds keep native requests only.
        val b = if (wholeOman) rawBounds else doubleArrayOf(
            rawBounds[0] - tileDegrees, rawBounds[1] - tileDegrees,
            rawBounds[2] + tileDegrees, rawBounds[3] + tileDegrees
        )
        return JSONObject()
            .put("type", "raster")
            .put(
                "tiles",
                JSONArray().put(
                    "file://" + dir.absolutePath + "/{z}/{x}/{y}.jpg"
                )
            )
            // Light underlay bands, one sharp band (1.141.0
            // field report: after 1.137.0 declared every band
            // 256, every zoom level went blurry). Seven stacked
            // 256 bands each request four times the tiles of a
            // 512 band, so the tile cache thrashes and MapLibre
            // falls back to upscaled parent tiles at every
            // level. The proven pre-1.137.0 stack is restored:
            // underlay bands declare 512 (light, one zoom
            // shallower) and the deepest band 256. On top of
            // that, exactly one sharp 256 copy of the band
            // matching the camera zoom is drawn in its own
            // one-zoom window (see layersJson), so the centre
            // draws native tiles at every intermediate zoom
            // without seven sharp bands competing for cache.
            .put("tileSize", if (sharp || bandZoom >= area.maxZoom) 256 else 512)
            // Whole-Oman band source declares only its native
            // zoom, so MapLibre can never satisfy zoom 15 with
            // an upscaled zoom-14 parent (Hilal: nothing clear).
            .put("minzoom", if (wholeOman) bandZoom else area.minZoom)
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
     * after it stay above. Colour tracks the base grade with
     * only a small sensor correction (see layerJson).
     */
    fun sourcesJson(area: ClearAreaInfo): JSONObject {
        val sources = JSONObject()
        if (isWholeOman(area)) {
            // Native sharp band per downloaded zoom. Windows in
            // layersJson are disjoint, so only one band requests
            // viewport tiles at a time: no stacked cache thrash,
            // no ANR scan, and no parent-tile upscale blur.
            for (band in MIN_ZOOM..WHOLE_OMAN_MAX_ZOOM) {
                sources.put(
                    featherSourceId(area.id, band),
                    sourceJson(area, band, sharp = true)
                )
            }
            return sources
        }
        bandZooms(area).forEach { band ->
            sources.put(featherSourceId(area.id, band), sourceJson(area, band))
            if (band < area.maxZoom) {
                sources.put(
                    featherSourceId(area.id, band) + "-sharp",
                    sourceJson(area, band, sharp = true)
                )
            }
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

    fun layersJson(layerType: String?, area: ClearAreaInfo): List<JSONObject> {
        val opacity = 1.0
        if (isWholeOman(area)) {
            // Exactly one native band per camera zoom: band b
            // only in [b, b+1), deepest 15 onward. Full opacity,
            // no 12.5 gate; labels are inserted above these.
            return (MIN_ZOOM..WHOLE_OMAN_MAX_ZOOM).map { band ->
                layerJson(
                    opacity = opacity,
                    layerType = layerType,
                    id = featherLayerId(area.id, band),
                    source = featherSourceId(area.id, band),
                    bandZoom = band,
                    minZoom = band.toDouble(),
                    maxZoom = if (band < WHOLE_OMAN_MAX_ZOOM) {
                        (band + 1).toDouble()
                    } else 24.0,
                    wholeOman = true
                )
            }
        }
        val light = bandZooms(area).map { band ->
            layerJson(
                opacity = opacity,
                layerType = layerType,
                id = featherLayerId(area.id, band),
                source = featherSourceId(area.id, band),
                bandZoom = band
            )
        }
        // One sharp band at a time: band b drawn at tileSize
        // 256 only while the camera zoom is in [b, b+1), where
        // MapLibre requests its native zoom-b tiles. The old
        // [b-1, b) window was off by one whole level: at camera
        // zoom 17 the sharp zoom-17 band had already vanished,
        // leaving the 512 underlay requesting zoom-16 tiles and
        // the downloaded square blurry at deep zoom (Hilal
        // 2027-01-01). Windows never overlap, so a single sharp
        // band competes for the tile cache; outside its bounds
        // the light stack underneath keeps the wider gradient
        // coverage, honestly less deep. The deepest band is
        // already the sharp 256 layer above.
        val sharp = bandZooms(area).filter { it < area.maxZoom }.map { band ->
            layerJson(
                opacity = opacity,
                layerType = layerType,
                id = featherLayerId(area.id, band) + "-sharp",
                source = featherSourceId(area.id, band) + "-sharp",
                bandZoom = band,
                minZoom = band.toDouble(),
                maxZoom = (band + 1).toDouble()
            )
        }
        return light + sharp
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
        bandZoom: Int = MAX_ZOOM,
        minZoom: Double? = null,
        maxZoom: Double? = null,
        wholeOman: Boolean = false
    ): JSONObject {
        // Colour graded to sit on the base imagery, not beside
        // it, with the proven pre-1.137.0 deep-zoom taper
        // restored (1.141.0 field report: removing the taper
        // in 1.137.0 made every level worse). Medium distance
        // keeps the exact proven grade (brightness-max
        // 0.79/0.81, saturation -0.10/-0.06, contrast 0.04);
        // past zoom 14 contrast eases to -0.22 and saturation
        // to -0.24 by zoom 18 so overzoomed pixels stay
        // smooth instead of hard squares. The sharp native
        // band on top carries the detail; the taper only
        // grades colour, it does not stretch tiles.
        fun taper(from: Double, to: Double): JSONArray =
            JSONArray().put("interpolate")
                .put(JSONArray().put("linear"))
                .put(JSONArray().put("zoom"))
                .put(14.0).put(from).put(18.0).put(to)
        val contrast: Any = 0.0
        val saturation: Any = 0.0
        // Field screenshots 2027-01-01, still in 1.218.0: the
        // downloaded rectangle printed as a hard-edged vertical
        // strip of different colour/detail beside the base
        // imagery at country/medium zoom. The 9.5-to-11 fade of
        // 1.217.0 was not enough: the screenshot sits inside that
        // fade, and the next band up drew at full opacity from
        // zoom 12, so its own rectangle edge printed too. The
        // feather is at most 1.5 km, a few pixels at those zooms,
        // so no fade window there can hide the colour step.
        // Gate EVERY clear band, light and sharp alike: nothing
        // draws below zoom 12.5, where the base 10 m imagery
        // alone is continuous, then the downloaded imagery
        // fades in to full strength by zoom 14, where the
        // feather spans tens of pixels and deep detail is what
        // the download is for. No strip at any zoom, in
        // satellite and hybrid alike (same layersJson).
        // Whole-Oman backup is the country imagery itself, not
        // a rectangle over the base: draw it from its first
        // downloaded zoom so satellite opens with imagery.
        val effectiveOpacity: Any = if (wholeOman) opacity else
            JSONArray().put("interpolate")
                .put(JSONArray().put("linear"))
                .put(JSONArray().put("zoom"))
                .put(12.5).put(0.0).put(14.0).put(opacity)
        val gatedMinZoom = if (wholeOman) {
            minZoom ?: MIN_ZOOM.toDouble()
        } else maxOf(
            minZoom ?: (bandZoom - 1).toDouble(), 12.5
        )
        return JSONObject()
            .put("id", id)
            .put("type", "raster")
            .put("source", source)
            .put("minzoom", gatedMinZoom)
            .also { layer ->
                // Sharp windows below the gate would invert
                // (minzoom above maxzoom); extend their top to
                // the gate so the style stays valid and they
                // simply join the fade-in.
                maxZoom?.let {
                    layer.put("maxzoom", maxOf(it, gatedMinZoom + 0.5))
                }
            }
            .put(
                "paint", JSONObject()
                    .put("raster-opacity", effectiveOpacity)
                    .put("raster-resampling", "linear")
                    .put("raster-fade-duration", 100)
                    .put("raster-contrast", contrast)
                    .put("raster-saturation", saturation)
                    .put("raster-brightness-min", 0.0)
                    .put(
                        "raster-brightness-max",
                        1.0
                    )
                    .put("raster-hue-rotate", 0.0)
            )
    }

    /**
     * Build the per-band alpha-feathered tile trees for existing
     * and new areas in the background, once per area. Existing
     * areas migrate automatically: the old shared feathered tree
     * keeps drawing until the per-band tree is verified ready,
     * then the style rebuilds and the old tree is deleted.
     * Boundary tiles are re-encoded as PNG data (the native tile
     * decoder sniffs the format) with per-pixel alpha rising
     * smoothly from 0 at that band's rectangle edge to 1 a
     * feather-width inside; interior tiles are hard-linked
     * unchanged, so storage barely grows and the core keeps full
     * clarity. Originals stay untouched. A failed build retries
     * in the same run and never writes the ready marker, so a
     * half-migrated area can never be served as finished.
     */
    fun ensureFeatheredAsync(areas: List<ClearAreaInfo>, onReady: () -> Unit) {
        val todo = areas.filter { area ->
            !isWholeOman(area) && area.tileCount > 0 && area.east > area.west && area.north > area.south &&
                !File(
                    area.storagePath.takeIf { it.isNotBlank() }
                        ?.let { File(it) } ?: File(root, area.id),
                    "feathered-v$FEATHER_VERSION/.ready-$FEATHER_VERSION"
                ).isFile
        }
        if (todo.isEmpty()) return
        synchronized(feathering) {
            val fresh = todo.filter { feathering.add(it.id) }
            if (fresh.isEmpty()) return
            Thread {
                // Let startup and the first layer settle before
                // decoding boundary tiles for migration (OOM).
                Thread.sleep(10000L)
                var changed = false
                fresh.forEach { area ->
                    var done = false
                    for (attempt in 1..3) {
                        if (runCatching { buildFeathered(area) }.isSuccess) {
                            done = true; break
                        }
                        if (attempt < 3) Thread.sleep(2000L * attempt)
                    }
                    if (done) changed = true
                    synchronized(feathering) { feathering.remove(area.id) }
                }
                if (changed) Handler(Looper.getMainLooper()).post { onReady() }
            }.start()
        }
    }

    private fun buildFeathered(area: ClearAreaInfo) {
        val areaDir = area.storagePath.takeIf { it.isNotBlank() }
            ?.let { File(it) } ?: File(root, area.id)
        val outRoot = File(areaDir, "feathered-v$FEATHER_VERSION")
        val sideKm = if (area.widthKm > 0) area.widthKm else area.radiusKm * 2
        val kmPerLon = 111.32 * cos(Math.toRadians(area.centerLat)).coerceAtLeast(0.2)
        // Every source tile, grouped by zoom.
        val byZoom = sortedMapOf<Int, MutableList<Triple<Int, Int, File>>>()
        areaDir.listFiles().orEmpty()
            .filter { it.isDirectory && it.name.toIntOrNull() != null }
            .forEach { zoomDir ->
                val z = zoomDir.name.toInt()
                zoomDir.listFiles().orEmpty().filter { it.isDirectory }.forEach { xDir ->
                    val x = xDir.name.toIntOrNull() ?: return@forEach
                    xDir.listFiles().orEmpty()
                        .filter { it.name.endsWith(".jpg") }
                        .forEach { tileFile ->
                            val y = tileFile.name.removeSuffix(".jpg")
                                .toIntOrNull() ?: return@forEach
                            byZoom.getOrPut(z) { mutableListOf() }
                                .add(Triple(x, y, tileFile))
                        }
                }
            }
        if (byZoom.isEmpty()) error("no tiles to feather")
        // One cloud scan per source tile, reused across bands.
        val cloudScan = mutableMapOf<String, Boolean>()
        var expected = 0
        var written = 0
        bandZooms(area).forEach { band ->
            val b = bandBounds(area, band)
            val feather = featherKm(deepWidthKm(sideKm, band))
            val featherLon = feather / kmPerLon
            val featherLat = feather / 110.57
            byZoom.forEach { (z, tiles) ->
                if (z > band) return@forEach
                val n = 2.0.pow(z)
                tiles.forEach { (x, y, tileFile) ->
                    expected++
                    val out = File(outRoot, "band$band/$z/$x/${tileFile.name}")
                    if (out.isFile && out.length() > 100) { written++; return@forEach }
                    out.parentFile?.mkdirs()
                    val tileWest = x / n * 360.0 - 180.0
                    val tileEast = (x + 1) / n * 360.0 - 180.0
                    fun latOf(yy: Double) = Math.toDegrees(
                        kotlin.math.atan(kotlin.math.sinh(PI * (1 - 2 * yy / n)))
                    )
                    val tileNorth = latOf(y.toDouble())
                    val tileSouth = latOf(y + 1.0)
                    val interior =
                        tileWest >= b[0] + featherLon &&
                        tileEast <= b[2] - featherLon &&
                        tileSouth >= b[1] + featherLat &&
                        tileNorth <= b[3] - featherLat
                    val cloudy = cloudScan.getOrPut(tileFile.absolutePath) {
                        tileHasCloud(tileFile)
                    }
                    if (interior && !cloudy) {
                        val tmp = File(out.parentFile, out.name + ".tmp")
                        if (tmp.exists()) tmp.delete()
                        runCatching { Os.link(tileFile.absolutePath, tmp.absolutePath) }
                            .onFailure { tileFile.copyTo(tmp, overwrite = true) }
                        if (out.exists()) out.delete()
                        check(tmp.renameTo(out)) { "tile link failed" }
                    } else {
                        maskTile(
                            tileFile, out, b, feather,
                            tileWest, tileEast, tileSouth, tileNorth, kmPerLon
                        )
                    }
                    check(out.isFile && out.length() > 0) { "tile missing after write" }
                    written++
                }
            }
        }
        check(written == expected && expected > 0) {
            "feather incomplete: $written of $expected"
        }
        outRoot.mkdirs()
        File(outRoot, ".ready-$FEATHER_VERSION").writeText("ok")
        // Migration finished and verified: older trees are no
        // longer served.
        File(areaDir, "feathered").deleteRecursively()
        for (v in 3 until FEATHER_VERSION) {
            File(areaDir, "feathered-v$v").deleteRecursively()
        }
    }

    /**
     * Bright low-chroma blue-leaning pixel: cloud or haze in the
     * downloaded imagery. Thresholds measured on Hilal's field
     * screenshot (cloud blue/red about 0.90 and bright; desert sand
     * blue/red about 0.74 and darker), so sand and rock survive.
     */
    private fun isCloudPixel(pixel: Int): Boolean {
        val r = Color.red(pixel); val g = Color.green(pixel)
        val b = Color.blue(pixel)
        val darkest = minOf(r, g, b)
        val brightest = maxOf(r, g, b)
        // Measured on Hilal's 2026-12-31 deep-zoom screenshots:
        // cloud grey-white, blue/red about 0.93, chroma to 22
        // after display grading, so source thresholds widen.
        // Strict: pale desert rock/sand is bright and low-chroma
        // too. The old wide test erased real downloaded ground,
        // leaving unchanged base tiles inside the square.
        // Mountain limestone is bright grey too, but darker and
        // warmer than cloud. Only near-white blue-leaning pixels
        // are cloud; erasing pale rock left the blurry 10 m base
        // showing through downloaded mountain tiles (Hilal).
        return darkest >= 205 && brightest - darkest <= 16 &&
            b >= r
    }

    /**
     * Cloud-shadow candidate: dark, low chroma. His screenshots
     * show warm dark shadows (red above blue), so the old
     * blue-leaning test missed them. Only masked near a cloud
     * core (see maskTile), so dark rock far from cloud survives.
     */
    private fun isShadowPixel(pixel: Int): Boolean {
        val r = Color.red(pixel); val g = Color.green(pixel)
        val b = Color.blue(pixel)
        val darkest = minOf(r, g, b)
        val brightest = maxOf(r, g, b)
        return brightest <= 85 && brightest - darkest <= 30
    }

    /** Cheap downscaled scan: does this tile carry cloud at all? */
    private fun tileHasCloud(tileFile: File): Boolean {
        val options = BitmapFactory.Options().apply { inSampleSize = 4 }
        val small = BitmapFactory.decodeFile(tileFile.absolutePath, options)
            ?: return false
        try {
            val pixels = IntArray(small.width * small.height)
            small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
            if (pixels.isEmpty()) return false
            val cloudy = pixels.count { isCloudPixel(it) }
            return cloudy * 100 >= pixels.size * 5 // at least 5% real cloud
        } finally {
            small.recycle()
        }
    }

    private fun maskTile(
        src: File, out: File, b: DoubleArray, featherKm: Double,
        tileWest: Double, tileEast: Double,
        tileSouth: Double, tileNorth: Double, kmPerLon: Double
    ) {
        val decoded = BitmapFactory.decodeFile(src.absolutePath)
            ?: error("tile decode failed")
        val w = decoded.width; val h = decoded.height
        val pixels = IntArray(w * h)
        decoded.getPixels(pixels, 0, w, 0, 0, w, h)
        // Cloud core transparent, one dilated ring half-transparent,
        // so no hard white edge remains and the cloud-free base
        // imagery shows through the cloud.
        val cloudCore = BooleanArray(w * h) { isCloudPixel(pixels[it]) }
        // Near-cloud zone by repeated dilation: fringe and the
        // warm dark shadow beside the cloud are masked too,
        // while identical dark ground far from cloud survives.
        var nearCloud = cloudCore.copyOf()
        repeat(24) {
            val grown = nearCloud.copyOf()
            for (row in 0 until h) for (col in 0 until w) {
                if (!nearCloud[row * w + col]) continue
                if (row > 0) grown[(row - 1) * w + col] = true
                if (row < h - 1) grown[(row + 1) * w + col] = true
                if (col > 0) grown[row * w + col - 1] = true
                if (col < w - 1) grown[row * w + col + 1] = true
            }
            nearCloud = grown
        }
        // Shadow whose cloud sits in the neighbouring tile:
        // a substantial dark low-chroma patch with no core in
        // this tile is masked so the clear base shows through.
        val substantialCloud = cloudCore.count { it } * 100 >= pixels.size * 5
        // Only the dark shadow beside real cloud is masked.
        // Mid-bright neutral rock near a bright patch is real
        // mountain ground and keeps its downloaded detail.
        val cloudRing = BooleanArray(w * h) { i ->
            substantialCloud && nearCloud[i] && isShadowPixel(pixels[i])
        }
        for (row in 0 until h) {
            val lat = tileNorth - (row + 0.5) / h * (tileNorth - tileSouth)
            val dLatKm = minOf(lat - b[1], b[3] - lat) * 110.57
            for (col in 0 until w) {
                val lon = tileWest + (col + 0.5) / w * (tileEast - tileWest)
                val dLonKm = minOf(lon - b[0], b[2] - lon) * kmPerLon
                val d = minOf(dLatKm, dLonKm)
                val t = ((d + featherKm) / (2.0 * featherKm)).coerceIn(0.0, 1.0)
                var alpha = (t * t * (3 - 2 * t) * 255).toInt()
                val i = row * w + col
                if (substantialCloud && cloudCore[i]) alpha = 0
                else if (cloudRing[i]) alpha = 0
                pixels[i] = Color.argb(
                    alpha, Color.red(pixels[i]),
                    Color.green(pixels[i]), Color.blue(pixels[i])
                )
            }
        }
        decoded.recycle()
        // One bitmap from the pixel array, not a second blank
        // bitmap plus a full copy of every pixel.
        val masked = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        try {
            val tmp = File(out.parentFile, out.name + ".tmp")
            tmp.outputStream().buffered().use { stream ->
                masked.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            if (out.exists()) out.delete()
            check(tmp.renameTo(out)) { "masked tile rename failed" }
        } finally {
            masked.recycle()
        }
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
        // Downloading the same/overlapping place again merges into
        // the existing area instead of splitting in two: the box
        // grows to the union and only missing tiles are fetched.
        var union = doubleArrayOf(west, south, east, north)
        val wholeOman = isWholeOmanBounds(west, south, east, north)
        if (!wholeOman) list().forEach { area ->
            if (isWholeOman(area)) return@forEach
            val existing = boundsOf(area)
            if (sameOrOverlapping(union, existing)) {
                union = unionBounds(union, existing)
            }
        }
        val centerLat = (union[1] + union[3]) / 2.0
        val centerLon = (union[0] + union[2]) / 2.0
        val widthKm = (union[2] - union[0]) * 111.32 *
            cos(Math.toRadians(centerLat)).coerceAtLeast(0.2)
        downloadInternal(
            centerLat, centerLon, widthKm / 2.0,
            if (wholeOman) planWholeOman()
            else planBounds(union[0], union[1], union[2], union[3]),
            union, widthKm,
            onProgress, onDone, onError, cameraZoom,
            targetMaxZoom = if (wholeOman) WHOLE_OMAN_MAX_ZOOM else MAX_ZOOM,
            targetPlanVersion = if (wholeOman) {
                WHOLE_OMAN_PLAN_VERSION
            } else PLAN_VERSION,
            displayName = if (wholeOman) WHOLE_OMAN_NAME else null,
            tileCap = if (wholeOman) Int.MAX_VALUE else MAX_TILES,
            fixedId = if (wholeOman) WHOLE_OMAN_ID else null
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
        cameraZoom: Double? = null,
        targetMaxZoom: Int = MAX_ZOOM,
        targetPlanVersion: Int = PLAN_VERSION,
        displayName: String? = null,
        tileCap: Int = MAX_TILES,
        fixedId: String? = null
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
        downloadStatus = if (displayName != null) {
            "جارٍ تنزيل $displayName: ${tiles.size} بلاطة..."
        } else "جارٍ تنزيل المربع المحدد: ${tiles.size} بلاطة..."
        // Resume a partial area with the same bounds instead of
        // restarting: tiles already on the phone are kept and only
        // the missing ones are fetched again. Determined before the
        // thread starts so downloadAreaId is known immediately.
        // A complete area from an older clarity plan is resumable
        // too: its tiles stay, only the missing wider/deeper centre
        // tiles are fetched, upgrading it in place.
        // Reuse the existing same/overlapping area (complete or
        // not) so a repeat download never creates a second entry;
        // its tiles stay and only the missing ones are fetched.
        val resumableArea = if (areaBounds == null) null else list()
            .filter {
                if (fixedId != null) it.id == fixedId ||
                    it.planVersion == targetPlanVersion
                else !isWholeOman(it) &&
                    sameOrOverlapping(boundsOf(it), areaBounds)
            }
            .maxWithOrNull(
                compareBy<ClearAreaInfo> { it.complete }
                    .thenBy { it.tileCount }
            )
        val downloadId = resumableArea?.id ?: fixedId
            ?: "area-${System.currentTimeMillis()}"
        downloadAreaId = downloadId
        Thread {
            runCatching {
                require(tiles.size <= tileCap) {
                    "المنطقة كبيرة: ${tiles.size} بلاطة، والحد $tileCap. اختر نصف قطر أصغر."
                }
                val resumable = resumableArea
                val createdAt = resumable?.createdAt
                    ?: downloadId.removePrefix("area-").toLongOrNull()
                    ?: System.currentTimeMillis()
                val id = downloadId
                val dir = resumableArea?.storagePath?.takeIf { it.isNotBlank() }
                    ?.let { File(it) } ?: File(root, id)
                dir.mkdirs()
                // Default area name is the nearest named place from
                // the offline index; a user rename or an earlier
                // default survives resume and clarity upgrade.
                val areaPlaceName = resumable?.placeName?.takeIf { it.isNotBlank() }
                    ?: displayName ?: runCatching {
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
                    missingCount: Long, metaMaxZoom: Int = targetMaxZoom,
                    metaPlanVersion: Int = targetPlanVersion
                ) {
                    runCatching {
                        writeMetaAtomic(dir,
                            JSONObject()
                                .put("name", displayName
                                    ?: "منطقة واضحة • مربع ${widthKm.toInt()} كم")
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
                        )
                    }
                }
                // Upgrading a complete older area: keep it listed
                // complete on its old plan until the wider/deeper
                // tiles land, so cancelling never loses the area.
                val upgrading = resumable?.complete == true &&
                    needsClarityUpgrade(resumable)
                val keptMaxZoom = if (upgrading) resumable.maxZoom else targetMaxZoom
                val keptPlanVersion = if (upgrading) {
                    resumable.planVersion
                } else targetPlanVersion
                writeMeta(
                    resumable?.tileCount ?: 0, resumable?.bytes ?: 0,
                    upgrading, 0, keptMaxZoom, keptPlanVersion
                )
                val bytes = AtomicLong(0)
                val missing = AtomicInteger(0)
                val settled = AtomicInteger(0)
                tiles.mapTo(HashSet()) { it.zoom to it.x }
                    .forEach { File(dir, "${it.first}/${it.second}").mkdirs() }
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
                    // Chunked: whole-Oman ~969k tiles; live
                    // futures for all would exhaust memory.
                    pending.chunked(4096).forEach { chunk ->
                    val futures = chunk.map { tile ->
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
                    }
                    pool.shutdown()
                    pending = failed
                }
                val failures = AtomicInteger(if (cancelled) 0 else pending.size)
                reportProgress(force = true)
                val complete = failures.get() == 0 && !cancelled
                val info = ClearAreaInfo(
                    id = id,
                    name = displayName
                        ?: "منطقة واضحة • مربع ${widthKm.toInt()} كم",
                    centerLat = centerLat, centerLon = centerLon,
                    radiusKm = radiusKm,
                    minZoom = MIN_ZOOM, maxZoom = targetMaxZoom,
                    tileCount = (tiles.size - missing.get() - failures.get()).toLong(),
                    bytes = bytes.get(),
                    createdAt = createdAt,
                    complete = complete,
                    west = areaBounds?.get(0) ?: 0.0, south = areaBounds?.get(1) ?: 0.0,
                    east = areaBounds?.get(2) ?: 0.0, north = areaBounds?.get(3) ?: 0.0,
                    widthKm = widthKm,
                    missingTiles = missing.get().toLong(),
                    planVersion = targetPlanVersion,
                    placeName = areaPlaceName,
                    customName = areaCustomName
                )
                writeMeta(
                    info.tileCount, info.bytes, complete || upgrading,
                    info.missingTiles, if (complete) targetMaxZoom else keptMaxZoom,
                    if (complete) targetPlanVersion else keptPlanVersion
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
