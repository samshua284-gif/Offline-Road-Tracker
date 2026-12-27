package com.samshua.offlineroadtracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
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
    val missingTiles: Long = 0
)

internal class ClearAreaImageryManager(context: Context) {
    @Volatile private var cancelled = false
    fun cancelDownload() { cancelled = true }
    private val root = File(context.applicationContext.filesDir, "clear-areas")

    companion object {
        const val MIN_ZOOM = 10
        const val MAX_ZOOM = 17
        const val MAX_TILES = 25_000
        const val MAX_SIDE_KM = 500.0
        const val ATTRIBUTION =
            "Esri, Maxar, Earthstar Geographics, and the GIS User Community"
        // 16 parallel tile connections: tile download is latency-bound,
        // so width, not bandwidth, is what a fast Wi-Fi needs. Backoff on
        // 429/503 below keeps this from hammering the tile server.
        const val PARALLEL_TILES = 16
        private const val TILE_URL =
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile"
    }

    /** Deep zoom reaches a smaller radius so a 25 km area stays downloadable. */
    private fun radiusForZoom(radiusKm: Double, zoom: Int): Double = when {
        zoom >= 17 -> minOf(radiusKm, 10.0)
        zoom == 16 -> minOf(radiusKm, 15.0)
        else -> radiusKm
    }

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
            // Guardian-style taper: the whole box at wide zooms, deep
            // detail toward the centre, so a 500 km box stays finite.
            val maxWidthKm = when {
                zoom <= 12 -> widthKm
                zoom == 13 -> minOf(widthKm, 300.0)
                zoom == 14 -> minOf(widthKm, 120.0)
                zoom == 15 -> minOf(widthKm, 60.0)
                zoom == 16 -> minOf(widthKm, 30.0)
                else -> minOf(widthKm, 15.0)
            }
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
                        missingTiles = meta.optLong("missingTiles")
                    )
                }.getOrNull()
            }
            .sortedByDescending { it.createdAt }
    }

    fun find(id: String?): ClearAreaInfo? =
        id?.let { wanted -> list().firstOrNull { it.id == wanted && it.complete } }

    fun delete(id: String): Boolean {
        if (!id.matches(Regex("[A-Za-z0-9._-]{1,80}"))) return false
        val dir = File(root, id).canonicalFile
        if (!dir.path.startsWith(root.canonicalPath + File.separator)) return false
        return dir.deleteRecursively()
    }

    /** Raster source for the downloaded tiles, bounded to the area. */
    fun sourceJson(area: ClearAreaInfo): JSONObject {
        val dir = File(root, area.id)
        val b = if (area.east > area.west && area.north > area.south) {
            doubleArrayOf(area.west, area.south, area.east, area.north)
        } else bounds(area.centerLat, area.centerLon, area.radiusKm)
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
            .put("maxzoom", area.maxZoom)
            .put("bounds", JSONArray(b.toList()))
            .put("attribution", ATTRIBUTION)
    }

    fun layerJson(opacity: Double): JSONObject = JSONObject()
        .put("id", "clear-area-imagery")
        .put("type", "raster")
        .put("source", "clear-area-imagery")
        .put(
            "paint", JSONObject()
                .put("raster-opacity", opacity)
                .put("raster-resampling", "linear")
                .put("raster-fade-duration", 0)
        )

    /**
     * Downloads the area on a background thread. Progress reports the real
     * tile count planned and the real bytes written so far; no size is
     * estimated before it is measured.
     */
    fun downloadBounds(
        west: Double, south: Double, east: Double, north: Double,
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
            onProgress, onDone, onError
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
        onError: (String) -> Unit
    ) {
        cancelled = false
        Thread {
            runCatching {
                require(tiles.size <= MAX_TILES) {
                    "المنطقة كبيرة: ${tiles.size} بلاطة، والحد $MAX_TILES. اختر نصف قطر أصغر."
                }
                // Resume a partial area with the same bounds instead of
                // restarting: tiles already on the phone are kept and
                // only the missing ones are fetched again.
                val resumable = list().firstOrNull { area ->
                    !area.complete && areaBounds != null &&
                        kotlin.math.abs(area.west - areaBounds[0]) < 1e-9 &&
                        kotlin.math.abs(area.south - areaBounds[1]) < 1e-9 &&
                        kotlin.math.abs(area.east - areaBounds[2]) < 1e-9 &&
                        kotlin.math.abs(area.north - areaBounds[3]) < 1e-9
                }
                val createdAt = resumable?.createdAt ?: System.currentTimeMillis()
                val id = resumable?.id ?: "area-$createdAt"
                val dir = File(root, id)
                dir.mkdirs()
                val bytes = AtomicLong(0)
                val missing = AtomicInteger(0)
                val settled = AtomicInteger(0)
                tiles.mapTo(HashSet()) { File(dir, "${it.zoom}/${it.x}") }
                    .forEach { it.mkdirs() }
                System.setProperty("http.maxConnections", PARALLEL_TILES.toString())
                val startedAt = System.currentTimeMillis()
                val lastProgressAt = AtomicLong(0)
                fun reportProgress(force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    val last = lastProgressAt.get()
                    if (force || (now - last >= 250 &&
                            lastProgressAt.compareAndSet(last, now))
                    ) {
                        val elapsedMs = (now - startedAt).coerceAtLeast(1)
                        onProgress(
                            settled.get().coerceAtMost(tiles.size), tiles.size,
                            bytes.get(), bytes.get() * 1000 / elapsedMs
                        )
                    }
                }
                // Tiles already downloaded (resume) settle immediately.
                var pending = tiles.filter { tile ->
                    val file = File(dir, "${tile.zoom}/${tile.x}/${tile.y}.jpg")
                    if (isValidJpeg(file)) {
                        bytes.addAndGet(file.length()); settled.incrementAndGet(); false
                    } else true
                }
                reportProgress(force = true)
                val gate = AdaptiveGate()
                // Up to four passes over the failed tiles only, each
                // slower and gentler than the last. A recoverable tile
                // never fails the whole download on its first error.
                for (pass in 0..3) {
                    if (pending.isEmpty() || cancelled) break
                    if (pass > 0) {
                        Thread.sleep(2_000L shl (pass - 1))
                        gate.capLimit(when (pass) { 1 -> 4; 2 -> 2; else -> 1 })
                    }
                    val failed = java.util.Collections.synchronizedList(mutableListOf<Tile>())
                    val pool = Executors.newFixedThreadPool(PARALLEL_TILES)
                    val futures = pending.map { tile ->
                        pool.submit {
                            if (cancelled) { failed.add(tile); return@submit }
                            gate.acquire { cancelled }
                            val file = File(dir, "${tile.zoom}/${tile.x}/${tile.y}.jpg")
                            try {
                                when (fetchTile(tile, file)) {
                                    TileResult.OK -> {
                                        gate.onSuccess()
                                        bytes.addAndGet(file.length())
                                        settled.incrementAndGet()
                                    }
                                    TileResult.MISSING -> {
                                        // Server has no such tile: count it
                                        // honestly, never retry, never fail.
                                        missing.incrementAndGet()
                                        settled.incrementAndGet()
                                    }
                                    TileResult.FAILED -> {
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
                val complete = failures.get() == 0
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
                    missingTiles = missing.get().toLong()
                )
                File(dir, "meta.json").writeText(
                    JSONObject()
                        .put("name", info.name)
                        .put("centerLat", centerLat).put("centerLon", centerLon)
                        .put("radiusKm", radiusKm)
                        .put("minZoom", MIN_ZOOM).put("maxZoom", MAX_ZOOM)
                        .put("tileCount", info.tileCount).put("bytes", info.bytes)
                        .put("createdAt", createdAt).put("complete", complete)
                        .put("west", info.west).put("south", info.south)
                        .put("east", info.east).put("north", info.north)
                        .put("widthKm", widthKm)
                        .put("missingTiles", info.missingTiles)
                        .put("attribution", ATTRIBUTION)
                        .toString(),
                    Charsets.UTF_8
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
            }.fold(onSuccess = onDone, onFailure = { onError(it.message ?: "تعذر تنزيل المنطقة الواضحة") })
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

    private enum class TileResult { OK, MISSING, FAILED }

    /**
     * Adaptive concurrency: starts at 8, grows toward 16 while tiles
     * succeed, halves (floor 2) on any server/network error, so speed
     * never turns into a wall of failures on a limiting server.
     */
    private class AdaptiveGate {
        private val lock = Object()
        private var active = 0
        @Volatile private var limit = 8
        private val successStreak = AtomicInteger(0)
        fun capLimit(cap: Int) { synchronized(lock) { limit = minOf(limit, cap); lock.notifyAll() } }
        fun acquire(cancelled: () -> Boolean) {
            synchronized(lock) {
                while (active >= limit && !cancelled()) lock.wait(200)
                active++
            }
        }
        fun release() { synchronized(lock) { active--; lock.notifyAll() } }
        fun onSuccess() {
            if (successStreak.incrementAndGet() >= 64) {
                successStreak.set(0)
                synchronized(lock) { if (limit < PARALLEL_TILES) limit++; lock.notifyAll() }
            }
        }
        fun onError() {
            successStreak.set(0)
            synchronized(lock) { limit = maxOf(2, limit / 2); lock.notifyAll() }
        }
    }

    // Shared pause after a 429/503: every worker waits it out together
    // instead of each retrying into the limit on its own.
    private val serverBackoffUntil = AtomicLong(0)

    private fun fetchTile(tile: Tile, file: File): TileResult {
        repeat(2) { attempt ->
            if (cancelled) return TileResult.FAILED
            val waitMs = serverBackoffUntil.get() - System.currentTimeMillis()
            if (waitMs > 0) Thread.sleep(waitMs)
            var connection: HttpURLConnection? = null
            val result = runCatching {
                connection = URL("$TILE_URL/${tile.zoom}/${tile.y}/${tile.x}")
                    .openConnection() as HttpURLConnection
                val conn = connection!!
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                conn.setRequestProperty("Connection", "keep-alive")
                conn.setRequestProperty(
                    "User-Agent",
                    "OfflineRoadTracker (Android; com.samshua.offlineroadtracker)"
                )
                val status = conn.responseCode
                if (status == 429 || status == 503) {
                    val retryAfterSec = conn.getHeaderField("Retry-After")
                        ?.toLongOrNull()?.coerceIn(1, 30) ?: (2L shl attempt)
                    serverBackoffUntil.accumulateAndGet(
                        System.currentTimeMillis() + retryAfterSec * 1000
                    ) { a, b -> maxOf(a, b) }
                    conn.disconnect()
                    return@runCatching TileResult.FAILED
                }
                if (status == 404) {
                    conn.disconnect()
                    return@runCatching TileResult.MISSING
                }
                if (status != 200) {
                    conn.disconnect()
                    return@runCatching TileResult.FAILED
                }
                val tmp = File(file.parentFile, file.name + ".tmp")
                var first = -1
                var second = -1
                conn.inputStream.use { input ->
                    BufferedOutputStream(FileOutputStream(tmp), 64 * 1024).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (first < 0 && count > 0) first = buffer[0].toInt() and 0xFF
                            if (second < 0 && count > 1) second = buffer[1].toInt() and 0xFF
                            output.write(buffer, 0, count)
                        }
                    }
                }
                // Stream fully consumed and closed: the connection returns
                // to the keep-alive pool for the next tile. No disconnect()
                // here — that forced a fresh TLS handshake per tile and
                // was the main reason a fast Wi-Fi still crawled.
                if (first != 0xFF || second != 0xD8 || tmp.length() < 100) {
                    tmp.delete(); return@runCatching TileResult.FAILED
                }
                if (file.exists()) file.delete()
                if (tmp.renameTo(file)) TileResult.OK else TileResult.FAILED
            }.getOrDefault(TileResult.FAILED)
            if (result != TileResult.FAILED) return result
            connection?.disconnect()
            if (attempt < 2 && !cancelled) Thread.sleep(400L shl attempt)
        }
        return TileResult.FAILED
    }
}
