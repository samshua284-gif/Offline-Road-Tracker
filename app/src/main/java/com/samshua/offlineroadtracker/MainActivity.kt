package com.samshua.offlineroadtracker

import android.Manifest
import android.content.Intent
import android.media.AudioManager
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject
import android.location.LocationManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleBlur
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloBlur
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textMaxWidth
import org.maplibre.android.style.layers.PropertyFactory.symbolSortKey
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import java.util.Locale

private data class LineLabelChoice(
    val sourceLayer: String, val featureId: String, val originalName: String,
    val latitude: Double, val longitude: Double,
    // What Hilal sees: قنات cleaned to وادي + proper name, while
    // originalName stays the raw tile name override matching needs.
    val displayName: String = originalName,
    // Original/main wadi this segment or end belongs to, from the
    // connected waterway geometry (or the nearest documented wadi
    // name): pressing any end of a large wadi shows its original
    // branch name, وادي + proper name. Blank when unknown; a name
    // is never invented.
    val branchName: String = ""
)

/** Built-in original name as shown to Hilal, قنات already removed. */
private fun builtInOriginalDisplay(o: UserNameOverride): String {
    val category = when (o.sourceLayer) {
        "waterways" -> "waterway:canal"
        "roads" -> "road:"
        "railways" -> "railway:"
        else -> ""
    }
    return cleanBuiltInMapName(o.originalName, category)
        .ifBlank { "اسم مجرى عام" }
}

/**
 * Apply the user's hide/edit choices to line labels drawn from the
 * vector packs themselves (waterway names such as a canal label, road
 * and railway names along their geometry). Those labels never came
 * from the place index, so hiding the nearest indexed place left them
 * on the map (field report). A chosen segment matches by feature id;
 * all-name matches every segment carrying that name in the layer.
 * Legacy overrides keyed by the HOT waterway/road source carry the
 * same feature id, so a hide made before this version takes effect.
 */
private fun applyLineLabelOverrides(style: JSONObject, overrides: List<UserNameOverride>) {
    if (overrides.isEmpty()) return
    fun effective(o: UserNameOverride): Triple<String, String, String>? {
        if (o.sourceLayer in setOf("waterways", "roads", "railways")) {
            return Triple(o.sourceLayer, o.scope.ifBlank { "feature" }, o.featureId)
        }
        val legacy = listOf(
            "hot-osm-oman-waterways|" to "waterways",
            "hot-osm-oman-roads|" to "roads",
            "hot-osm-oman-railways|" to "railways"
        ).firstOrNull { o.key.startsWith(it.first) } ?: return null
        return Triple(legacy.second, "feature", o.key.removePrefix(legacy.first))
    }
    fun nameMatch(original: String): JSONArray {
        val any = JSONArray().put("any")
        for (field in listOf("name_ar", "name", "name_en")) {
            any.put(JSONArray().put("==")
                .put(JSONArray().put("coalesce")
                    .put(JSONArray().put("get").put(field)).put(""))
                .put(original))
        }
        return any
    }
    fun featureMatch(featureId: String): JSONArray {
        val any = JSONArray().put("any")
            .put(JSONArray().put("==")
                .put(JSONArray().put("coalesce")
                    .put(JSONArray().put("get").put("id")).put(""))
                .put(featureId))
        featureId.toDoubleOrNull()?.let { numeric ->
            any.put(JSONArray().put("==")
                .put(JSONArray().put("coalesce")
                    .put(JSONArray().put("get").put("id")).put(-1.0))
                .put(numeric))
        }
        return any
    }
    val layers = style.optJSONArray("layers") ?: return
    for (i in 0 until layers.length()) {
        val layer = layers.optJSONObject(i) ?: continue
        if (layer.optString("type") != "symbol") continue
        val sourceLayer = layer.optString("source-layer")
        if (sourceLayer !in setOf("waterways", "roads", "railways")) continue
        val applicable = overrides.mapNotNull { o ->
            val e = effective(o) ?: return@mapNotNull null
            if (e.first != sourceLayer) null else o to e
        }
        if (applicable.isEmpty()) continue
        fun matchOf(pair: Pair<UserNameOverride, Triple<String, String, String>>): JSONArray =
            if (pair.second.second == "all-name") nameMatch(pair.first.originalName)
            else featureMatch(pair.second.third)
        val hidden = applicable.filter { it.first.hidden }
        if (hidden.isNotEmpty()) {
            val notHidden = JSONArray().put("all")
            hidden.forEach { notHidden.put(JSONArray().put("not").put(matchOf(it))) }
            val existing = layer.optJSONArray("filter")
            layer.put("filter", if (existing == null) notHidden
                else JSONArray().put("all").put(existing).put(notHidden))
        }
        val edited = applicable.filter { !it.first.hidden && it.first.customName.isNotBlank() }
        if (edited.isNotEmpty()) {
            val layout = layer.optJSONObject("layout") ?: continue
            val oldField = layout.opt("text-field") ?: continue
            val case = JSONArray().put("case")
            edited.forEach { case.put(matchOf(it)).put(it.first.customName) }
            case.put(oldField)
            layout.put("text-field", case)
        }
    }
    val metadata = style.optJSONObject("metadata") ?: JSONObject()
    metadata.put("userLineLabelOverrides", overrides.size)
    style.put("metadata", metadata)
}

private fun isDaylightAtLocation(latitude: Double, longitude: Double, timeMillis: Long): Boolean {
    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = timeMillis }
    val day = calendar.get(java.util.Calendar.DAY_OF_YEAR)
    val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY) +
        calendar.get(java.util.Calendar.MINUTE) / 60.0 +
        calendar.get(java.util.Calendar.SECOND) / 3600.0
    val yearAngle = 2.0 * Math.PI / 365.0 * (day - 1 + (hour - 12.0) / 24.0)
    val equationOfTime = 229.18 * (0.000075 + 0.001868 * kotlin.math.cos(yearAngle) -
        0.032077 * kotlin.math.sin(yearAngle) - 0.014615 * kotlin.math.cos(2 * yearAngle) -
        0.040849 * kotlin.math.sin(2 * yearAngle))
    val declination = 0.006918 - 0.399912 * kotlin.math.cos(yearAngle) +
        0.070257 * kotlin.math.sin(yearAngle) - 0.006758 * kotlin.math.cos(2 * yearAngle) +
        0.000907 * kotlin.math.sin(2 * yearAngle) - 0.002697 * kotlin.math.cos(3 * yearAngle) +
        0.00148 * kotlin.math.sin(3 * yearAngle)
    val zoneOffsetMinutes = (calendar.get(java.util.Calendar.ZONE_OFFSET) +
        calendar.get(java.util.Calendar.DST_OFFSET)) / 60000.0
    val trueSolarMinutes = ((hour * 60.0 + equationOfTime + 4.0 * longitude -
        zoneOffsetMinutes) % 1440.0 + 1440.0) % 1440.0
    val hourAngle = Math.toRadians(trueSolarMinutes / 4.0 - 180.0)
    val latitudeRadians = Math.toRadians(latitude.coerceIn(-90.0, 90.0))
    val sinElevation = kotlin.math.sin(latitudeRadians) * kotlin.math.sin(declination) +
        kotlin.math.cos(latitudeRadians) * kotlin.math.cos(declination) * kotlin.math.cos(hourAngle)
    val elevation = Math.toDegrees(kotlin.math.asin(sinElevation.coerceIn(-1.0, 1.0)))
    return elevation > -0.833
}

private fun applyMapLabelContrast(style: org.maplibre.android.maps.Style, isNight: Boolean) {
    val labelColor = if (isNight) "#F5F7FA" else "#263238"
    val haloColor = if (isNight) "#18212B" else "#FFFFFF"
    style.getLayers().filterIsInstance<SymbolLayer>()
        .filter { it.id != "user-names-live-labels" &&
            it.id != "user-names-edited-labels" }
        .forEach { layer ->
        layer.setProperties(
            textColor(labelColor),
            textHaloColor(haloColor),
            textHaloWidth(1.25f),
            // Let MapLibre's symbol collision engine prevent stacked/overlapping place labels.
            textAllowOverlap(false),
            textIgnorePlacement(false)
        )
    }
}

// Shared by MainActivity and the RoadTrackerApp composable: the
// composable is not inside the activity, so it passes its Context
// explicitly instead of calling an activity member (compile error:
// unresolved currentAppVersionCode in the labels-file key).
private fun currentAppVersionCode(
    context: android.content.Context
): Long = runCatching {
    val info = context.packageManager.getPackageInfo(
        context.packageName, 0)
    if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode
    else @Suppress("DEPRECATION") info.versionCode.toLong()
}.getOrDefault(0L)

private const val PLACES_SEED_VERSION = 125

// Geographic selection-box scale: pixel size comes from the map's own
// metres-per-pixel at the centre latitude, never from fixed screen
// fractions, so the red edges are the download bounds at every zoom.
internal fun selectionBoxPixelSize(sideKm: Double, metersPerPixel: Double): Double =
    if (metersPerPixel > 0.0) sideKm * 1000.0 / metersPerPixel else 0.0

internal fun selectionFitZoom(currentZoom: Double, boxPixels: Double, targetPixels: Double): Double =
    if (boxPixels > targetPixels && targetPixels > 0.0) {
        currentZoom - kotlin.math.log2(boxPixels / targetPixels)
    } else currentZoom

// Hilal: the location button must actually zoom to the point/place
// (keeping the far country zoom left the dot tiny), but never so far
// that an open selection square grows beyond its frame. Desired place
// zoom is 15, never zooming out from a closer view he already chose,
// capped by the largest zoom at which the square still fits.
internal fun locationZoomTarget(
    currentZoom: Double,
    boxPixels: Double,
    targetPixels: Double
): Double {
    val desired = maxOf(currentZoom, 15.0)
    if (boxPixels <= 0.0 || targetPixels <= 0.0) return desired
    val maxFitZoom = currentZoom + kotlin.math.log2(targetPixels / boxPixels)
    return minOf(desired, maxFitZoom).coerceIn(2.0, 20.0)
}

// Return guidance follows a saved route in reverse, entirely offline.
internal fun routeDistanceMeters(a: LatLng, b: LatLng): Double {
    val earth = 6371000.0
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val h = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
        kotlin.math.cos(lat1) * kotlin.math.cos(lat2) *
        kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
    return 2 * earth * kotlin.math.asin(kotlin.math.sqrt(h).coerceIn(0.0, 1.0))
}
internal fun routeBearingDegrees(a: LatLng, b: LatLng): Double {
    val lat1 = Math.toRadians(a.latitude); val lat2 = Math.toRadians(b.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
    val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) -
        kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
    return (Math.toDegrees(kotlin.math.atan2(y, x)) + 360.0) % 360.0
}
internal fun routeAngleDifference(from: Double, to: Double): Double =
    ((to - from + 540.0) % 360.0) - 180.0

// Progress measured by projecting the current position onto the
// route line itself, not by distance to the nearest recorded
// point. The old nearest-point measure rose while walking the
// first half of every segment and fell in the second half, so on
// return the remaining metres did not fall steadily on the right
// way back nor rise steadily when opposing the route. Projected
// on the line: correct return decreases the remaining distance
// metre by metre, opposing it increases it, and walking away
// from the line adds the distance back to the line.
internal data class RouteProgress(
    val segmentIndex: Int,
    val nearestPoint: LatLng,
    val nearestDistance: Double,
    val remainingMeters: Double,
    val arcMeters: Double
)
// Hilal: the return route was correct, then changed by itself
// (remaining 233 m east, then 132 m south). The projection
// searched every segment and took the globally nearest one, so
// where another leg of his own recorded route passes close by,
// progress jumped to that leg and remaining/direction changed
// without him turning. Progress is now continuous: from the
// previous accepted arc position it may move only as far as he
// actually travelled since the last fix (plus slack), forward
// on a correct return and backward when opposing it. The only
// escape is really being far from the tracked leg while another
// leg is much closer, which means he truly rejoined elsewhere.
internal fun routeProgressOnLine(
    points: List<LatLng>, cumulative: List<Double>,
    point: LatLng, hintIndex: Int,
    previousArcMeters: Double? = null,
    maxArcJumpMeters: Double = Double.POSITIVE_INFINITY
): RouteProgress? {
    if (points.size < 2) return null
    val cum = if (cumulative.size == points.size) cumulative else {
        val out = ArrayList<Double>(points.size)
        var total = 0.0
        points.forEachIndexed { index, routePoint ->
            if (index > 0)
                total += routeDistanceMeters(points[index - 1], routePoint)
            out.add(total)
        }
        out
    }
    val earth = 6371000.0
    var best: RouteProgress? = null
    var bestInWindow: RouteProgress? = null
    for (index in 0 until points.lastIndex) {
        val a = points[index]; val b = points[index + 1]
        val cosLat = kotlin.math.cos(Math.toRadians(a.latitude))
        val bx = Math.toRadians(b.longitude - a.longitude) * earth * cosLat
        val by = Math.toRadians(b.latitude - a.latitude) * earth
        val px = Math.toRadians(point.longitude - a.longitude) *
            earth * cosLat
        val py = Math.toRadians(point.latitude - a.latitude) * earth
        val denom = bx * bx + by * by
        val t = if (denom <= 0.0) 0.0
            else ((px * bx + py * by) / denom).coerceIn(0.0, 1.0)
        val dx = px - t * bx; val dy = py - t * by
        val distance = kotlin.math.sqrt(dx * dx + dy * dy)
        val segmentMeters = cum[index + 1] - cum[index]
        val arc = cum[index] + t * segmentMeters
        val remaining = distance + (cum.last() - arc)
        val candidate = RouteProgress(
            segmentIndex = index,
            nearestPoint = LatLng(
                a.latitude + t * (b.latitude - a.latitude),
                a.longitude + t * (b.longitude - a.longitude)),
            nearestDistance = distance,
            remainingMeters = remaining.coerceAtLeast(0.0),
            arcMeters = arc
        )
        fun nearer(current: RouteProgress?): Boolean = current == null ||
            distance < current.nearestDistance - 0.5 ||
            (distance <= current.nearestDistance + 0.5 &&
                kotlin.math.abs(index - hintIndex) <
                kotlin.math.abs(current.segmentIndex - hintIndex))
        if (nearer(best)) best = candidate
        val previousArc = previousArcMeters
        if (previousArc != null &&
            kotlin.math.abs(arc - previousArc) <= maxArcJumpMeters &&
            nearer(bestInWindow)
        ) bestInWindow = candidate
    }
    val tracked = bestInWindow
    val global = best
    if (tracked != null && global != null &&
        tracked.nearestDistance > 60.0 &&
        global.nearestDistance < tracked.nearestDistance - 40.0
    ) return global
    return tracked ?: global
}

// Hilal: on return to a saved route the map itself must turn with
// the route direction so the route ahead points up the screen
// (heading-up), smoothly, and the screen must not turn off while
// recording, returning or following a direction. Pure helpers so
// the behaviour is measured in tests before his phone proves it.
internal fun smoothHeadingBearing(current: Double, desired: Double): Double {
    val diff = routeAngleDifference(current, desired)
    if (kotlin.math.abs(diff) < 1.5) return (desired + 360.0) % 360.0
    // Hilal: opposing the route on return, the map did not rotate
    // to the back, and later the road was in front of him while
    // the map direction and route stayed behind him. A capped
    // step per location update stalls a turn whenever updates
    // pause and leaves the map facing the old way, so a turn of
    // 30 degrees or more goes straight to the desired bearing
    // and the 700 ms camera animation itself makes the rotation
    // smooth; smaller bends close most of the gap at once.
    if (kotlin.math.abs(diff) >= 30.0) return (desired + 360.0) % 360.0
    val step = (diff * 0.7).coerceIn(-45.0, 45.0)
    return (current + step + 360.0) % 360.0
}
// Screen Y for Hilal's blue dot during a trip: below screen
// centre (58% of the height), horizontally centred by the
// heading offset below, so the road and route ahead of him fill
// the upper screen in front of the dot instead of the recorded
// line behind him filling it. Hilal: the road was in front of
// him while the map direction and route stayed behind him; with
// the dot at or above centre the camera aimed behind him and
// only the top strip showed what was ahead. The panel height
// passed here is always the reserved expanded-panel height, even
// after Hilal hides/collapses the panel, so the dot anchor is
// one fixed screen position for the whole trip: hiding the panel
// must not drop the dot, let it drift above centre, then drop it
// again on every location update to the end of the route. The
// dot rises only enough to stay a clear margin above that
// reserved expanded panel, and never above 35% of the screen
// unless the expanded panel itself leaves no room below that.
internal fun tripDotScreenYPx(
    mapHeightPx: Int, panelHeightPx: Int, marginPx: Int
): Double {
    if (mapHeightPx <= 0) return 0.0
    val panelTop = (mapHeightPx - panelHeightPx).toDouble()
    val abovePanel = panelTop - marginPx
    val aheadFirst = minOf(mapHeightPx * 0.58, abovePanel)
    return if (abovePanel >= mapHeightPx * 0.35)
        maxOf(mapHeightPx * 0.35, aheadFirst) else abovePanel
}
// Camera target offset in screen pixels: positive aims ahead of
// Hilal (dot below centre), negative aims behind him when a tall
// direction panel leaves the visible map above screen centre.
internal fun headingUpAheadPixels(
    mapHeightPx: Int, panelHeightPx: Int, marginPx: Int
): Double = tripDotScreenYPx(mapHeightPx, panelHeightPx, marginPx) -
    mapHeightPx / 2.0
// Hilal's deliberate cycle after hiding the panel: the dot goes
// down to the bottom of the screen, moves up above centre as he
// walks, then goes down again and keeps moving above centre,
// repeated to the end of the route. Bottom anchor for each
// cycle: 82% of the height, clear above the collapsed bar.
internal fun collapsedDotAnchorYPx(
    mapHeightPx: Int, collapsedPanelHeightPx: Int, marginPx: Int
): Double {
    if (mapHeightPx <= 0) return 0.0
    val aboveBar = mapHeightPx - collapsedPanelHeightPx - marginPx
    // Never outside the phone bottom, even with a stale or
    // unmeasured collapsed bar height at recording start.
    return minOf(mapHeightPx * 0.82, aboveBar.toDouble())
        .coerceIn(mapHeightPx * 0.42, mapHeightPx - marginPx.toDouble())
}
// A cycle ends once the walking dot has moved above centre
// (42% of the height); the camera then recentres it to the
// bottom anchor and the next cycle begins.
internal fun collapsedCycleResetDue(
    dotScreenYPx: Double, mapHeightPx: Int
): Boolean = mapHeightPx > 0 && dotScreenYPx <= mapHeightPx * 0.42
// Hilal's deliberate cycle with the panel OPEN: the dot starts
// just above the panel, moves up as he walks to before the top
// map strip (the top control row), then goes down to the same
// place above the panel and keeps moving up to before the strip,
// repeated to the route end. Start anchor: the same clear-margin
// position above the reserved expanded panel as before.
internal fun expandedDotAnchorYPx(
    mapHeightPx: Int, panelHeightPx: Int, marginPx: Int
): Double = tripDotScreenYPx(mapHeightPx, panelHeightPx, marginPx)
// A cycle ends once the walking dot reaches before the top map
// strip (16% of the height, below the top control row); the
// camera then recentres it down above the panel again.
internal fun expandedCycleResetDue(
    dotScreenYPx: Double, mapHeightPx: Int
): Boolean = mapHeightPx > 0 && dotScreenYPx <= mapHeightPx * 0.16
// Camera target ahead of Hilal along the route bearing, so his
// blue dot sits below screen centre and above the trip panel while
// the route ahead fills the upper screen (heading-up).
internal fun headingUpCameraTarget(
    point: LatLng, bearing: Double, aheadMeters: Double
): LatLng {
    val angular = aheadMeters / 6371000.0
    val theta = Math.toRadians(bearing)
    val lat1 = Math.toRadians(point.latitude)
    val lon1 = Math.toRadians(point.longitude)
    val lat2 = kotlin.math.asin(
        kotlin.math.sin(lat1) * kotlin.math.cos(angular) +
            kotlin.math.cos(lat1) * kotlin.math.sin(angular) *
            kotlin.math.cos(theta)
    )
    val lon2 = lon1 + kotlin.math.atan2(
        kotlin.math.sin(theta) * kotlin.math.sin(angular) *
            kotlin.math.cos(lat1),
        kotlin.math.cos(angular) -
            kotlin.math.sin(lat1) * kotlin.math.sin(lat2)
    )
    return LatLng(Math.toDegrees(lat2), Math.toDegrees(lon2))
}
// Bearing from Hilal toward a point about 60 m ahead on the route
// he is following, so bends ahead already lean the map their way
// and the route ahead, never the part behind him, faces up the
// screen. The lookahead starts at the end of the segment he is
// on: measuring from the segment start counted ground already
// behind him, so the target could sit beside or behind him and
// turn the map the wrong way. Null when the route end is too
// close to name a direction.
internal fun routeLookaheadBearing(
    point: LatLng, route: List<LatLng>, nearestIndex: Int
): Double? {
    if (route.size < 2) return null
    var index = (nearestIndex + 1).coerceIn(1, route.lastIndex)
    var ahead = routeDistanceMeters(point, route[index])
    while (index < route.lastIndex && ahead < 60.0) {
        ahead += routeDistanceMeters(route[index], route[index + 1])
        index++
    }
    if (routeDistanceMeters(point, route[index]) < 10.0) return null
    return routeBearingDegrees(point, route[index])
}
// Recording has no route ahead; face the way Hilal is travelling,
// measured from a recorded point at least 10 m behind him so GPS
// jitter while standing cannot spin the map, yet a real turn
// back along his road faces the map his new way promptly
// instead of leaving the road in front of him behind the map.
internal fun travelBearing(
    points: List<LatLng>, point: LatLng, minMeters: Double = 10.0
): Double? {
    for (index in points.lastIndex downTo 0) {
        if (routeDistanceMeters(points[index], point) >= minMeters)
            return routeBearingDegrees(points[index], point)
    }
    return null
}
// Recording heading from the first seconds (Hilal: the first
// 10 seconds the route was reversed, then flipped correct).
// The old heading measured from routePoints, which at a new
// recording start can still hold the previous saved route, so
// the bearing from a stale point to him faced the map backward
// until the service points replaced it. True direction only:
// the GPS course while actually moving, else travel measured
// over the instant smoothed points of THIS recording from 6 m
// behind him. Never a stale route point.
internal fun recordingHeadingBearing(
    courseBearing: Double?, travelPoints: List<LatLng>, point: LatLng
): Double? = courseBearing ?: travelBearing(travelPoints, point, 6.0)
// Heading while returning along a saved route. Normally face the
// return route ahead (backward along the recorded route). But when
// Hilal actually walks against that return direction, face his
// real travel direction so the map rotates to his back-turn
// instead of keeping the route ahead at the top against him.
// Guidance, voice and remaining distance stay on the return route.
internal fun returnHeadingBearing(
    point: LatLng, route: List<LatLng>, nearestIndex: Int,
    travelPoints: List<LatLng>
): Double? {
    val routeBearing = routeLookaheadBearing(point, route, nearestIndex)
    val travel = travelBearing(travelPoints, point, 12.0)
    if (travel != null && routeBearing != null &&
        kotlin.math.abs(routeAngleDifference(routeBearing, travel)) > 90.0
    ) return travel
    return routeBearing ?: travel
}
// Screen stays awake only while an activity truly runs: recording
// (not paused), return guidance, or direction (not paused).
// Stopping or pausing releases it, sparing the battery.
internal fun keepScreenAwakeActive(
    recording: Boolean, recordingPaused: Boolean,
    returnActive: Boolean,
    directionActive: Boolean, directionPaused: Boolean
): Boolean = (recording && !recordingPaused) || returnActive ||
    (directionActive && !directionPaused)
// One blue-dot cycle system for every trip Hilal runs: recording
// start, return to a saved route, and direction. The mode name
// changes whenever the running trip changes, so each start (and
// each switch between modes) begins that mode's cycle at the
// anchor for the current panel state instead of inheriting the
// previous mode's camera. Return wins over direction/recording
// for the bearing, direction over recording, matching the
// heading choice in the follow effect. Paused recording or
// direction runs no cycle until resumed.
internal fun blueDotCycleMode(
    recording: Boolean, recordingPaused: Boolean,
    returnActive: Boolean,
    directionActive: Boolean, directionPaused: Boolean
): String? = when {
    returnActive -> "return"
    directionActive && !directionPaused -> "direction"
    recording && !recordingPaused -> "recording"
    else -> null
}
internal fun returnRouteWaypoints(points: List<LatLng>): List<LatLng> {
    val reversed = points.asReversed()
    if (reversed.size <= 2) return reversed
    val kept = mutableListOf(reversed.first())
    for (index in 1 until reversed.lastIndex) {
        val point = reversed[index]
        val fromKept = routeDistanceMeters(kept.last(), point)
        val turn = kotlin.math.abs(routeAngleDifference(
            routeBearingDegrees(reversed[index - 1], point),
            routeBearingDegrees(point, reversed[index + 1])))
        if (fromKept >= 25.0 || (fromKept >= 8.0 && turn >= 35.0)) kept.add(point)
    }
    if (kept.last() != reversed.last()) kept.add(reversed.last())
    return kept
}
internal fun arabicCardinalDirection(bearing: Double): String = when {
    bearing < 22.5 || bearing >= 337.5 -> "شمالًا"
    bearing < 67.5 -> "شمال شرق"; bearing < 112.5 -> "شرقًا"
    bearing < 157.5 -> "جنوب شرق"; bearing < 202.5 -> "جنوبًا"
    bearing < 247.5 -> "جنوب غرب"; bearing < 292.5 -> "غربًا"
    else -> "شمال غرب"
}

// Hilal: each written name carries its own font size and colour,
// chosen in the name manager. Defaults are exactly the previous
// look (14, deep purple), so existing names do not change until
// he chooses otherwise.
// Hilal's sizes: 14, then 16, then 18, then 22. A name saved
// with the former 28 is migrated to 22 by nearest-size validation.
private val WRITTEN_NAME_SIZES = listOf(14f, 16f, 18f, 22f)
private val WRITTEN_NAME_COLORS = listOf(
    "#4A148C" to "بنفسجي", "#B71C1C" to "أحمر", "#0D47A1" to "أزرق",
    "#1B5E20" to "أخضر", "#E65100" to "برتقالي", "#1F2A33" to "أسود")
private fun validWrittenNameSize(value: Double): Float =
    WRITTEN_NAME_SIZES.minByOrNull { kotlin.math.abs(it - value) } ?: 14f
private fun validWrittenNameColor(value: String): String =
    WRITTEN_NAME_COLORS.firstOrNull { it.first.equals(value, ignoreCase = true) }?.first
        ?: "#4A148C"
private data class SavedPlace(
    val id: Long, val name: String, val latitude: Double, val longitude: Double,
    val hidden: Boolean = false, val textSizeSp: Float = 14f,
    val colorHex: String = "#4A148C")

// Legacy saved names could share an id (missing-id fallback was the
// list index). Give every user name its own id once, preserving all
// names, so deleting one can never delete a nearby namesake.
private fun uniqueSavedPlaceIds(items: List<SavedPlace>): List<SavedPlace> {
    var nextId = maxOf(items.maxOfOrNull { it.id } ?: 0L, 0L)
    val seen = mutableSetOf<Long>()
    return items.map { place ->
        if (place.id > 0L && seen.add(place.id)) place
        else place.copy(id = ++nextId).also { seen.add(it.id) }
    }
}

// Remove exactly the selected occurrence (full identity), never
// every item that merely shares an id, name or nearby position.
private fun <T> removeExactlyOne(items: List<T>, target: T): List<T> {
    val index = items.indexOf(target)
    return if (index < 0) items else items.filterIndexed { i, _ -> i != index }
}

// A saved direction: a named target Hilal can reopen and start
// again. Separate from saved recorded routes and clear areas.
private data class SavedDirection(
    val id: Long, val name: String,
    val latitude: Double, val longitude: Double,
    val routeKind: String = "", val distanceMeters: Float = 0f,
    val travelMode: String = "walking", val estimatedSeconds: Long = 0L
)

private data class TripSummary(
    val durationSeconds: Int,
    val distanceMeters: Float,
    val averageSpeedKmh: Float,
    val savedAt: String,
    val name: String = "",
    val routePoints: List<LatLng> = emptyList(),
    // Hilal: a saved route is coded walking, car or bicycle.
    val travelMode: String = "walking"
)

// Identity of a saved direction/route is its content, not the id
// a restore assigned: identical copies collapse on load, while a
// genuinely different name, place, date or track is kept.
private fun savedDirectionContentKey(item: SavedDirection): String =
    item.name.trim() + "|" + item.latitude + "|" + item.longitude + "|" +
        item.routeKind + "|" + item.distanceMeters + "|" +
        item.travelMode + "|" + item.estimatedSeconds

private fun savedPlaceContentKey(item: SavedPlace): String =
    item.name.trim() + "|" + item.latitude + "|" + item.longitude +
        "|" + item.hidden + "|" + item.textSizeSp + "|" + item.colorHex

private fun savedRouteContentKey(item: TripSummary): String =
    item.name.trim() + "|" + item.savedAt.trim() + "|" +
        item.durationSeconds + "|" + item.distanceMeters + "|" +
        item.routePoints.joinToString(";") { it.latitude.toString() + "," + it.longitude }


// Saved-route coding label in Hilal's words: المشي، السيارة، الدراجة.
internal fun savedRouteModeLabel(key: String): String = when (key) {
    "driving" -> "السيارة"
    "cycling" -> "الدراجة"
    else -> "المشي"
}
// Automatic coding from the recorded average speed only, applied
// immediately at save with no choice delaying it; Hilal edits it
// to any mode afterwards in Settings, because a car in traffic
// can average bicycle speed.
internal fun suggestedSavedRouteMode(averageSpeedKmh: Float): String = when {
    averageSpeedKmh > 25f -> "driving"
    averageSpeedKmh > 7f -> "cycling"
    else -> "walking"
}
internal fun validSavedRouteMode(key: String, averageSpeedKmh: Float): String =
    if (key in setOf("walking", "driving", "cycling")) key
    else suggestedSavedRouteMode(averageSpeedKmh)

class MainActivity : ComponentActivity() {
    private var arabicTts: TextToSpeech? = null
    private var ttsReady by mutableStateOf(false)
    // Startup regression guard: the first frame is a lightweight
    // shell. MapLibre, HTTP and speech initialise only after that
    // shell can paint, so a slow engine or service can never leave
    // Hilal staring at the launcher splash with no way forward.
    private var startupReady by mutableStateOf(false)
    private var startupWatchdogExpired by mutableStateOf(false)
    private var startupAttempt by mutableIntStateOf(0)
    // Incremented when the ambient-cache clear completes after
    // startup already proceeded: the map style is then rebuilt so
    // glyphs/labels are fetched fresh, never from the stale cache
    // that hid every name after an update (field report).
    private var ambientCacheClearedTick by mutableIntStateOf(0)
    private val startupHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var startupWatchdog: Runnable? = null

    // Upgrade migration: derived style/label/glyph caches from an
    // older app version must never require uninstalling to make
    // labels appear (field report). Delete only rebuildable
    // derived files before MapLibre opens; packs, clear areas,
    // written names, routes, directions and settings stay.
    private fun migrateDerivedCachesOnUpgrade(): Boolean {
        return runCatching {
            val prefs = getSharedPreferences(
                "app_settings", android.content.Context.MODE_PRIVATE)
            val version = currentAppVersionCode()
            // Kept data keeps this marker across uninstall and
            // reinstall of the same version, so the ambient
            // resource cache files are purged on every launch
            // regardless of the marker; only the heavier derived
            // rebuild stays gated on a version change.
            // No every-launch cache purge: glyph/label URLs are
            // versioned per app version, and deleting MapLibre's
            // resource cache under it starved glyph fetches
            // (labels empty after update, field report).
            if (prefs.getLong("derived_cache_app_version", -1L) == version &&
                prefs.getInt("derived_cache_rules_version", -1) ==
                    MAP_LABEL_RULES_VERSION) return@runCatching false
            fun derived(file: java.io.File): Boolean {
                val name = file.name
                return name == "last-offline-layer-style.json" ||
                    name.startsWith("last-offline-layer-style.json.") ||
                    (name.startsWith("layer-style-") &&
                        (name.endsWith(".json") || name.endsWith(".json.tmp"))) ||
                    (name.startsWith("place-labels-") &&
                        (name.endsWith(".geojson") ||
                            name.endsWith(".geojson.tmp"))) ||
                    name.startsWith("mbgl-cache.db")
            }
            val derivedDirs = listOfNotNull(
                filesDir, cacheDir, getExternalFilesDir(null),
                java.io.File(filesDir, "databases"))
            derivedDirs.forEach { dir ->
                dir.listFiles()?.forEach { file ->
                    when {
                        file.isDirectory &&
                            (file.name == "bundled-glyphs" ||
                                file.name.startsWith("bundled-glyphs-v") ||
                                file.name.startsWith("bundled-label-font-v")) ->
                            file.deleteRecursively()
                        file.isFile && derived(file) -> file.delete()
                    }
                }
            }
            // The marker is written only after the derived files
            // are verified gone. Writing it first (old code) meant
            // one failed delete poisoned every later launch: the
            // stale style/labels/glyphs survived the update and
            // names appeared only after a clean install.
            val remaining = derivedDirs.flatMap { dir ->
                dir.listFiles()?.filter { file ->
                    (file.isDirectory &&
                        (file.name == "bundled-glyphs" ||
                            file.name.startsWith("bundled-glyphs-v") ||
                            file.name.startsWith("bundled-label-font-v"))) ||
                        (file.isFile && derived(file))
                }.orEmpty()
            }
            if (remaining.isNotEmpty()) return@runCatching true
            prefs.edit()
                .remove("place_labels_file")
                .remove("place_labels_file_key")
                .remove("last_layer_style_package")
                .putLong("derived_cache_app_version", version)
                .putInt("derived_cache_rules_version",
                    MAP_LABEL_RULES_VERSION)
                .commit()
            true
        }.getOrDefault(false)
    }

    private fun initializeAfterFirstFrame(attempt: Int) {
        if (startupReady) return
        startupWatchdog?.let { startupHandler.removeCallbacks(it) }
        val watchdog = Runnable {
            if (attempt == startupAttempt && !startupReady) {
                startupWatchdogExpired = true
            }
        }
        startupWatchdog = watchdog
        startupHandler.postDelayed(watchdog, 8000L)
        window.decorView.post {
            if (attempt != startupAttempt || startupReady) return@post
            // ANR fix (field report 2026-12-31): upgrade
            // migration deletes derived glyph/style trees and
            // commits prefs; on the main thread that froze the
            // first frame long enough for Android's
            // "isn't responding" dialog. Migration and glyph/
            // font extraction now run on a background thread;
            // only engine init returns to the main thread.
            var engineStarted = false
            fun startEngine() {
            if (engineStarted || attempt != startupAttempt ||
                startupReady) return
            engineStarted = true
            val engineReady = runCatching {
                MapLibre.getInstance(this)
                val mapRequestDispatcher = Dispatcher().apply {
                    maxRequests = 2
                    maxRequestsPerHost = 2
                }
                HttpRequestUtil.setOkHttpClient(
                    OkHttpClient.Builder()
                        .dispatcher(mapRequestDispatcher)
                        .addInterceptor { chain ->
                            val request = chain.request().newBuilder()
                                .header("User-Agent", "OfflineRoadTracker/1.1.0 (Android; com.samshua.offlineroadtracker)")
                                .build()
                            chain.proceed(request)
                        }
                        .build()
                )
            }.isSuccess
            if (!engineReady) {
                startupWatchdogExpired = true
                return
            }
            // Speech is useful, never a startup gate: its failure
            // must not stop the four offline layers opening.
            runCatching {
                arabicTts = TextToSpeech(this) { status ->
                    if (status == TextToSpeech.SUCCESS) {
                        val result = arabicTts?.setLanguage(Locale("ar"))
                        ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                            result != TextToSpeech.LANG_NOT_SUPPORTED
                    }
                }
            }
            // The real MapLibre resources database is
            // mbgl-offline.db in filesDir; its ambient cache can
            // hold stale glyph/label resources keyed by URL.
            // Keeping data across uninstall/reinstall also keeps
            // the migration marker, so gating any purge on an
            // upgrade never removed those entries (field report:
            // no labels even after deleting the version and
            // keeping data). Finish startup only after the
            // ambient cache is disabled below, so the map can
            // never fetch glyphs from it first and lose every
            // label for the session. A timeout proceeds anyway:
            // a slow disable must not hang startup.
            var startupFinished = false
            var glyphsReady = true
            var ambientDone = false
            // Local functions must be declared before use in
            // Kotlin: finishStartup is defined first, then the
            // gate that calls it (compile error otherwise).
            fun finishStartup() {
                if (startupFinished || attempt != startupAttempt) return
                startupFinished = true
                startupWatchdog?.let { startupHandler.removeCallbacks(it) }
                startupWatchdogExpired = false
                startupReady = true
            }
            fun maybeFinishStartup() {
                if (glyphsReady && ambientDone) finishStartup()
            }
            // Bundled glyphs extracted and byte-verified BEFORE
            // the map composition starts: a first style applied
            // while its glyph directory was still missing or
            // half-extracted drew geometry with no name at all,
            // and only a pack redownload (a different style)
            // ever reapplied it (field report). The 20 s timeout
            // below still proceeds if extraction stalls.
            // Ambient cache left at its default: disabling it
            // (size 0) and clearing it raced/emptied the glyph
            // and label resources MapLibre fetches, leaving an
            // empty map after update (field report 2026-12-31).
            // Versioned glyph/label URLs already prevent stale
            // entries across upgrades.
            ambientDone = true
            maybeFinishStartup()
            } // startEngine
            Thread {
                runCatching { migrateDerivedCachesOnUpgrade() }
                runCatching {
                    // Drop previous launches' label symlinks so a
                    // restored style pointing at them is rejected
                    // and rebuilt with this launch's fresh URLs.
                    filesDir.listFiles()?.forEach { file ->
                        if (java.nio.file.Files.isSymbolicLink(file.toPath()) &&
                            !file.name.contains(LabelLaunchStamp.value) &&
                            (file.name.startsWith("bundled-glyphs-v") ||
                                file.name.startsWith("place-labels-launch-"))) {
                            file.delete()
                        }
                        if (file.isDirectory &&
                            file.name.startsWith("bundled-label-font-v") &&
                            !file.name.contains(LabelLaunchStamp.value) &&
                            file.name.split('-').size > 5) {
                            file.listFiles()?.forEach { it.delete() }
                            file.delete()
                        }
                    }
                    val manager = OfflineMapPackageManager(this)
                    manager.bundledGlyphsDirectory()
                    manager.bundledLabelFontFile()
                }
                startupHandler.post { startEngine() }
            }.start()
            // A stalled extraction must not hang startup: after
            // 20 s the engine starts anyway (guarded once).
            startupHandler.postDelayed({ startEngine() }, 20000L)
        }
    }

    private fun currentAppVersionCode(): Long =
        currentAppVersionCode(this)

    private fun currentAppVersionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    }.getOrDefault("")

    private fun installStartupCrashCapture() {
        val reportFile = java.io.File(filesDir, "startup-crash-report.txt")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val trace = java.io.StringWriter()
            error.printStackTrace(java.io.PrintWriter(trace))
            runCatching {
                reportFile.writeText(
                    "Offline Road Tracker startup crash\n" +
                        "App version: ${currentAppVersionName()}\n" +
                        "App versionCode: ${currentAppVersionCode()}\n" +
                        "Android: ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT})\n" +
                        "Thread: ${thread.name}\n\n" + trace.toString(),
                    Charsets.UTF_8
                )
            }
            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, error)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installStartupCrashCapture()
        val crashReportFile = java.io.File(filesDir, "startup-crash-report.txt")
        var previousCrashReport by mutableStateOf<String?>(null)
        var crashReportChecked by mutableStateOf(false)
        setVolumeControlStream(AudioManager.STREAM_MUSIC)
        setContent {
            MaterialTheme {
                val report = previousCrashReport
                when {
                    !report.isNullOrBlank() -> {
                        Surface(Modifier.fillMaxSize()) {
                            Column(
                                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("تم رصد توقف في التشغيل السابق")
                                Text("انسخ التقرير وأرسله لي لتحديد سبب الإغلاق بدقة:")
                                SelectionContainer { Text(report) }
                                Button(onClick = {
                                    val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                        as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(
                                        android.content.ClipData.newPlainText(
                                            "Startup crash report", report
                                        )
                                    )
                                }) { Text("نسخ تقرير الخطأ") }
                                OutlinedButton(onClick = {
                                    // Delete synchronously and continue in this
                                    // same launch. The old code deleted on a
                                    // side thread then recreated at once, so
                                    // the same report could be read again and
                                    // block every start.
                                    runCatching { crashReportFile.delete() }
                                    previousCrashReport = null
                                    crashReportChecked = true
                                    initializeAfterFirstFrame(startupAttempt)
                                }) { Text("تشغيل التطبيق الآن") }
                            }
                        }
                    }
                    !crashReportChecked || !startupReady -> {
                        Surface(Modifier.fillMaxSize()) {
                            Column(
                                Modifier.fillMaxSize().padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("مسجّل الطريق")
                                Spacer(Modifier.height(16.dp))
                                CircularProgressIndicator()
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    if (startupWatchdogExpired) {
                                        "تأخر بدء الخريطة. لن تُحذف خرائطك أو أسماؤك أو طرقك."
                                    } else {
                                        "جارٍ فتح آخر طبقة ومكان..."
                                    }
                                )
                                if (startupWatchdogExpired) {
                                    Spacer(Modifier.height(16.dp))
                                    Button(onClick = {
                                        startupWatchdogExpired = false
                                        startupAttempt++
                                        initializeAfterFirstFrame(startupAttempt)
                                    }) { Text("إعادة المحاولة") }
                                }
                            }
                        }
                    }
                    else -> RoadTrackerApp(
                        onSpeak = { message ->
                            val speechEnabled = getSharedPreferences(
                                "app_settings", android.content.Context.MODE_PRIVATE
                            ).getBoolean("voice_enabled", true)
                            if (speechEnabled && ttsReady) {
                                arabicTts?.speak(
                                    message, TextToSpeech.QUEUE_FLUSH, null, "road-guide"
                                )
                            }
                        },
                        voiceAvailable = ttsReady,
                        ambientCacheClearedTick = ambientCacheClearedTick
                    )
                }
            }
        }
        Thread {
            val report = runCatching {
                val saved = crashReportFile.takeIf { it.isFile }
                    ?.readText(Charsets.UTF_8)?.take(20000)
                // A report written by an older app version (or by a
                // version before reports carried a versionCode) must not
                // block the fixed update: clear it and start normally.
                // Only a crash from this exact version is shown.
                val savedCode = saved?.let {
                    Regex("""App versionCode: (\d+)""").find(it)
                        ?.groupValues?.getOrNull(1)?.toLongOrNull()
                }
                if (!saved.isNullOrBlank() &&
                    (savedCode == null || savedCode < currentAppVersionCode())
                ) {
                    runCatching { crashReportFile.delete() }
                    null
                } else {
                    saved
                }
            }.getOrNull()
            startupHandler.post {
                previousCrashReport = report
                crashReportChecked = true
                if (report.isNullOrBlank()) {
                    initializeAfterFirstFrame(startupAttempt)
                }
            }
        }.start()
    }

    override fun onDestroy() {
        startupWatchdog?.let { startupHandler.removeCallbacks(it) }
        arabicTts?.stop()
        arabicTts?.shutdown()
        arabicTts = null
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RoadTrackerApp(
    onSpeak: (String) -> Unit,
    voiceAvailable: Boolean,
    ambientCacheClearedTick: Int
) {
    val context = LocalContext.current
    var offlineDownloadWorkInfos by remember { mutableStateOf<List<WorkInfo>>(emptyList()) }
    DisposableEffect(context) {
        val downloadWorkLiveData = WorkManager.getInstance(context)
            .getWorkInfosByTagLiveData(OfflineAssetDownloadWorker.TAG_OFFLINE_ASSET_DOWNLOAD)
        val observer = Observer<List<WorkInfo>> { workInfos ->
            offlineDownloadWorkInfos = workInfos.orEmpty()
        }
        downloadWorkLiveData.observeForever(observer)
        onDispose { downloadWorkLiveData.removeObserver(observer) }
    }
    var showLayers by remember { mutableStateOf(false) }
    var offlineMapRunning by remember { mutableStateOf(false) }
    val offlineMapDownloader = remember(context) { OfflineMapRegionDownloader(context) }
    var savedOfflineRegions by remember { mutableStateOf<List<OfflineMapRegionInfo>>(emptyList()) }
    var offlineRegionsMessage by remember { mutableStateOf("لم يتم تحميل قائمة المناطق بعد") }
    var regionPendingDelete by remember { mutableStateOf<OfflineMapRegionInfo?>(null) }
    var clearAreaPendingDelete by remember { mutableStateOf<ClearAreaInfo?>(null) }
    var clearAreaPendingRename by remember { mutableStateOf<ClearAreaInfo?>(null) }
    var clearAreaRenameDraft by remember { mutableStateOf("") }
    var wholeOmanConfirm by remember { mutableStateOf(false) }
    // Bumped when returning to a downloaded area so the map style
    // is rebuilt and reapplied even if the same area and layer were
    // already selected (field report: clarity vanished on return).
    var clearAreaStyleTick by remember { mutableIntStateOf(0) }
    // Late ambient-cache clear (after startup proceeded): rebuild
    // and reapply the style so labels fetch fresh glyphs.
    LaunchedEffect(ambientCacheClearedTick) {
        if (ambientCacheClearedTick > 0) clearAreaStyleTick++
    }
    val offlineRegionManager = remember(context) { OfflineMapRegionManager(context) }
    fun refreshOfflineRegions() {
        offlineRegionManager.list(
            onRegions = {
                savedOfflineRegions = it
                offlineRegionsMessage = if (it.isEmpty()) "لا توجد مناطق محفوظة حتى الآن" else "عدد المناطق المحفوظة: ${it.size}"
            },
            onError = { offlineRegionsMessage = "تعذر قراءة المناطق المحفوظة: $it" }
        )
    }
    val clearAreaManager = remember(context) { ClearAreaImageryManager(context) }
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // A clear-area download persisted before process death
        // resumes here, missing tiles only, never from zero.
        ClearAreaDownloadService.resumeIfPending(context)
    }
    var clearAreas by remember { mutableStateOf<List<ClearAreaInfo>>(emptyList()) }
    var clearAreaStatus by remember {
        mutableStateOf(
            ClearAreaImageryManager.downloadStatus.ifBlank {
                "لا توجد مناطق واضحة منزّلة بعد"
            }
        )
    }
    var clearAreaProgress by remember {
        mutableFloatStateOf(ClearAreaImageryManager.downloadProgress)
    }
    var clearAreaRunning by remember {
        mutableStateOf(ClearAreaImageryManager.downloadRunning)
    }
    LaunchedEffect(Unit) {
        if (!clearAreaRunning) {
            clearAreaRunning = withContext(Dispatchers.IO) {
                ClearAreaDownloadService.hasPending(context)
            }
        }
    }
    var showAreaSelection by remember { mutableStateOf(false) }
    // Centre of the square being downloaded, so «الذهاب إلى الخريطة»
    // in settings reopens the same square and its progress.
    var clearAreaDownloadCenterLat by remember {
        mutableStateOf(ClearAreaImageryManager.downloadCenterLat)
    }
    var clearAreaDownloadCenterLon by remember {
        mutableStateOf(ClearAreaImageryManager.downloadCenterLon)
    }
    val appPreferences = remember {
        context.getSharedPreferences("app_settings", android.content.Context.MODE_PRIVATE)
    }
    // Hilal: closing the app must reopen on the same layer and the
    // same place, with no delayed layer and no jump to a default
    // view. Camera and layer are therefore saved immediately while
    // moving, committed when movement settles and again on pause,
    // and the last applied offline style is kept on disk so the
    // first frame after reopening is already that layer. A missing
    // or corrupt record falls back safely to the Oman view.
    // Hilal: screen off while the app runs showed "isn't responding".
    // UI polling must sleep while paused/stopped; recording and
    // downloads keep running in their foreground services.
    var appResumed by remember { mutableStateOf(true) }
    var lastAppliedStyleJson by remember { mutableStateOf<String?>(null) }
    // Tick the on-screen style was applied for. A rebuild tick
    // (late ambient clear, clear area, label heal) must reapply
    // even an identical style: the old identical-style early
    // return silently defeated every such rebuild, so a session
    // whose first glyph fetch failed stayed label-less until a
    // pack redownload changed the style text (field report).
    var lastAppliedStyleTick by remember { mutableIntStateOf(-1) }
    val labelHealAttempted = remember { mutableMapOf<String, Int>() }
    val labelWatchdogActive = remember { mutableSetOf<String>() }
    var lastCameraSaveAt by remember { mutableLongStateOf(0L) }
    fun persistLastMapView(map: MapLibreMap, commitNow: Boolean = false) {
        val camera = map.cameraPosition
        val target = camera.target ?: return
        if (!target.latitude.isFinite() || !target.longitude.isFinite() ||
            target.latitude !in -90.0..90.0 ||
            target.longitude !in -180.0..180.0 ||
            !camera.zoom.isFinite() || !camera.bearing.isFinite() ||
            !camera.tilt.isFinite()
        ) return
        val latBits = target.latitude.toBits()
        val lonBits = target.longitude.toBits()
        val zoomBits = camera.zoom.coerceIn(0.0, 20.0).toBits()
        val bearingBits = camera.bearing.toBits()
        val tiltBits = camera.tilt.coerceIn(0.0, 60.0).toBits()
        fun editor() = appPreferences.edit()
            .putLong("last_map_latitude_bits", latBits)
            .putLong("last_map_longitude_bits", lonBits)
            .putLong("last_map_zoom_bits", zoomBits)
            .putLong("last_map_bearing_bits", bearingBits)
            .putLong("last_map_tilt_bits", tiltBits)
        // commit() blocks on disk; never on the main thread, least
        // of all in onPause/onStop when the screen goes off.
        if (commitNow) Thread { runCatching { editor().commit() } }.start()
        else editor().apply()
    }
    fun restoredLastCamera(): CameraPosition {
        val latitude = Double.fromBits(
            appPreferences.getLong("last_map_latitude_bits", Double.NaN.toBits())
        )
        val longitude = Double.fromBits(
            appPreferences.getLong("last_map_longitude_bits", Double.NaN.toBits())
        )
        val zoom = Double.fromBits(
            appPreferences.getLong("last_map_zoom_bits", Double.NaN.toBits())
        )
        val bearing = Double.fromBits(
            appPreferences.getLong("last_map_bearing_bits", 0.0.toBits())
        )
        val tilt = Double.fromBits(
            appPreferences.getLong("last_map_tilt_bits", 0.0.toBits())
        )
        return if (latitude.isFinite() && longitude.isFinite() && zoom.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
        ) {
            CameraPosition.Builder()
                .target(LatLng(latitude, longitude))
                .zoom(zoom.coerceIn(0.0, 20.0))
                .bearing(if (bearing.isFinite()) bearing else 0.0)
                .tilt(if (tilt.isFinite()) tilt.coerceIn(0.0, 60.0) else 0.0)
                .build()
        } else {
            CameraPosition.Builder()
                .target(LatLng(23.5880, 58.3829))
                .zoom(6.0)
                .build()
        }
    }
    // A saved/disk style that points at a deleted labels, glyph,
    // pack or clear-area file can leave MapLibre on a black screen
    // with no callback at all. Reject it before handing it over so
    // the layer rebuilds from the packs that are really present.
    fun styleFileReferencesExist(json: String): Boolean =
        // Raw string, no backslash before the closing bracket:
        // the old pattern escaped that bracket, so Android ICU
        // threw PatternSyntaxException (missing closing bracket)
        // from cachedLayerStyle and the app exited by itself.
        // A style check must degrade to "rebuild", never crash.
        runCatching {
            val pattern = Regex("""file://([^"\s]+)""")
            pattern.findAll(json).all { match ->
                val rawPath = match.groupValues[1]
                    .substringBefore("{")
                    .trimEnd('/')
                rawPath.isBlank() || java.io.File(rawPath).exists()
            }
        }.getOrDefault(false)
    // A style without glyphs or without the shared place-label
    // source/layers draws geometry with every name missing
    // (field report: all map names disappeared, map empty).
    // Such a style must never be restored or served from any
    // cache; it is rebuilt instead, in all four layers.
    fun styleHasAllLabels(json: String): Boolean =
        // Glyph path must belong to THIS app version (or an
        // installed pack): a restored style pointing at a
        // previous version's bundled-glyphs directory, deleted
        // by migration, draws geometry with zero names and only
        // a pack redownload (new style text) ever replaced it
        // (field report 2026-12-31).
        (json.contains(
            "bundled-glyphs-v" + MAP_LABEL_RULES_VERSION + "-" +
                currentAppVersionCode(context) + "-" +
                LabelLaunchStamp.value + "/") ||
            json.contains("/glyphs/{fontstack}/{range}.pbf")) &&
        json.contains("\"glyphs\":\"file://") &&
            json.contains("\"offline-place-labels\"") &&
            (4..12).all { bucket ->
                json.contains("\"offline-place-labels-" + bucket + "\"")
            } &&
            json.contains("NotoSansRegular") &&
            json.contains("\"font-faces\"") &&
            json.contains("label-font.ttf") &&
            json.contains("U+0000-024F") &&
            json.contains("\"mapLabelRulesVersion\":" + MAP_LABEL_RULES_VERSION)
    fun lastLayerStyleFile(): java.io.File =
        java.io.File(context.filesDir, "last-offline-layer-style.json")
    fun readLastLayerStyle(packageId: String?): String? {
        if (packageId.isNullOrBlank() ||
            appPreferences.getString("last_layer_style_package", null) != packageId
        ) return null
        // Per-launch label URLs mean last launch's saved style
        // is always rejected; reading megabytes and regex-
        // checking every file reference on the main thread to
        // discover that froze opening (ANR field report).
        // The launch stamp in prefs decides without any read.
        if (appPreferences.getString("last_layer_style_launch", null) !=
            LabelLaunchStamp.value) return null
        return runCatching {
            val file = lastLayerStyleFile()
            if (file.length() !in 1_000..8_000_000) return@runCatching null
            val json = file.readText(Charsets.UTF_8)
            // Validate by markers only: parsing the whole style into
            // a JSONObject tree at startup doubled its heap beside
            // the string MapLibre is about to parse itself (OOM).
            if (json.contains("\"version\":8") &&
                json.contains("\"sources\"") && json.contains("\"layers\"") &&
                styleHasAllLabels(json) &&
                styleFileReferencesExist(json)
            ) json else null
        }.getOrNull()
    }
    fun persistLastLayerStyle(packageId: String, styleJson: String) {
        Thread {
            runCatching {
                val file = lastLayerStyleFile()
                val tmp = java.io.File(context.filesDir, file.name + ".tmp")
                tmp.writeText(styleJson, Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                appPreferences.edit()
                    .putString("last_layer_style_package", packageId)
                    .putString("last_layer_style_launch",
                        LabelLaunchStamp.value)
                    .commit()
            }
        }.start()
    }
    // Downloaded clear areas always work in satellite/hybrid with
    // no enable toggle (Hilal's order): «عرض المنطقة» only moves
    // the map to the area. The old single active-area preference
    // is dropped so no area can stay switched off.
    LaunchedEffect(Unit) {
        appPreferences.edit().remove("active_clear_area_id").apply()
        clearAreas = withContext(Dispatchers.IO) { clearAreaManager.list() }
    }
    // The download lives in process-wide manager state, not in this
    // composition: closing the selection, opening settings, returning
    // to the map, reopening the selection and switching layers only
    // resync the UI here. Only the explicit cancel button stops it.
    LaunchedEffect(Unit) {
        while (true) {
            if (!appResumed) { delay(5000); continue }
            if (ClearAreaImageryManager.downloadRunning) {
                clearAreaRunning = true
                clearAreaProgress = ClearAreaImageryManager.downloadProgress
                if (ClearAreaImageryManager.downloadStatus.isNotBlank()) {
                    clearAreaStatus = ClearAreaImageryManager.downloadStatus
                }
                clearAreaDownloadCenterLat =
                    ClearAreaImageryManager.downloadCenterLat
                clearAreaDownloadCenterLon =
                    ClearAreaImageryManager.downloadCenterLon
            } else if (clearAreaRunning) {
                if (ClearAreaDownloadService.hasPending(context)) {
                    // Foreground service is between auto-resume
                    // attempts: still running, partial preserved.
                    if (ClearAreaImageryManager.downloadStatus.isNotBlank()) {
                        clearAreaStatus = ClearAreaImageryManager.downloadStatus
                    }
                } else {
                    clearAreaRunning = false
                    clearAreaProgress = ClearAreaImageryManager.downloadProgress
                    if (ClearAreaImageryManager.downloadStatus.isNotBlank()) {
                        clearAreaStatus = ClearAreaImageryManager.downloadStatus
                    }
                    clearAreas = withContext(Dispatchers.IO) { clearAreaManager.list() }
                    if (ClearAreaImageryManager.completedAreaId != null) {
                        // Newly downloaded area joins every other
                        // downloaded area on the map at once.
                        clearAreaStyleTick++
                        showAreaSelection = false
                    }
                }
            }
            delay(500)
        }
    }
    // Hilal's notice: pressing the visible-area download before the
    // complete Oman pack is installed shows this for 3 seconds only.
    var showCompletePackNotice by remember { mutableStateOf(false) }
    var completePackNoticeTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(completePackNoticeTick) {
        if (completePackNoticeTick > 0) {
            showCompletePackNotice = true
            delay(3000)
            showCompletePackNotice = false
        }
    }
    var selectionSideKm by remember { mutableFloatStateOf(25f) }
    var selectionConfirmLarge by remember { mutableStateOf(false) }
    var selectionPanelHeightPx by remember { mutableIntStateOf(0) }
    // Hilal: the selection panel hides/shows by tapping it, like the
    // trip-recording panel, so the square is never behind the panel.
    var selectionPanelExpanded by remember { mutableStateOf(true) }
    // Frozen expanded-panel reserve: collapse/expand must never move
    // the square anchor, camera, bearing, tilt or zoom (Hilal).
    var selectionAnchorPanelHeightPx by remember { mutableIntStateOf(0) }
    var selectionMapPaddingPx by remember { mutableIntStateOf(-1) }
    var selectionInitialFitDone by remember { mutableStateOf(false) }
    var cameraTick by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    // Settings is an in-activity overlay, never a separate Dialog
    // window: after locking the phone during a download the Dialog
    // window came back with stale bounds as a clipped sheet floating
    // over the map (Hilal screenshot). The resume tick remounts the
    // overlay on unlock so it relayouts full-screen; the hoisted
    // scroll state and the download itself survive the remount.
    var settingsResumeTick by remember { mutableIntStateOf(0) }
    val settingsScrollState = rememberScrollState()
    var showSearch by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }
    var voiceEnabled by remember {
        mutableStateOf(appPreferences.getBoolean("voice_enabled", true))
    }
    // Single guarded entry point for spoken navigation guidance.
    // It must stay declared before any UI or guidance call site:
    // build 1.60.0 failed with an unresolved navigationVoice.
    val navigationVoice: (String) -> Unit = { message ->
        if (voiceEnabled && voiceAvailable) onSpeak(message)
    }
    var travelMode by remember {
        mutableStateOf(appPreferences.getString("travel_mode", "walking") ?: "walking")
    }
    var mapAppearance by remember {
        mutableStateOf(appPreferences.getString("map_appearance", "day") ?: "day")
    }
    var distanceUnit by remember {
        mutableStateOf(appPreferences.getString("distance_unit", "km") ?: "km")
    }
    var speedUnit by remember {
        mutableStateOf(appPreferences.getString("speed_unit", "kmh") ?: "kmh")
    }
    var locationMessage by remember { mutableStateOf("الخريطة جاهزة") }
    var tripRecording by remember { mutableStateOf(false) }
    var tripPaused by remember { mutableStateOf(false) }
    var showRouteNameDialog by remember { mutableStateOf(false) }
    var showDiscardRouteDialog by remember { mutableStateOf(false) }
    var displayedSavedTrip by remember { mutableStateOf<TripSummary?>(null) }
    var returnGuidanceTrip by remember { mutableStateOf<TripSummary?>(null) }
    var returnFullRoutePoints by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var returnCumulativeMeters by remember { mutableStateOf<List<Double>>(emptyList()) }
    var returnWaypoints by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var returnWaypointIndex by remember { mutableIntStateOf(0) }
    var returnNearestIndex by remember { mutableIntStateOf(0) }
    var returnProgressArcMeters by remember { mutableStateOf<Double?>(null) }
    var returnProgressPoint by remember { mutableStateOf<LatLng?>(null) }
    var returnWaypointCumulativeMeters by remember {
        mutableStateOf<List<Double>>(emptyList())
    }
    var returnStatus by remember { mutableStateOf("") }
    var returnRemainingMeters by remember { mutableFloatStateOf(0f) }
    var returnLocationPoint by remember { mutableStateOf<LatLng?>(null) }
    var returnTravelPoints by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    // One stable-fix gate per live trip: stale, inaccurate or
    // impossible-jump provider fixes never reach the dot, guidance
    // or travel history (Hilal: dot jumped far, direction changed
    // with map rotation, as in the Guardian).
    val returnLocationFilter = remember { StableLocationFilter() }
    val goToLocationFilter = remember { StableLocationFilter() }
    val returnDotSmoother = remember { DisplayLocationSmoother() }
    val goToDotSmoother = remember { DisplayLocationSmoother() }
    // One writer for the recording dot: the instant listener.
    // The one-second service poll used to overwrite it with the
    // older profile fix, snapping the dot and line head back
    // every second - the rubber dance in Hilal's video.
    var lastInstantDotAtMs by remember { mutableLongStateOf(0L) }
    // True GPS course while moving and this recording's instant
    // travel points: the heading source for the first seconds.
    var liveCourseBearing by remember { mutableStateOf<Double?>(null) }
    var recordingTravelPoints by remember {
        mutableStateOf<List<LatLng>>(emptyList())
    }
    // Confirmed line head while recording: null while Hilal is
    // still (dot alone, no jitter tail), the moving dot once
    // real movement is confirmed, frozen at the confirmed end
    // when he stops again (Hilal screenshot 2026-12-31).
    var recordingConfirmedHeadPoint by remember {
        mutableStateOf<LatLng?>(null)
    }
    // After arriving at the start on return, the dot keeps
    // moving live beyond the start instead of freezing there
    // when the return listener stops (Hilal 2026-12-31).
    var liveDotAfterReturn by remember { mutableStateOf(false) }
    var returnLastSpokenKey by remember { mutableStateOf("") }
    var returnLastSpokenAt by remember { mutableLongStateOf(0L) }
    // Hilal's next step: direction to a chosen point/place along
    // a real street route (dirt shortcut only when mapped and
    // labelled), entirely offline. His clarification: voice is
    // stopped only at the beginning of route drawing; during
    // travel it guides turns, off-route, arrival and pause/resume,
    // while every message also stays written.
    var goToTargetName by remember { mutableStateOf("") }
    var goToTargetPoint by remember { mutableStateOf<LatLng?>(null) }
    var goToStatus by remember { mutableStateOf("") }
    var goToDistanceMeters by remember { mutableFloatStateOf(0f) }
    var goToBearingDegrees by remember { mutableFloatStateOf(0f) }
    var goToLocationPoint by remember { mutableStateOf<LatLng?>(null) }
    var goToPreviousPoint by remember { mutableStateOf<LatLng?>(null) }
    var goToRoutePoints by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    var goToCumulativeMeters by remember { mutableStateOf<List<Double>>(emptyList()) }
    var goToRouteTurns by remember { mutableStateOf<List<RoadRouteTurn>>(emptyList()) }
    var goToRouteKind by remember { mutableStateOf("") }
    var goToTravelMode by remember {
        mutableStateOf(RouteTravelMode.fromKey(travelMode))
    }
    var goToEstimatedSeconds by remember { mutableLongStateOf(0L) }
    var goToRouteDistanceMeters by remember { mutableFloatStateOf(0f) }
    var goToComputeGeneration by remember { mutableIntStateOf(0) }
    var goToComputing by remember { mutableStateOf(false) }
    var goToPaused by remember { mutableStateOf(false) }
    var goToVoiceArmed by remember { mutableStateOf(false) }
    // Where the route was drawn: voice stays silent at the
    // beginning in all three modes (walking, cars, cycling) and
    // arms only once Hilal has actually travelled from there.
    // Arming immediately after the first written refresh let the
    // next location fix speak the remaining distance at the
    // start in walking/cycling (field report).
    var goToDrawPoint by remember { mutableStateOf<LatLng?>(null) }
    var goToLastSpokenKey by remember { mutableStateOf("") }
    var goToLastSpokenAt by remember { mutableLongStateOf(0L) }
    val savedDirectionsPreferences = remember {
        context.getSharedPreferences("saved_directions", android.content.Context.MODE_PRIVATE)
    }
    var savedDirections by remember { mutableStateOf<List<SavedDirection>>(emptyList()) }
    var savedDirectionsLoaded by remember { mutableStateOf(false) }
    fun loadSavedDirections(): List<SavedDirection> = runCatching {
        val array = JSONArray(savedDirectionsPreferences.getString("items", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val lat = item.optDouble("latitude", Double.NaN)
            val lon = item.optDouble("longitude", Double.NaN)
            if (!lat.isFinite() || !lon.isFinite()) null else SavedDirection(
                item.optLong("id", index.toLong()),
                // Migration: طيرق جبرين becomes طريق جبرين.
                correctRoadNameTypo(item.optString("name")),
                lat, lon, item.optString("routeKind"),
                item.optDouble("distanceMeters", 0.0).toFloat(),
                RouteTravelMode.fromKey(item.optString("travelMode")).key,
                item.optLong("estimatedSeconds", 0L))
        }.distinctBy { savedDirectionContentKey(it) }
    }.getOrDefault(emptyList())
    var savedDirectionBeingRenamed by remember { mutableStateOf<SavedDirection?>(null) }
    var savedDirectionNameDraft by remember { mutableStateOf("") }
    var savedDirectionPendingDelete by remember { mutableStateOf<SavedDirection?>(null) }
    fun persistSavedDirections(items: List<SavedDirection>) {
        val uniqueItems = items.distinctBy { savedDirectionContentKey(it) }
        val safeItems = if (savedDirectionsLoaded) uniqueItems else {
            val loaded = loadSavedDirections()
            (loaded.filterNot { old -> uniqueItems.any { it.id == old.id } } + uniqueItems)
                .distinctBy { savedDirectionContentKey(it) }
        }
        savedDirectionsLoaded = true
        val array = JSONArray()
        safeItems.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id); put("name", item.name)
                put("latitude", item.latitude); put("longitude", item.longitude)
                put("routeKind", item.routeKind)
                put("distanceMeters", item.distanceMeters.toDouble())
                put("travelMode", item.travelMode)
                put("estimatedSeconds", item.estimatedSeconds)
            })
        }
        savedDirectionsPreferences.edit().putString("items", array.toString()).apply()
        savedDirections = safeItems
    }
    // Persist the طيرق -> طريق migration once so the corrected
    // saved-direction name stays corrected on the phone.
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { loadSavedDirections() }
        if (!savedDirectionsLoaded) {
            savedDirections = loaded
            savedDirectionsLoaded = true
            val rawItems = withContext(Dispatchers.IO) {
                savedDirectionsPreferences.getString("items", "[]") ?: "[]"
            }
            if (rawItems.contains("طيرق")) persistSavedDirections(loaded)
        }
    }
    var showDirectionNameDialog by remember { mutableStateOf(false) }
    var directionNameDraft by remember { mutableStateOf("") }
    fun saveCurrentDirection(chosenName: String = "") {
        val target = goToTargetPoint ?: return
        val item = SavedDirection(
            System.currentTimeMillis(),
            correctRoadNameTypo(chosenName.trim().ifBlank { goToTargetName }),
            target.latitude, target.longitude,
            goToRouteKind, goToDistanceMeters,
            goToTravelMode.key, goToEstimatedSeconds)
        persistSavedDirections(
            savedDirections.filterNot {
                kotlin.math.abs(it.latitude - item.latitude) < 0.0001 &&
                    kotlin.math.abs(it.longitude - item.longitude) < 0.0001 &&
                    it.travelMode == item.travelMode
            } + item)
        locationMessage = "حُفظ اتجاه " + goToTravelMode.arabicLabel +
            " إلى " + item.name + " في «اتجاهات محفوظة» بالإعدادات"
    }
    var goToNoRoute by remember { mutableStateOf(false) }
    var goToNearestIndex by remember { mutableIntStateOf(0) }
    var goToProgressArcMeters by remember { mutableStateOf<Double?>(null) }
    var goToProgressPoint by remember { mutableStateOf<LatLng?>(null) }
    var goToComputedAt by remember { mutableLongStateOf(0L) }
    var tripPendingDelete by remember { mutableStateOf<TripSummary?>(null) }
    var showDeleteRouteDialog by remember { mutableStateOf(false) }
    var showSavedTrips by remember { mutableStateOf(false) }
    var routeNameDraft by remember { mutableStateOf("") }
    var routeModeDraft by remember { mutableStateOf("walking") }
    var tripBeingRenamed by remember { mutableStateOf<TripSummary?>(null) }
    var tripRenameDraft by remember { mutableStateOf("") }
    var tripRenameModeDraft by remember { mutableStateOf("walking") }
    var recordingFollowZoomDone by remember { mutableStateOf(false) }
    var headingUpBearing by remember { mutableStateOf<Double?>(null) }
    var tripPanelExpanded by remember { mutableStateOf(true) }
    // Measured height of the trip panel (expanded or collapsed),
    // so the follow camera keeps the blue dot above its real top
    // edge in recording, direction and return alike (Hilal video:
    // the dot returned behind the panel in all three modes).
    var tripPanelHeightPx by remember { mutableIntStateOf(0) }
    // Tallest expanded trip panel measured this session. The dot
    // anchor reserves this height even while the panel is hidden,
    // so collapsing/expanding never moves the anchor (Hilal: after
    // hiding the panel the dot went down, above centre, down,
    // above centre repeatedly to the end of the route).
    var tripPanelExpandedHeightPx by remember { mutableIntStateOf(0) }
    // Deliberate dot cycles (Hilal): panel hidden - the dot
    // resets to the bottom, walks up above centre, resets down,
    // repeats; panel open - the dot starts above the panel,
    // walks up to before the top map strip, resets down to the
    // same place above the panel, repeats. Toggling the panel
    // starts the matching cycle at once.
    var collapsedCycleResetPending by remember { mutableStateOf(true) }
    var collapsedCycleLastResetAt by remember { mutableLongStateOf(0L) }
    var dotCyclePanelExpanded by remember {
        mutableStateOf<Boolean?>(null)
    }
    var dotCycleMode by remember { mutableStateOf<String?>(null) }
    var tripSeconds by remember { mutableIntStateOf(0) }
    var tripDistanceMeters by remember { mutableFloatStateOf(0f) }
    // Measured instant distance; the shown counter walks to it
    // smoothly metre by metre instead of jumping in batches.
    var tripDistanceTargetMeters by remember { mutableFloatStateOf(0f) }
    // After saving, the route stays drawn on the map; hiding it
    // is from Settings only (Hilal 2026-12-31).
    var savedRouteKeptOnMap by remember { mutableStateOf(false) }
    var tripSpeedKmh by remember { mutableFloatStateOf(0f) }
    var showAccuracySettings by remember { mutableStateOf(false) }
    var recordingAccuracy by remember {
        mutableStateOf(RecordingAccuracy.fromId(appPreferences.getString(RecordingAccuracy.KEY, null)))
    }
    // Real measured GPS accuracy radius (metres), -1 = no fix measured yet.
    var liveAccuracyMeters by remember { mutableFloatStateOf(-1f) }
    var liveAccuracyAt by remember { mutableLongStateOf(0L) }
    var routeVisible by remember { mutableStateOf(appPreferences.getBoolean("route_visible", true)) }
    var routePoints by remember { mutableStateOf<List<LatLng>>(emptyList()) }
    LaunchedEffect(tripRecording, tripPaused) {
        while (tripRecording && !tripPaused) {
            delay(100L)
            val gap = tripDistanceTargetMeters - tripDistanceMeters
            if (gap > 0f) {
                val step = maxOf(0.12f, tripSpeedKmh / 3.6f * 0.15f)
                tripDistanceMeters += minOf(gap, step)
            }
        }
    }
    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    var mapStyleReady by remember { mutableStateOf(false) }
    var mapStartupTimedOut by remember { mutableStateOf(false) }
    // A style build is progress, not a failure. First activation
    // of a layer after the complete pack legitimately builds its
    // style and labels, and a transient load failure during the
    // pack swap rebuilds itself; Hilal saw the delayed-layer card
    // appear then vanish in both cases. The watchdog therefore
    // measures from the latest load/rebuild/install change and
    // only reports a genuine, sustained failure.
    var mapStyleLoadGeneration by remember { mutableIntStateOf(0) }
    var mapStyleLoadStartedAt by remember {
        mutableLongStateOf(System.currentTimeMillis())
    }
    var mapStyleLoadInProgress by remember { mutableStateOf(false) }
    var mapStyleEverReady by remember { mutableStateOf(false) }
    fun beginMapStyleLoad() {
        mapStyleLoadGeneration++
        mapStyleLoadStartedAt = System.currentTimeMillis()
        mapStyleLoadInProgress = true
        mapStartupTimedOut = false
    }
    LaunchedEffect(mapStyleReady) {
        if (mapStyleReady) {
            mapStyleEverReady = true
            mapStyleLoadInProgress = false
            mapStartupTimedOut = false
        }
    }
    var styleFailureHandledFor by remember { mutableStateOf<String?>(null) }
    var styleSilentRecoveryFor by remember { mutableStateOf<Int?>(null) }
    var lastAppliedMaxZoom by remember { mutableStateOf<Double?>(null) }
    // Identity of the downloaded-area set: any download, upgrade
    // or delete changes it and rebuilds satellite/hybrid styles
    // with every area present.
    val clearAreasSignature = clearAreas.filter { it.tileCount > 0 }
        .joinToString(",") { it.id + "@" + it.tileCount + "@" + it.bytes }
    // Build true alpha-feathered boundary tiles for downloaded
    // areas in the background; when ready the style rebuilds and
    // the pale rectangle edge is gone at every zoom.
    LaunchedEffect(clearAreasSignature) {
        val areas = clearAreas.filter { it.tileCount > 0 }
        if (areas.isNotEmpty()) {
            clearAreaManager.ensureFeatheredAsync(areas) {
                clearAreaStyleTick++
            }
        }
    }
    var mapBearing by remember { mutableStateOf(0.0) }
    // Hilal: pinch-zooming must stay where he chose. Once his finger
    // moves the map during a location search, later fixes update the
    // blue dot only and never pull the camera back to the location.
    var locationUserMovedMap by remember { mutableStateOf(false) }
    // Compass stays visible in the interface: needle follows map bearing.
    DisposableEffect(mapInstance) {
        val map = mapInstance
        if (map == null) { onDispose { } } else {
            mapBearing = map.cameraPosition.bearing
            val listener = MapLibreMap.OnCameraMoveListener {
                val now = System.currentTimeMillis()
                if (now - lastCameraSaveAt >= 100L) {
                    mapBearing = map.cameraPosition.bearing
                    cameraTick++
                }
                if (now - lastCameraSaveAt >= 250L) {
                    lastCameraSaveAt = now
                    persistLastMapView(map)
                }
            }
            map.addOnCameraMoveListener(listener)
            val idleListener = MapLibreMap.OnCameraIdleListener {
                lastCameraSaveAt = System.currentTimeMillis()
                persistLastMapView(map, commitNow = true)
            }
            map.addOnCameraIdleListener(idleListener)
            val gestureListener = MapLibreMap.OnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                    locationUserMovedMap = true
                }
            }
            map.addOnCameraMoveStartedListener(gestureListener)
            onDispose {
                map.removeOnCameraMoveListener(listener)
                map.removeOnCameraIdleListener(idleListener)
                map.removeOnCameraMoveStartedListener(gestureListener)
            }
        }
    }
    var selectedMapCoordinate by remember { mutableStateOf<LatLng?>(null) }
    val savedPlacesPreferences = remember {
        context.getSharedPreferences("saved_places", android.content.Context.MODE_PRIVATE)
    }
    var savedPlaces by remember { mutableStateOf<List<SavedPlace>>(emptyList()) }
    var userNamesLoaded by remember { mutableStateOf(false) }
    fun loadSavedPlaces(): List<SavedPlace> = runCatching {
        val rawSnapshot = savedPlacesPreferences.getString("items", "[]") ?: "[]"
        val array = JSONArray(rawSnapshot)
        val parsed = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val lat = item.optDouble("latitude", Double.NaN)
            val lon = item.optDouble("longitude", Double.NaN)
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) null
            else SavedPlace(if (item.has("id")) item.optLong("id") else 0L,
                item.optString("name"), lat, lon,
                item.optBoolean("hidden", false),
                validWrittenNameSize(item.optDouble("textSizeSp", 14.0)),
                validWrittenNameColor(item.optString("colorHex", "#4A148C")))
        }
        // Restore/merge can leave the same written name twice
        // under different ids; drawing both stacks the halo into
        // dotted blobs around Arabic letter dots (field report).
        val unique = uniqueSavedPlaceIds(parsed)
            .distinctBy { savedPlaceContentKey(it) }
        if (unique != parsed) {
            val migrated = JSONArray()
            unique.forEach { place -> migrated.put(JSONObject().apply {
                put("id", place.id); put("name", place.name)
                put("latitude", place.latitude); put("longitude", place.longitude)
                put("hidden", place.hidden)
                put("textSizeSp", place.textSizeSp.toDouble())
                put("colorHex", place.colorHex)
            }) }
            // Never let a slow first load overwrite a restore that
            // landed while it was parsing: write the migration only
            // if the stored value is still the snapshot we read.
            if (savedPlacesPreferences.getString("items", "[]") == rawSnapshot) {
                savedPlacesPreferences.edit()
                    .putString("items", migrated.toString()).apply()
            }
        }
        unique
    }.getOrDefault(emptyList())
    var showSavedPlaces by remember { mutableStateOf(false) }
    var showAllSavedNames by remember { mutableStateOf(false) }
    var savedPlaceFilter by remember { mutableStateOf("") }
    var savedPlacePendingDelete by remember { mutableStateOf<SavedPlace?>(null) }
    var lastDeletedSavedPlace by remember { mutableStateOf<SavedPlace?>(null) }
    var lastDeletedGeneration by remember { mutableStateOf(0) }
    var overridePendingDelete by remember { mutableStateOf<UserNameOverride?>(null) }
    var overrideBeingEdited by remember { mutableStateOf<UserNameOverride?>(null) }
    var placeNameDraft by remember { mutableStateOf("") }
    var placeBeingEdited by remember { mutableStateOf<SavedPlace?>(null) }
    var nameOverrides by remember { mutableStateOf<List<UserNameOverride>>(emptyList()) }
    fun loadNameOverrides(): List<UserNameOverride> = runCatching {
        val array = JSONArray(savedPlacesPreferences.getString("overrides", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val lat = item.optDouble("latitude", Double.NaN)
            val lon = item.optDouble("longitude", Double.NaN)
            if (!lat.isFinite() || !lon.isFinite()) null else UserNameOverride(
                item.optString("key"), item.optString("originalName"),
                item.optString("customName"), item.optBoolean("hidden"), lat, lon,
                item.optString("sourceLayer"), item.optString("scope"),
                item.optString("featureId"))
        }.distinctBy { it.key }
    }.getOrDefault(emptyList())
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            loadSavedPlaces() to loadNameOverrides()
        }
        if (!userNamesLoaded) {
            savedPlaces = loaded.first
            nameOverrides = loaded.second
            userNamesLoaded = true
        }
    }
    var nearestBuiltInPlace by remember { mutableStateOf<OfflinePlaceResult?>(null) }
    var nearestLineLabel by remember { mutableStateOf<LineLabelChoice?>(null) }
    // Exact tap selection: a written name's card data shows only
    // when that written label itself was pressed, and an original
    // label press never pulls in a written name kilometres away
    // (field screenshots). Null written id = no written section.
    var selectedUserPlaceId by remember { mutableStateOf<Long?>(null) }
    var selectedBuiltInLabel by remember {
        mutableStateOf<Triple<String, Double, Double>?>(null) }
    var lineLabelBeingEdited by remember { mutableStateOf<LineLabelChoice?>(null) }
    var lineEditAllMatching by remember { mutableStateOf(false) }
    var builtInBeingEdited by remember { mutableStateOf<OfflinePlaceResult?>(null) }
    var userNamesTick by remember { mutableStateOf(0) }
    fun userNamesSignature(): String =
        (savedPlaces.joinToString(";") {
            it.id.toString() + it.name + it.textSizeSp + it.colorHex } +
            nameOverrides.joinToString(";") {
                it.key + it.customName + it.hidden + it.sourceLayer + it.scope + it.featureId
            }).hashCode().toString()
    var showPlaceNameDialog by remember { mutableStateOf(false) }
    var searchStatus by remember { mutableStateOf("") }
    // Hilal's order: tapping a route start/end marker shows
    // «بداية» or «نهاية» for exactly 3 seconds, then it disappears.
    var routeEndpointNotice by remember { mutableStateOf("") }
    var routeEndpointNoticeX by remember { mutableStateOf(0f) }
    var routeEndpointNoticeY by remember { mutableStateOf(0f) }
    var routeEndpointNoticeGeneration by remember { mutableIntStateOf(0) }
    LaunchedEffect(routeEndpointNotice, routeEndpointNoticeGeneration) {
        if (routeEndpointNotice.isNotBlank()) {
            delay(3000)
            routeEndpointNotice = ""
        }
    }
    LaunchedEffect(searchStatus) {
        if (searchStatus.isNotBlank()) {
            delay(3500)
            searchStatus = ""
        }
    }
    // Hilal's order: the delete notice and its undo button disappear
    // after exactly 5 seconds; undo works only inside that window.
    // The generation guard stops an older timer clearing a newer
    // delete notice.
    LaunchedEffect(lastDeletedSavedPlace, lastDeletedGeneration) {
        val deleted = lastDeletedSavedPlace ?: return@LaunchedEffect
        val generation = lastDeletedGeneration
        delay(5000)
        if (lastDeletedGeneration == generation && lastDeletedSavedPlace == deleted) {
            lastDeletedSavedPlace = null
            if (searchStatus.startsWith("حُذف")) searchStatus = ""
        }
    }
    // A new search (map search or name-manager filter) clears the
    // delete notice at once instead of leaving it over the results.
    LaunchedEffect(searchText, savedPlaceFilter) {
        if (lastDeletedSavedPlace != null) {
            lastDeletedSavedPlace = null
            if (searchStatus.startsWith("حُذف")) searchStatus = ""
        }
    }
    var offlineSearchResults by remember { mutableStateOf<List<OfflinePlaceResult>>(emptyList()) }
    var searchMarker by remember { mutableStateOf<Marker?>(null) }
    var currentLocationPoint by remember { mutableStateOf<LatLng?>(null) }
    var searchMarkerRemoval by remember { mutableStateOf<Runnable?>(null) }
    var searchMarkerGeneration by remember { mutableStateOf(0) }
    var locationSearchListener by remember { mutableStateOf<android.location.LocationListener?>(null) }
    var locationSearchTimeout by remember { mutableStateOf<Runnable?>(null) }
    val offlinePlaceDatabase = remember(context) { OfflinePlaceSearchDatabase(context) }
    // Older downloaded areas carry only the generic box name:
    // backfill the nearest named place once and persist it, so the
    // settings list names every area by its real place.
    val clearAreaNameAttempted = remember { mutableSetOf<String>() }
    LaunchedEffect(clearAreas) {
        val unnamed = clearAreas.filter {
            it.placeName.isBlank() && it.id !in clearAreaNameAttempted
        }
        if (unnamed.isEmpty()) return@LaunchedEffect
        unnamed.forEach { clearAreaNameAttempted.add(it.id) }
        val named = withContext(Dispatchers.IO) {
            unnamed.count { area ->
                offlinePlaceDatabase.nearestPlaceName(
                    area.centerLat, area.centerLon
                )?.let { clearAreaManager.setPlaceName(area.id, it) } == true
            }
        }
        if (named > 0) {
            clearAreas = withContext(Dispatchers.IO) { clearAreaManager.list() }
        }
    }
    var placeImportStatus by remember { mutableStateOf("") }
    var placeImportRunning by remember { mutableStateOf(false) }
    // Labels/style caches key on this version, bumped only when
    // place data actually changes. Keying them on the status text
    // (field regression: layer switching very slow, sometimes
    // hanging) invalidated every cached style and rescanned the
    // whole places database whenever the status appeared or
    // cleared four seconds later.
    var placeLabelsVersion by remember {
        mutableIntStateOf(appPreferences.getInt("place_labels_version", 0))
    }
    fun bumpPlaceLabelsVersion() {
        placeLabelsVersion++
        appPreferences.edit()
            .putInt("place_labels_version", placeLabelsVersion).apply()
    }
    LaunchedEffect(placeImportStatus, placeImportRunning) {
        if (!placeImportRunning && placeImportStatus.isNotBlank()) {
            delay(4000)
            placeImportStatus = ""
        }
    }
    // Seed independently versioned, source-authentic Oman place packages.
    // Each package replaces only its own declared source IDs, preserving other
    // installed datasets and all user-saved places.
    LaunchedEffect(offlinePlaceDatabase) {
        // No delay: a style built before the seed lands has no
        // place labels, and Hilal may switch at once.
        val assetNames = listOf(
            "oman-places-index.zip",
            "oman-geonames-natural-features.zip"
        )
        val availableAssets = context.assets.list("").orEmpty().toSet()
        val packages = assetNames.filter { it in availableAssets }
        val seedPrefs = context.getSharedPreferences("offline_places_seed", android.content.Context.MODE_PRIVATE)
        val seedNeeded = seedPrefs.getInt("seed_version", 0) != PLACES_SEED_VERSION ||
            withContext(Dispatchers.IO) { runCatching { offlinePlaceDatabase.placeCount() }.getOrDefault(0) } == 0
        // Verified supplement (At-Tahayim, census localities and
        // small sites around it) reaches the phone with the app
        // update alone: no map pack is re-downloaded. Idempotent,
        // and a fresh addition refreshes labels/search at once.
        val supplementAdded = withContext(Dispatchers.IO) {
            runCatching { offlinePlaceDatabase.ensureSupplementalPlaces() }
                .getOrDefault(0)
        }
        if (supplementAdded > 0) {
            bumpPlaceLabelsVersion()
            placeImportStatus = "تمت إضافة $supplementAdded من الأماكن الموثقة إلى الخريطة والبحث دون إنترنت"
        }
        if (packages.isNotEmpty() && seedNeeded) {
            placeImportRunning = true
            val imported = withContext(Dispatchers.IO) {
                packages.map { assetName ->
                    assetName to runCatching {
                        context.assets.open(assetName).use { offlinePlaceDatabase.importDataset(it) }
                    }
                }
            }
            placeImportRunning = false
            val successes = imported.mapNotNull { (_, result) -> result.getOrNull() }
            val failures = imported.mapNotNull { (name, result) ->
                result.exceptionOrNull()?.let { name }
            }
            if (failures.isEmpty()) {
                seedPrefs.edit().putInt("seed_version", PLACES_SEED_VERSION).apply()
            }
            val total = successes.sum()
            if (total > 0) bumpPlaceLabelsVersion()
            placeImportStatus = when {
                failures.isNotEmpty() && total > 0 ->
                    "تم تجهيز $total من أسماء الأماكن؛ تعذر استيراد بعض المصادر"
                failures.isNotEmpty() ->
                    "تعذر تحديث فهرس الأماكن دون إنترنت"
                total > 0 ->
                    "تم تجهيز $total من أسماء الأماكن والجبال والأودية والشعاب والطرق دون إنترنت"
                else -> ""
            }
        }
    }
    val offlineMapPackageManager = remember(context) { OfflineMapPackageManager(context) }
    var installedMapPackages by remember {
        mutableStateOf<List<InstalledOfflineMapPackage>>(emptyList())
    }
    var installedMapPackagesLoaded by remember { mutableStateOf(false) }
    // Stable identity of the installed set: a rescan that finds
    // the same packs must not restart the layer effect and reload
    // the style (switching felt slow/hung after recent fixes).
    val installedPackagesSignature = installedMapPackages
        .joinToString(",") { it.packageId + "@" + it.version }
    var activeOfflineMapPackageId by remember {
        mutableStateOf(appPreferences.getString("active_offline_map_package", null))
    }
    var activeOfflineLayerType by remember {
        mutableStateOf(appPreferences.getString("active_offline_map_layer_type", null))
    }
    LaunchedEffect(Unit) {
        installedMapPackages = withContext(Dispatchers.IO) {
            offlineMapPackageManager.listInstalled()
        }
        installedMapPackagesLoaded = true
        val activePack = installedMapPackages
            .firstOrNull { it.packageId == activeOfflineMapPackageId }
        if (activePack != null) {
            activeOfflineLayerType = activePack.layerType
            appPreferences.edit()
                .putString("active_offline_map_layer_type", activePack.layerType)
                .apply()
        }
    }
    // Watchdog: if no style becomes ready, Hilal gets a working
    // retry / layer choice instead of a dead splash or blank map.
    // It restarts on every load, rebuild and pack-install change,
    // stays silent while a download/install is running or a style
    // is still building within its grace window, and only shows
    // after 30 seconds with no ready style at all. Eight seconds
    // from composition was a false alarm on first layer
    // activation after the complete pack (field report).
    LaunchedEffect(
        activeOfflineMapPackageId, clearAreaStyleTick,
        installedPackagesSignature, mapStyleLoadGeneration
    ) {
        val generation = mapStyleLoadGeneration
        val waitStartedAt = System.currentTimeMillis()
        while (true) {
            delay(1000L)
            if (mapStyleReady && !mapStyleLoadInProgress) {
                mapStartupTimedOut = false
                return@LaunchedEffect
            }
            if (generation != mapStyleLoadGeneration) {
                return@LaunchedEffect
            }
            val downloadActive = offlineDownloadWorkInfos.any { workInfo ->
                workInfo.state == WorkInfo.State.RUNNING ||
                    workInfo.state == WorkInfo.State.ENQUEUED ||
                    workInfo.state == WorkInfo.State.BLOCKED
            }
            val now = System.currentTimeMillis()
            // Black screen with no style callback: silently drop
            // the saved/disk style and rebuild once after 10 s,
            // instead of leaving Hilal on black until the 30 s
            // card. No card is shown for this recovery.
            if (!downloadActive && !mapStyleReady &&
                styleSilentRecoveryFor != generation &&
                now - mapStyleLoadStartedAt >= 10000L
            ) {
                styleSilentRecoveryFor = generation
                lastAppliedStyleJson = null
                Thread {
                    runCatching { lastLayerStyleFile().delete() }
                    runCatching {
                        context.cacheDir.listFiles()
                            ?.filter { it.name.startsWith("layer-style-") }
                            ?.forEach { it.delete() }
                    }
                }.start()
                clearAreaStyleTick++
                return@LaunchedEffect
            }
            if (!downloadActive &&
                now - waitStartedAt >= 30000L &&
                now - mapStyleLoadStartedAt >= 30000L
            ) {
                mapStyleLoadInProgress = false
                mapStartupTimedOut = true
                return@LaunchedEffect
            }
        }
    }
    // Zoom never stops by position (Hilal's field order): satellite
    // and hybrid always reach zoom 18, inside or outside a clear
    // area and at its edges too. Outside the deep centre the
    // deepest downloaded tile enlarges; the wider plan-2 centre
    // carries real zoom-17/18 detail over more of the box.
    LaunchedEffect(
        clearAreasSignature, activeOfflineMapPackageId,
        installedPackagesSignature, mapInstance
    ) {
        val map = mapInstance ?: return@LaunchedEffect
        val layerType = installedMapPackages
            .firstOrNull { it.packageId == activeOfflineMapPackageId }?.layerType
        val cap = when {
            layerType in setOf("satellite", "hybrid") -> 18.0
            activeOfflineMapPackageId == null && clearAreasSignature.isNotEmpty() -> 18.0
            else -> 20.0
        }
        if (lastAppliedMaxZoom != cap) {
            lastAppliedMaxZoom = cap
            map.setMaxZoomPreference(cap)
        }
    }
    var mapPackageStatus by remember { mutableStateOf("لم يتم استيراد حزم خرائط PMTiles بعد") }
    val mergedLandmarksWorkIds = remember { mutableSetOf<java.util.UUID>() }
    LaunchedEffect(offlineDownloadWorkInfos) {
        // WorkManager returns every historical item for a tag. Select the newest
        // package attempt by its persisted start time so an older success cannot
        // hide a newer failure (or an active download).
        val latestPackageWork = offlineDownloadWorkInfos
            .filter { workInfo ->
                workInfo.tags.any { it.startsWith(OfflineAssetDownloadWorker.TAG_LAYER_PREFIX) }
            }
            .maxByOrNull { workInfo ->
                workInfo.tags.firstNotNullOfOrNull { tag ->
                    tag.removePrefix(OfflineAssetDownloadWorker.TAG_REQUESTED_AT_PREFIX)
                        .takeIf { tag.startsWith(OfflineAssetDownloadWorker.TAG_REQUESTED_AT_PREFIX) }
                        ?.toLongOrNull()
                } ?: maxOf(
                    workInfo.outputData.getLong(OfflineAssetDownloadWorker.KEY_RESULT_STARTED_AT, 0L),
                    workInfo.progress.getLong(OfflineAssetDownloadWorker.KEY_PROGRESS_STARTED_AT, 0L)
                )
            }
        when (latestPackageWork?.state) {
            WorkInfo.State.SUCCEEDED -> {
                // Download finished: no notification may linger.
                OfflineAssetDownloadWorker.clearNotification(context)
                if (!latestPackageWork.outputData
                        .getString(OfflineAssetDownloadWorker.KEY_RESULT_PACKAGE_ID).isNullOrBlank()) {
                    installedMapPackages = withContext(Dispatchers.IO) {
                        offlineMapPackageManager.listInstalled()
                    }
                    val layer = latestPackageWork.outputData
                        .getString(OfflineAssetDownloadWorker.KEY_RESULT_LAYER_TYPE) ?: "غير معروفة"
                    val region = latestPackageWork.outputData
                        .getString(OfflineAssetDownloadWorker.KEY_RESULT_REGION) ?: ""
                    mapPackageStatus = if (layer == "country") {
                        // Landmarks/labels zip is merged with the download directly:
                        // if the published road/hybrid pack (places, buildings,
                        // landmarks and their labels) is newer than what the
                        // country bundle carried, fetch and install it now in the
                        // same flow instead of asking for a manual ZIP import.
                        val installedNow = installedMapPackages
                        val firstMergeCheck = mergedLandmarksWorkIds.add(latestPackageWork.id)
                        val catalog = if (!firstMergeCheck) null else withContext(Dispatchers.IO) {
                            runCatching { OfflineMapCatalogRepository.fetchPublished() }.getOrNull()
                        }
                        val merged = catalog?.packages.orEmpty().filter { pack ->
                            pack.layerType in setOf("road", "satellite", "hybrid", "terrain") &&
                                installedNow.any { isPublishedMapPackageNewer(pack, it) }
                        }
                        merged.forEach { pack ->
                            runCatching {
                                OfflineAssetDownloadWorker.enqueue(
                                    context = context, sourceUrl = pack.url,
                                    relativePath = "packages/${pack.layerType}.zip",
                                    expectedSha256 = pack.sha256,
                                    expectedLayerType = pack.layerType
                                )
                            }
                        }
                        if (merged.isNotEmpty()) {
                            "اكتمل تنزيل عُمان والطبقات الأربع • $region • جارٍ دمج حزمة المعالم والتسميات مع التنزيل مباشرة"
                        } else {
                            "اكتمل تنزيل عُمان وتثبيت الطبقات الأربع مع المعالم والتسميات معاً • $region"
                        }
                    } else "اكتمل التنزيل والتحقق والتثبيت تلقائياً • $layer • $region"
                }
            }
            WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                OfflineAssetDownloadWorker.clearNotification(context)
                val reason = latestPackageWork.outputData
                    .getString(OfflineAssetDownloadWorker.KEY_RESULT_ERROR)
                    ?.takeIf { it.isNotBlank() } ?: "تعذر إكمال التنزيل أو التحقق من الحزمة"
                mapPackageStatus = if (latestPackageWork.state == WorkInfo.State.CANCELLED) {
                    "أُلغي التنزيل؛ الجزء المنزّل محفوظ للاستئناف"
                } else "فشل تنزيل أو تثبيت الحزمة: $reason"
            }
            WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> {
                val layer = latestPackageWork.tags
                    .firstOrNull { it.startsWith(OfflineAssetDownloadWorker.TAG_LAYER_PREFIX) }
                    ?.removePrefix(OfflineAssetDownloadWorker.TAG_LAYER_PREFIX) ?: ""
                val stage = latestPackageWork.progress
                    .getString(OfflineAssetDownloadWorker.KEY_PROGRESS_STAGE)
                val stageLabel = if (stage == OfflineAssetDownloadWorker.STAGE_INSTALLING) {
                    "جارٍ التحقق والتثبيت"
                } else "جارٍ التنزيل"
                mapPackageStatus = "$stageLabel • " + if (layer == "country") "عُمان كاملة والطبقات الأربع" else layer
            }
            else -> Unit
        }
    }
    var publishedMapCatalog by remember { mutableStateOf<OfflineMapCatalog?>(null) }
    var mapCatalogStatus by remember { mutableStateOf("جارٍ تحميل فهرس حزم الخرائط المنشورة...") }
    var catalogRefreshToken by remember { mutableIntStateOf(0) }
    var mapPackageImportRunning by remember { mutableStateOf(false) }
    LaunchedEffect(catalogRefreshToken) {
        if (catalogRefreshToken == 0) delay(5000L)
        mapCatalogStatus = "جارٍ التحقق من فهرس الحزم المنشور..."
        val result = withContext(Dispatchers.IO) { runCatching { OfflineMapCatalogRepository.fetchPublished() } }
        result.fold(
            onSuccess = { catalog ->
                publishedMapCatalog = catalog
                val available = catalog.packages.map { it.layerType }.distinct().size
                mapCatalogStatus = "الحزم المنشورة: $available من 4 طبقات"
            },
            onFailure = { error ->
                publishedMapCatalog = null
                mapCatalogStatus = "تعذر جلب فهرس الحزم المنشور: ${error.message ?: "خطأ اتصال"}"
            }
        )
    }
    val mapPackagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !mapPackageImportRunning) {
            mapPackageImportRunning = true
            mapPackageStatus = "جارٍ فحص ملفات الحزمة وبصماتها..."
            Thread {
                val result = runCatching {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("تعذر فتح ملف الحزمة")
val installed = stream.use {
                        offlineMapPackageManager.importPackage(it)
                    }
                    installed to offlineMapPackageManager.listInstalled()
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    mapPackageImportRunning = false
                    result.fold(
                        onSuccess = { (installed, packages) ->
                            installedMapPackages = packages
                            installedMapPackagesLoaded = true
                            mapPackageStatus = "تم تثبيت ${installed.layerType} • ${installed.region} • ${installed.version} • ${installed.assetCount} ملف"
                        },
                        onFailure = { error ->
                            mapPackageStatus = "رُفضت الحزمة ولم تُفعّل: ${error.message ?: "ملف غير صالح"}"
                        }
                    )
                }
            }.start()
        }
    }
    val placeDatasetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !placeImportRunning) {
            placeImportRunning = true
            placeImportStatus = "جارٍ استيراد حزمة الأماكن والتحقق من سجلاتها..."
            Thread {
                val result = runCatching {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("تعذر فتح ملف البيانات")
                    stream.use { offlinePlaceDatabase.importDataset(it) }
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    placeImportRunning = false
                    if (result.isSuccess) bumpPlaceLabelsVersion()
                    placeImportStatus = result.fold(
                        onSuccess = { count -> "تم تثبيت $count سجل مكان محلياً دون إنترنت" },
                        onFailure = { error -> "فشل استيراد الحزمة؛ بقيت البيانات السابقة كما هي: ${error.message ?: "ملف غير صالح"}" }
                    )
                }
            }.start()
        }
    }
    var mapStyleTick by remember { mutableStateOf(0) }
    var selectedTrip by remember { mutableStateOf<TripSummary?>(null) }
    fun loadTripHistory(): List<TripSummary> = runCatching {
        val saved = context.getSharedPreferences("trip_history", android.content.Context.MODE_PRIVATE)
            .getString("items", "[]") ?: "[]"
        val array = JSONArray(saved)
        (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            val pointsArray = item.optJSONArray("routePoints") ?: JSONArray()
            val points = (0 until pointsArray.length()).mapNotNull { pointIndex ->
                val point = pointsArray.optJSONObject(pointIndex) ?: return@mapNotNull null
                val lat = point.optDouble("lat", Double.NaN)
                val lon = point.optDouble("lon", Double.NaN)
                if (lat.isFinite() && lon.isFinite()) LatLng(lat, lon) else null
            }
            TripSummary(
                item.optInt("duration"), item.optDouble("distance").toFloat(),
                item.optDouble("averageSpeed").toFloat(), item.optString("savedAt"),
                item.optString("name"), points,
                validSavedRouteMode(item.optString("travelMode"),
                    item.optDouble("averageSpeed").toFloat())
            )
        }.distinctBy { savedRouteContentKey(it) }
    }.getOrDefault(emptyList())
    var tripHistory by remember { mutableStateOf<List<TripSummary>>(emptyList()) }
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.Default) { loadTripHistory() }
        if (tripHistory.isEmpty()) tripHistory = loaded
    }
    fun persistTripHistory(rawItems: List<TripSummary>) {
        val items = rawItems.distinctBy { savedRouteContentKey(it) }
        tripHistory = items
        // Serialising every saved route point and commit()ing it
        // blocked the main thread; do it on a background thread.
        Thread { runCatching {
        val array = JSONArray()
        items.forEach { item ->
            val points = JSONArray()
            item.routePoints.forEach { point ->
                points.put(JSONObject().put("lat", point.latitude).put("lon", point.longitude))
            }
            array.put(JSONObject().apply {
                put("duration", item.durationSeconds)
                put("distance", item.distanceMeters.toDouble())
                put("averageSpeed", item.averageSpeedKmh.toDouble())
                put("savedAt", item.savedAt)
                put("name", item.name)
                put("travelMode", item.travelMode)
                put("routePoints", points)
            })
        }
        context.getSharedPreferences("trip_history", android.content.Context.MODE_PRIVATE)
            .edit().putString("items", array.toString()).commit()
        } }.start()
    }
    // Rename one saved recorded route exactly; the new name rides
    // the lists, details, search and the backup/Drive copy, which
    // already carry TripSummary.name.
    fun renameSavedTrip(
        trip: TripSummary, chosenName: String, chosenMode: String
    ) {
        val name = chosenName.trim()
        if (name.isBlank()) return
        val index = tripHistory.indexOf(trip)
        if (index < 0) return
        val renamed = trip.copy(name = name,
            travelMode = validSavedRouteMode(chosenMode, trip.averageSpeedKmh))
        persistTripHistory(tripHistory.toMutableList().also { it[index] = renamed })
        if (selectedTrip == trip) selectedTrip = renamed
        if (displayedSavedTrip == trip) displayedSavedTrip = renamed
        if (returnGuidanceTrip == trip) returnGuidanceTrip = renamed
        locationMessage = "صار اسم المسار «" + name + "» وتصنيفه " +
            savedRouteModeLabel(renamed.travelMode)
    }
    // Hilal: tapping a saved route did nothing visible because its
    // details dialog is composed before the settings dialog, so
    // settings covered it. Close settings/list first, then open.
    fun openSavedTrip(item: TripSummary) {
        showSettings = false
        showSavedTrips = false
        selectedTrip = item
    }
    // Straight direction line from the blue dot to the chosen
    // target, above every layer and below the blue dot, with an
    // orange target ring. Dashed orange so it never reads as a
    // recorded route or a road.
    // Start/end markers attached just outside both ends of a
    // drawn route line: a medium triangular flag, green
    // «بداية», red «نهاية», below the blue dot. The old square
    // drew only about 12 device pixels while the 5-wide line is
    // density-scaled, so on Hilal's phone it hid inside the tip.
    fun addRouteEndpointMarkers(
        style: Style, sourceId: String, points: List<LatLng>
    ) {
        // Outward bearing at each tip: from the first distinct
        // inner point toward the start, and from the last
        // distinct inner point toward the end. The flag pole is
        // rotated to that bearing and offset outward, so the
        // flag sits attached just outside the line tip.
        val startInner = if (points.size >= 2)
            points.firstOrNull { it != points.first() } ?: points[1]
            else null
        val endInner = if (points.size >= 2)
            points.lastOrNull { it != points.last() }
                ?: points[points.size - 2]
            else null
        val features = if (points.size >= 2) listOf(
            org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.Point.fromLngLat(
                    points.first().longitude, points.first().latitude)
            ).apply {
                addStringProperty("endpoint", "start")
                addNumberProperty("outwardBearing",
                    routeBearingDegrees(startInner!!, points.first()))
            },
            org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.Point.fromLngLat(
                    points.last().longitude, points.last().latitude)
            ).apply {
                addStringProperty("endpoint", "end")
                addNumberProperty("outwardBearing",
                    routeBearingDegrees(endInner!!, points.last()))
            }
        ) else emptyList()
        val collection =
            org.maplibre.geojson.FeatureCollection.fromFeatures(features)
        val existing = style.getSourceAs<GeoJsonSource>(sourceId)
        if (existing != null) existing.setGeoJson(collection)
        else style.addSource(GeoJsonSource(sourceId, collection))
        fun addMarkerLayer(id: String, kind: String, color: String) {
            // Medium triangular flag: a 72px bitmap at iconSize
            // 1 draws about 60 device pixels tall, clearly
            // visible beside the density-scaled route line.
            // The pole runs along the outward bearing; offset
            // -18 puts its foot just inside the line tip and
            // the triangular flag outside it. White outline
            // keeps it readable on satellite and terrain.
            val imageId = "route-endpoint-flag-" + kind
            runCatching { style.removeImage(imageId) }
            runCatching {
                style.removeImage("route-endpoint-square-" + kind) }
            run {
                val bitmap = android.graphics.Bitmap.createBitmap(
                    72, 72, android.graphics.Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bitmap)
                val outline = android.graphics.Paint().apply {
                    this.color = android.graphics.Color.WHITE
                    this.style = android.graphics.Paint.Style.FILL
                    isAntiAlias = true
                }
                val flagPaint = android.graphics.Paint().apply {
                    this.color = android.graphics.Color.parseColor(color)
                    this.style = android.graphics.Paint.Style.FILL
                    isAntiAlias = true
                }
                // White halo triangle, then the coloured flag.
                val halo = android.graphics.Path().apply {
                    moveTo(33f, 3f); lineTo(70f, 22f)
                    lineTo(33f, 41f); close()
                }
                canvas.drawPath(halo, outline)
                val flag = android.graphics.Path().apply {
                    moveTo(36f, 7f); lineTo(66f, 22f)
                    lineTo(36f, 37f); close()
                }
                canvas.drawPath(flag, flagPaint)
                // Pole: white casing with a dark core.
                val poleCase = android.graphics.Paint().apply {
                    this.color = android.graphics.Color.WHITE
                    this.style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 9f; isAntiAlias = true
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                val pole = android.graphics.Paint().apply {
                    this.color = android.graphics.Color.parseColor("#37474F")
                    this.style = android.graphics.Paint.Style.STROKE
                    strokeWidth = 4f; isAntiAlias = true
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
                canvas.drawLine(36f, 5f, 36f, 68f, poleCase)
                canvas.drawLine(36f, 5f, 36f, 68f, pole)
                style.addImage(imageId, bitmap)
            }
            // A saved style may carry the old marker layer under
            // this id; replace it so the flag actually draws.
            style.getLayer(id)?.let { style.removeLayer(it) }
            val layer = SymbolLayer(id, sourceId).withProperties(
                iconImage(imageId), iconSize(1f),
                iconAllowOverlap(true), iconIgnorePlacement(true),
                iconRotationAlignment("map"),
                iconRotate(
                    org.maplibre.android.style.expressions.Expression
                        .get("outwardBearing")),
                iconOffset(arrayOf(0f, -18f))
            )
            layer.setFilter(
                org.maplibre.android.style.expressions.Expression.eq(
                    org.maplibre.android.style.expressions.Expression.get("endpoint"),
                    org.maplibre.android.style.expressions.Expression.literal(kind)
                )
            )
            if (style.getLayer("current-location-glow") != null) {
                style.addLayerBelow(layer, "current-location-glow")
            } else style.addLayer(layer)
        }
        addMarkerLayer(sourceId + "-start", "start", "#2E7D32")
        addMarkerLayer(sourceId + "-end", "end", "#C62828")
    }

    fun addGoToDirectionLine(style: Style) {
        val to = goToTargetPoint
        // Hilal's correction: no straight line. Only the computed
        // street (or labelled dirt shortcut) route is drawn; with
        // no mapped route nothing is invented across the desert.
        val lineFeature = if (to != null && goToRoutePoints.size >= 2) {
            org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.LineString.fromLngLats(
                    goToRoutePoints.map {
                        org.maplibre.geojson.Point.fromLngLat(it.longitude, it.latitude)
                    }
                ))
        } else {
            org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.LineString.fromLngLats(emptyList()))
        }
        val existingLine = style.getSourceAs<GeoJsonSource>("go-to-direction")
        if (existingLine != null) existingLine.setGeoJson(lineFeature)
        else style.addSource(GeoJsonSource("go-to-direction", lineFeature))
        // MapLibre 13 GeoJsonSource has public Feature and
        // FeatureCollection constructors, but no GeoJson-interface
        // constructor. Keep each branch in its concrete type.
        val existingTarget = style.getSourceAs<GeoJsonSource>("go-to-target")
        if (to != null) {
            val targetFeature = org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.Point.fromLngLat(to.longitude, to.latitude))
            if (existingTarget != null) existingTarget.setGeoJson(targetFeature)
            else style.addSource(GeoJsonSource("go-to-target", targetFeature))
        } else {
            val emptyTarget =
                org.maplibre.geojson.FeatureCollection.fromFeatures(emptyList())
            if (existingTarget != null) existingTarget.setGeoJson(emptyTarget)
            else style.addSource(GeoJsonSource("go-to-target", emptyTarget))
        }
        fun addBelowDot(layer: org.maplibre.android.style.layers.Layer) {
            if (style.getLayer(layer.id) != null) return
            if (style.getLayer("current-location-glow") != null) {
                style.addLayerBelow(layer, "current-location-glow")
            } else style.addLayer(layer)
        }
        addBelowDot(
            LineLayer("go-to-direction-casing", "go-to-direction").withProperties(
                lineColor("#FFFFFF"), lineWidth(8f), lineOpacity(0.9f),
                lineCap("round"), lineJoin("round")
            )
        )
        addBelowDot(
            LineLayer("go-to-direction-line", "go-to-direction").withProperties(
                lineColor("#FF6D00"), lineWidth(5f), lineOpacity(1f),
                lineCap("round"), lineJoin("round"),
                lineDasharray(arrayOf(2.0f, 0.6f))
            )
        )
        // Hilal refinement: start/end markers only for a saved
        // route and return, never direction or recording start.
        addRouteEndpointMarkers(style, "go-to-endpoints", emptyList())
        addBelowDot(
            CircleLayer("go-to-target-ring", "go-to-target").withProperties(
                circleRadius(9f),
                circleColor("#FF6D00"),
                circleStrokeWidth(3f),
                circleStrokeColor("#FFFFFF")
            )
        )
    }

    // One owner for the red pin: every path that shows it starts the
    // same 20-second removal, and every name action clears it at once.
    // The generation guard stops an older timer removing a newer pin,
    // while clearing also invalidates any timer already queued.
    fun clearSearchPin() {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        searchMarkerRemoval?.let { handler.removeCallbacks(it) }
        searchMarkerRemoval = null
        searchMarkerGeneration++
        val marker = searchMarker ?: return
        searchMarker = null
        // The marker was added to the current map instance; that
        // same instance removes it. mapView is declared later in
        // this composable, so referencing it here would not compile.
        runCatching { mapInstance?.removeMarker(marker) }
    }

    // Ordered: the red search pin shows for 20 seconds, then disappears.
    // A newer search replaces the pin and restarts its 20 seconds.
    fun showSearchMarker(map: MapLibreMap, point: LatLng, title: String) {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        clearSearchPin()
        val generation = searchMarkerGeneration
        val marker = map.addMarker(MarkerOptions().position(point).title(title))
        searchMarker = marker
        val removal = Runnable {
            if (searchMarkerGeneration == generation && searchMarker == marker) {
                runCatching { map.removeMarker(marker) }
                searchMarker = null
                searchMarkerRemoval = null
            }
        }
        searchMarkerRemoval = removal
        handler.postDelayed(removal, 20_000L)
    }

    // Cumulative route lengths, computed once per route instead of
    // re-summing every segment on the main thread at every fix.
    fun cumulativeRouteMeters(points: List<LatLng>): List<Double> {
        val out = ArrayList<Double>(points.size)
        var total = 0.0
        points.forEachIndexed { index, point ->
            if (index > 0) total += routeDistanceMeters(points[index - 1], point)
            out.add(total)
        }
        return out
    }
    fun speakReturnGuidance(key: String, message: String) {
        val now = System.currentTimeMillis()
        if (key == returnLastSpokenKey && now - returnLastSpokenAt < 30_000L) return
        returnLastSpokenKey = key; returnLastSpokenAt = now
        navigationVoice(message)
    }
    fun stopReturnGuidance(speak: Boolean = true) {
        if (returnGuidanceTrip == null) return
        returnGuidanceTrip = null; returnFullRoutePoints = emptyList()
        returnCumulativeMeters = emptyList()
        returnWaypoints = emptyList(); returnWaypointIndex = 0
        returnWaypointCumulativeMeters = emptyList()
        returnNearestIndex = 0; returnStatus = ""; returnRemainingMeters = 0f
        returnProgressArcMeters = null; returnProgressPoint = null
        returnLocationPoint = null; returnTravelPoints = emptyList()
        // Stopping return also closes the displayed saved route, so
        // the recording-start panel returns clean. Hide/delete
        // buttons belong only to a saved route opened from its
        // list or details, never to the panel after return stops.
        // The route stays drawn on the map after return stops or
        // arrives; hiding it is from Settings only.
        selectedTrip = null
        savedRouteKeptOnMap = routePoints.size >= 2
        routeVisible = true
        appPreferences.edit().putBoolean("route_visible", true).apply()
        locationMessage = "أُوقف الرجوع بالمسار"
        if (speak) navigationVoice("تم إيقاف الرجوع بالمسار")
    }
    fun startReturnGuidance(trip: TripSummary) {
        val points = trip.routePoints.ifEmpty { routePoints }
        if (tripRecording) { locationMessage = "أوقف التسجيل أولًا لبدء الرجوع بالمسار"; return }
        if (points.size < 2) {
            locationMessage = "هذا الطريق المحفوظ بلا نقاط مسار"; selectedTrip = null; return
        }
        val fine = ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            locationMessage = "اضغط موقعي وامنح إذن الموقع قبل الرجوع بالمسار"
            selectedTrip = null; return
        }
        voiceEnabled = true
        appPreferences.edit().putBoolean("voice_enabled", true).apply()
        displayedSavedTrip = trip; routePoints = points; routeVisible = true
        appPreferences.edit().putBoolean("route_visible", true).apply()
        returnGuidanceTrip = trip; returnFullRoutePoints = points.asReversed()
        returnCumulativeMeters = cumulativeRouteMeters(returnFullRoutePoints)
        returnWaypoints = returnRouteWaypoints(points)
        returnWaypointCumulativeMeters = cumulativeRouteMeters(returnWaypoints)
        returnWaypointIndex = if (returnWaypoints.size > 1) 1 else 0
        returnNearestIndex = 0; returnLastSpokenKey = ""; returnLastSpokenAt = 0L
        returnProgressArcMeters = null; returnProgressPoint = null
        recordingFollowZoomDone = false; tripPanelExpanded = false; selectedTrip = null
        liveDotAfterReturn = false
        returnStatus = if (voiceAvailable)
            "الرجوع بالمسار يعمل دون إنترنت، بانتظار إشارة الموقع"
        else "الرجوع بالمسار يعمل دون إنترنت، والصوت العربي غير جاهز على الجهاز"
        locationMessage = returnStatus
        navigationVoice("بدأ الرجوع بالمسار «" +
            trip.name.ifBlank { "المحفوظ" } + "» " +
            savedRouteModeLabel(trip.travelMode) + " مع الإرشاد الصوتي")
        // No seed from whatever point an earlier search left: the
        // stable filter seeds one recent accurate fix, and travel
        // history starts only from accepted fixes.
        returnTravelPoints = emptyList(); returnLocationPoint = null
    }
    fun updateReturnGuidance(point: LatLng) {
        if (returnGuidanceTrip == null) return
        val full = returnFullRoutePoints; val waypoints = returnWaypoints
        if (full.size < 2 || waypoints.size < 2) return
        currentLocationPoint = point
        val travelHistory = returnTravelPoints
        if (travelHistory.isEmpty() ||
            routeDistanceMeters(travelHistory.last(), point) >= 3.0
        ) returnTravelPoints = (travelHistory + point).takeLast(40)
        // Project on the route line with continuous progress:
        // opposing the return moves the arc backward and a
        // correct return moves it forward, but only as far as
        // he travelled since the last fix, so a nearby leg of
        // his own route can never steal the progress and change
        // remaining/direction by itself.
        val travelledSinceFix = returnProgressPoint?.let {
            routeDistanceMeters(it, point)
        } ?: 0.0
        val progress = routeProgressOnLine(
            full, returnCumulativeMeters, point, returnNearestIndex,
            returnProgressArcMeters, travelledSinceFix + 50.0)
            ?: return
        val nearestIndex = progress.segmentIndex
        val nearestDistance = progress.nearestDistance
        returnNearestIndex = nearestIndex
        returnProgressArcMeters = progress.arcMeters
        returnProgressPoint = point
        val remaining = progress.remainingMeters
        returnRemainingMeters = remaining.toFloat()
        // Arrival only at the actual start: both the remaining
        // arc and the straight distance to the start point must
        // be tiny, so passing near the start or a 25 m remainder
        // never ends the return and hides the route early.
        if (remaining <= 6.0 &&
            routeDistanceMeters(point, full.last()) <= 10.0) {
            val arrivedName = returnGuidanceTrip?.name.orEmpty()
            navigationVoice("وصلت إلى بداية المسار «" +
                arrivedName.ifBlank { "المحفوظ" } + "»")
            stopReturnGuidance(speak = false)
            // Arrival ends guidance, not the dot: it keeps
            // moving live beyond the start point.
            liveDotAfterReturn = true
            locationMessage = "وصلت إلى بداية المسار «" +
                arrivedName.ifBlank { "المحفوظ" } + "»"; return
        }
        // Target waypoint follows the same continuous arc, so it
        // advances on a correct return and steps back when he
        // opposes the route; it never jumps to another leg.
        val waypointCumulative = returnWaypointCumulativeMeters
        var targetIndex = waypoints.lastIndex
        if (waypointCumulative.size == waypoints.size) {
            for (index in 1..waypoints.lastIndex) {
                if (waypointCumulative[index] > progress.arcMeters + 3.0) {
                    targetIndex = index; break
                }
            }
        }
        returnWaypointIndex = targetIndex
        val target = waypoints[targetIndex]
        val targetDistance = routeDistanceMeters(point, target)
        // True geographic bearing from the accepted point; map
        // rotation is display only and never feeds this direction.
        val direction = arabicCardinalDirection(routeBearingDegrees(point, target))
        val remainingText = if (remaining >= 1000.0)
            String.format(Locale.US, "بقي %.2f كيلومتر", remaining / 1000.0)
        else String.format(Locale.US, "بقي %.0f متر", remaining)
        if (nearestDistance > 60.0) {
            val back = arabicCardinalDirection(routeBearingDegrees(point, progress.nearestPoint))
            returnStatus = String.format(Locale.US,
                "أنت بعيد عن المسار %.0f متر، اتجه %s نحو الخط. %s",
                nearestDistance, back, remainingText)
            speakReturnGuidance("off-route", String.format(Locale.US,
                "أنت بعيد عن المسار %.0f متر. اتجه %s نحو خط المسار",
                nearestDistance, back))
        } else if (targetIndex < waypoints.lastIndex && targetDistance <= 120.0) {
            val turn = routeAngleDifference(
                routeBearingDegrees(waypoints[targetIndex - 1], target),
                routeBearingDegrees(target, waypoints[targetIndex + 1]))
            if (kotlin.math.abs(turn) >= 30.0) {
                val side = if (turn > 0) "يمينًا" else "يسارًا"
                val sharp = if (kotlin.math.abs(turn) >= 110.0) "انعطف بشدة " else "انعطف "
                returnStatus = String.format(Locale.US,
                    "بعد %.0f متر %s%s. %s", targetDistance, sharp, side, remainingText)
                speakReturnGuidance("turn-$targetIndex", String.format(Locale.US,
                    "بعد %.0f متر %s%s", targetDistance, sharp, side))
            } else returnStatus = "تابع على المسار $direction. $remainingText"
        } else {
            returnStatus = "تابع على المسار $direction. $remainingText"
            if (remaining >= 1000.0)
                speakReturnGuidance("remaining-${(remaining / 1000.0).toInt()}", remainingText)
        }
        locationMessage = returnStatus
    }
    fun goToDistanceText(meters: Double): String = when {
        meters >= 1000.0 -> String.format(Locale.US, "%.2f كيلومتر", meters / 1000.0)
        meters >= 100.0 -> String.format(Locale.US, "%.0f متر", meters)
        else -> String.format(Locale.US, "%.0f متر", meters)
    }
    // Recording distance is stored in metres. Below one kilometre
    // show whole metres (80 متر), never 0.08 كم, so a short walk
    // reads plainly; from one kilometre show kilometres.
    fun tripDistanceText(meters: Float): String =
        if (meters < 1000f) String.format(Locale.US, "%.0f متر", meters)
        else String.format(Locale.US, "%.2f كم", meters / 1000f)
    fun goToDurationText(seconds: Long): String = when {
        seconds < 60L -> "أقل من دقيقة"
        seconds < 3600L -> String.format(
            Locale.US, "%d دقيقة", (seconds + 30L) / 60L)
        else -> String.format(
            Locale.US, "%d ساعة و%d دقيقة",
            seconds / 3600L, (seconds % 3600L + 30L) / 60L)
    }
    fun goToRemainingSeconds(remainingMeters: Double): Long {
        val totalMeters = goToRouteDistanceMeters.toDouble()
        if (goToEstimatedSeconds <= 0L || totalMeters <= 0.0) return 0L
        return (goToEstimatedSeconds * remainingMeters / totalMeters)
            .toLong().coerceAtLeast(0L)
    }
    fun goToModeTimeText(remainingMeters: Double): String {
        val seconds = goToRemainingSeconds(remainingMeters)
        return "نمط السفر: " + goToTravelMode.arabicLabel +
            if (seconds > 0L) {
                " • الوقت التقديري " + goToDurationText(seconds)
            } else ""
    }
    fun speakGoTo(key: String, message: String, force: Boolean = false) {
        if (!force && !goToVoiceArmed) return
        val now = System.currentTimeMillis()
        if (!force && key == goToLastSpokenKey &&
            now - goToLastSpokenAt < 30_000L) return
        goToLastSpokenKey = key; goToLastSpokenAt = now
        navigationVoice(message)
    }
    fun stopGoTo(speak: Boolean = false) {
        if (goToTargetPoint == null) return
        val name = goToTargetName
        val wasArmed = goToVoiceArmed
        goToTargetPoint = null; goToTargetName = ""; goToStatus = ""
        goToDistanceMeters = 0f; goToLocationPoint = null
        goToPreviousPoint = null; goToRoutePoints = emptyList()
        goToRouteTurns = emptyList(); goToRouteKind = ""
        goToEstimatedSeconds = 0L; goToRouteDistanceMeters = 0f
        goToComputeGeneration++
        goToComputing = false; goToNoRoute = false; goToNearestIndex = 0
        goToProgressArcMeters = null; goToProgressPoint = null
        goToPaused = false; goToVoiceArmed = false; goToDrawPoint = null
        goToLastSpokenKey = ""; goToLastSpokenAt = 0L
        locationMessage = "أُوقف اتجاه " + goToTravelMode.arabicLabel + " إلى " + name
        mapInstance?.style?.let { style -> addGoToDirectionLine(style) }
        if (speak && wasArmed) navigationVoice(locationMessage)
    }
    fun startGoTo(name: String, point: LatLng, modeKey: String = travelMode) {
        // Independent of trip recording: starting route guidance
        // never starts recording, and recording may run beside it
        // if Hilal chooses, with separate buttons and states.
        val fine = ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            locationMessage = "اضغط موقعي وامنح إذن الموقع قبل الاتجاه إلى مكان"
            return
        }
        stopReturnGuidance(speak = false)
        goToTravelMode = RouteTravelMode.fromKey(modeKey)
        travelMode = goToTravelMode.key
        appPreferences.edit().putString("travel_mode", travelMode).apply()
        goToComputeGeneration++
        goToTargetName = name.ifBlank { "النقطة المحددة" }
        goToTargetPoint = point
        goToPreviousPoint = null
        goToRoutePoints = emptyList(); goToRouteTurns = emptyList()
        goToRouteKind = ""; goToNoRoute = false; goToNearestIndex = 0
        goToProgressArcMeters = null; goToProgressPoint = null
        goToEstimatedSeconds = 0L; goToRouteDistanceMeters = 0f
        goToPaused = false; goToVoiceArmed = false; goToDrawPoint = null
        goToLastSpokenKey = ""; goToLastSpokenAt = 0L
        recordingFollowZoomDone = false; tripPanelExpanded = false
        liveDotAfterReturn = false
        selectedMapCoordinate = null; offlineSearchResults = emptyList()
        showSavedPlaces = false; showSettings = false
        goToStatus = "اتجاه " + goToTravelMode.arabicLabel + " إلى " +
            goToTargetName +
            " يعمل دون إنترنت، دون صوت عند بدء رسم الطريق، ثم بالإرشاد الصوتي أثناء السير، بانتظار إشارة الموقع"
        locationMessage = goToStatus
        // mapView is declared later in this composable; the
        // already-created map instance is the same map, and a
        // forward reference to mapView does not compile.
        mapInstance?.let { map ->
            showSearchMarker(map, point, goToTargetName)
            map.style?.let { style -> addGoToDirectionLine(style) }
        }
        // Same stable seeding as return: no stale point at start.
        goToLocationPoint = null
    }
    fun pauseGoTo() {
        if (goToTargetPoint == null || goToPaused) return
        goToPaused = true
        goToStatus = "إرشاد " + goToTravelMode.arabicLabel +
            " موقوف مؤقتًا إلى " + goToTargetName +
            " • بقي " + goToDistanceText(goToDistanceMeters.toDouble()) +
            " • " + goToModeTimeText(goToDistanceMeters.toDouble()) +
            if (goToRouteKind.isNotBlank()) " • " + goToRouteKind else ""
        locationMessage = goToStatus
        speakGoTo("pause", goToStatus, force = true)
    }
    // updateGoTo and computeGoToRoute call each other; local
    // functions cannot forward-reference, so compute is a var
    // assigned below and updateGoTo is declared before its users.
    var computeGoToRoute: (LatLng) -> Unit = {}

    fun updateGoTo(point: LatLng, initialDraw: Boolean = false) {
        val target = goToTargetPoint ?: return
        currentLocationPoint = point
        // Paused: written guidance and distance updates stop, the route line
        // and target stay, and resume continues the same route.
        // Separate from recording pause/stop.
        if (goToPaused) return
        // Silent at route-drawing start in walking, cars and
        // cycling alike: arm voice only after real travel of
        // 30 m from the draw point, then guidance speaks turns,
        // off-route, remaining distance and arrival as before.
        if (!goToVoiceArmed) {
            val drawnAt = goToDrawPoint
            if (drawnAt != null &&
                routeDistanceMeters(point, drawnAt) >= 30.0
            ) {
                goToVoiceArmed = true
            }
        }
        val straightDistance = routeDistanceMeters(point, target)
        val bearing = routeBearingDegrees(point, target)
        goToBearingDegrees = bearing.toFloat()
        if (straightDistance <= 30.0) {
            val name = goToTargetName
            val speakArrival = goToVoiceArmed && !initialDraw
            stopGoTo()
            locationMessage = "وصلت " + goToTravelMode.arabicLabel + " إلى " + name
            if (speakArrival) navigationVoice(locationMessage)
            return
        }
        if (goToRoutePoints.size < 2) {
            if (!goToComputing && !goToNoRoute) computeGoToRoute(point)
            if (goToNoRoute) {
                goToDistanceMeters = straightDistance.toFloat()
                goToStatus = "لا يوجد طريق مناسب لـ" +
                    goToTravelMode.arabicLabel + " مرسوم إلى " +
                    goToTargetName + " في بيانات الطرق المنزّلة • الاتجاه العام " +
                    arabicCardinalDirection(bearing) + " • " +
                    goToDistanceText(straightDistance)
                locationMessage = goToStatus
                if (!initialDraw) speakGoTo("no-route", goToStatus)
            }
            return
        }
        // Remaining distance and turns follow the street route
        // itself, like return guidance follows the saved route.
        val route = goToRoutePoints
        // Same continuous line projection as return guidance:
        // remaining falls while following the route and rises
        // when opposing it, and a nearby parallel street leg
        // can never steal the progress.
        val travelledSinceFix = goToProgressPoint?.let {
            routeDistanceMeters(it, point)
        } ?: 0.0
        val progress = routeProgressOnLine(
            route, goToCumulativeMeters, point, goToNearestIndex,
            goToProgressArcMeters, travelledSinceFix + 50.0)
            ?: return
        val nearestIndex = progress.segmentIndex
        val nearestDistance = progress.nearestDistance
        goToNearestIndex = nearestIndex
        goToProgressArcMeters = progress.arcMeters
        goToProgressPoint = point
        val remaining = progress.remainingMeters
        goToDistanceMeters = remaining.toFloat()
        if (remaining <= 30.0) {
            val name = goToTargetName
            val speakArrival = goToVoiceArmed && !initialDraw
            stopGoTo()
            locationMessage = "وصلت " + goToTravelMode.arabicLabel + " إلى " + name
            if (speakArrival) navigationVoice(locationMessage)
            return
        }
        val remainingText = "بقي " + goToDistanceText(remaining) +
            " • " + goToModeTimeText(remaining)
        if (nearestDistance > 150.0 &&
            System.currentTimeMillis() - goToComputedAt > 60_000L) {
            // Far off the route: recompute from here, street first
            // then labelled dirt shortcut, never a straight line.
            goToRoutePoints = emptyList(); goToRouteTurns = emptyList()
            goToProgressArcMeters = null; goToProgressPoint = null
            goToVoiceArmed = false; goToDrawPoint = null
            computeGoToRoute(point)
            return
        }
        if (nearestDistance > 60.0) {
            val back = arabicCardinalDirection(
                routeBearingDegrees(point, progress.nearestPoint))
            goToStatus = String.format(Locale.US,
                "أنت بعيد عن الطريق %.0f متر، اتجه %s نحو الخط. %s • %s",
                nearestDistance, back, remainingText, goToRouteKind)
        } else {
            val nextTurn = goToRouteTurns.firstOrNull {
                it.pointIndex > nearestIndex &&
                    routeDistanceMeters(point, route[it.pointIndex]) <= 120.0
            }
            if (nextTurn != null && kotlin.math.abs(nextTurn.angleDegrees) >= 30.0) {
                val side = if (nextTurn.angleDegrees > 0) "يمينًا" else "يسارًا"
                val sharp = if (kotlin.math.abs(nextTurn.angleDegrees) >= 110.0)
                    "انعطف بشدة " else "انعطف "
                val turnDistance = routeDistanceMeters(point, route[nextTurn.pointIndex])
                goToStatus = String.format(Locale.US,
                    "بعد %.0f متر %s%s%s. %s • %s", turnDistance, sharp, side,
                    if (nextTurn.roadName.isNotBlank())
                        " إلى " + nextTurn.roadName else "",
                    remainingText, goToRouteKind)
            } else {
                goToStatus = "إلى " + goToTargetName + ": " + remainingText +
                    " • " + goToRouteKind
            }
        }
        locationMessage = goToStatus
        if (!initialDraw) {
            if (nearestDistance > 60.0) {
                speakGoTo("off-route", goToStatus)
            } else {
                val nextTurn = goToRouteTurns.firstOrNull {
                    it.pointIndex > nearestIndex &&
                        routeDistanceMeters(point, route[it.pointIndex]) <= 120.0 &&
                        kotlin.math.abs(it.angleDegrees) >= 30.0
                }
                if (nextTurn != null) {
                    speakGoTo("turn-" + nextTurn.pointIndex, goToStatus)
                } else if (remaining >= 1000.0) {
                    speakGoTo(
                        "remaining-" + (remaining / 1000.0).toInt(),
                        remainingText + " إلى " + goToTargetName +
                            " بنمط " + goToTravelMode.arabicLabel)
                }
            }
        }
        mapInstance?.style?.let { style -> addGoToDirectionLine(style) }
    }
    fun resumeGoTo() {
        if (goToTargetPoint == null || !goToPaused) return
        goToPaused = false
        goToStatus = "استؤنف إرشاد " + goToTravelMode.arabicLabel + " إلى " + goToTargetName
        locationMessage = goToStatus
        speakGoTo("resume", goToStatus, force = true)
        // Same route continues; the immediate refresh stays written
        // so resume is not followed by a second announcement.
        // Guidance re-arms after 30 m of travel in every mode,
        // exactly like the first draw. If the route was never
        // computed, the next location fix computes it from here.
        goToVoiceArmed = false
        goToDrawPoint = goToLocationPoint ?: currentLocationPoint
        goToLocationPoint?.let { updateGoTo(it, initialDraw = true) }
            ?: currentLocationPoint?.let { updateGoTo(it, initialDraw = true) }
    }
    computeGoToRoute = compute@{ from ->
        val target = goToTargetPoint ?: return@compute
        if (goToComputing) return@compute
        goToComputing = true
        goToComputedAt = System.currentTimeMillis()
        val generation = ++goToComputeGeneration
        val mode = goToTravelMode
        goToStatus = "جارٍ حساب طريق " + mode.arabicLabel + " إلى " +
            goToTargetName + " دون إنترنت…"
        locationMessage = goToStatus
        val targetName = goToTargetName
        Thread {
            val route = OfflineRoadRouter.route(
                context.filesDir,
                RoutePoint(from.latitude, from.longitude),
                RoutePoint(target.latitude, target.longitude),
                mode
            )
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (generation != goToComputeGeneration) return@post
                goToComputing = false
                if (goToTargetPoint != target || goToTravelMode != mode) return@post
                if (route == null) {
                    // Honest fallback: no street and no mapped dirt
                    // shortcut in the downloaded road data. No line
                    // is invented across the desert.
                    goToNoRoute = true
                    goToRoutePoints = emptyList(); goToRouteTurns = emptyList()
                    goToRouteKind = ""
                    goToEstimatedSeconds = 0L; goToRouteDistanceMeters = 0f
                    goToStatus = "لا يوجد طريق مناسب لـ" + mode.arabicLabel +
                        " مرسوم إلى " + targetName +
                        " في بيانات الطرق المنزّلة. لن أرسم خطًا مخترعًا عبر الصحراء"
                    locationMessage = goToStatus
                    mapInstance?.style?.let { style -> addGoToDirectionLine(style) }
                    // Written only at drawing in every mode; after
                    // 30 m of travel, updates may speak the
                    // general direction.
                    goToVoiceArmed = false
                    goToDrawPoint = goToLocationPoint ?: from
                } else {
                    goToNoRoute = false
                    goToRoutePoints = route.points.map {
                        LatLng(it.latitude, it.longitude)
                    }
                    goToCumulativeMeters = cumulativeRouteMeters(goToRoutePoints)
                    goToRouteTurns = route.turns
                    goToNearestIndex = 0
                    goToProgressArcMeters = null; goToProgressPoint = null
                    goToRouteKind = when {
                        !route.dirtShortcut -> "نوع الطريق: شارع"
                        route.dirtMeters < route.distanceMeters * 0.9 ->
                            "نوع الطريق: شارع وترابي/مختصر"
                        else -> "نوع الطريق: ترابي/مختصر"
                    }
                    goToDistanceMeters = route.distanceMeters.toFloat()
                    goToRouteDistanceMeters = route.distanceMeters.toFloat()
                    goToEstimatedSeconds = route.estimatedSeconds.toLong()
                    goToStatus = "إلى " + targetName + ": " +
                        goToDistanceText(route.distanceMeters) + " • " +
                        goToModeTimeText(route.distanceMeters) + " • " +
                        goToRouteKind + " • " + mode.speedAssumptionArabic
                    locationMessage = goToStatus
                    mapInstance?.style?.let { style -> addGoToDirectionLine(style) }
                    // No voice at the beginning of route drawing
                    // in walking, cars or cycling: the first
                    // refresh is written only and voice arms after
                    // 30 m of actual travel from the draw point.
                    goToVoiceArmed = false
                    goToDrawPoint = goToLocationPoint ?: from
                    goToLocationPoint?.let { updateGoTo(it, initialDraw = true) }
                }
            }
        }.start()
    }

    fun changeGoToTravelMode(mode: RouteTravelMode) {
        travelMode = mode.key
        appPreferences.edit().putString("travel_mode", mode.key).apply()
        if (goToTargetPoint == null) {
            goToTravelMode = mode
            return
        }
        if (goToTravelMode == mode && goToRoutePoints.size >= 2) return
        goToTravelMode = mode
        goToComputeGeneration++
        goToComputing = false
        goToRoutePoints = emptyList(); goToRouteTurns = emptyList()
        goToRouteKind = ""; goToNoRoute = false; goToNearestIndex = 0
        goToProgressArcMeters = null; goToProgressPoint = null
        goToEstimatedSeconds = 0L; goToRouteDistanceMeters = 0f
        goToVoiceArmed = false; goToDrawPoint = null
        goToLastSpokenKey = ""; goToLastSpokenAt = 0L
        goToStatus = "جارٍ إعادة حساب طريق " + mode.arabicLabel +
            " إلى " + goToTargetName + " دون إنترنت…"
        locationMessage = goToStatus
        mapInstance?.style?.let { style -> addGoToDirectionLine(style) }
        if (!goToPaused) {
            (goToLocationPoint ?: currentLocationPoint)?.let {
                computeGoToRoute(it)
            }
        }
    }

    fun deleteDisplayedRoute() {
        // Capture the route before stopping return clears the
        // displayed saved trip from the recording panel.
        val saved = tripPendingDelete ?: displayedSavedTrip
        stopReturnGuidance(speak = false)
        if (saved != null) {
            persistTripHistory(tripHistory.filterNot {
                it.savedAt == saved.savedAt && it.name == saved.name
            })
        }
        // Clear the live copy too, or the one-second poll would
        // redraw the deleted line immediately.
        context.getSharedPreferences("trip_live", android.content.Context.MODE_PRIVATE)
            .edit().putString("route_points", "[]").apply()
        routePoints = emptyList()
        savedRouteKeptOnMap = false
        displayedSavedTrip = null
        tripPendingDelete = null
        selectedTrip = null
        showDeleteRouteDialog = false
        locationMessage = "تم حذف المسار من الخريطة"
    }
    // Written, edited and hidden names update in place on the live
    // style: a small overlay source for written/edited names plus
    // dynamic filters for hidden originals and line labels. Adding
    // or deleting a name used to rebuild the whole label file and
    // reload the style, so the name appeared and vanished late
    // (field report); now it is immediate, with no style rebuild.
    var liveNamesStyle by remember { mutableStateOf<Style?>(null) }
    val liveNamesOriginals = remember {
        mutableMapOf<String, Pair<Expression?, Expression?>>()
    }
    fun liveNameKey(raw: String): String {
        var key = raw.lowercase(java.util.Locale.ROOT)
            .replace(Regex("[\\u064B-\\u0652\\u0670\\u0640]"), "")
            .replace('\u0623', '\u0627').replace('\u0625', '\u0627')
            .replace('\u0622', '\u0627').replace('\u0649', '\u064A')
            .replace('\u0629', '\u0647')
            .replace(Regex("[\\p{Punct}]+"), " ")
            .replace(Regex("\\s+"), " ").trim()
        for (prefix in listOf("wadi ", "wady ", "jabal ", "jebel ",
                "mount ", "\u0648\u0627\u062f\u064a ",
                "\u0642\u0646\u0627\u062a ",
                "\u0642\u0646\u0627\u0647 ", "qanat ",
                "\u0634\u0639\u0628 ", "\u062c\u0628\u0644 ",
                "\u0648\u0644\u0627\u064a\u0647 ",
                "\u0645\u062d\u0627\u0641\u0638\u0647 ",
                "\u0645\u062f\u064a\u0646\u0647 ",
                "\u0627\u0644")) {
            if (key.startsWith(prefix)) {
                key = key.removePrefix(prefix).trim(); break
            }
        }
        return key
    }
    var lastLiveNamesSignature by remember { mutableStateOf<String?>(null) }
    fun applyLiveNames(style: Style, force: Boolean = false) {
        // A style being swapped/rotated can reject overlay edits;
        // that must never exit the app. Reset the signature so
        // the next style/rotation retries the written names.
        try {
        // Audit of recent instant-name work: this used to rebuild
        // overlay + every symbol filter on every location/style
        // effect. Names still update instantly when their signature
        // changes or a new style arrives; unchanged repeats are free.
        val signature = savedPlaces.joinToString(";") {
            it.id.toString() + "|" + it.name + "|" + it.hidden + "|" +
                it.latitude + "|" + it.longitude + "|" +
                it.textSizeSp + "|" + it.colorHex
        } + "#" + nameOverrides.joinToString(";") {
            it.key + "|" + it.originalName + "|" + it.customName + "|" +
                it.hidden + "|" + it.latitude + "|" + it.longitude + "|" +
                it.sourceLayer + "|" + it.scope + "|" + it.featureId
        }
        // force means "new style arrived"; on the same style
        // with the same signature recreating both overlay
        // layers is main-thread churn (ANR field report).
        if (liveNamesStyle === style &&
            lastLiveNamesSignature == signature &&
            style.getLayer("user-names-live-labels") != null &&
            style.getLayer("user-names-edited-labels") != null &&
            style.getSourceAs<GeoJsonSource>("user-names-live") != null
        ) return
        lastLiveNamesSignature = signature
        val freshStyle = liveNamesStyle !== style
        if (freshStyle) {
            liveNamesStyle = style
            liveNamesOriginals.clear()
            style.getLayers().filterIsInstance<SymbolLayer>().forEach { layer ->
                if (layer.id.startsWith("offline-place-labels-") ||
                    layer.sourceLayer in setOf("waterways", "roads", "railways")
                ) {
                    liveNamesOriginals[layer.id] =
                        layer.filter to layer.textField?.expression
                }
            }
        }
        // Overlay: every written name and every edited place name,
        // drawn at once above the baked originals.
        val features = mutableListOf<org.maplibre.geojson.Feature>()
        savedPlaces.filter { it.name.isNotBlank() && !it.hidden }
            .distinctBy { place ->
                place.name.trim() + "|" + place.latitude + "|" +
                    place.longitude + "|" + place.textSizeSp + "|" +
                    place.colorHex
            }.forEach { place ->
            features.add(org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.Point.fromLngLat(
                    place.longitude, place.latitude)).apply {
                addStringProperty("name", place.name.trim())
                addStringProperty("kind", "written")
                addNumberProperty("userPlaceId", place.id)
                addStringProperty("color", place.colorHex)
                addNumberProperty("textSize", place.textSizeSp)
            })
        }
        nameOverrides.filter {
            !it.hidden && it.customName.isNotBlank() && it.sourceLayer.isBlank()
        }.distinctBy { o ->
            o.customName.trim() + "|" + o.latitude + "|" + o.longitude
        }.forEach { o ->
            features.add(org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.Point.fromLngLat(
                    o.longitude, o.latitude)).apply {
                addStringProperty("name", o.customName)
                addStringProperty("kind", "edited-original")
                addStringProperty("color", "#1F2A33")
                addNumberProperty("textSize", 14f)
            })
        }
        val collection =
            org.maplibre.geojson.FeatureCollection.fromFeatures(features)
        val existingOverlay = style.getSourceAs<GeoJsonSource>("user-names-live")
        if (existingOverlay != null) {
            existingOverlay.setGeoJson(collection)
        } else {
            style.addSource(GeoJsonSource("user-names-live", collection))
        }
        // Field fault: written names never drew and manager show
        // left only the red pin. This layer named no font, so
        // MapLibre asked the offline glyphs for its default font
        // stack, which the packs do not carry; every other label
        // layer names the local NotoSansRegular. Name it here,
        // and repair/recreate the layer on every apply so a style
        // reload or layer switch can never leave source without
        // its label layer, at any zoom, above baked labels.
        // Hilal's spec (2026-12-31): names he wrote himself stay
        // off the zoomed-out map and appear from the first level
        // of his video (village view) upward, in every layer.
        // Field evidence: at minzoom 12 they appeared only after
        // zooming well past that first frame, so the first frame
        // is below 12; 11 puts them on that first frame while
        // staying absent on the whole-Oman view. Edited originals keep
        // drawing at every zoom, because the baked original
        // they replace is suppressed; hiding the replacement
        // would leave a nameless place.
        // Recreate both overlay layers on every apply: a layer
        // carried in a saved style can keep a stale minzoom or
        // filter from an older version and hide every written
        // name; a fresh layer cannot.
        fun overlayLayer(id: String): SymbolLayer {
            style.getLayer(id)?.let { style.removeLayer(it) }
            return SymbolLayer(id, "user-names-live").also { layer ->
                if (style.getLayer("current-location-glow") != null) {
                    style.addLayerBelow(layer, "current-location-glow")
                } else {
                    style.addLayer(layer)
                }
            }
        }
        val writtenOverlay = overlayLayer("user-names-live-labels")
        val editedOverlay = overlayLayer("user-names-edited-labels")
        writtenOverlay.minZoom = 11f
        writtenOverlay.maxZoom = 24f
        writtenOverlay.setFilter(Expression.eq(
            Expression.get("kind"), Expression.literal("written")))
        editedOverlay.minZoom = 0f
        editedOverlay.maxZoom = 24f
        editedOverlay.setFilter(Expression.eq(
            Expression.get("kind"), Expression.literal("edited-original")))
        listOf(writtenOverlay, editedOverlay).forEach { overlay ->
        overlay.setProperties(
            textField(Expression.get("name")),
            textFont(arrayOf("NotoSansRegular")),
            textSize(Expression.get("textSize")),
            textColor(Expression.get("color")),
            // Hilal's later order: a light white shadow/halo
            // around the written name, subtle and readable in
            // all four layers and every chosen colour/size. No
            // blur: blur plus translucency broke the halo into
            // scattered pale patches around Arabic letters, even
            // for names brought back by restore (field report).
            // A slightly wider, near-solid, unblurred halo stays
            // attached evenly to the word. Set on every apply so
            // a saved style cannot change it.
            textHaloColor("rgba(255,255,255,0.82)"),
            textHaloWidth(0.9f),
            textHaloBlur(0.0f),
            textAnchor("bottom"),
            textOffset(arrayOf(0f, -0.7f)),
            textMaxWidth(12f),
            textAllowOverlap(true),
            textIgnorePlacement(true),
            symbolSortKey(0f)
        )
        }
        // Hidden or edited originals leave the baked place labels
        // at once; restoring removes the filter and the original
        // is back in the same frame.
        val suppressed = nameOverrides.filter {
            it.hidden || it.customName.isNotBlank()
        }
        // A fresh style already carries its original filters and
        // text fields; with no overrides at all, rewriting every
        // label layer's filter on every switch is main-thread work
        // that delays the new layer for nothing.
        if (freshStyle && suppressed.isEmpty()) {
            // Fresh style already has original place-label filters.
        } else style.getLayers().filterIsInstance<SymbolLayer>()
            .filter { it.id.startsWith("offline-place-labels-") }
            .forEach { layer ->
                val original = liveNamesOriginals[layer.id]?.first
                if (suppressed.isEmpty()) {
                    layer.setFilter(original ?: Expression.literal(true))
                } else {
                    val matches = suppressed.map { o ->
                        val nameMatch = Expression.eq(
                            Expression.get("nameKey"),
                            Expression.literal(liveNameKey(o.originalName)))
                        if (o.scope == "all-name") nameMatch
                        else Expression.all(
                            nameMatch,
                            Expression.gte(Expression.get("lat"),
                                Expression.literal(o.latitude - 0.30)),
                            Expression.lte(Expression.get("lat"),
                                Expression.literal(o.latitude + 0.30)),
                            Expression.gte(Expression.get("lon"),
                                Expression.literal(o.longitude - 0.30)),
                            Expression.lte(Expression.get("lon"),
                                Expression.literal(o.longitude + 0.30)))
                    }.toTypedArray()
                    val notSuppressed =
                        Expression.not(Expression.any(*matches))
                    layer.setFilter(
                        if (original == null) notSuppressed
                        else Expression.all(original, notSuppressed))
                }
            }
        // Line labels (waterway/road/railway names in the packs)
        // hide and rename in place too, restoring the captured
        // original filter and text field when no override applies.
        fun effectiveLine(o: UserNameOverride): Triple<String, String, String>? {
            if (o.sourceLayer in setOf("waterways", "roads", "railways")) {
                return Triple(o.sourceLayer, o.scope.ifBlank { "feature" },
                    o.featureId)
            }
            val legacy = listOf(
                "hot-osm-oman-waterways|" to "waterways",
                "hot-osm-oman-roads|" to "roads",
                "hot-osm-oman-railways|" to "railways"
            ).firstOrNull { o.key.startsWith(it.first) } ?: return null
            return Triple(legacy.second, "feature",
                o.key.removePrefix(legacy.first))
        }
        fun lineMatch(o: UserNameOverride, e: Triple<String, String, String>): Expression =
            if (e.second == "all-name") {
                Expression.any(*listOf("name_ar", "name", "name_en").map { field ->
                    Expression.eq(
                        Expression.coalesce(
                            Expression.get(field), Expression.literal("")),
                        Expression.literal(o.originalName))
                }.toTypedArray())
            } else {
                val byText = Expression.eq(
                    Expression.coalesce(
                        Expression.get("id"), Expression.literal("")),
                    Expression.literal(e.third))
                val numeric = e.third.toDoubleOrNull()
                if (numeric == null) byText
                else Expression.any(byText, Expression.eq(
                    Expression.coalesce(
                        Expression.get("id"), Expression.literal(-1.0)),
                    Expression.literal(numeric)))
            }
        style.getLayers().filterIsInstance<SymbolLayer>()
            .filter { layer ->
                layer.sourceLayer in setOf("waterways", "roads", "railways") &&
                    (!freshStyle || nameOverrides.any { o ->
                        val e = effectiveLine(o)
                        e != null && e.first == layer.sourceLayer
                    })
            }
            .forEach { layer ->
                val applicable = nameOverrides.mapNotNull { o ->
                    val e = effectiveLine(o) ?: return@mapNotNull null
                    if (e.first != layer.sourceLayer) null else o to e
                }
                val originals = liveNamesOriginals[layer.id]
                val hidden = applicable.filter { it.first.hidden }
                layer.setFilter(
                    if (hidden.isEmpty()) originals?.first ?: Expression.literal(true)
                    else {
                        val notHidden = Expression.all(
                            *hidden.map {
                                Expression.not(lineMatch(it.first, it.second))
                            }.toTypedArray())
                        val originalFilter = originals?.first
                        if (originalFilter == null) notHidden
                        else Expression.all(originalFilter, notHidden)
                    })
                val edited = applicable.filter {
                    !it.first.hidden && it.first.customName.isNotBlank()
                }
                val originalField = originals?.second
                if (originalField != null) {
                    layer.setProperties(textField(
                        if (edited.isEmpty()) originalField
                        else Expression.switchCase(
                            *edited.flatMap {
                                listOf(lineMatch(it.first, it.second),
                                    Expression.literal(it.first.customName))
                            }.toTypedArray(),
                            originalField)))
                }
            }
        } catch (failure: Throwable) {
            lastLiveNamesSignature = null
            liveNamesStyle = null
        }
    }

    LaunchedEffect(userNamesLoaded, mapInstance) {
        if (userNamesLoaded) {
            mapInstance?.style?.let { applyLiveNames(it, force = true) }
        }
    }

    // Optional backup, both ways Hilal ordered: a file with no account,
    // and Google Drive app-data for whoever chooses an account. Neither
    // is required for the offline map. Restored written/edited/hidden
    // names are applied to the live style at once and again on every
    // layer style load, so all four layers carry them with no extra
    // activation step, including after the packs are downloaded later.
    val backupManager = remember(context) { BackupManager(context) }
    val googleDriveBackupClient = remember(context) {
        GoogleDriveBackupClient(context)
    }
    var backupBusy by remember { mutableStateOf(false) }
    var backupStatus by remember { mutableStateOf("") }
    var pendingBackupImport by remember { mutableStateOf<ParsedBackup?>(null) }
    var pendingBackupSource by remember { mutableStateOf("") }
    var backupReplaceConfirm by remember { mutableStateOf(false) }
    var pendingDriveAction by remember { mutableStateOf("") }
    // Display only: the last Google account that successfully saved or
    // restored. It is never put in a backup file and grants no access;
    // clearing it only hides the line, the next Drive operation shows
    // the account actually used then (changed accounts replace it).
    var googleDriveConnectedEmail by remember {
        mutableStateOf(
            appPreferences.getString("google_drive_connected_email", "")
                .orEmpty()
        )
    }
    var googleDriveAccountConnectedNoEmail by remember {
        mutableStateOf(false)
    }
    // Last successful backup moments, persisted on this phone only.
    // Zero means this install has not recorded one yet; the date is
    // never guessed for backups made before this display existed.
    var lastFileBackupAt by remember {
        mutableStateOf(appPreferences.getLong("last_file_backup_at", 0L))
    }
    var lastDriveBackupAt by remember {
        mutableStateOf(appPreferences.getLong("last_drive_backup_at", 0L))
    }
    fun rememberLastBackup(file: Boolean, createdAt: Long) {
        if (createdAt <= 0L) return
        if (file) {
            lastFileBackupAt = createdAt
            appPreferences.edit().putLong("last_file_backup_at", createdAt).apply()
        } else {
            lastDriveBackupAt = createdAt
            appPreferences.edit().putLong("last_drive_backup_at", createdAt).apply()
        }
    }
    fun lastBackupText(label: String, createdAt: Long): String =
        if (createdAt <= 0L) "$label: لا توجد نسخة محفوظة بعد"
        else label + ": " + java.text.SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss", java.util.Locale.US
        ).format(java.util.Date(createdAt))
    val backupAppVersion = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
                .versionName ?: "1.123.0"
        }.getOrDefault("1.123.0")
    }
    fun backupFileName(): String {
        val stamp = java.text.SimpleDateFormat(
            "yyyy-MM-dd-HHmm", java.util.Locale.US
        ).format(java.util.Date())
        return "offline-road-tracker-backup-$stamp.json"
    }
    fun backupSummaryText(summary: BackupSummary): String {
        val date = java.text.SimpleDateFormat(
            "yyyy-MM-dd HH:mm", java.util.Locale.US
        ).format(java.util.Date(summary.createdAt))
        return "تاريخ النسخة: $date\n" +
            "أسماء مكتوبة: ${summary.savedPlaces} • " +
            "أسماء معدّلة أو مخفية: ${summary.nameOverrides}\n" +
            "اتجاهات محفوظة: ${summary.savedDirections} • " +
            "مسارات محفوظة: ${summary.savedRoutes}\n" +
            "مناطق واضحة (الاسم والحدود فقط): ${summary.clearAreas}"
    }
    fun refreshAfterBackupRestore(
        parsed: ParsedBackup,
        result: BackupRestoreResult
    ) {
        // Reload every restored collection into Compose state, then force
        // the live-name overlay on the current style. The same force runs
        // in every style callback, so road, satellite, hybrid and terrain
        // each receive the names as soon as that layer is drawn.
        savedPlaces = loadSavedPlaces()
        nameOverrides = loadNameOverrides()
        userNamesLoaded = true
        savedDirections = loadSavedDirections()
        savedDirectionsLoaded = true
        tripHistory = loadTripHistory()
        voiceEnabled = appPreferences.getBoolean("voice_enabled", true)
        travelMode = appPreferences.getString("travel_mode", "walking")
            ?: "walking"
        goToTravelMode = RouteTravelMode.fromKey(travelMode)
        mapAppearance = appPreferences.getString("map_appearance", "day")
            ?: "day"
        distanceUnit = appPreferences.getString("distance_unit", "km")
            ?: "km"
        speedUnit = appPreferences.getString("speed_unit", "kmh")
            ?: "kmh"
        recordingAccuracy = RecordingAccuracy.fromId(
            appPreferences.getString(RecordingAccuracy.KEY, null)
        )
        routeVisible = appPreferences.getBoolean("route_visible", true)
        val restoredLayer = parsed.data.optJSONObject("settings")
            ?.optString("active_offline_map_layer_type")
            .orEmpty()
            .ifBlank { "road" }
        activeOfflineLayerType = restoredLayer
        val activePackInstalled = installedMapPackages.any {
            it.packageId == activeOfflineMapPackageId
        }
        if (!activePackInstalled) {
            val pack = installedMapPackages.firstOrNull {
                it.layerType == restoredLayer && it.region == "OM"
            } ?: installedMapPackages.firstOrNull {
                it.layerType == "road" && it.region == "OM"
            }
            if (pack != null) {
                activeOfflineMapPackageId = pack.packageId
                activeOfflineLayerType = pack.layerType
                appPreferences.edit()
                    .putString("active_offline_map_package", pack.packageId)
                    .putString("active_offline_map_layer_type", pack.layerType)
                    .remove("backup_pending_layer_type")
                    .apply()
            } else {
                // Restore before downloading the packs: remember the
                // layer, and activate it automatically when the pack
                // arrives. No second activation tap is needed.
                appPreferences.edit()
                    .putString("backup_pending_layer_type", restoredLayer)
                    .apply()
            }
        }
        Thread {
            val areas = runCatching { clearAreaManager.list() }
                .getOrDefault(emptyList())
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                clearAreas = areas
                clearAreaStyleTick++
                mapInstance?.style?.let { applyLiveNames(it, force = true) }
            }
        }.start()
        userNamesTick++
        mapInstance?.style?.let { applyLiveNames(it, force = true) }
        val driveAccountNote = when {
            pendingBackupSource != "Google Drive" -> ""
            googleDriveConnectedEmail.isNotBlank() ->
                "\nالحساب المتصل: $googleDriveConnectedEmail"
            googleDriveAccountConnectedNoEmail ->
                "\nحساب Google متصل، ولم يُظهر Google البريد."
            else -> ""
        }
        backupStatus =
            (if (result.mode == BackupRestoreMode.MERGE) {
                "تم الدمج وتطبيق الأسماء على الطبقات الأربع فورًا. " +
                    backupSummaryText(result.summary)
            } else {
                "تم الاستبدال وتطبيق الأسماء على الطبقات الأربع فورًا. " +
                    backupSummaryText(result.summary)
            }) + driveAccountNote
    }
    fun performBackupRestore(mode: BackupRestoreMode) {
        val parsed = pendingBackupImport ?: return
        if (backupBusy) return
        backupBusy = true
        backupStatus = "جارٍ الاستعادة والتحقق..."
        Thread {
            val outcome = runCatching { backupManager.restore(parsed, mode) }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                backupBusy = false
                outcome.fold(
                    onSuccess = { result ->
                        pendingBackupImport = null
                        backupReplaceConfirm = false
                        refreshAfterBackupRestore(parsed, result)
                    },
                    onFailure = { error ->
                        backupStatus = "فشلت الاستعادة وبقيت بياناتك كما هي: " +
                            (error.message ?: "ملف غير صالح")
                    }
                )
            }
        }.start()
    }
    fun promptBackupImport(bytes: ByteArray, sourceLabel: String) {
        backupBusy = true
        backupStatus = "جارٍ فحص النسخة الاحتياطية..."
        Thread {
            val outcome = runCatching { backupManager.parse(bytes) }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                backupBusy = false
                outcome.fold(
                    onSuccess = { parsed ->
                        if (sourceLabel == "Google Drive") {
                            rememberLastBackup(false, parsed.summary.createdAt)
                        }
                        pendingBackupImport = parsed
                        pendingBackupSource = sourceLabel
                        backupReplaceConfirm = false
                        backupStatus = "النسخة صالحة. اختر الدمج أو الاستبدال."
                    },
                    onFailure = { error ->
                        backupStatus = "رُفضت النسخة وبقيت بياناتك كما هي: " +
                            (error.message ?: "ملف غير صالح")
                    }
                )
            }
        }.start()
    }
    fun readBackupBytes(uri: android.net.Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("تعذر فتح ملف النسخة الاحتياطية")
        return input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                require(output.size() <= BackupManager.MAX_BACKUP_BYTES) {
                    "ملف النسخة الاحتياطية أكبر من الحد المسموح"
                }
            }
            output.toByteArray()
        }
    }
    fun continueGoogleDriveBackup(accessToken: String) {
        val action = pendingDriveAction
        pendingDriveAction = ""
        backupBusy = true
        backupStatus = if (action == "restore") {
            "جارٍ جلب النسخة من Google Drive..."
        } else {
            "جارٍ حفظ النسخة في Google Drive..."
        }
        Thread {
            val outcome = runCatching {
                var driveBackupAt = 0L
                val bytes = if (action == "restore") {
                    googleDriveBackupClient.download(accessToken)
                } else {
                    val created = backupManager.createBackup(backupAppVersion)
                    val modifiedTime = googleDriveBackupClient.upload(
                        accessToken, created.json
                    )
                    // Drive's own modifiedTime is the saved moment; the
                    // backup's createdAt is the honest fallback.
                    driveBackupAt = runCatching {
                        java.text.SimpleDateFormat(
                            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                            java.util.Locale.US
                        ).apply {
                            timeZone = java.util.TimeZone.getTimeZone("UTC")
                        }.parse(modifiedTime)?.time ?: 0L
                    }.getOrDefault(0L).takeIf { it > 0L } ?: created.createdAt
                    ByteArray(0)
                }
                // Only after the save/restore itself succeeded. A missing
                // address never turns that success into a failure.
                Triple(bytes, driveBackupAt, googleDriveBackupClient
                    .connectedAccountEmail(accessToken))
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                backupBusy = false
                outcome.fold(
                    onSuccess = { (bytes, driveBackupAt, connectedEmail) ->
                        if (connectedEmail.isNullOrBlank()) {
                            // Do not keep showing a previous account: this
                            // operation may have used a different one.
                            googleDriveConnectedEmail = ""
                            googleDriveAccountConnectedNoEmail = true
                            appPreferences.edit()
                                .remove("google_drive_connected_email")
                                .apply()
                        } else {
                            googleDriveConnectedEmail = connectedEmail
                            googleDriveAccountConnectedNoEmail = false
                            appPreferences.edit()
                                .putString(
                                    "google_drive_connected_email",
                                    connectedEmail
                                )
                                .apply()
                        }
                        if (action == "restore") {
                            promptBackupImport(bytes, "Google Drive")
                        } else {
                            rememberLastBackup(false, driveBackupAt)
                            backupStatus =
                                "حُفظت النسخة في مجلد التطبيق الخاص في Google Drive. " +
                                    "\n" + lastBackupText(
                                        "آخر نسخة في Google Drive", driveBackupAt
                                    ) +
                                    "\nلا تشمل حزم الخرائط ولا بلاطات المناطق الواضحة." +
                                    if (googleDriveConnectedEmail.isNotBlank()) {
                                        "\nالحساب المتصل: " +
                                            googleDriveConnectedEmail
                                    } else {
                                        "\nحساب Google متصل، ولم يُظهر Google البريد."
                                    }
                        }
                    },
                    onFailure = { error ->
                        backupStatus = error.message
                            ?: "تعذر إكمال عملية Google Drive"
                    }
                )
            }
        }.start()
    }
    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && !backupBusy) {
            backupBusy = true
            backupStatus = "جارٍ إنشاء ملف النسخة الاحتياطية..."
            Thread {
                val outcome = runCatching {
                    val created = backupManager.createBackup(backupAppVersion)
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("تعذر فتح مكان الحفظ")
                    output.use {
                        it.write(created.json.toByteArray(Charsets.UTF_8))
                    }
                    created.createdAt
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    backupBusy = false
                    backupStatus = outcome.fold(
                        onSuccess = { createdAt ->
                            rememberLastBackup(true, createdAt)
                            "حُفظ ملف النسخة الاحتياطية دون حساب. " +
                                "\n" + lastBackupText(
                                    "آخر نسخة ملف", createdAt
                                ) +
                                "\nلا يشمل حزم الخرائط ولا بلاطات المناطق الواضحة."
                        },
                        onFailure = { error ->
                            "تعذر حفظ النسخة: " +
                                (error.message ?: "خطأ غير معروف")
                        }
                    )
                }
            }.start()
        }
    }
    val backupImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !backupBusy) {
            backupBusy = true
            backupStatus = "جارٍ قراءة ملف النسخة الاحتياطية..."
            Thread {
                val outcome = runCatching { readBackupBytes(uri) }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    backupBusy = false
                    outcome.fold(
                        onSuccess = { bytes ->
                            promptBackupImport(bytes, "ملف")
                        },
                        onFailure = { error ->
                            backupStatus = "تعذر قراءة النسخة وبقيت بياناتك كما هي: " +
                                (error.message ?: "ملف غير صالح")
                        }
                    )
                }
            }.start()
        }
    }
    val googleDriveResolutionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val activity = context as? android.app.Activity
        if (activity == null) {
            pendingDriveAction = ""
            backupStatus = "تعذر فتح اختيار حساب Google"
        } else {
            googleDriveBackupClient.authorizationResult(
                activity = activity,
                data = result.data,
                onToken = { token -> continueGoogleDriveBackup(token) },
                onError = { message ->
                    pendingDriveAction = ""
                    backupStatus = message
                }
            )
        }
    }
    fun startGoogleDriveBackup(action: String) {
        if (backupBusy) return
        val activity = context as? android.app.Activity
        if (activity == null) {
            backupStatus = "تعذر فتح اختيار حساب Google"
            return
        }
        pendingDriveAction = action
        backupStatus = "اختر حساب Google واسمح بمجلد التطبيق الخاص فقط..."
        googleDriveBackupClient.authorize(
            activity = activity,
            onToken = { token -> continueGoogleDriveBackup(token) },
            onResolution = { pendingIntent ->
                runCatching {
                    googleDriveResolutionLauncher.launch(
                        androidx.activity.result.IntentSenderRequest.Builder(
                            pendingIntent.intentSender
                        ).build()
                    )
                }.onFailure {
                    pendingDriveAction = ""
                    backupStatus = googleDriveBackupClient.setupMessage()
                }
            },
            onError = { message ->
                pendingDriveAction = ""
                backupStatus = message
            }
        )
    }
    fun shareBackupFile() {
        if (backupBusy) return
        backupBusy = true
        backupStatus = "جارٍ تجهيز ملف النسخة للمشاركة..."
        Thread {
            val outcome = runCatching {
                val directory = java.io.File(
                    context.cacheDir, "backup-exports"
                ).apply { mkdirs() }
                val file = java.io.File(directory, backupFileName())
                val created = backupManager.createBackup(backupAppVersion)
                file.writeText(created.json, Charsets.UTF_8)
                created.createdAt to androidx.core.content.FileProvider.getUriForFile(
                    context,
                    context.packageName + ".fileprovider",
                    file
                )
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                backupBusy = false
                outcome.fold(
                    onSuccess = { (createdAt, uri) ->
                        rememberLastBackup(true, createdAt)
                        backupStatus = lastBackupText("آخر نسخة ملف", createdAt)
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(
                                Intent.EXTRA_SUBJECT,
                                "نسخة احتياطية لمسجل الطريق"
                            )
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching {
                            context.startActivity(
                                Intent.createChooser(intent, "مشاركة النسخة الاحتياطية")
                            )
                        }.onFailure {
                            backupStatus = "لا يوجد تطبيق متاح لمشاركة الملف"
                        }
                    },
                    onFailure = { error ->
                        backupStatus = "تعذر تجهيز النسخة: " +
                            (error.message ?: "خطأ غير معروف")
                    }
                )
            }
        }.start()
    }

    // If restore happened before the map packs were downloaded, activate
    // the restored layer as soon as its pack appears and force the names
    // onto the drawn style. Every later layer switch does the same in its
    // style callback, so the four layers all carry the restored names.
    LaunchedEffect(
        installedPackagesSignature, installedMapPackagesLoaded,
        mapInstance, mapStyleTick, userNamesTick
    ) {
        if (installedMapPackagesLoaded) {
            val pendingLayer = appPreferences.getString(
                "backup_pending_layer_type", null
            )
            val activeInstalled = installedMapPackages.any {
                it.packageId == activeOfflineMapPackageId
            }
            if (!pendingLayer.isNullOrBlank() && !activeInstalled) {
                val pack = installedMapPackages.firstOrNull {
                    it.layerType == pendingLayer && it.region == "OM"
                } ?: installedMapPackages.firstOrNull {
                    it.layerType == "road" && it.region == "OM"
                }
                if (pack != null) {
                    activeOfflineMapPackageId = pack.packageId
                    activeOfflineLayerType = pack.layerType
                    appPreferences.edit()
                        .putString("active_offline_map_package", pack.packageId)
                        .putString(
                            "active_offline_map_layer_type", pack.layerType
                        )
                        .remove("backup_pending_layer_type")
                        .apply()
                }
            }
        }
        if (userNamesLoaded) {
            mapInstance?.style?.let { applyLiveNames(it, force = true) }
        }
    }

    // Slightly smaller luminous blue dot with a subtle glow and a small
    // white ring, like Guardian. Added as the topmost style layers so it
    // draws above road, satellite, hybrid, terrain, clear-area imagery,
    // geometry and labels alike.
    fun addCurrentLocationDot(style: Style, point: LatLng) {
        try {
        val feature = org.maplibre.geojson.Feature.fromGeometry(
            org.maplibre.geojson.Point.fromLngLat(point.longitude, point.latitude)
        )
        val existing = style.getSourceAs<GeoJsonSource>("current-location")
        if (existing != null) {
            existing.setGeoJson(feature)
        } else {
            style.addSource(GeoJsonSource("current-location", feature))
            style.addLayer(
                CircleLayer("current-location-glow", "current-location").withProperties(
                    circleRadius(8.5f),
                    circleColor("#29B6F6"),
                    circleOpacity(0.35f),
                    circleBlur(0.8f)
                )
            )
            style.addLayer(
                CircleLayer("current-location-dot", "current-location").withProperties(
                    circleRadius(4.5f),
                    circleColor("#00A6FF"),
                    circleStrokeWidth(2f),
                    circleStrokeColor("#FFFFFF")
                )
            )
        }
        } catch (failure: Throwable) {
            // Overlay on a swapping style: degrade, never exit.
        }
    }

    // Hilal field fault: while walking the blue dot showed but the
    // recording line did not. The old legacy annotation could sit
    // under the offline style and vanished on style reload, and a
    // persisted hide also suppressed a new recording. Draw the route
    // as a top GeoJSON line (white casing + blue line) just below the
    // blue dot, rebuilt after every style load/layer switch.
    fun addRecordingRouteLine(style: Style, points: List<LatLng>, visible: Boolean) {
        try {
        val feature = if (visible && points.size >= 2) {
            org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.LineString.fromLngLats(
                    points.map {
                        org.maplibre.geojson.Point.fromLngLat(it.longitude, it.latitude)
                    }
                )
            )
        } else {
            org.maplibre.geojson.Feature.fromGeometry(
                org.maplibre.geojson.LineString.fromLngLats(emptyList())
            )
        }
        val existing = style.getSourceAs<GeoJsonSource>("recording-route")
        if (existing != null) {
            existing.setGeoJson(feature)
        } else {
            style.addSource(GeoJsonSource("recording-route", feature))
        }
        fun addRouteLayer(layer: LineLayer) {
            if (style.getLayer(layer.id) != null) return
            if (style.getLayer("current-location-glow") != null) {
                style.addLayerBelow(layer, "current-location-glow")
            } else {
                style.addLayer(layer)
            }
        }
        addRouteLayer(
            LineLayer("recording-route-casing", "recording-route").withProperties(
                lineColor("#FFFFFF"), lineWidth(8f), lineOpacity(0.9f),
                lineCap("round"), lineJoin("round")
            )
        )
        addRouteLayer(
            LineLayer("recording-route-line", "recording-route").withProperties(
                lineColor("#1565FF"), lineWidth(5f), lineOpacity(1f),
                lineCap("round"), lineJoin("round")
            )
        )
        addRouteEndpointMarkers(
            style, "recording-route-endpoints",
            if (visible && !tripRecording &&
                (displayedSavedTrip != null || returnGuidanceTrip != null ||
                savedRouteKeptOnMap))
                points else emptyList())
        // Every style load / layer switch that redraws the route
        // also redraws the direction line, so it survives switching
        // all four layers and stays above them.
        addGoToDirectionLine(style)
        applyLiveNames(style)
        } catch (failure: Throwable) {
            // Overlay on a swapping style: degrade, never exit.
        }
    }

    fun displayedRoutePoints(): List<LatLng> {
        // Only the confirmed head extends the line: while still
        // the dot stands alone with no jitter tail behind it.
        val head = recordingConfirmedHeadPoint
        return if (tripRecording && head != null &&
            (routePoints.isEmpty() || routePoints.last() != head)
        ) routePoints + head else routePoints
    }

    fun withCurrentLocationDot(styleJson: String, point: LatLng?): String {
        if (point == null) return styleJson
        return runCatching {
            val style = JSONObject(styleJson)
            style.getJSONObject("sources").put(
                "current-location",
                JSONObject().put("type", "geojson").put(
                    "data", JSONObject().put("type", "Feature")
                        .put("properties", JSONObject())
                        .put(
                            "geometry", JSONObject().put("type", "Point")
                                .put(
                                    "coordinates",
                                    JSONArray().put(point.longitude).put(point.latitude)
                                )
                        )
                )
            )
            style.getJSONArray("layers").put(
                JSONObject().put("id", "current-location-glow")
                    .put("type", "circle").put("source", "current-location")
                    .put(
                        "paint", JSONObject().put("circle-radius", 8.5)
                            .put("circle-color", "#29B6F6")
                            .put("circle-opacity", 0.35)
                            .put("circle-blur", 0.8)
                    )
            )
            style.getJSONArray("layers").put(
                JSONObject().put("id", "current-location-dot")
                    .put("type", "circle").put("source", "current-location")
                    .put(
                        "paint", JSONObject().put("circle-radius", 4.5)
                            .put("circle-color", "#00A6FF")
                            .put("circle-stroke-width", 2)
                            .put("circle-stroke-color", "#FFFFFF")
                    )
            )
            style.toString()
        }.getOrDefault(styleJson)
    }

    // Transformed layer styles (world base, place labels, clear
    // area) are cached and preloaded for all four layers, so a tap
    // on another layer only hands MapLibre a ready style instead of
    // rebuilding labels and overlay geometry every switch (field
    // report: switching delayed a little). No time is promised;
    // the removed work is the manifest/overlay/label rebuild.
    // ConcurrentHashMap, never a plain HashMap: background
    // prewarming writes styles from IO threads while the UI
    // reads and prunes the same map; a plain HashMap under that
    // race can corrupt and spin forever (app hangs after the
    // complete pack, when all four layers build at once).
    // One transformed style resident in heap: retaining all four
    // (1.140.0) starved MapLibre's own tile/glyph/label caches, so
    // switching hung and labels vanished while tiles reloaded
    // (field report on 1.141.0). Ready styles for other layers
    // live in the disk cache, read on IO at tap time; the heap
    // belongs to the map on screen.
    val layerStyleCache = remember {
        java.util.Collections.synchronizedMap(
            object : java.util.LinkedHashMap<String, String>(
                8, 0.75f, true
            ) {}
        )
    }
    // One build per layer style at a time: background prewarming
    // and Hilal's first tap after the complete pack used to build
    // the same style twice concurrently, doubling the wait that
    // tripped the delayed-layer card.
    fun rememberLayerStyle(key: String, json: String) {
        synchronized(layerStyleCache) {
            layerStyleCache[key] = json
            while (layerStyleCache.size > 1 ||
                layerStyleCache.values.sumOf { it.length } > 3_000_000
            ) {
                val victim = layerStyleCache.keys.firstOrNull {
                    it != key
                } ?: break
                layerStyleCache.remove(victim)
            }
        }
    }
    val layerStyleBuildsInFlight = remember {
        mutableMapOf<String, CompletableDeferred<String?>>()
    }
    fun layerStyleCacheKey(
        selectedPackageId: String, areasSignature: String
    ): String {
        // The feather-ready tick only changes satellite/hybrid
        // clear-area tiles; road and terrain styles stay cached
        // across it instead of rebuilding on the next switch.
        val layerType = installedMapPackages
            .firstOrNull { it.packageId == selectedPackageId }?.layerType
        val tick = if (layerType in setOf("satellite", "hybrid")) {
            clearAreaStyleTick
        } else 0
        return selectedPackageId + "|" + areasSignature + "|" + tick + "|" +
            installedPackagesSignature + "|" + placeLabelsVersion
    }
    // Place labels are computed once and shared by all four layer
    // styles as a local file. Inlining the whole label GeoJSON
    // into every style made MapLibre re-parse it on every switch
    // (Hilal: switching is delayed); the style now carries only
    // the file path, and the database scan/dedupe runs once.
    val placeLabelsFileCache = remember { arrayOfNulls<String>(2) }
    val placeLabelsFileLock = remember { Any() }
    fun placeLabelsFileUrl(): String? = synchronized(placeLabelsFileLock) {
        // The labels file depends on the places database alone,
        // never on which map packs are installed. Carrying the
        // installed-pack signature in this key invalidated the
        // remembered file the moment the complete pack finished,
        // and all four parallel layer builds then rescanned and
        // re-deduped the whole places database at the same time
        // (field report: app hangs after the complete pack and
        // switching layers). The lock makes the scan run once
        // however many layers ask together.
        // App version in the key: the labels file name (and its
        // file:// URL) must never repeat across versions, or a
        // cache keyed by that URL can serve the old labels file
        // after an install-over upgrade.
        val key = placeLabelsVersion.toString() + "|" +
            PLACES_SEED_VERSION + "|" + MAP_LABEL_RULES_VERSION +
            "|" + currentAppVersionCode(context)
        if (placeLabelsFileCache[0] == key) return@synchronized placeLabelsFileCache[1]
        // Across restarts too: the labels file for this exact data
        // version is remembered, so the first layer switch after
        // reopening does not rescan the whole places database.
        fun labelsFileComplete(file: java.io.File): Boolean {
            // A truncated/empty labels file (cache cleared, OOM
            // while writing, restore race) silently emptied
            // every place/landmark/natural name. Require real
            // size and the closing GeoJSON tail before trusting it.
            if (!file.isFile || file.length() < 100_000) return false
            return runCatching {
                java.io.RandomAccessFile(file, "r").use { raf ->
                    val tail = ByteArray(64)
                    raf.seek(maxOf(0L, file.length() - tail.size))
                    val read = raf.read(tail)
                    String(tail, 0, maxOf(0, read), Charsets.UTF_8)
                        .trimEnd().endsWith("]}")
                }
            }.getOrDefault(false)
        }
        val remembered = appPreferences.getString("place_labels_file", null)
            ?.takeIf { it.contains(LabelLaunchStamp.value) }
        if (remembered != null &&
            appPreferences.getString("place_labels_file_key", null) == key &&
            labelsFileComplete(
                java.io.File(remembered.removePrefix("file://")))
        ) {
            placeLabelsFileCache[0] = key
            placeLabelsFileCache[1] = remembered
            return@synchronized remembered
        }
        // Originals only, computed once: written/edited/hidden
        // names live in a live overlay updated in place, so adding
        // or deleting a name never rebuilds this file or the style
        // (field report: written name and deletion delayed).
        // filesDir, never cacheDir: Android may clear the cache
        // while a saved/disk style still points at the labels
        // file, leaving every name missing. The labels file is
        // app data the map depends on, like the packs.
        val file = java.io.File(
            context.filesDir,
            "place-labels-" + key.hashCode().toUInt().toString(16) +
                ".geojson"
        )
        if (!labelsFileComplete(file)) {
            // Streamed straight to disk: building the whole label
            // GeoJSON as a JSONObject tree plus one giant string
            // at startup was a peak-heap OOM contributor.
            val tmp = java.io.File(context.filesDir, file.name + ".tmp")
            val written = runCatching {
                tmp.outputStream().buffered().use { out ->
                    offlinePlaceDatabase.writeMapLabelFeaturesJson(out)
                }
            }.getOrDefault(false)
            if (!written || !labelsFileComplete(tmp)) {
                tmp.delete()
                if (!labelsFileComplete(file)) file.delete()
                // Never poison the cache with a failure: the next
                // layer switch retries the labels file instead of
                // every layer staying missing for this process.
                placeLabelsFileCache[0] = null
                placeLabelsFileCache[1] = null
                return@synchronized null
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true); tmp.delete()
            }
        }
        val launchFile = labelLaunchSymlink(
            java.io.File(context.filesDir,
                "place-labels-launch-" + LabelLaunchStamp.value + ".geojson"),
            file)
        val url = "file://" + launchFile.absolutePath
        placeLabelsFileCache[0] = key; placeLabelsFileCache[1] = url
        appPreferences.edit().putString("place_labels_file", url)
            .putString("place_labels_file_key", key).apply()
        return@synchronized url
    }
    // A cached satellite/hybrid style built before an area was
    // downloaded lacks that area's clear layers; never serve it
    // again on return or layer switch. Every downloaded area
    // must be present, since none needs enabling.
    fun cachedLayerStyle(
        selectedPackageId: String, areasSignature: String
    ): String? {
        // O(1) lookup on the switch path. A style is validated
        // once, on a background thread, before it enters this
        // cache (buildLayerStyle / readDiskLayerStyle); the key
        // already carries the pack set, downloaded areas, feather
        // tick and labels version, so a cached entry can never be
        // stale for the current state. This used to re-scan the
        // whole style JSON with five contains() passes plus a
        // regex over every file reference and a File.exists() per
        // reference, on the main thread, on every single switch:
        // that scan is the delay and hang Hilal feels while the
        // map switches layers.
        val key = layerStyleCacheKey(selectedPackageId, areasSignature)
        return synchronized(layerStyleCache) { layerStyleCache[key] }
    }
    // Built styles survive restarts and pack installs on disk,
    // keyed by pack set, areas, labels and label-rules version:
    // the first tap on a layer reads its ready style instead of
    // rebuilding it while the map hangs.
    fun diskLayerStyleFile(buildKey: String): java.io.File =
        // filesDir, never cacheDir: Android may clear the cache
        // between sessions, and then the first switch to every
        // layer rebuilds its style from scratch while the map
        // hangs. Built styles are app data the map depends on.
        java.io.File(
            context.filesDir,
            "layer-style-" +
                (buildKey + "|" + MAP_LABEL_RULES_VERSION)
                    .hashCode().toUInt().toString(16) + ".json"
        )
    suspend fun readDiskLayerStyle(buildKey: String): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val primary = diskLayerStyleFile(buildKey)
                // Styles written by older versions live in cacheDir;
                // read them once instead of rebuilding every layer.
                val file = if (primary.isFile) primary else java.io.File(
                    context.cacheDir, primary.name
                )
                if (!file.isFile || file.length() !in 1_000..8_000_000) {
                    null
                } else {
                    file.readText(Charsets.UTF_8).takeIf {
                        it.contains("\"version\":8") &&
                            it.contains("\"sources\"") &&
                            it.contains("\"layers\"") &&
                            styleHasAllLabels(it) &&
                            styleFileReferencesExist(it)
                    }
                }
            }.getOrNull()
        }
    suspend fun writeDiskLayerStyle(buildKey: String, styleJson: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                val file = diskLayerStyleFile(buildKey)
                val tmp = java.io.File(
                    context.filesDir, file.name + ".tmp"
                )
                tmp.writeText(styleJson, Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true); tmp.delete()
                }
            }
        }
    }
    suspend fun buildLayerStyleOnce(
        selectedPackageId: String, areasSignature: String
    ): String? {
            return withContext(Dispatchers.IO) {
                offlineMapPackageManager.buildOfflineStyleJson(selectedPackageId)?.let { baseStyle ->
                    // Draw place, mountain, valley/shaab, relief and wadi
                    // names from the local index above every offline layer,
                    // satellite and terrain included, local glyphs only.
                    runCatching {
                        val style = JSONObject(baseStyle)
                        // Every symbol label (place, landmark,
                        // road, wadi, written) needs the local
                        // glyphs. A base style whose glyphs are
                        // missing or point at an incomplete/deleted
                        // directory draws an empty map with no
                        // names at all, so repair it from any
                        // complete installed glyphs directory.
                        val glyphsUrl = style.optString("glyphs")
                        val glyphsDirPath = glyphsUrl
                            .removePrefix("file://")
                            .substringBefore("/{fontstack}")
                        val glyphsComplete = glyphsUrl.isNotBlank() &&
                            java.io.File(glyphsDirPath,
                                "NotoSansRegular/1536-1791.pbf").isFile &&
                            java.io.File(glyphsDirPath,
                                "NotoSansRegular/0-255.pbf").isFile
                        if (!glyphsComplete) {
                            // A missing glyphs directory must not
                            // make the whole layer disappear. Repair
                            // from any complete pack when possible;
                            // otherwise the imagery/geometry still
                            // appears and labels retry next switch.
                            offlineMapPackageManager.localGlyphsDirectory()?.let { glyphsDir ->
                                style.put("glyphs", "file://" + glyphsDir.absolutePath + "/{fontstack}/{range}.pbf")
                            }
                        }
                        run {
                            val labelsUrl = placeLabelsFileUrl()
                            if (labelsUrl != null) run {
                                style.getJSONObject("sources").put(
                                    "offline-place-labels",
                                    JSONObject().put("type", "geojson")
                                        .put("data", labelsUrl)
                                        .put("maxzoom", 14)
                                        .put("buffer", 64)
                                        .put("tolerance", 0.5)
                                )
                                val layers = style.getJSONArray("layers")
                                for (bucket in listOf(4, 5, 6, 7, 8, 9, 10, 11, 12)) {
                                    layers.put(
                                        JSONObject().put("id", "offline-place-labels-$bucket")
                                            .put("type", "symbol")
                                            .put("source", "offline-place-labels")
                                            .put("minzoom", maxOf(bucket, 6).toDouble()).put("maxzoom", 24.0)
                                            .put("filter", JSONArray().put("==")
                                                .put(JSONArray().put("get").put("minZoom")).put(bucket))
                                            .put("layout", JSONObject()
                                                .put("text-field", JSONArray().put("get").put("name"))
                                                .put("text-font", JSONArray().put("NotoSansRegular"))
                                                // Zoom interpolate must be the top-level
                                                // text-size expression; nesting it inside
                                                // "+" invalidates the whole symbol layer
                                                // and no place name draws (field report).
                                                .put("text-size", JSONArray().put("interpolate")
                                                    .put(JSONArray().put("linear")).put(JSONArray().put("zoom"))
                                                    .put(bucket.toDouble())
                                                    .put(JSONArray().put("+")
                                                        .put(JSONArray().put("get").put("textSize")).put(0.0))
                                                    .put(16.0)
                                                    .put(JSONArray().put("+")
                                                        .put(JSONArray().put("get").put("textSize")).put(3.0))
                                                    .put(20.0)
                                                    .put(JSONArray().put("+")
                                                        .put(JSONArray().put("get").put("textSize")).put(5.0)))
                                                .put("symbol-sort-key", JSONArray().put("get").put("priority"))
                                                .put("text-anchor", JSONArray().put("get").put("anchor"))
                                                .put("text-allow-overlap", false)
                                                .put("text-ignore-placement", false)
                                                .put("text-padding", 4))
                                            .put("paint", JSONObject()
                                                .put("text-color", JSONArray().put("get").put("color"))
                                                .put("text-halo-color", "#FFFFFF")
                                                .put("text-halo-width", 2.0))
                                    )
                                }
                            }
                        }
                        // Every downloaded clear area above the
                        // whole-country 10 m imagery and below geometry and
                        // labels, in satellite and hybrid only, always on
                        // with no enabling. Outside the areas the base
                        // pack shows through. Read fresh from disk so a
                        // just-downloaded area can never be missing.
                        val layerType = installedMapPackages
                            .firstOrNull { it.packageId == selectedPackageId }?.layerType
                            ?: activeOfflineLayerType.takeIf {
                                selectedPackageId == activeOfflineMapPackageId
                            }
                        val downloadedAreas =
                            if (layerType in setOf("satellite", "hybrid")) {
                                clearAreaManager.completeAreas()
                            } else emptyList()
                        if (downloadedAreas.isNotEmpty()) {
                            val clearSources =
                                clearAreaManager.sourcesJson(downloadedAreas)
                            clearSources.keys().forEach { key ->
                                style.getJSONObject("sources").put(
                                    key, clearSources.getJSONObject(key)
                                )
                            }
                            val allLayers = style.getJSONArray("layers")
                            var insertAt = allLayers.length()
                            for (i in 0 until allLayers.length()) {
                                val id = allLayers.getJSONObject(i).optString("id")
                                // Below the outside-Oman mask and
                                // coast cover, so downloaded sea
                                // tiles never paint a dark strip
                                // over the sea mask at the shore.
                                if (id == "outside-oman-mask") {
                                    insertAt = i; break
                                }
                                if (id == "offline-raster-layer") insertAt = i + 1
                            }
                            val rebuilt = JSONArray()
                            for (i in 0 until allLayers.length()) {
                                if (i == insertAt) {
                                    clearAreaManager.layersJson(layerType, downloadedAreas)
                                        .forEach { rebuilt.put(it) }
                                }
                                rebuilt.put(allLayers.getJSONObject(i))
                            }
                            if (insertAt == allLayers.length()) {
                                clearAreaManager.layersJson(layerType, downloadedAreas)
                                    .forEach { rebuilt.put(it) }
                            }
                            style.put("layers", rebuilt)
                        }
                        // Return the best style built even if the
                        // shared labels are incomplete: validation
                        // decides caching/repair in buildLayerStyle,
                        // never whether Hilal's layer appears.
                        style.toString()
                    }.getOrNull()
                }
            }
    }
    suspend fun buildLayerStyle(
        selectedPackageId: String, areasSignature: String
    ): String? {
        val buildKey = layerStyleCacheKey(selectedPackageId, areasSignature)
        while (true) {
            val (deferred, owner) = synchronized(layerStyleBuildsInFlight) {
                layerStyleBuildsInFlight[buildKey]?.let { it to false }
                    ?: (CompletableDeferred<String?>().also {
                        layerStyleBuildsInFlight[buildKey] = it
                    } to true)
            }
            if (!owner) {
                try {
                    return deferred.await()
                } catch (cancelled: CancellationException) {
                    // The building coroutine was restarted (layer
                    // tap); retry as/for the new build instead of
                    // failing this activation.
                    continue
                }
            }
            try {
                var built = cachedLayerStyle(selectedPackageId, areasSignature)
                    ?: readDiskLayerStyle(buildKey)
                    ?: buildLayerStyleOnce(selectedPackageId, areasSignature)
                if (built == null || !styleHasAllLabels(built) ||
                    !styleFileReferencesExist(built)
                ) {
                    // Never hand MapLibre a label-less style: the
                    // old code applied the base style when labels
                    // or glyphs failed, so every name vanished on
                    // switch. Drop stale caches and rebuild once;
                    // still invalid means keep the visible map.
                    synchronized(layerStyleCache) {
                        layerStyleCache.remove(buildKey)
                    }
                    withContext(Dispatchers.IO) {
                        runCatching { diskLayerStyleFile(buildKey).delete() }
                        synchronized(placeLabelsFileLock) {
                            placeLabelsFileCache[0] = null
                            placeLabelsFileCache[1] = null
                        }
                        offlineMapPackageManager.clearGlyphsDirectoryCache()
                    }
                    delay(500L)
                    built = buildLayerStyleOnce(
                        selectedPackageId, areasSignature
                    )
                }
                val valid = built?.takeIf {
                    styleHasAllLabels(it) && styleFileReferencesExist(it)
                }
                if (valid != null) {
                    writeDiskLayerStyle(buildKey, valid)
                    rememberLayerStyle(buildKey, valid)
                }
                // Appearance first, but an invalid fallback is
                // NEVER cached: caching it in memory (1.144.0)
                // served the label-less style on every later
                // switch and repair never ran again. Returning
                // it uncached shows the layer now and lets the
                // next switch rebuild with labels.
                val result = valid ?: built
                deferred.complete(result)
                return result
            } catch (cancelled: CancellationException) {
                deferred.completeExceptionally(cancelled)
                throw cancelled
            } catch (failure: Throwable) {
                // One layer failing to build (labels, glyphs,
                // clear areas, memory) must not exit the app:
                // keep the visible map, drop this style from
                // caches, and let Hilal switch to another layer.
                layerStyleCache.remove(buildKey)
                deferred.complete(null)
                return null
            } finally {
                synchronized(layerStyleBuildsInFlight) {
                    if (layerStyleBuildsInFlight[buildKey] === deferred) {
                        layerStyleBuildsInFlight.remove(buildKey)
                    }
                }
            }
        }
    }

    // Self-heal, once per layer per session: if the applied
    // style renders no label feature at all in view (glyph or
    // labels fetch failed transiently), drop the derived style,
    // labels and glyph caches and force a rebuild + reapply.
    // No pack redownload is ever needed for names to return.
    fun scheduleLabelWatchdog(
        map: MapLibreMap, selectedPackageId: String, cacheKey: String
    ) {
        // Repeat until labels render or three heals are spent:
        // the old once-per-session check at 6s+9s could fire
        // before tiles/glyphs settled, consume its only heal,
        // and leave the session label-less until a complete
        // pack redownload changed the style (field report).
        if ((labelHealAttempted[selectedPackageId] ?: 0) >= 3) return
        // One watchdog per layer: scheduling on every style
        // apply stacked full-screen rendered-feature queries
        // on the main thread every 8 s (ANR field report).
        if (!labelWatchdogActive.add(selectedPackageId)) return
        val handler = android.os.Handler(
            android.os.Looper.getMainLooper())
        fun checkLabels(attempt: Int, waits: Int = 0) {
            handler.postDelayed({
                if (selectedPackageId !=
                    activeOfflineMapPackageId) return@postDelayed
                val style = map.style
                if (style == null || map.cameraPosition.zoom < 7.0) {
                    // Zoomed out over Oman is not a label failure:
                    // reschedule without spending an attempt, or
                    // the watchdog dies before Hilal zooms in.
                    if (waits < 75) checkLabels(attempt, waits + 1)
                    else labelWatchdogActive.remove(selectedPackageId)
                    return@postDelayed
                }
                val ids = style.layers.map { it.id }.filter {
                    it.startsWith("offline-place-labels-") ||
                        it.startsWith("offline-label-") ||
                        it.startsWith("overlay-offline-label-")
                }.toTypedArray()
                if (ids.isEmpty()) {
                    if (waits < 75) checkLabels(attempt, waits + 1)
                    else labelWatchdogActive.remove(selectedPackageId)
                    return@postDelayed
                }
                val metrics = context.resources.displayMetrics
                // Centre half only: a full-screen query over
                // every label layer on the main thread is the
                // expensive part; labels in view show there too.
                val rect = android.graphics.RectF(
                    metrics.widthPixels * 0.25f,
                    metrics.heightPixels * 0.25f,
                    metrics.widthPixels * 0.75f,
                    metrics.heightPixels * 0.75f)
                val found = runCatching {
                    map.queryRenderedFeatures(rect, *ids).size
                }.getOrDefault(-1)
                if (found > 0) {
                    labelWatchdogActive.remove(selectedPackageId)
                    return@postDelayed
                }
                if (found == 0 && attempt % 2 == 1) {
                    val heals =
                        (labelHealAttempted[selectedPackageId] ?: 0) + 1
                    labelHealAttempted[selectedPackageId] = heals
                    Thread {
                        runCatching {
                            diskLayerStyleFile(cacheKey).delete()
                            lastLayerStyleFile().delete()
                        }
                    }.start()
                    // Clear the in-memory style too: the old heal
                    // left it cached, so the rebuild returned the
                    // identical style and MapLibre never refetched
                    // the failed glyphs.
                    synchronized(layerStyleCache) {
                        layerStyleCache.remove(cacheKey)
                    }
                    synchronized(placeLabelsFileLock) {
                        placeLabelsFileCache[0] = null
                        placeLabelsFileCache[1] = null
                    }
                    offlineMapPackageManager
                        .clearGlyphsDirectoryCache()
                    lastAppliedStyleJson = null
                    lastAppliedStyleTick = -1
                    labelWatchdogActive.remove(selectedPackageId)
                    clearAreaStyleTick++
                }
                if (attempt < 12 &&
                    (labelHealAttempted[selectedPackageId] ?: 0) < 3) {
                    checkLabels(attempt + 1)
                } else {
                    labelWatchdogActive.remove(selectedPackageId)
                }
            }, 8000L)
        }
        checkLabels(0)
    }

    LaunchedEffect(
        installedPackagesSignature, clearAreasSignature,
        clearAreaStyleTick, mapStyleReady, placeLabelsVersion,
        activeOfflineMapPackageId
    ) {
        // Prepare every layer style in the background as soon as
        // the restored layer is on screen, so a tap only hands
        // MapLibre a ready style. The 1.113.0 audit delayed this
        // eight seconds, spaced builds 750 ms apart, skipped the
        // active layer and gave up forever if the screen was off
        // or the style not ready at that one moment; Hilal then
        // found switching very slow and sometimes hanging. Now it
        // waits instead of giving up, yields while a switch the
        // user asked for is loading, and caches the active layer
        // too so switching back is ready as well.
        if (!mapStyleReady) return@LaunchedEffect
        // A short beat for the first frame's tiles, not two
        // seconds: Hilal may switch at once, and a layer whose
        // style is not ready yet is the switch that hangs.
        delay(4000L)
        val packs = installedMapPackages.filter { it.region == "OM" }
            .sortedBy {
                when {
                    // First activation after the complete pack is
                    // usually the road layer: warm it first.
                    activeOfflineMapPackageId == null &&
                        it.layerType == "road" -> 0
                    it.packageId == activeOfflineMapPackageId -> 2
                    else -> 1
                }
            }
        val currentKeys = packs.map {
            layerStyleCacheKey(it.packageId, clearAreasSignature)
        }.toSet()
        synchronized(layerStyleCache) {
            layerStyleCache.keys.retainAll(currentKeys)
        }
        // Layers warm one at a time (OOM at startup when builds
        // ran together); disk cache keeps later switches ready.
        while (!appResumed || !mapStyleReady) delay(200L)
        // One background build at a time, and never while
        // a switch Hilal asked for is loading: heavy builds
        // plus MapLibre tile loading right after the complete
        // pack starved the phone and the app hung. The tapped
        // layer builds through buildLayerStyle's own dedupe, so
        // yielding here never delays his switch.
        // Sequential, not one async waiter per layer: piled-up
        // delay loops plus builds starved startup (black/hang).
        // The active layer last: its restored first-frame style
        // may never have entered the cache, and switching back to
        // it after visiting the others must hit memory too.
        for (pack in packs.sortedBy {
            if (it.packageId == activeOfflineMapPackageId) 1 else 0
        }) {
            withContext(Dispatchers.IO) {
                    val key = layerStyleCacheKey(
                        pack.packageId, clearAreasSignature
                    )
                    val cachedStyle = cachedLayerStyle(
                        pack.packageId, clearAreasSignature
                    )
                    if (cachedStyle == null ||
                        !styleHasAllLabels(cachedStyle)
                    ) {
                        while (mapStyleLoadInProgress &&
                            pack.packageId != activeOfflineMapPackageId
                        ) delay(150L)
                        run {
                            // Never prewarm into a nearly full heap:
                            // the tapped layer still builds on demand
                            // through buildLayerStyle, so skipping
                            // here only trades a slower first switch
                            // for not crashing at startup (OOM).
                            val runtime = Runtime.getRuntime()
                            val used = runtime.totalMemory() - runtime.freeMemory()
                            if (used <= runtime.maxMemory() * 6 / 10) {
                                buildLayerStyle(
                                    pack.packageId, clearAreasSignature
                                )?.takeIf { styleHasAllLabels(it) }
                                    ?.let { rememberLayerStyle(key, it) }
                            }
                        }
                    }
            }
        }
    }

    LaunchedEffect(
        mapInstance, mapAppearance, activeOfflineMapPackageId,
        clearAreasSignature, clearAreaStyleTick,
        installedMapPackagesLoaded, installedPackagesSignature,
        placeLabelsVersion
    ) {
        val map = mapInstance ?: return@LaunchedEffect
        val selectedPackageId = activeOfflineMapPackageId
        if (selectedPackageId != null) {
            beginMapStyleLoad()
            val loadGeneration = mapStyleLoadGeneration
            // Package scan is deferred for fast opening. Until it
            // finishes, the restored last layer stays on screen;
            // an empty temporary list must never clear it.
            if (!installedMapPackagesLoaded) return@LaunchedEffect
            val selectedPack = installedMapPackages
                .firstOrNull { it.packageId == selectedPackageId }
            if (selectedPack == null) {
                mapPackageStatus = "الطبقة المحفوظة غير ظاهرة في الحزم المثبتة؛ اختر طبقة أخرى من الطبقات الأربع"
                mapStartupTimedOut = true
                return@LaunchedEffect
            }
            activeOfflineLayerType = selectedPack.layerType
            val cacheKey = layerStyleCacheKey(selectedPackageId, clearAreasSignature)
            val offlineStyleJson = cachedLayerStyle(selectedPackageId, clearAreasSignature)
                ?.takeIf { styleHasAllLabels(it) }
                ?: buildLayerStyle(selectedPackageId, clearAreasSignature)
                    ?.also {
                        if (styleHasAllLabels(it)) {
                            rememberLayerStyle(cacheKey, it)
                        }
                    }
            if (offlineStyleJson == null) {
                // Keep Hilal's chosen layer recorded; one unreadable
                // pack must not erase the choice or kill the other
                // three layers. He can switch at once.
                mapPackageStatus = "تعذر قراءة هذه الطبقة؛ اختر طبقة أخرى من الطبقات الأربع"
                mapStyleLoadInProgress = false
                if (!mapStyleEverReady) mapStartupTimedOut = true
                return@LaunchedEffect
            }
            mapPackageStatus = "جارٍ تحميل طبقة الخرائط المحلية..."
            // Satellite and hybrid always reach zoom 18 (Hilal's
            // field order); zoom never stops by position, with or
            // without a clear area. The base 10 m imagery enlarges
            // past its native detail outside the clear centre.
            val activeLayerType = selectedPack.layerType
            map.setMaxZoomPreference(
                if (activeLayerType in setOf("satellite", "hybrid")) 18.0 else 20.0
            )
            lastAppliedMaxZoom =
                if (activeLayerType in setOf("satellite", "hybrid")) 18.0 else 20.0
            if (offlineStyleJson == lastAppliedStyleJson &&
                lastAppliedStyleTick == clearAreaStyleTick) {
                // Already on screen from the saved first frame:
                // reloading the identical style would only delay
                // and flash the layer Hilal closed on.
                map.style?.let { style ->
                    addRecordingRouteLine(style, displayedRoutePoints(), routeVisible || tripRecording || returnGuidanceTrip != null)
                    applyLiveNames(style, force = true)
                    currentLocationPoint?.let { addCurrentLocationDot(style, it) }
                }
                mapPackageStatus = "الخريطة المحلية مفعّلة دون طلب بلاطات من الإنترنت"
                mapStyleReady = true
                mapStyleLoadInProgress = false
                mapStartupTimedOut = false
                scheduleLabelWatchdog(map, selectedPackageId, cacheKey)
                return@LaunchedEffect
            }
            // Keep the visible map alive and interactive while
            // the next layer loads: marking not-ready cancelled
            // prewarming and froze overlays until the new style
            // landed (map hangs, then opens).
            if (!mapStyleEverReady) mapStyleReady = false
            map.setStyle(Style.Builder().fromJson(offlineStyleJson)) { style ->
                if (loadGeneration != mapStyleLoadGeneration ||
                    selectedPackageId != activeOfflineMapPackageId
                ) return@setStyle
                lastAppliedStyleJson = offlineStyleJson
                lastAppliedStyleTick = clearAreaStyleTick
                persistLastLayerStyle(selectedPackageId, offlineStyleJson)
                addRecordingRouteLine(style, displayedRoutePoints(), routeVisible || tripRecording || returnGuidanceTrip != null)
                applyLiveNames(style, force = true)
                currentLocationPoint?.let { addCurrentLocationDot(style, it) }
                mapStyleTick++
                mapPackageStatus = "الخريطة المحلية مفعّلة دون طلب بلاطات من الإنترنت"
                mapStyleReady = true
                mapStyleLoadInProgress = false
                mapStartupTimedOut = false
                scheduleLabelWatchdog(map, selectedPackageId, cacheKey)
            }
            return@LaunchedEffect
        }

        beginMapStyleLoad()
        val standaloneAreas = withContext(Dispatchers.IO) {
            clearAreaManager.completeAreas()
        }
        if (standaloneAreas.isNotEmpty()) {
            val styleLayers = JSONArray()
                .put(
                    JSONObject().put("id", "clear-area-background")
                        .put("type", "background")
                        .put(
                            "paint", JSONObject()
                                .put("background-color", "#A9C9DA")
                        )
                )
            clearAreaManager.layersJson("satellite", standaloneAreas)
                .forEach { styleLayers.put(it) }
            val styleJson = JSONObject()
                .put("version", 8)
                .put("name", "Clear areas")
                .put("sources", clearAreaManager.sourcesJson(standaloneAreas))
                .put("layers", styleLayers)
                .toString()
            map.setMaxZoomPreference(18.0)
            lastAppliedMaxZoom = 18.0
            map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
                addRecordingRouteLine(style, displayedRoutePoints(), routeVisible || tripRecording || returnGuidanceTrip != null)
                applyLiveNames(style, force = true)
                currentLocationPoint?.let { addCurrentLocationDot(style, it) }
                mapStyleTick++
                mapStyleReady = true
                mapStyleLoadInProgress = false
                mapStartupTimedOut = false
                mapPackageStatus = "المناطق الواضحة المنزّلة تعمل دون إنترنت • " +
                    ClearAreaImageryManager.ATTRIBUTION
            }
            return@LaunchedEffect
        }

        val locationManager = context.getSystemService(LocationManager::class.java)
        var lastAppliedStyle: String? = null
        while (true) {
            val effectiveAppearance = when (mapAppearance) {
                "night" -> "night"
                "auto" -> {
                    val hasLocationPermission =
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    val location = if (hasLocationPermission) {
                        runCatching {
                            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                        }.getOrNull()
                    } else null
                    if (location != null && location.latitude.isFinite() && location.longitude.isFinite()) {
                        if (isDaylightAtLocation(location.latitude, location.longitude, System.currentTimeMillis())) "day" else "night"
                    } else {
                        val localHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                        if (localHour in 7..18) "day" else "night"
                    }
                }
                else -> "day"
            }
            val styleUrl = if (effectiveAppearance == "night") {
                "https://tiles.openfreemap.org/styles/dark"
            } else {
                "https://tiles.openfreemap.org/styles/bright"
            }
            if (styleUrl != lastAppliedStyle) {
                map.setStyle(styleUrl) { style ->
                    applyMapLabelContrast(style, effectiveAppearance == "night")
                    addRecordingRouteLine(style, displayedRoutePoints(), routeVisible || tripRecording || returnGuidanceTrip != null)
                    applyLiveNames(style, force = true)
                    currentLocationPoint?.let { addCurrentLocationDot(style, it) }
                    mapStyleTick++
                    mapStyleReady = true
                    mapStyleLoadInProgress = false
                    mapStartupTimedOut = false
                }
                lastAppliedStyle = styleUrl
            }
            delay(if (mapAppearance == "auto") 15 * 60 * 1000L else Long.MAX_VALUE)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapView(context).apply {
            // Never a black rectangle while the first style loads.
            setBackgroundColor(android.graphics.Color.rgb(233, 230, 223))
            onCreate(null)
            addOnDidFailLoadingMapListener { _ ->
                // Regression found in audit: mapInstance used to be
                // set only inside the saved-style callback, so one
                // bad saved style killed startup and all four
                // layers. Clear only that saved style (never packs,
                // names, routes or areas) and rebuild the chosen
                // layer; the guard stops a failure loop.
                val failureKey = (activeOfflineMapPackageId ?: "none") +
                    "|" + clearAreaStyleTick
                if (styleFailureHandledFor != failureKey) {
                    // Transient failure while packs/styles swap
                    // (first activation after the complete pack):
                    // rebuild silently; the card is only for a
                    // failure that survives the rebuild.
                    styleFailureHandledFor = failureKey
                    lastAppliedStyleJson = null
                    mapStyleReady = false
                    mapStartupTimedOut = false
                    Thread {
                        runCatching { lastLayerStyleFile().delete() }
                    }.start()
                    clearAreaStyleTick++
                } else if (!mapStyleReady) {
                    mapStyleLoadInProgress = false
                    mapStartupTimedOut = true
                }
            }
            getMapAsync { map ->
                // Hand the map to the UI at once: layer switching
                // must work even while a style is still loading.
                mapInstance = map
                // Built-in MapLibre compass sits top-left behind the location
                // button; our own N compass under Layers is the only compass.
                map.uiSettings.isCompassEnabled = false
                // First frame is the last place on the last layer:
                // restore the camera before any style is shown and
                // hand MapLibre the saved offline style at once,
                // instead of an empty style over a default view
                // while the layer rebuilds (field report).
                map.cameraPosition = restoredLastCamera()
                // Package scan runs in background for fast opening;
                // trust the saved choice + saved style for the
                // first frame instead of demanding the scan first.
                val restoredPackageId = activeOfflineMapPackageId
                val restoredLayerType = activeOfflineLayerType
                map.setMaxZoomPreference(
                    if (restoredLayerType in setOf("satellite", "hybrid")) 18.0 else 20.0
                )
                val restoredStyleJson = readLastLayerStyle(restoredPackageId)
                val emptyStyle = """{"version":8,"sources":{},"layers":[{"id":"offline-empty-background","type":"background","paint":{"background-color":"#E9E6DF"}}]}"""
                map.setStyle(
                    Style.Builder().fromJson(restoredStyleJson ?: emptyStyle)
                ) { style ->
                    if (restoredStyleJson != null) {
                        lastAppliedStyleJson = restoredStyleJson
                        addRecordingRouteLine(style, displayedRoutePoints(), routeVisible || tripRecording || returnGuidanceTrip != null)
                        applyLiveNames(style, force = true)
                        currentLocationPoint?.let { addCurrentLocationDot(style, it) }
                        mapStyleTick++
                        mapStyleReady = true
                        mapStyleLoadInProgress = false
                        mapStartupTimedOut = false
                    }
                }
                // Pressing a wadi segment or one of its ends shows
                // its original branch: a wadi is a large course, so
                // the connected waterway geometry is followed and
                // the main named course (وادي + proper name) is
                // shown in the card. A plain tap does this only on
                // a waterway; a long press opens the full card
                // anywhere (save/copy/add name, hide/edit).
                fun handleMapPress(coordinate: LatLng, onlyWadi: Boolean): Boolean {
                    // Exact label under the finger: query only the
                    // rendered point labels around the press and
                    // take the nearest anchor. A written name a
                    // few kilometres away is not selected, and an
                    // original label press selects the original.
                    val pointSelection = runCatching {
                        val screen = map.projection.toScreenLocation(coordinate)
                        val ids = map.style?.layers.orEmpty().filter { layer ->
                            layer.id == "user-names-live-labels" ||
                                layer.id == "user-names-edited-labels" ||
                                layer.id.startsWith("offline-place-labels-")
                        }.map { it.id }
                        if (ids.isEmpty()) null else {
                            val rect = android.graphics.RectF(
                                screen.x - 140f, screen.y - 56f,
                                screen.x + 140f, screen.y + 56f)
                            map.queryRenderedFeatures(rect, *ids.toTypedArray())
                                .mapNotNull { feature ->
                                    val name = feature.getStringProperty("name")
                                        ?.takeIf { it.isNotBlank() }
                                        ?: return@mapNotNull null
                                    val point = feature.geometry() as?
                                        org.maplibre.geojson.Point
                                        ?: return@mapNotNull null
                                    val anchor = map.projection.toScreenLocation(
                                        LatLng(point.latitude(), point.longitude()))
                                    val dx = (anchor.x - screen.x) / 140f
                                    val dy = (anchor.y - screen.y) / 56f
                                    val score = dx * dx + dy * dy
                                    if (score > 1f) null else
                                        Triple(score, name, feature)
                                }.minByOrNull { it.first }?.let { (_, name, feature) ->
                                    val point = feature.geometry() as
                                        org.maplibre.geojson.Point
                                    val kind = feature.getStringProperty("kind")
                                    val userId = feature.getNumberProperty(
                                        "userPlaceId")?.toLong()
                                    Triple(
                                        if (kind == "written") userId else null,
                                        if (kind == "written") null else
                                            Triple(name, point.latitude(),
                                                point.longitude()),
                                        name)
                                }
                        }
                    }.getOrNull()
                    val lineLabel = runCatching {
                        val screen = map.projection.toScreenLocation(coordinate)
                        val layers = map.style?.layers.orEmpty()
                        val labelLayerIds = layers.filter { layer ->
                            layer.id.contains("waterway-names") ||
                                layer.id.contains("road-names") ||
                                layer.id.contains("railway-names")
                        }.map { it.id }
                        val rect = android.graphics.RectF(
                            screen.x - 70f, screen.y - 70f,
                            screen.x + 70f, screen.y + 70f)
                        val drawn = if (labelLayerIds.isEmpty()) null else
                            map.queryRenderedFeatures(rect, *labelLayerIds.toTypedArray())
                                .firstNotNullOfOrNull { feature ->
                                    val name = listOf("name_ar", "name", "name_en")
                                        .firstNotNullOfOrNull { field ->
                                            feature.getStringProperty(field)
                                                ?.takeIf { it.isNotBlank() }
                                        } ?: return@firstNotNullOfOrNull null
                                    val classification = listOf(
                                        "waterway", "highway", "railway")
                                        .firstOrNull { feature.hasProperty(it) }
                                    val sourceLayer = when (classification) {
                                        "waterway" -> "waterways"
                                        "highway" -> "roads"
                                        "railway" -> "railways"
                                        else -> "waterways"
                                    }
                                    val featureId = feature.getStringProperty("id")
                                        ?: feature.getNumberProperty("id")
                                            ?.toLong()?.toString() ?: ""
                                    val classificationValue = classification?.let {
                                        feature.getStringProperty(it)
                                    } ?: ""
                                    val category = when (sourceLayer) {
                                        "waterways" -> "waterway:$classificationValue"
                                        "roads" -> "road:$classificationValue"
                                        else -> "railway:$classificationValue"
                                    }
                                    val displayName =
                                        cleanBuiltInMapName(name, category)
                                    if (displayName.isBlank()) {
                                        return@firstNotNullOfOrNull null
                                    }
                                    LineLabelChoice(sourceLayer, featureId, name,
                                        coordinate.latitude, coordinate.longitude,
                                        displayName)
                                }
                        // Follow the connected waterway lines around
                        // the press: segments sharing an end belong
                        // to one course, and the longest named course
                        // among them is the original branch.
                        val lineLayerIds = layers.filter { layer ->
                            layer.id.contains("offline-waterway-lines")
                        }.map { it.id }
                        if (lineLayerIds.isEmpty()) return@runCatching drawn
                        data class Seg(
                            val rawName: String, val displayName: String,
                            val featureId: String,
                            val pts: List<Pair<Double, Double>>,
                            val length: Double
                        )
                        fun dist2(aLat: Double, aLon: Double,
                                  bLat: Double, bLon: Double): Double {
                            val dLat = aLat - bLat
                            val dLon = (aLon - bLon) * 0.92
                            return dLat * dLat + dLon * dLon
                        }
                        val wide = android.graphics.RectF(
                            screen.x - 700f, screen.y - 700f,
                            screen.x + 700f, screen.y + 700f)
                        val segs = mutableListOf<Seg>()
                        map.queryRenderedFeatures(wide, *lineLayerIds.toTypedArray())
                            .forEach { feature ->
                                val rawName = listOf("name_ar", "name", "name_en")
                                    .firstNotNullOfOrNull { field ->
                                        feature.getStringProperty(field)
                                            ?.takeIf { it.isNotBlank() }
                                    } ?: ""
                                val kind = feature.getStringProperty("waterway") ?: ""
                                val display = cleanBuiltInMapName(
                                    rawName, "waterway:$kind")
                                val featureId = feature.getStringProperty("id")
                                    ?: feature.getNumberProperty("id")
                                        ?.toLong()?.toString() ?: ""
                                val lines: List<List<Pair<Double, Double>>> =
                                    when (val g = feature.geometry()) {
                                        is org.maplibre.geojson.LineString ->
                                            listOf(g.coordinates().map {
                                                it.latitude() to it.longitude() })
                                        is org.maplibre.geojson.MultiLineString ->
                                            g.coordinates().map { line ->
                                                line.map {
                                                    it.latitude() to it.longitude() } }
                                        else -> emptyList()
                                    }
                                lines.forEach { pts ->
                                    if (pts.size >= 2) {
                                        var len = 0.0
                                        for (i in 1 until pts.size) {
                                            len += kotlin.math.sqrt(dist2(
                                                pts[i].first, pts[i].second,
                                                pts[i - 1].first, pts[i - 1].second))
                                        }
                                        segs.add(Seg(rawName, display, featureId, pts, len))
                                    }
                                }
                            }
                        if (segs.isEmpty()) return@runCatching drawn
                        fun segDist2(seg: Seg): Double {
                            var best = Double.MAX_VALUE
                            for (i in 1 until seg.pts.size) {
                                val a = seg.pts[i - 1]; val b = seg.pts[i]
                                val px = (coordinate.longitude - a.second) * 0.92
                                val py = coordinate.latitude - a.first
                                val dx = (b.second - a.second) * 0.92
                                val dy = b.first - a.first
                                val denom = dx * dx + dy * dy
                                val t = if (denom == 0.0) 0.0 else
                                    ((px * dx + py * dy) / denom).coerceIn(0.0, 1.0)
                                val cx = px - t * dx; val cy = py - t * dy
                                val d = cx * cx + cy * cy
                                if (d < best) best = d
                            }
                            return best
                        }
                        val east = map.projection.fromScreenLocation(
                            android.graphics.PointF(screen.x + 70f, screen.y))
                        val threshold = kotlin.math.abs(
                            east.longitude - coordinate.longitude) * 0.92
                        val tappedIndex = segs.indices.minByOrNull { segDist2(segs[it]) }
                            ?: return@runCatching drawn
                        if (kotlin.math.sqrt(segDist2(segs[tappedIndex])) >
                            threshold.coerceAtLeast(0.0005)) {
                            return@runCatching drawn
                        }
                        // Connected course through shared ends.
                        val cell = 0.001
                        val byCell = mutableMapOf<Pair<Long, Long>, MutableList<Int>>()
                        fun cellOf(p: Pair<Double, Double>) =
                            kotlin.math.floor(p.first / cell).toLong() to
                                kotlin.math.floor(p.second / cell).toLong()
                        segs.forEachIndexed { index, seg ->
                            listOf(seg.pts.first(), seg.pts.last()).forEach { end ->
                                byCell.getOrPut(cellOf(end)) { mutableListOf() }
                                    .add(index)
                            }
                        }
                        val seen = mutableSetOf(tappedIndex)
                        val queue = ArrayDeque<Int>()
                        queue.add(tappedIndex)
                        while (queue.isNotEmpty()) {
                            val current = queue.removeFirst()
                            val seg = segs[current]
                            listOf(seg.pts.first(), seg.pts.last()).forEach { end ->
                                val c = cellOf(end)
                                for (dLat in -1L..1L) for (dLon in -1L..1L) {
                                    byCell[c.first + dLat to c.second + dLon]
                                        ?.forEach { other ->
                                            if (other !in seen) {
                                                val o = segs[other]
                                                val joined = listOf(
                                                    o.pts.first(), o.pts.last()).any {
                                                    dist2(it.first, it.second,
                                                        end.first, end.second) <=
                                                        0.0008 * 0.0008
                                                }
                                                if (joined) {
                                                    seen.add(other)
                                                    queue.add(other)
                                                }
                                            }
                                        }
                                }
                            }
                        }
                        val branchName = seen.map { segs[it] }
                            .filter { it.displayName.isNotBlank() }
                            .groupBy { it.displayName }
                            .mapValues { entry ->
                                entry.value.sumOf { it.length } }
                            .maxByOrNull { it.value }?.key ?: ""
                        val tapped = segs[tappedIndex]
                        when {
                            drawn != null && drawn.sourceLayer == "waterways" ->
                                drawn.copy(branchName = branchName)
                            drawn != null -> drawn
                            branchName.isNotBlank() || tapped.displayName.isNotBlank() ->
                                LineLabelChoice(
                                    "waterways", tapped.featureId, tapped.rawName,
                                    coordinate.latitude, coordinate.longitude,
                                    tapped.displayName.ifBlank { branchName },
                                    branchName)
                            else -> null
                        }
                    }.getOrNull()
                    if (onlyWadi && lineLabel?.sourceLayer != "waterways" &&
                        pointSelection == null) {
                        return false
                    }
                    selectedMapCoordinate = coordinate
                    selectedUserPlaceId = pointSelection?.first
                    selectedBuiltInLabel = pointSelection?.second
                    nearestBuiltInPlace = null
                    // A written label press shows that written name
                    // alone; a line/original press shows its own.
                    nearestLineLabel = if (selectedUserPlaceId != null)
                        null else lineLabel
                    Thread {
                        val nearest = runCatching {
                            offlinePlaceDatabase.nearestPlace(
                                coordinate.latitude, coordinate.longitude)
                        }.getOrNull()
                        // Original-branch fallback: nearest documented
                        // wadi name, only when geometry gave none.
                        val fallbackBranch = if (
                            lineLabel?.sourceLayer == "waterways" &&
                            lineLabel.branchName.isBlank()) {
                            runCatching {
                                offlinePlaceDatabase.nearestWadiName(
                                    coordinate.latitude, coordinate.longitude)
                            }.getOrNull() ?: ""
                        } else ""
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if (selectedMapCoordinate == coordinate) {
                                nearestBuiltInPlace = nearest
                                if (fallbackBranch.isNotBlank()) {
                                    nearestLineLabel = nearestLineLabel
                                        ?.copy(branchName = fallbackBranch)
                                }
                            }
                        }
                    }.start()
                    return true
                }
                map.addOnMapClickListener { coordinate ->
                    // Route start/end marker tap: notice for 3 s.
                    var endpointScreenX = 0f; var endpointScreenY = 0f
                    val endpoint = runCatching {
                        val screen = map.projection.toScreenLocation(coordinate)
                        endpointScreenX = screen.x; endpointScreenY = screen.y
                        val rect = android.graphics.RectF(
                            screen.x - 60f, screen.y - 60f,
                            screen.x + 60f, screen.y + 60f)
                        map.queryRenderedFeatures(rect,
                            "recording-route-endpoints-start",
                            "recording-route-endpoints-end")
                            .firstOrNull()
                            ?.getStringProperty("endpoint")
                    }.getOrNull()
                    if (endpoint != null) {
                        routeEndpointNotice =
                            if (endpoint == "start") "بداية" else "نهاية"
                        routeEndpointNoticeX = endpointScreenX
                        routeEndpointNoticeY = endpointScreenY
                        routeEndpointNoticeGeneration++
                        true
                    } else {
                        handleMapPress(coordinate, onlyWadi = true)
                    }
                }
                map.addOnMapLongClickListener { coordinate ->
                    handleMapPress(coordinate, onlyWadi = false)
                }
            }
        }
    }

    fun selectOfflinePlace(place: OfflinePlaceResult) {
        if (place.nameSource == "saved-route") {
            val trip = tripHistory.firstOrNull {
                it.savedAt == place.sourceId && it.name == place.displayName
            }
            if (trip != null) {
                offlineSearchResults = emptyList()
                openSavedTrip(trip)
                return
            }
        }
        val point = LatLng(place.latitude, place.longitude)
        mapView.getMapAsync { map ->
            map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(point, 15.0))
            showSearchMarker(map, point, place.displayName)
            // Tapping a search result only moves to it and marks it; the
            // save/copy coordinates box opens only on a slightly long press.
            selectedMapCoordinate = null
            searchStatus = "" // No notice on going to a search result (ordered).
            offlineSearchResults = emptyList()
        }
    }

    fun searchMapLocation(autoSelectSingle: Boolean = true) {
        val query = searchText.trim()
        offlineSearchResults = emptyList()
        if (query.isEmpty()) {
            searchStatus = "أدخل اسم مكان أو إحداثيات للبحث"
            return
        }
        // Coordinate search is one parser for every written form:
        // Arabic-Indic/Eastern/Western digits, Arabic decimal and
        // comma separators, either axis order, explicit labels,
        // hemisphere words/letters, decimal degrees and DMS. The
        // field fault was Arabic digits falling through to name
        // search and reporting no local result.
        when (val coordinate = CoordinateSearch.parse(query)) {
            is CoordinateSearchResult.Parsed -> {
                val latitude = coordinate.latitude
                val longitude = coordinate.longitude
                val userSnapshot = savedPlaces
                val overrideSnapshot = nameOverrides
                Thread {
                    fun distance2(lat: Double, lon: Double): Double {
                        val dLat = lat - latitude
                        val dLon = (lon - longitude) *
                            kotlin.math.cos(Math.toRadians(latitude))
                        return dLat * dLat + dLon * dLon
                    }
                    val candidates = mutableListOf<Pair<Double, String>>()
                    userSnapshot.forEach { place ->
                        candidates += distance2(place.latitude, place.longitude) to place.name
                    }
                    overrideSnapshot
                        .filter { !it.hidden && it.customName.isNotBlank() }
                        .forEach { o ->
                            candidates += distance2(o.latitude, o.longitude) to o.customName
                        }
                    runCatching {
                        offlinePlaceDatabase.nearestPlace(latitude, longitude)
                    }.getOrNull()?.let { builtIn ->
                        val override = overrideSnapshot.firstOrNull { o ->
                            (o.key.isNotBlank() &&
                                o.key == builtIn.nameSource + "|" + builtIn.sourceId) ||
                                (o.originalName == builtIn.displayName &&
                                    kotlin.math.abs(o.latitude - builtIn.latitude) <= 0.30 &&
                                    kotlin.math.abs(o.longitude - builtIn.longitude) <= 0.30)
                        }
                        if (override == null) {
                            candidates += distance2(
                                builtIn.latitude, builtIn.longitude
                            ) to builtIn.displayName
                        }
                    }
                    // About 50 km: nearer than that is a useful nearest
                    // name; farther would mislead more than help.
                    val nearestName = candidates.minByOrNull { it.first }
                        ?.takeIf { it.first <= 0.45 * 0.45 }?.second
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (searchText.trim() != query) return@post
                        val category = nearestName?.let { "أقرب اسم: $it" }
                            ?: "اضغط للانتقال إلى النقطة"
                        val result = OfflinePlaceResult(
                            "الإحداثية المحددة", latitude, longitude,
                            category, "", "الإحداثية المحددة",
                            "coordinate", "coordinate")
                        if (autoSelectSingle) {
                            val point = LatLng(latitude, longitude)
                            mapView.getMapAsync { map ->
                                map.animateCamera(
                                    org.maplibre.android.camera.CameraUpdateFactory
                                        .newLatLngZoom(point, 15.0))
                                showSearchMarker(
                                    map, point, nearestName ?: "الإحداثية المحددة")
                                selectedMapCoordinate = null
                            }
                            offlineSearchResults = emptyList()
                            searchStatus = nearestName?.let {
                                "وصلت إلى الإحداثية • أقرب اسم: $it"
                            } ?: "وصلت إلى الإحداثية المحددة"
                        } else {
                            offlineSearchResults = listOf(result)
                            searchStatus = nearestName?.let {
                                "إحداثية صحيحة • أقرب اسم: $it • اضغطها للانتقال"
                            } ?: "إحداثية صحيحة • اضغطها للانتقال إلى النقطة"
                        }
                    }
                }.start()
                return
            }
            is CoordinateSearchResult.Invalid -> {
                searchStatus = if (coordinate.incomplete && !autoSelectSingle) {
                    "أكمل الإحداثية: خط العرض ثم خط الطول"
                } else {
                    "الإحداثيات غير صحيحة. اكتب خط العرض ثم خط الطول " +
                        "بالأرقام العربية أو الإنجليزية، أو بالدرجات والدقائق والثواني."
                }
                return
            }
            CoordinateSearchResult.NotCoordinate -> Unit
        }
        searchStatus = "جارٍ البحث في قاعدة الأماكن المحفوظة على الجهاز..."
        Thread {
            val builtIn = runCatching { offlinePlaceDatabase.search(query, 10) }.getOrDefault(emptyList())
            // One normalized truth for search and map labels: Arabic
            // hamza/alef/ya/ta-marbuta and the definite article fold
            // together, so searching the full real name finds the
            // shorter name Hilal wrote/changed (field report), and
            // searching either the old or the changed name finds the
            // same place once, shown under the changed name first.
            fun searchKey(raw: String): String =
                OfflinePlaceSearchDatabase.normalize(raw)
                    .replace(Regex("[\\p{Punct}]+"), " ")
                    .split(Regex("\\s+"))
                    .map { it.removePrefix("ال") }
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
            val queryKey = searchKey(query)
            fun nameMatches(raw: String): Boolean {
                val key = searchKey(raw)
                return key.isNotBlank() && queryKey.isNotBlank() &&
                    (key.contains(queryKey) || queryKey.contains(key) ||
                        queryKey.split(" ").all { token ->
                            key.split(" ").any { it.contains(token) || token.contains(it) }
                        })
            }
            fun overrideFor(place: OfflinePlaceResult) = nameOverrides.firstOrNull { o ->
                val family = place.category.substringBefore(':')
                val layerFamily = when (o.sourceLayer) {
                    "waterways" -> "waterway"; "roads" -> "road"
                    "railways" -> "railway"; else -> ""
                }
                val allNames = listOf(place.displayName, place.name, place.nameArabic ?: "") +
                    place.alternateNames.split('|') +
                    place.alternateNameRecords.map { it.name }
                (o.key.isNotBlank() && o.key == place.nameSource + "|" + place.sourceId) ||
                (o.scope == "feature" && o.featureId.isNotBlank() &&
                    o.featureId == place.sourceId && layerFamily == family) ||
                (o.scope == "all-name" && layerFamily == family &&
                    allNames.any { searchKey(it) == searchKey(o.originalName) }) ||
                (o.scope.isBlank() &&
                    allNames.any { searchKey(it) == searchKey(o.originalName) } &&
                    kotlin.math.abs(o.latitude - place.latitude) <= 0.30 &&
                    kotlin.math.abs(o.longitude - place.longitude) <= 0.30)
            }
            val effectiveBuiltIn = builtIn.mapNotNull { place ->
                val o = overrideFor(place)
                when {
                    o == null -> place
                    o.hidden -> null
                    o.customName.isNotBlank() -> place.copy(
                        name = o.customName, nameArabic = o.customName,
                        category = "اسم عدّلته • الأصلي: " + builtInOriginalDisplay(o),
                        alternateNames = o.originalName,
                        alternateNameRecords = emptyList())
                    else -> place
                }
            }
            val userMatches = savedPlaces
                .filter { !it.hidden && nameMatches(it.name) }
                .map { OfflinePlaceResult(it.name, it.latitude, it.longitude,
                    "اسم أضفته", "", it.name, "user", it.id.toString()) }
            val overrideMatches = nameOverrides
                .filter { !it.hidden && it.customName.isNotBlank() &&
                    (nameMatches(it.customName) || nameMatches(it.originalName)) }
                .map { OfflinePlaceResult(it.customName, it.latitude, it.longitude,
                    "اسم عدّلته • الأصلي: " + builtInOriginalDisplay(it), "",
                    it.customName, "user-override", it.key) }
            // Changed/user names first, clearly labelled; the same
            // place arriving again as a built-in row (old name) is
            // de-duplicated by identity/position, never shown twice
            // under its real name instead of the changed one. Hidden
            // originals never appear.
            val directionMatches = savedDirections
                .filter { nameMatches(it.name) }
                .map { OfflinePlaceResult(it.name, it.latitude, it.longitude,
                    "اتجاه محفوظ • " + RouteTravelMode
                        .fromKey(it.travelMode).arabicLabel,
                    "", it.name, "saved-direction", it.id.toString()) }
            val routeMatches = tripHistory
                .filter { it.name.isNotBlank() && nameMatches(it.name) &&
                    it.routePoints.isNotEmpty() }
                .map { trip ->
                    val start = trip.routePoints.first()
                    OfflinePlaceResult(trip.name, start.latitude, start.longitude,
                        "مسار محفوظ • " + savedRouteModeLabel(trip.travelMode) +
                            " • " + tripDistanceText(trip.distanceMeters),
                        "", trip.name, "saved-route", trip.savedAt)
                }
            val matches = (routeMatches + directionMatches +
                overrideMatches + userMatches + effectiveBuiltIn)
                .distinctBy { place ->
                    val identity = when (place.nameSource) {
                        "saved-route" -> "route|" + place.sourceId + "|" + place.displayName
                        "saved-direction" -> "direction|" + place.sourceId
                        "user-override" -> "override|" + place.sourceId
                        "user" -> "user|" + place.sourceId
                        else -> nameOverrides.firstOrNull { o ->
                            !o.hidden && o.customName.isNotBlank() &&
                                searchKey(o.customName) == searchKey(place.displayName) &&
                                kotlin.math.abs(o.latitude - place.latitude) <= 0.30 &&
                                kotlin.math.abs(o.longitude - place.longitude) <= 0.30
                        }?.let { "override|" + it.key }
                            ?: (searchKey(place.displayName) + "|" +
                                kotlin.math.round(place.latitude * 20) + "|" +
                                kotlin.math.round(place.longitude * 20))
                    }
                    identity
                }
                .take(10)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (searchText.trim() != query) return@post
                offlineSearchResults = matches
                when (matches.size) {
                    0 -> searchStatus = "لا توجد نتيجة محلية لهذا الاسم. نزّل حزمة بيانات الأماكن أولاً أو جرّب اسماً آخر."
                    1 -> if (autoSelectSingle) selectOfflinePlace(matches.first())
                         else searchStatus = "عُثر على نتيجة محلية واحدة؛ اضغطها للانتقال إليها."
                    else -> searchStatus = "عُثر على ${matches.size} نتائج محلية؛ اختر المكان الصحيح من القائمة."
                }
            }
        }.start()
    }

    fun persistSavedPlaces(items: List<SavedPlace>) {
        val uniqueItems = items.distinctBy { savedPlaceContentKey(it) }
        val safeItems = if (userNamesLoaded) uniqueItems else {
            val loaded = loadSavedPlaces()
            (loaded.filterNot { old -> uniqueItems.any { it.id == old.id } } + uniqueItems)
                .distinctBy { savedPlaceContentKey(it) }
        }
        if (!userNamesLoaded) {
            nameOverrides = loadNameOverrides()
            userNamesLoaded = true
        }
        clearSearchPin()
        lastDeletedSavedPlace = null
        val array = JSONArray()
        safeItems.forEach { place ->
            array.put(JSONObject().apply {
                put("id", place.id)
                put("name", place.name)
                put("latitude", place.latitude)
                put("longitude", place.longitude)
                put("hidden", place.hidden)
                put("textSizeSp", place.textSizeSp.toDouble())
                put("colorHex", place.colorHex)
            })
        }
        savedPlacesPreferences.edit().putString("items", array.toString()).apply()
        savedPlaces = safeItems
        mapInstance?.style?.let { applyLiveNames(it) }
        userNamesTick++
    }
    // Hilal choice: a written name stays visible in all four
    // layers unless he hides it; hiding keeps it saved in the
    // manager, and showing brings it back at once.
    fun setSavedPlaceHidden(place: SavedPlace, hidden: Boolean) {
        val index = savedPlaces.indexOf(place)
        if (index < 0) return
        persistSavedPlaces(savedPlaces.toMutableList().also {
            it[index] = place.copy(hidden = hidden)
        })
        searchStatus = if (hidden) "أُخفي الاسم المكتوب: " + place.name
            else "أُظهر الاسم المكتوب: " + place.name
    }
    fun setSavedPlaceStyle(place: SavedPlace, textSizeSp: Float, colorHex: String) {
        val index = savedPlaces.indexOf(place)
        if (index < 0) return
        persistSavedPlaces(savedPlaces.toMutableList().also {
            it[index] = place.copy(
                textSizeSp = validWrittenNameSize(textSizeSp.toDouble()),
                colorHex = validWrittenNameColor(colorHex))
        })
    }
    fun persistNameOverrides(items: List<UserNameOverride>) {
        val safeItems = if (userNamesLoaded) items else {
            val loaded = loadNameOverrides()
            loaded.filterNot { old -> items.any { it.key == old.key } } + items
        }
        if (!userNamesLoaded) {
            savedPlaces = loadSavedPlaces()
            userNamesLoaded = true
        }
        // Hide, restore, edit and delete all pass through here, so a
        // red pin left by search can never outlive the name action.
        clearSearchPin()
        lastDeletedSavedPlace = null
        val array = JSONArray()
        safeItems.forEach { o ->
            array.put(JSONObject().apply {
                put("key", o.key); put("originalName", o.originalName)
                put("customName", o.customName); put("hidden", o.hidden)
                put("latitude", o.latitude); put("longitude", o.longitude)
                put("sourceLayer", o.sourceLayer); put("scope", o.scope)
                put("featureId", o.featureId)
            })
        }
        savedPlacesPreferences.edit().putString("overrides", array.toString()).apply()
        nameOverrides = safeItems
        mapInstance?.style?.let { applyLiveNames(it) }
        userNamesTick++
    }
    fun overrideKeyFor(place: OfflinePlaceResult): String =
        if (place.nameSource.isNotBlank() && place.sourceId.isNotBlank())
            place.nameSource + "|" + place.sourceId
        else "name|" + place.displayName + "|" +
            kotlin.math.round(place.latitude * 100) + "|" +
            kotlin.math.round(place.longitude * 100)
    fun setBuiltInOverride(place: OfflinePlaceResult, customName: String, hidden: Boolean) {
        val key = overrideKeyFor(place)
        val sourceLayer = when {
            place.category.startsWith("waterway") ||
                place.nameSource == "hot-osm-oman-waterways" -> "waterways"
            place.category.startsWith("road") ||
                place.nameSource == "hot-osm-oman-roads" -> "roads"
            place.category.startsWith("railway") ||
                place.nameSource == "hot-osm-oman-railways" -> "railways"
            else -> ""
        }
        persistNameOverrides(nameOverrides.filterNot { it.key == key } + UserNameOverride(
            key, place.displayName, customName, hidden, place.latitude, place.longitude,
            sourceLayer = sourceLayer,
            scope = if (sourceLayer.isBlank()) "" else "feature",
            featureId = if (sourceLayer.isBlank()) "" else place.sourceId))
    }
    fun setLineLabelOverride(
        choice: LineLabelChoice, customName: String, hidden: Boolean, allMatching: Boolean
    ) {
        val scope = if (allMatching) "all-name" else "feature"
        val key = if (allMatching)
            "line-all|" + choice.sourceLayer + "|" + choice.originalName
        else "line|" + choice.sourceLayer + "|" + choice.featureId
        // One scope at a time for this name in this layer, so restoring
        // is never ambiguous between segment and every segment.
        val kept = nameOverrides.filterNot { o ->
            o.key == key || (o.sourceLayer == choice.sourceLayer &&
                o.originalName == choice.originalName && o.scope.isNotBlank())
        }
        persistNameOverrides(kept + UserNameOverride(
            key, choice.originalName, customName, hidden,
            choice.latitude, choice.longitude,
            sourceLayer = choice.sourceLayer, scope = scope,
            featureId = if (allMatching) "" else choice.featureId))
    }

    fun openSavedPlace(place: SavedPlace) {
        val point = LatLng(place.latitude, place.longitude)
        mapView.getMapAsync { map ->
            // Manager show displays the written name itself with
            // the pin, not the pin alone (field report).
            map.style?.let { applyLiveNames(it) }
            map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(point, 15.0))
            showSearchMarker(map, point, place.name)
            selectedMapCoordinate = null
            searchStatus = ""
        }
        showSavedPlaces = false
    }

    fun centerOnCurrentLocation() {
        fun notifyLocation(message: String) {
            locationMessage = message
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
        try {
            val manager = context.getSystemService(LocationManager::class.java)
            val locationEnabled = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                manager.isLocationEnabled
            } else {
                manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
            if (!locationEnabled) {
                notifyLocation("خدمات الموقع مغلقة. فعّل الموقع من لوحة الإعدادات السريعة أو إعدادات الجهاز ثم أعد المحاولة.")
                return
            }
            if (locationSearchListener != null) {
                notifyLocation("جارٍ تحديد موقعك الآن…")
                return
            }
            locationUserMovedMap = false
            // Field report: location did not show on the first try and
            // services delayed more. The old code only read the last
            // known fix and told the user to retry when none existed.
            // Now one tap shows the last known fix at once when present
            // and actively requests a fresh fix from every enabled
            // provider at the same time, offline from the phone itself.
            val providers = mutableListOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER
            )
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                providers.add(LocationManager.FUSED_PROVIDER)
            }
            val enabledProviders = providers.filter { provider ->
                runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            }.ifEmpty { providers }
            // One press, full zoom: the target is computed once and
            // every fix of this search re-applies that same target.
            // (Re-applying the mid-animation current zoom on each
            // fresh fix cancelled the zoom-in, so Hilal needed about
            // seven presses to reach the point.)
            var locationTargetZoom: Double? = null
            fun showLocation(location: android.location.Location) {
                if (!location.latitude.isFinite() || !location.longitude.isFinite()) return
                val point = LatLng(location.latitude, location.longitude)
                currentLocationPoint = point
                mapView.getMapAsync { map ->
                    // Ordered: current location draws a blue dot with a
                    // small white ring around it, like Guardian, centred
                    // exactly on the point and above every layer.
                    map.style?.let { style ->
                        addRecordingRouteLine(
                            style, displayedRoutePoints(), routeVisible || tripRecording || returnGuidanceTrip != null
                        )
                        addCurrentLocationDot(style, point)
                    }
                    // Hilal: the location button centres AND zooms to
                    // the point/place (keeping the far zoom left the
                    // dot tiny in the country view), capped so an open
                    // selection square never grows beyond its frame.
                    // Every fix of this search centres at the same
                    // full target zoom, applied immediately with
                    // moveCamera so no later fix can cancel a zoom
                    // animation halfway. If his finger already
                    // moved/zoomed the map, fixes never pull it back.
                    if (!locationUserMovedMap) {
                        val currentZoom = map.cameraPosition.zoom
                        val targetZoom = locationTargetZoom ?: run {
                            val computed = if (showAreaSelection && map.width > 0 && map.height > 0) {
                                val sideKm = (ClearAreaImageryManager.downloadSideKm
                                    ?: selectionSideKm.toDouble()).coerceIn(5.0, 500.0)
                                val reserved = if (selectionAnchorPanelHeightPx > 0) {
                                    selectionAnchorPanelHeightPx
                                } else selectionPanelHeightPx
                                val targetPixels = minOf(
                                    map.width.toDouble(),
                                    (map.height - reserved.toFloat()).coerceAtLeast(1f).toDouble()
                                ) * 0.92
                                val boxPixels = selectionBoxPixelSize(
                                    sideKm,
                                    map.projection.getMetersPerPixelAtLatitude(point.latitude)
                                )
                                locationZoomTarget(currentZoom, boxPixels, targetPixels)
                            } else {
                                locationZoomTarget(currentZoom, 0.0, 0.0)
                            }
                            locationTargetZoom = computed
                            computed
                        }
                        map.moveCamera(
                            org.maplibre.android.camera.CameraUpdateFactory
                                .newCameraPosition(
                                    org.maplibre.android.camera.CameraPosition
                                        .Builder(map.cameraPosition)
                                        .target(point)
                                        .zoom(targetZoom)
                                        .build()
                                )
                        )
                    }
                }
            }
            // Seed one recent accurate last-known fix only; an old
            // or coarse far fix no longer jumps the dot on one tap.
            val searchFilter = StableLocationFilter()
            val lastKnownByFix = enabledProviders.mapNotNull { provider ->
                runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
            }.mapNotNull { location ->
                stableLocationFix(location)?.let { it to location }
            }.toMap()
            val seeded = searchFilter.seed(
                lastKnownByFix.keys.toList(), System.currentTimeMillis())
            val lastKnown = seeded?.let { lastKnownByFix[it] }
            if (lastKnown != null) {
                showLocation(lastKnown)
                locationMessage = "جارٍ تحديث موقعك…"
            } else {
                notifyLocation("جارٍ تحديد موقعك...")
            }
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            var bestAccuracy = Float.MAX_VALUE
            var shownFresh = false
            lateinit var listener: android.location.LocationListener
            fun stopSearch() {
                runCatching { manager.removeUpdates(listener) }
                locationSearchTimeout?.let { handler.removeCallbacks(it) }
                locationSearchTimeout = null
                locationSearchListener = null
            }
            listener = android.location.LocationListener { location ->
                val fix = stableLocationFix(location) ?: return@LocationListener
                if (!searchFilter.accept(fix, System.currentTimeMillis()))
                    return@LocationListener
                val accuracy = fix.accuracyMeters
                // First accepted fresh fix shows at once; a more
                // accurate accepted fix shortly after recentres,
                // then listening stops. Rejected provider fixes
                // never move the dot.
                if (!shownFresh || accuracy < bestAccuracy) {
                    shownFresh = true
                    bestAccuracy = accuracy
                    showLocation(location)
                    locationMessage = "تم تحديد موقعك الحالي"
                }
                if (accuracy <= 30f) stopSearch()
            }
            locationSearchListener = listener
            enabledProviders.forEach { provider ->
                runCatching {
                    manager.requestLocationUpdates(provider, 500L, 0f, listener, android.os.Looper.getMainLooper())
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                // getCurrentLocation wakes the provider immediately
                // instead of waiting for its next scheduled update.
                enabledProviders.forEach { provider ->
                    runCatching {
                        manager.getCurrentLocation(
                            provider, null, context.mainExecutor
                        ) { location -> if (location != null) listener.onLocationChanged(location) }
                    }
                }
            }
            val timeout = Runnable {
                val hadFresh = shownFresh
                stopSearch()
                if (!hadFresh) {
                    notifyLocation("لم تصل إشارة موقع بعد. ابقَ في مكان مفتوح ثم اضغط موقعي مرة أخرى.")
                }
            }
            locationSearchTimeout = timeout
            handler.postDelayed(timeout, 45_000L)
        } catch (_: SecurityException) {
            notifyLocation("يرجى السماح للتطبيق بالوصول إلى الموقع")
        } catch (_: Exception) {
            notifyLocation("تعذر تحديد الموقع حالياً")
        }
    }

    // Instant blue dot while recording (Hilal: the dot did not
    // walk with the line). The recording service requests fixes
    // only at the chosen accuracy profile (balanced: every
    // 5 seconds / 10 m) and the UI polled it once a second, so
    // the dot jumped in steps behind the line head. This live
    // listener moves the dot and the drawn line head on every
    // accepted fix at once; the service still owns the stored
    // route, distance and the chosen profile.
    DisposableEffect(tripRecording, tripPaused) {
        if (!tripRecording || tripPaused) { onDispose { } } else {
            val manager = context.getSystemService(LocationManager::class.java)
            val instantFilter = StableLocationFilter()
            val dotSmoother = DisplayLocationSmoother()
            currentLocationPoint?.let {
                dotSmoother.seed(it, System.currentTimeMillis())
            }
            // Hilal: distance counted every 10 m, not instantly.
            // The service fix arrives only at the chosen accuracy
            // profile (balanced 10 m), so the panel jumped in
            // 10 m steps. Count the displayed metres here from
            // the same smoothed instant dot, metre by metre;
            // the service still owns the saved route, its
            // distance and the chosen profile untouched.
            var instantDistanceBase = tripDistanceTargetMeters
            var instantDistanceMeters = 0.0
            // Still gate: jitter while standing draws no tail
            // and counts no metres; real walking confirms and
            // the line starts at the true start point.
            val movementGate = StationaryMovementGate()
            recordingConfirmedHeadPoint = null
            val listener = android.location.LocationListener { location ->
                val fix = stableLocationFix(location)
                if (fix != null && instantFilter.accept(
                        fix, System.currentTimeMillis())
                ) {
                    val smoothed = dotSmoother.update(fix)
                    currentLocationPoint = smoothed
                    lastInstantDotAtMs = System.currentTimeMillis()
                    if (location.hasBearing() && location.hasSpeed() &&
                        location.speed >= 0.5f
                    ) liveCourseBearing = location.bearing.toDouble()
                    val gate = movementGate.update(
                        smoothed,
                        if (location.hasSpeed()) location.speed else null,
                        fix.accuracyMeters)
                    if (gate.confirmedPoint != null) {
                        recordingConfirmedHeadPoint = gate.confirmedPoint
                        val travelHistory = recordingTravelPoints
                        if (travelHistory.isEmpty() ||
                            routeDistanceMeters(
                                travelHistory.last(), smoothed) >= 2.0
                        ) recordingTravelPoints =
                            (travelHistory + smoothed).takeLast(40)
                    }
                    // Only confirmed real movement counts, metre
                    // by metre at once; standing jitter adds 0.
                    if (gate.segmentMeters in 0.05..60.0) {
                        instantDistanceMeters += gate.segmentMeters
                        tripDistanceTargetMeters = maxOf(
                            tripDistanceTargetMeters,
                            instantDistanceBase +
                                instantDistanceMeters.toFloat()
                        )
                    }
                }
            }
            val providers = mutableListOf(LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER)
            if (android.os.Build.VERSION.SDK_INT >= 31)
                providers.add(LocationManager.FUSED_PROVIDER)
            val enabledProviders = providers.filter { provider ->
                runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            }.ifEmpty { providers }
            enabledProviders.forEach { provider ->
                runCatching { manager.requestLocationUpdates(provider, 500L, 0f,
                    listener, android.os.Looper.getMainLooper()) }
            }
            onDispose {
                runCatching { manager.removeUpdates(listener) }
                instantFilter.reset()
                dotSmoother.reset()
            }
        }
    }
    DisposableEffect(returnGuidanceTrip) {
        if (returnGuidanceTrip == null) { onDispose { } } else {
            val manager = context.getSystemService(LocationManager::class.java)
            val listener = android.location.LocationListener { location ->
                val fix = stableLocationFix(location)
                if (fix != null && returnLocationFilter.accept(
                        fix, System.currentTimeMillis())
                ) returnLocationPoint = returnDotSmoother.update(fix)
            }
            val providers = mutableListOf(LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER)
            if (android.os.Build.VERSION.SDK_INT >= 31)
                providers.add(LocationManager.FUSED_PROVIDER)
            val enabledProviders = providers.filter { provider ->
                runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            }.ifEmpty { providers }
            // Seed exactly one recent accurate last-known fix; the
            // old per-provider seeding let the last provider win
            // even when its fix was old or far away.
            returnLocationFilter.seed(
                enabledProviders.mapNotNull { provider ->
                    runCatching { manager.getLastKnownLocation(provider) }
                        .getOrNull()?.let { stableLocationFix(it) }
                },
                System.currentTimeMillis()
            )?.let {
                returnDotSmoother.seed(it.point, it.timeMs)
                returnLocationPoint = it.point
            }
            enabledProviders.forEach { provider ->
                runCatching { manager.requestLocationUpdates(provider, 500L, 0f,
                    listener, android.os.Looper.getMainLooper()) }
            }
            onDispose {
                runCatching { manager.removeUpdates(listener) }
                returnLocationFilter.reset()
            }
        }
    }
    LaunchedEffect(returnLocationPoint, returnGuidanceTrip) {
        val point = returnLocationPoint ?: return@LaunchedEffect
        if (returnGuidanceTrip != null) updateReturnGuidance(point)
    }
    // Live dot after return arrival: guidance has stopped, but
    // Hilal keeps walking beyond the start and the dot must
    // keep moving with him, never freeze at the start point.
    DisposableEffect(liveDotAfterReturn) {
        if (!liveDotAfterReturn) { onDispose { } } else {
            val manager = context.getSystemService(LocationManager::class.java)
            val filter = StableLocationFilter()
            val smoother = DisplayLocationSmoother()
            currentLocationPoint?.let {
                smoother.seed(it, System.currentTimeMillis())
            }
            val listener = android.location.LocationListener { location ->
                val fix = stableLocationFix(location)
                if (fix != null && filter.accept(
                        fix, System.currentTimeMillis())
                ) currentLocationPoint = smoother.update(fix)
            }
            val providers = mutableListOf(LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER)
            if (android.os.Build.VERSION.SDK_INT >= 31)
                providers.add(LocationManager.FUSED_PROVIDER)
            val enabledProviders = providers.filter { provider ->
                runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            }.ifEmpty { providers }
            enabledProviders.forEach { provider ->
                runCatching { manager.requestLocationUpdates(provider, 500L, 0f,
                    listener, android.os.Looper.getMainLooper()) }
            }
            onDispose {
                runCatching { manager.removeUpdates(listener) }
                filter.reset(); smoother.reset()
            }
        }
    }
    // Keep the live dot in view after arrival: recentre only
    // when he walks toward a screen edge, bearing/zoom kept.
    LaunchedEffect(currentLocationPoint, liveDotAfterReturn) {
        if (!liveDotAfterReturn) return@LaunchedEffect
        val map = mapInstance ?: return@LaunchedEffect
        val point = currentLocationPoint ?: return@LaunchedEffect
        if (map.width <= 0 || map.height <= 0) return@LaunchedEffect
        val screen = runCatching {
            map.projection.toScreenLocation(point)
        }.getOrNull() ?: return@LaunchedEffect
        if (screen.x < map.width * 0.15f || screen.x > map.width * 0.85f ||
            screen.y < map.height * 0.15f || screen.y > map.height * 0.85f
        ) {
            map.animateCamera(
                org.maplibre.android.camera.CameraUpdateFactory
                    .newCameraPosition(
                        org.maplibre.android.camera.CameraPosition
                            .Builder(map.cameraPosition)
                            .target(point).build()
                    ), 700
            )
        }
    }
    DisposableEffect(goToTargetPoint) {
        if (goToTargetPoint == null) { onDispose { } } else {
            val manager = context.getSystemService(LocationManager::class.java)
            val listener = android.location.LocationListener { location ->
                val fix = stableLocationFix(location)
                if (fix != null && goToLocationFilter.accept(
                        fix, System.currentTimeMillis())
                ) goToLocationPoint = goToDotSmoother.update(fix)
            }
            val providers = mutableListOf(LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER)
            if (android.os.Build.VERSION.SDK_INT >= 31)
                providers.add(LocationManager.FUSED_PROVIDER)
            val enabledProviders = providers.filter { provider ->
                runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
            }.ifEmpty { providers }
            // Seed exactly one recent accurate last-known fix; the
            // old per-provider seeding let the last provider win
            // even when its fix was old or far away.
            goToLocationFilter.seed(
                enabledProviders.mapNotNull { provider ->
                    runCatching { manager.getLastKnownLocation(provider) }
                        .getOrNull()?.let { stableLocationFix(it) }
                },
                System.currentTimeMillis()
            )?.let {
                goToDotSmoother.seed(it.point, it.timeMs)
                goToLocationPoint = it.point
            }
            enabledProviders.forEach { provider ->
                runCatching { manager.requestLocationUpdates(provider, 500L, 0f,
                    listener, android.os.Looper.getMainLooper()) }
            }
            onDispose {
                runCatching { manager.removeUpdates(listener) }
                goToLocationFilter.reset()
            }
        }
    }
    LaunchedEffect(goToLocationPoint, goToTargetPoint) {
        val point = goToLocationPoint ?: return@LaunchedEffect
        if (goToTargetPoint != null) updateGoTo(point)
    }

    LaunchedEffect(Unit) {
        val live = context.getSharedPreferences("trip_live", android.content.Context.MODE_PRIVATE)
        var lastHistoryRaw: String? = null
        var lastRouteRaw: String? = null
        while (true) {
            // Screen off / background: the recording service keeps
            // recording; this UI poll sleeps instead of parsing
            // route JSON on the main thread every second.
            if (!appResumed) { delay(5000L); continue }
            val active = live.getBoolean("active", false)
            if (active && !routeVisible) {
                routeVisible = true
                appPreferences.edit().putBoolean("route_visible", true).apply()
            }
            if (active && !tripRecording) {
                recordingFollowZoomDone = false; tripPanelExpanded = false
                liveCourseBearing = null; recordingTravelPoints = emptyList()
                recordingConfirmedHeadPoint = null
                liveDotAfterReturn = false
            }
            tripRecording = active
            // The recording service publishes every fix: the blue dot
            // follows the recording itself, not only a location search.
            val liveLat = live.getFloat("current_lat", Float.NaN)
            val liveLon = live.getFloat("current_lon", Float.NaN)
            if (active && liveLat.isFinite() && liveLon.isFinite() &&
                System.currentTimeMillis() - lastInstantDotAtMs > 3_000L
            ) {
                // Fallback only while the instant listener is
                // silent; never pull the dot back to the older
                // service fix between live fixes.
                currentLocationPoint = LatLng(liveLat.toDouble(), liveLon.toDouble())
            }
            // Refresh saved routes so the count rises as soon as the
            // service finishes saving after stop (reading once in the
            // click raced the service and left the count at zero).
            val historyRaw = context
                .getSharedPreferences("trip_history", android.content.Context.MODE_PRIVATE)
                .getString("items", "[]") ?: "[]"
            if (historyRaw != lastHistoryRaw) {
                lastHistoryRaw = historyRaw
                val freshHistory = withContext(Dispatchers.Default) { loadTripHistory() }
                if (freshHistory.size != tripHistory.size ||
                    freshHistory.firstOrNull()?.savedAt != tripHistory.firstOrNull()?.savedAt
                ) {
                    tripHistory = freshHistory
                }
            }
            tripPaused = active && live.getBoolean("paused", false)
            // Never pull the instant metre count back to the
            // service profile step (10 m) between fixes.
            if (active) {
                // Service distance arrives in profile batches
                // (10 m); it only feeds the target while the
                // instant listener is silent, and the ticker
                // walks the shown counter to it metre by metre.
                if (System.currentTimeMillis() - lastInstantDotAtMs > 3_000L) {
                    tripDistanceTargetMeters = maxOf(
                        tripDistanceTargetMeters,
                        live.getFloat("distance_meters", tripDistanceTargetMeters))
                }
            } else {
                // Start panel is clean whenever not recording:
                // 0 metres after save, after return arrival and
                // before recording. The old condition skipped
                // the reset while a saved route stayed on the
                // map, leaving a leftover metre in the panel
                // (Hilal screenshot 2026-12-31).
                tripDistanceMeters = 0f; tripDistanceTargetMeters = 0f
                tripSpeedKmh = 0f; tripSeconds = 0
            }
            tripSpeedKmh = live.getFloat("speed_kmh", 0f)
            if (!showAccuracySettings) {
                liveAccuracyMeters = live.getFloat("accuracy_meters", liveAccuracyMeters)
                liveAccuracyAt = live.getLong("accuracy_at", liveAccuracyAt)
            }
            val routeRaw = live.getString("route_points", "[]") ?: "[]"
            if ((active || (displayedSavedTrip == null && !savedRouteKeptOnMap)) && routeRaw != lastRouteRaw) {
                lastRouteRaw = routeRaw
                routePoints = withContext(Dispatchers.Default) {
                    val savedPoints = runCatching { JSONArray(routeRaw) }
                        .getOrDefault(JSONArray())
                    (0 until savedPoints.length()).mapNotNull { index ->
                        val point = savedPoints.optJSONObject(index)
                            ?: return@mapNotNull null
                        val lat = point.optDouble("lat", Double.NaN)
                        val lon = point.optDouble("lon", Double.NaN)
                        if (lat.isFinite() && lon.isFinite()) LatLng(lat, lon) else null
                    }
                }
            }
            val startedAt = live.getLong("started_at", 0L)
            if (active && startedAt > 0L) {
                // Paused time never counts: subtract finished pauses
                // and the pause still running, so the duration freezes
                // while paused and resumes from the same second.
                val nowMs = System.currentTimeMillis()
                var pausedMs = live.getLong("paused_total_ms", 0L)
                val pauseStartedAt = live.getLong("pause_started_at", 0L)
                if (live.getBoolean("paused", false) && pauseStartedAt > 0L) {
                    pausedMs += (nowMs - pauseStartedAt).coerceAtLeast(0L)
                }
                tripSeconds = ((nowMs - startedAt - pausedMs) / 1000L)
                    .toInt().coerceAtLeast(0)
            }
            delay(1000L)
        }
    }
    LaunchedEffect(
        mapInstance, routePoints, routeVisible, tripRecording,
        currentLocationPoint, mapStyleTick, activeOfflineMapPackageId
    ) {
        val map = mapInstance ?: return@LaunchedEffect
        map.style?.let { style ->
            addRecordingRouteLine(
                style, displayedRoutePoints(), routeVisible || tripRecording || returnGuidanceTrip != null
            )
            currentLocationPoint?.let { addCurrentLocationDot(style, it) }
        }
    }

    // Screen awake only while recording, returning or following a
    // direction actually runs (Hilal: the screen turned off during
    // all three). Pausing or stopping releases it for the battery;
    // no wake lock permission is needed for the window flag.
    val keepScreenAwake = keepScreenAwakeActive(
        tripRecording, tripPaused,
        returnGuidanceTrip != null,
        goToTargetPoint != null, goToPaused
    )
    DisposableEffect(keepScreenAwake) {
        val window = (context as? android.app.Activity)?.window
        if (keepScreenAwake) {
            window?.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
        onDispose {
            window?.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }
    }

    // Heading-up follow (Hilal): one blue-dot cycle system while
    // recording, returning to a saved route or following a
    // direction; the map turns smoothly
    // with the route/travel direction so the route ahead points up
    // the screen, the blue dot centred above the trip panel and
    // Hilal's zoom preserved. Pausing stops the follow and the
    // turning; the compass button still returns the map to north.
    // Keyed on expanded/collapsed so hiding the panel starts
    // Hilal's deliberate cycle at once, and on the reserved
    // expanded height so a taller expanded panel recentres the
    // dot above it; not keyed on the live panel height, whose
    // measurement updates must not restart the camera.
    LaunchedEffect(mapInstance, currentLocationPoint, tripRecording, tripPaused, routePoints, returnGuidanceTrip, returnNearestIndex, returnTravelPoints, goToTargetPoint, goToPaused, goToRoutePoints, goToNearestIndex, liveCourseBearing, recordingTravelPoints, mapStyleTick, tripPanelExpandedHeightPx, tripPanelHeightPx, tripPanelExpanded) {
        val map = mapInstance ?: return@LaunchedEffect
        val point = currentLocationPoint ?: return@LaunchedEffect
        map.style?.let { style ->
            addRecordingRouteLine(style, displayedRoutePoints(), true)
            addCurrentLocationDot(style, point)
        }
        val cycleMode = blueDotCycleMode(
            tripRecording, tripPaused,
            returnGuidanceTrip != null,
            goToTargetPoint != null, goToPaused
        )
        val active = cycleMode != null
        if (!active || map.width <= 0 || map.height <= 0) {
            if (!active) {
                headingUpBearing = null
                collapsedCycleResetPending = true
                dotCyclePanelExpanded = null
                dotCycleMode = null
            }
            return@LaunchedEffect
        }
        // Starting recording, return or direction - or switching
        // between them - begins the blue-dot cycle for that mode
        // at once, in whichever panel state is showing.
        if (dotCycleMode != cycleMode) {
            dotCycleMode = cycleMode
            collapsedCycleResetPending = true
        }
        val desiredBearing = when {
            returnGuidanceTrip != null -> returnHeadingBearing(
                point, returnFullRoutePoints, returnNearestIndex,
                returnTravelPoints
            )
            goToTargetPoint != null -> routeLookaheadBearing(
                point, goToRoutePoints, goToNearestIndex
            ) ?: goToTargetPoint?.takeIf {
                routeDistanceMeters(point, it) >= 10.0
            }?.let { routeBearingDegrees(point, it) }
            else -> recordingHeadingBearing(
                liveCourseBearing, recordingTravelPoints, point)
        }
        // First heading-up frame of a trip turns straight to the
        // route direction (smoothly animated below), never easing
        // from a stale bearing left by an earlier trip or mode
        // that faced the road behind Hilal; later frames follow
        // the desired bearing closely so bends never jerk the map
        // yet the route ahead stays in front, up the screen.
        val firstHeadingFrame = !recordingFollowZoomDone
        val previousBearing = headingUpBearing
        val largeTurn = desiredBearing != null && previousBearing != null &&
            kotlin.math.abs(routeAngleDifference(previousBearing, desiredBearing)) >= 30.0
        val bearing = desiredBearing?.let { desired ->
            if (firstHeadingFrame) desired
            else previousBearing?.let { smoothHeadingBearing(it, desired) }
                ?: desired
        } ?: (previousBearing ?: map.cameraPosition.bearing)
        // The first heading frame is consumed only once a true
        // desired bearing exists; consuming it blind anchored
        // the map on a stale/reversed bearing for the first
        // seconds until travel finally flipped it correct.
        val zoom = if (firstHeadingFrame && desiredBearing != null) {
            recordingFollowZoomDone = true
            maxOf(map.cameraPosition.zoom, 15.0)
        } else if (firstHeadingFrame) {
            maxOf(map.cameraPosition.zoom, 15.0)
        } else map.cameraPosition.zoom
        val density = context.resources.displayMetrics.density
        val marginPx = (56f * density).toInt()
        val metersPerPixelAtFinalZoom = map.projection
            .getMetersPerPixelAtLatitude(point.latitude) *
            Math.pow(2.0, map.cameraPosition.zoom - zoom)
        // getMetersPerPixelAtLatitude is metres per LOGICAL
        // pixel (512 tile), while aheadPixels is PHYSICAL screen
        // pixels (map.height, panel heights). Multiplying them
        // directly overshot the anchor by the display density:
        // expanded it pushed the dot toward the panel, hidden
        // (82% anchor, large offset) it threw the dot below the
        // phone screen entirely (Hilal video 2026-12-31).
        fun cameraUpdateFor(aheadPixels: Double) =
            org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                org.maplibre.android.camera.CameraPosition.Builder(map.cameraPosition)
                    .target(headingUpCameraTarget(
                        point, bearing,
                        metersPerPixelAtFinalZoom * aheadPixels / density))
                    .zoom(zoom)
                    .bearing(bearing)
                    .tilt(0.0)
                    .padding(0.0, 0.0, 0.0, 0.0)
                    .build()
            )
        // Toggling the panel starts that panel state's cycle at
        // once: open - down above the panel; hidden - down to
        // the bottom.
        if (dotCyclePanelExpanded != tripPanelExpanded) {
            dotCyclePanelExpanded = tripPanelExpanded
            collapsedCycleResetPending = true
        }
        // Deliberate dot cycle in both panel states (Hilal):
        // hidden - dot at the bottom, walks up above centre,
        // goes down again, repeated; open - dot above the
        // panel, walks up to before the top map strip, goes
        // down to the same place above the panel, repeated.
        // Between resets the camera target and bearing stay
        // fixed on the ground, so his walking carries the dot
        // up the screen; a reset recentres it to the cycle
        // anchor, facing the route ahead up-screen. The dot
        // therefore never hides behind the open panel: it
        // starts a clear 56 dp margin above it and only moves
        // up from there until the reset.
        val reservedPanelHeightPx = maxOf(
            tripPanelExpandedHeightPx, tripPanelHeightPx
        )
        val cycleAnchorY = if (tripPanelExpanded) {
            expandedDotAnchorYPx(
                map.height.toInt(), reservedPanelHeightPx, marginPx
            )
        } else {
            collapsedDotAnchorYPx(
                map.height.toInt(), tripPanelHeightPx, marginPx
            )
        }
        val dotScreenY = runCatching {
            map.projection.toScreenLocation(point).y.toDouble()
        }.getOrNull()
        val now = System.currentTimeMillis()
        val walkedToCycleTop = dotScreenY != null && if (tripPanelExpanded) {
            expandedCycleResetDue(dotScreenY, map.height.toInt())
        } else {
            collapsedCycleResetDue(dotScreenY, map.height.toInt())
        }
        val belowCycleAnchor = dotScreenY != null &&
            dotScreenY > cycleAnchorY + (8f * density)
        // Behind the open panel or outside the phone bottom is
        // corrected at once, never left until the map moves.
        val visibleBottomY = if (tripPanelExpanded) {
            map.height - reservedPanelHeightPx - (8f * density)
        } else {
            map.height - tripPanelHeightPx - (8f * density)
        }
        val dotOutOfSight = dotScreenY != null &&
            (dotScreenY > visibleBottomY || dotScreenY >= map.height)
        val resetDue = firstHeadingFrame || largeTurn ||
            collapsedCycleResetPending || walkedToCycleTop ||
            belowCycleAnchor || dotOutOfSight
        // Guard the 700 ms reset animation: an update during
        // it still sees the dot at the cycle top and must not
        // restart the reset every second.
        // The guard covers out-of-sight too: restarting the
        // same 700 ms animation on every one-second location
        // poll kept the camera travelling and the dot below
        // the screen for seconds instead of settling.
        val resetGuarded = !firstHeadingFrame && !largeTurn &&
            !collapsedCycleResetPending &&
            now - collapsedCycleLastResetAt < 1500L
        if (resetDue && !resetGuarded) {
            val instantReset = firstHeadingFrame ||
                collapsedCycleResetPending
            collapsedCycleResetPending = false
            collapsedCycleLastResetAt = now
            headingUpBearing = bearing
            val aheadPixels = cycleAnchorY - map.height / 2.0
            // Start and panel toggle place the dot at its anchor
            // at once, inside the screen; only the walked cycle
            // reset animates.
            if (instantReset) {
                map.moveCamera(cameraUpdateFor(aheadPixels))
            } else {
                map.animateCamera(cameraUpdateFor(aheadPixels), 700)
            }
        }
        // Otherwise leave the camera exactly where it is:
        // the dot walks up the screen toward the cycle top.
    }

    val locationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            centerOnCurrentLocation()
        } else {
            locationMessage = "لم يتم منح إذن الموقع"
            android.widget.Toast.makeText(
                context, locationMessage, android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> { appResumed = true; settingsResumeTick++; mapView.onResume() }
                Lifecycle.Event.ON_PAUSE -> {
                    appResumed = false
                    mapInstance?.let { persistLastMapView(it, commitNow = true) }
                    mapView.onPause()
                }
                Lifecycle.Event.ON_STOP -> {
                    appResumed = false
                    mapInstance?.let { persistLastMapView(it, commitNow = true) }
                    mapView.onStop()
                }
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapInstance?.let { persistLastMapView(it, commitNow = true) }
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    // Rotation must not recreate the activity/MapView: recreation
    // dropped the GL surface (black map), restarted style loading
    // and layer prewarming, and made landscape switching slow.
    // configChanges keeps the same map; here the resized surface
    // is laid out and repainted at once in the new orientation.
    // Returning from background must never leave a hung map:
    // if a style callback was missed while paused, the load flag
    // stayed set forever, prewarming waited on it and the surface
    // never repainted (field report). On resume, repaint at once
    // and rebuild the current layer only if its load is stale.
    LaunchedEffect(appResumed) {
        if (!appResumed) return@LaunchedEffect
        mapView.post {
            mapView.requestLayout()
            mapView.invalidate()
            mapInstance?.style?.let { applyLiveNames(it, force = true) }
        }
        if (mapStyleEverReady && mapStyleLoadInProgress &&
            System.currentTimeMillis() - mapStyleLoadStartedAt >= 10000L
        ) {
            mapStyleLoadInProgress = false
            lastAppliedStyleJson = null
            clearAreaStyleTick++
        }
    }
    val mapConfiguration = LocalConfiguration.current
    LaunchedEffect(
        mapConfiguration.orientation,
        mapConfiguration.screenWidthDp,
        mapConfiguration.screenHeightDp
    ) {
        mapView.post {
            mapView.requestLayout()
            mapView.invalidate()
            mapInstance?.style?.let { applyLiveNames(it, force = true) }
            val applied = lastAppliedStyleJson
            if (applied != null && !styleHasAllLabels(applied)) {
                layerStyleCache.clear()
                lastAppliedStyleJson = null
                clearAreaStyleTick++
            }
        }
    }

    fun hideSearch() {
        showSearch = false
        offlineSearchResults = emptyList()
        searchStatus = ""
    }
    // Hilal: one press on the clear mark at the edge of the search
    // box deletes the writing/coordinate at once, with its results
    // and red pin; the box stays open and focused for new writing.
    fun clearSearchWriting() {
        searchText = ""
        offlineSearchResults = emptyList()
        searchStatus = ""
        clearSearchPin()
        runCatching { searchFocusRequester.requestFocus() }
    }
    // Back closes the open panel/search first; it exits the app only at
    // the root map with nothing open.
    BackHandler(enabled = showSearch || showLayers || showSettings ||
        showAccuracySettings || showSavedPlaces || selectedMapCoordinate != null) {
        when {
            showSearch -> hideSearch()
            showLayers -> showLayers = false
            showAccuracySettings -> showAccuracySettings = false
            showSavedPlaces -> showSavedPlaces = false
            showSettings -> showSettings = false
            else -> selectedMapCoordinate = null
        }
    }
    // Live results while typing, so the exact label appears as soon as
    // its name is typed, without waiting for the keyboard search key.
    LaunchedEffect(searchText, showSearch) {
        if (showSearch && searchText.trim().length >= 2) {
            delay(350)
            searchMapLocation(autoSelectSingle = false)
        }
    }

    MaterialTheme {
        Scaffold { padding ->
            Box(
                Modifier.fillMaxSize().padding(padding)
                    .background(Color(0xFFE9E6DF))
            ) {
                AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
                if (routeEndpointNotice.isNotBlank()) {
                    // Notice beside the tapped start/end marker itself.
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor =
                                MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.offset {
                            IntOffset(
                                (routeEndpointNoticeX - 48f).toInt().coerceAtLeast(8),
                                (routeEndpointNoticeY - 120f).toInt().coerceAtLeast(8))
                        }
                    ) {
                        Text(routeEndpointNotice,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(
                                horizontal = 16.dp, vertical = 6.dp))
                    }
                }
                if (mapStartupTimedOut) {
                    Card(
                        modifier = Modifier.align(Alignment.Center)
                            .padding(24.dp).fillMaxWidth()
                    ) {
                        Column(
                            Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("تأخر فتح الطبقة")
                            Text("خرائطك وأسماؤك وطرقك محفوظة. أعد بناء الطبقة أو اختر طبقة أخرى.")
                            Button(onClick = {
                                mapStartupTimedOut = false
                                styleFailureHandledFor = null
                                lastAppliedStyleJson = null
                                Thread {
                                    runCatching { lastLayerStyleFile().delete() }
                                }.start()
                                if (mapInstance == null) {
                                    (context as? android.app.Activity)?.recreate()
                                } else {
                                    clearAreaStyleTick++
                                }
                            }) { Text("إعادة بناء الطبقة") }
                            OutlinedButton(onClick = {
                                mapStartupTimedOut = false
                                showLayers = true
                            }) { Text("اختيار طبقة أخرى") }
                        }
                    }
                }
                if (showAreaSelection) {
                    // Geographic selection box: pan/zoom the map under it
                    // and size it with the slider, side at most 500 km.
                    // The red edges are projected from the exact download
                    // bounds, so what is inside the box is what downloads.
                    val tick = cameraTick
                    val map = mapInstance
                    // The square centre is the geographic point under
                    // the centre of the visible area ABOVE the panel,
                    // not the camera target at screen centre: with a
                    // tall panel the screen centre is behind it, which
                    // hid the square's lower edge (Hilal's screenshot).
                    val reservedPanelHeightPx = if (selectionAnchorPanelHeightPx > 0) {
                        selectionAnchorPanelHeightPx
                    } else selectionPanelHeightPx
                    val panelTopOffsetPx = (reservedPanelHeightPx +
                        with(LocalDensity.current) { 8.dp.roundToPx() }) / 2f
                    val center = if (map != null && map.width > 0 && map.height > 0) {
                        map.projection.fromScreenLocation(
                            android.graphics.PointF(
                                map.width / 2f,
                                map.height / 2f - panelTopOffsetPx
                            )
                        )
                    } else map?.cameraPosition?.target
                    // While a download runs the square is pinned to the
                    // exact geographic bounds being downloaded, never
                    // recomputed from wherever the camera happens to be:
                    // returning via «الذهاب إلى الخريطة» must not move it.
                    val pinnedBounds = if (clearAreaRunning) {
                        val w = ClearAreaImageryManager.downloadWest
                        val so = ClearAreaImageryManager.downloadSouth
                        val e = ClearAreaImageryManager.downloadEast
                        val n = ClearAreaImageryManager.downloadNorth
                        if (w != null && so != null && e != null && n != null) {
                            doubleArrayOf(w, so, e, n)
                        } else null
                    } else null
                    val sideKm = if (pinnedBounds != null) {
                        (ClearAreaImageryManager.downloadSideKm ?: selectionSideKm.toDouble())
                            .coerceIn(5.0, 500.0)
                    } else selectionSideKm.toDouble().coerceIn(5.0, 500.0)
                    val areaBounds = pinnedBounds ?: if (center != null) {
                        clearAreaManager.boundsForSquare(
                            center.latitude, center.longitude, sideKm
                        )
                    } else null
                    // Hilal 2027-01-01: map felt hung in selection.
                    // Root: every camera tick rebuilt the full tile
                    // plan (13k tiles) and rescanned clear areas on
                    // disk for the estimate, on the main thread.
                    // Debounce the plan: pan/zoom only redraws the
                    // square; the count settles 300ms after moving.
                    var plannedTiles by remember { mutableIntStateOf(0) }
                    val planKey = if (areaBounds != null) {
                        listOf(
                            (areaBounds[0] * 100).toInt(), (areaBounds[1] * 100).toInt(),
                            (areaBounds[2] * 100).toInt(), (areaBounds[3] * 100).toInt()
                        )
                    } else null
                    LaunchedEffect(planKey) {
                        if (areaBounds != null) {
                            kotlinx.coroutines.delay(300)
                            plannedTiles = clearAreaManager.plannedTileCountBounds(
                                areaBounds[0], areaBounds[1], areaBounds[2], areaBounds[3]
                            )
                        } else plannedTiles = 0
                    }
                    val density = LocalDensity.current
                    // No map padding: it did not move the projected
                    // square above the panel on Hilal's phone. The
                    // visible-centre projection above and the camera
                    // offset in the fit below do it deterministically,
                    // expanded and collapsed alike.
                    SideEffect {
                        if (map != null && selectionMapPaddingPx != 0) {
                            selectionMapPaddingPx = 0
                            map.setPadding(0, 0, 0, 0)
                        }
                    }
                    // The square stays anchored to the exact download
                    // bounds, but the map itself moves freely: pan and
                    // zoom never change the coverage being downloaded.
                    // On reopening via «الذهاب إلى الخريطة» the fit below
                    // frames the whole square above the panel once, then
                    // the user can move the map as they like.
                    DisposableEffect(map) {
                        map?.uiSettings?.setAllGesturesEnabled(true)
                        onDispose { }
                    }
                    // One reserved column: the selection rectangle gets
                    // only the space left above the panel, so the panel
                    // (slider, sizes, download and close buttons) can
                    // never cover the download button, at any box size,
                    // phone height or orientation. The trip panel is
                    // hidden while selecting for the same reason.
                    Column(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BoxWithConstraints(
                            Modifier.fillMaxWidth().weight(1f)
                        ) {
                            val availableWidthPx = with(density) { maxWidth.toPx() }
                            // Fit against the frozen expanded-panel
                            // reserve in both states, so unfolding can
                            // never cover the square and folding never
                            // needs a camera move to reveal it.
                            val reservedAvailableHeightPx = if (map != null && reservedPanelHeightPx > 0) {
                                (map.height - reservedPanelHeightPx -
                                    with(density) { 32.dp.toPx() }).coerceAtLeast(1f)
                            } else with(density) { maxHeight.toPx() }
                            val targetPixels = minOf(availableWidthPx, reservedAvailableHeightPx) * 0.92
                            val metersPerPixel = if (map != null && center != null) {
                                map.projection.getMetersPerPixelAtLatitude(center.latitude)
                            } else 0.0
                            val boxPixels = selectionBoxPixelSize(sideKm, metersPerPixel)
                            // Opening: fit the box once so its coverage is
                            // readable. Afterwards the slider grows/shrinks
                            // it at the current map scale; only when it
                            // would exceed the visible area does the map
                            // zoom out just enough to keep every edge seen.
                            // Folding/unfolding deliberately has no
                            // effect here: no refit, no camera move.
                            // No cameraTick key: refitting on every
                            // camera move repeated the zoom-out with
                            // stale box pixels and jumped to blue sea
                            // while resizing (Hilal). Fit only on
                            // opening and on slider size changes.
                            LaunchedEffect(
                                showAreaSelection, selectionSideKm,
                                selectionAnchorPanelHeightPx
                            ) {
                                // Fit once on opening (including reopening
                                // a running download via «الذهاب إلى
                                // الخريطة») so the whole square is visible
                                // above the panel; wait until the panel
                                // height is measured so its bottom edge is
                                // not hidden behind it. After that the map
                                // moves freely and is never refitted.
                                val fitCenter = if (pinnedBounds != null) {
                                    LatLng(
                                        (pinnedBounds[1] + pinnedBounds[3]) / 2.0,
                                        (pinnedBounds[0] + pinnedBounds[2]) / 2.0
                                    )
                                } else center
                                if (map != null && fitCenter != null &&
                                    boxPixels > 0.0 && targetPixels > 0.0 &&
                                    selectionAnchorPanelHeightPx > 0 &&
                                    (!selectionInitialFitDone ||
                                        (!clearAreaRunning && boxPixels > targetPixels))
                                ) {
                                    val currentZoom = map.cameraPosition.zoom
                                    // Hilal: the square as shown is the
                                    // size he chose. Fitting may only
                                    // zoom OUT when it would overflow
                                    // the frame, never zoom in to fill
                                    // it, and reopening a running
                                    // download restores the exact zoom
                                    // captured when download was pressed
                                    // so the square keeps that size.
                                    val fitZoom = when {
                                        pinnedBounds != null &&
                                            ClearAreaImageryManager.downloadZoom != null ->
                                            ClearAreaImageryManager.downloadZoom!!
                                        boxPixels > targetPixels ->
                                            selectionFitZoom(currentZoom, boxPixels, targetPixels)
                                        else -> currentZoom
                                    }
                                    val firstFit = !selectionInitialFitDone
                                    if (firstFit) {
                                        selectionInitialFitDone = true
                                    }
                                    if (firstFit ||
                                        kotlin.math.abs(fitZoom - currentZoom) > 0.01
                                    ) {
                                        // Zoom around the fixed square
                                        // anchor point: the geographic
                                        // point under it (the chosen
                                        // land) stays exactly there, with
                                        // bearing and tilt preserved.
                                        // No target offset arithmetic,
                                        // which drifted on a rotated map.
                                        val anchorPoint = android.graphics.PointF(
                                            map.width / 2f,
                                            map.height / 2f - panelTopOffsetPx
                                        )
                                        // MapLibre zoomTo takes zoom only;
                                        // zoomBy(delta, focus) zooms around
                                        // the anchor point to the same fit.
                                        // Its focus is an integer Point,
                                        // unlike projection's PointF.
                                        map.moveCamera(
                                            org.maplibre.android.camera.CameraUpdateFactory
                                                .zoomBy(
                                                    fitZoom.coerceIn(2.0, 20.0) -
                                                        currentZoom,
                                                    android.graphics.Point(
                                                        anchorPoint.x.toInt(),
                                                        anchorPoint.y.toInt()
                                                    )
                                                )
                                        )
                                        // Pinned download reopening only:
                                        // pan (bearing/tilt/zoom kept) so
                                        // the pinned centre sits on the
                                        // anchor. Ordinary selection centre
                                        // is the anchor point already, so
                                        // this delta is zero and the map
                                        // does not move at all.
                                        val centrePoint =
                                            map.projection.toScreenLocation(fitCenter)
                                        val deltaX = centrePoint.x - anchorPoint.x
                                        val deltaY = centrePoint.y - anchorPoint.y
                                        if (kotlin.math.abs(deltaX) > 1f ||
                                            kotlin.math.abs(deltaY) > 1f
                                        ) {
                                            val newTarget =
                                                map.projection.fromScreenLocation(
                                                    android.graphics.PointF(
                                                        map.width / 2f + deltaX,
                                                        map.height / 2f + deltaY
                                                    )
                                                )
                                            map.moveCamera(
                                                org.maplibre.android.camera.CameraUpdateFactory
                                                    .newCameraPosition(
                                                        org.maplibre.android.camera.CameraPosition.Builder(
                                                            map.cameraPosition
                                                        ).target(newTarget).build()
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                            if (map != null && areaBounds != null) {
                                val originPx = with(density) { 12.dp.toPx() }
                                val corners = listOf(
                                    LatLng(areaBounds[3], areaBounds[0]),
                                    LatLng(areaBounds[3], areaBounds[2]),
                                    LatLng(areaBounds[1], areaBounds[2]),
                                    LatLng(areaBounds[1], areaBounds[0])
                                ).map { corner ->
                                    val point = map.projection.toScreenLocation(corner)
                                    Offset(point.x - originPx, point.y - originPx)
                                }
                                Canvas(Modifier.fillMaxSize()) {
                                    val path = Path().apply {
                                        moveTo(corners[0].x, corners[0].y)
                                        corners.drop(1).forEach { lineTo(it.x, it.y) }
                                        close()
                                    }
                                    drawPath(path, Color(0xFFD32F2F).copy(alpha = 0.08f))
                                    drawPath(
                                        path, Color(0xFFD32F2F),
                                        style = Stroke(width = 3.dp.toPx())
                                    )
                                }
                            }
                        }
                        // One download/close owner for the expanded
                        // menu and the folded bar (Hilal: the menu
                        // covers the map, so the folded bar must carry
                        // the box-size slider and download itself).
                        val estimatedPackage = remember(plannedTiles) {
                            clearAreaManager.estimatedPackageBytes(plannedTiles)
                        }
                        val estimatedLowMb =
                            estimatedPackage.first / (1024.0 * 1024.0)
                        val estimatedHighMb =
                            estimatedPackage.last / (1024.0 * 1024.0)
                        val startSelectionDownload: () -> Unit = {
                            if (plannedTiles > 3000 && !selectionConfirmLarge) {
                                selectionConfirmLarge = true
                                clearAreaStatus =
                                    "منطقة كبيرة: $plannedTiles بلاطة. اضغط التأكيد للمتابعة."
                            } else if (areaBounds != null) {
                                plannedTiles = clearAreaManager.plannedTileCountBounds(
                                    areaBounds[0], areaBounds[1], areaBounds[2], areaBounds[3]
                                )
                                selectionConfirmLarge = false
                                // Freeze camera and square exactly as
                                // shown: pressing download must not
                                // refit, enlarge or move the square.
                                selectionInitialFitDone = true
                                clearAreaRunning = true
                                clearAreaDownloadCenterLat = center?.latitude
                                clearAreaDownloadCenterLon = center?.longitude
                                clearAreaProgress = 0f
                                clearAreaStatus =
                                    "جارٍ تنزيل المربع المحدد: $plannedTiles بلاطة..."
                                ClearAreaDownloadService.start(
                                    context,
                                    west = areaBounds[0], south = areaBounds[1],
                                    east = areaBounds[2], north = areaBounds[3],
                                    zoom = mapInstance?.cameraPosition?.zoom
                                )
                            }
                        }
                        val closeSelection: () -> Unit = {
                            showAreaSelection = false
                            selectionInitialFitDone = false
                            selectionAnchorPanelHeightPx = 0
                            selectionConfirmLarge = false
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth()
                                .onSizeChanged {
                                    selectionPanelHeightPx = it.height
                                    if (selectionPanelExpanded &&
                                        selectionAnchorPanelHeightPx == 0
                                    ) {
                                        val mapHeightPx = mapInstance?.height ?: 0
                                        selectionAnchorPanelHeightPx = maxOf(
                                            it.height,
                                            (mapHeightPx.toFloat() * 0.55f).toInt()
                                        )
                                    }
                                },
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                            )
                        ) {
                            Column(
                                Modifier.fillMaxWidth()
                                    .padding(if (selectionPanelExpanded) 12.dp else 8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                // Tap the header to fold/unfold the panel,
                                // like the trip-recording panel. Folded,
                                // only this small bar remains and the
                                // square is fully visible above it.
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable {
                                            selectionPanelExpanded = !selectionPanelExpanded
                                        }
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowUp,
                                        contentDescription = if (selectionPanelExpanded)
                                            "إخفاء قائمة التحديد" else "إظهار قائمة التحديد",
                                        modifier = Modifier.rotate(
                                            if (selectionPanelExpanded) 180f else 0f
                                        )
                                    )
                                    Text(
                                        if (selectionPanelExpanded)
                                            "مربع التحديد: ${sideKm.toInt()} × ${sideKm.toInt()} كم" +
                                                " • اضغط لإخفاء القائمة"
                                        else
                                            "إظهار قائمة التحديد • ${sideKm.toInt()} × ${sideKm.toInt()} كم" +
                                                if (clearAreaRunning)
                                                    " • جارٍ التنزيل ${(clearAreaProgress * 100).toInt()}%"
                                                else " • $plannedTiles بلاطة",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!selectionPanelExpanded && clearAreaRunning) {
                                        OutlinedButton(onClick = {
                                            ClearAreaDownloadService.cancel(context)
                                            clearAreaStatus = "جارٍ إلغاء التنزيل..."
                                        }) { Text("إلغاء التنزيل") }
                                    }
                                }
                                if (!selectionPanelExpanded) {
                                    // Folded bar carries the box-size
                                    // control itself (Hilal): size the
                                    // square and download without the
                                    // tall menu covering the map. Same
                                    // slider value/range as expanded;
                                    // the square stays anchored above
                                    // the frozen expanded reserve, so
                                    // folding moves no camera and the
                                    // whole square stays visible.
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "حجم المربع",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Slider(
                                            value = selectionSideKm,
                                            onValueChange = {
                                                selectionSideKm = it
                                                selectionConfirmLarge = false
                                            },
                                            valueRange = 5f..500f,
                                            enabled = !clearAreaRunning,
                                            modifier = Modifier.weight(1f).height(40.dp)
                                        )
                                        Text(
                                            "${sideKm.toInt()} كم",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    Text(
                                        "المساحة: ${(sideKm * sideKm).toInt()} كم²" +
                                            " • البلاطات: $plannedTiles" +
                                            " • الحجم التقديري: " +
                                            String.format(
                                                java.util.Locale.US, "%.1f–%.1f MB",
                                                estimatedLowMb, estimatedHighMb
                                            ) + " (تقدير فقط)",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    if (!clearAreaRunning) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Button(
                                                modifier = Modifier.weight(1f),
                                                enabled = areaBounds != null &&
                                                    plannedTiles in 1..25_000,
                                                onClick = startSelectionDownload
                                            ) {
                                                Text(
                                                    if (plannedTiles > 3000 && selectionConfirmLarge)
                                                        "أؤكد تنزيل المنطقة الكبيرة"
                                                    else "تنزيل المربع المحدد"
                                                )
                                            }
                                            OutlinedButton(onClick = closeSelection) {
                                                Text("إغلاق التحديد")
                                            }
                                        }
                                        if (clearAreaStatus.isNotBlank()) {
                                            Text(
                                                clearAreaStatus,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                    Text(
                                        "هذا التنزيل لزيادة وضوح الخرائط الهجينة وخرائط الأقمار",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (!selectionPanelExpanded && clearAreaRunning) {
                                    LinearProgressIndicator(
                                        progress = { clearAreaProgress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Text(
                                        clearAreaStatus,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (selectionPanelExpanded) {
                                Text(
                                    "الحد الأقصى 500 كم • حرّك الخريطة تحت المربع؛ ما داخل حدوده الحمراء هو منطقة التنزيل",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Slider(
                                    value = selectionSideKm,
                                    onValueChange = {
                                        selectionSideKm = it
                                        selectionConfirmLarge = false
                                    },
                                    valueRange = 5f..500f,
                                    enabled = !clearAreaRunning
                                )
                                Text(
                                    "المسافة: ${sideKm.toInt()} × ${sideKm.toInt()} كم" +
                                        " • المساحة: ${(sideKm * sideKm).toInt()} كم²" +
                                        " • البلاطات: $plannedTiles",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    "حجم الحزمة التقديري: " +
                                        String.format(
                                            java.util.Locale.US, "%.1f–%.1f MB",
                                            estimatedLowMb, estimatedHighMb
                                        ) +
                                        " (تقدير فقط؛ الحجم الفعلي يُقاس أثناء التنزيل)",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (plannedTiles > 3000) {
                                    Text(
                                        "تنبيه: منطقة كبيرة. التنزيل قد يطول ويستهلك مساحة ورصيدًا" +
                                            " كبيرين. أعمق تفاصيل (تكبير 18) في وسط المربع " +
                                            "نحو 10 كم وتكبير 17 في نحو 20 كم للمربعات حتى 120 كم، " +
                                            "والأطراف بتفاصيل أقل لكن التكبير يصل إلى 18 في كل مكان، والمربع كله مغطى.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                // Reserved progress space, present
                                // before download too, so the panel
                                // height never grows on pressing
                                // download and never covers the square.
                                Box(Modifier.fillMaxWidth().height(52.dp)) {
                                    if (clearAreaRunning) {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            LinearProgressIndicator(
                                                progress = { clearAreaProgress },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                            // Fresh install with kept clear-area data: never claim
                    // none exist while an incomplete area is listed below;
                    // its actual tile count and resume button stay honest.
                    val clearAreaDisplayStatus =
                        if (!clearAreaRunning && clearAreas.isNotEmpty() &&
                            clearAreaStatus == "لا توجد مناطق واضحة منزّلة بعد"
                        ) {
                            val incompleteAreas = clearAreas.count { !it.complete }
                            if (incompleteAreas > 0)
                                "عدد المناطق الواضحة المحفوظة: ${clearAreas.size} • " +
                                    "$incompleteAreas غير مكتملة، استأنف تنزيل الناقص منها"
                            else "عدد المناطق الواضحة المحفوظة: ${clearAreas.size}"
                        } else clearAreaStatus
                    Text(clearAreaDisplayStatus, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                                // Download button directly under the
                                // selection box, inside the reserved
                                // panel; close beside it, both visible.
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (clearAreaRunning) {
                                        OutlinedButton(
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                ClearAreaDownloadService.cancel(context)
                                                clearAreaStatus = "جارٍ إلغاء التنزيل..."
                                            }
                                        ) { Text("إلغاء التنزيل") }
                                    } else {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            enabled = areaBounds != null &&
                                                plannedTiles in 1..25_000,
                                            onClick = startSelectionDownload
                                        ) {
                                            Text(
                                                if (plannedTiles > 3000 && selectionConfirmLarge)
                                                    "أؤكد تنزيل المنطقة الكبيرة"
                                                else "تنزيل المربع المحدد"
                                            )
                                        }
                                    }
                                    OutlinedButton(onClick = closeSelection) {
                                        Text("إغلاق التحديد")
                                    }
                                }
                                Box(Modifier.fillMaxWidth().height(24.dp)) {
                                    if (clearAreaRunning) {
                                        Text(
                                            "إغلاق التحديد أو مغادرة التطبيق والتنزيل يستمر في الخلفية",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                                if (!clearAreaRunning && clearAreaStatus.isNotBlank()) {
                                    Text(clearAreaStatus, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    "هذا التنزيل لزيادة وضوح الخرائط الهجينة وخرائط الأقمار",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                }
                            }
                        }
                    }
                }
                Column(
                    Modifier.fillMaxSize().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showSearch) {
                        // Search box at the very top, slightly smaller; the
                        // keyboard search/done key and the magnifier both run
                        // the search.
                        OutlinedTextField(
                            value = searchText,
                            onValueChange = {
                                searchText = it
                                if (it.isBlank()) {
                                    offlineSearchResults = emptyList()
                                    searchStatus = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth(0.92f).align(Alignment.CenterHorizontally)
                                .focusRequester(searchFocusRequester),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            placeholder = { Text("بحث محلي: اسم مكان أو إحداثيات",
                                style = MaterialTheme.typography.bodyMedium) },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = { searchMapLocation() },
                                onDone = { searchMapLocation() }),
                            // Clear mark at the edge of the box, shown
                            // only while writing/coordinate is in it;
                            // one press deletes it all (Hilal). The
                            // empty spacer keeps the text from jumping.
                            leadingIcon = {
                                if (searchText.isNotEmpty()) {
                                    IconButton(onClick = { clearSearchWriting() }) {
                                        Icon(Icons.Default.Close,
                                            contentDescription = "حذف الكتابة من البحث")
                                    }
                                } else {
                                    Box(Modifier.size(48.dp))
                                }
                            },
                        )
                    }
                    // Inspiration layout: location + layers stacked at physical far
                    // left, search + menu at physical right, map full-screen.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(onClick = {
                                val fine = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.ACCESS_FINE_LOCATION
                                ) == PackageManager.PERMISSION_GRANTED
                                val coarse = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.ACCESS_COARSE_LOCATION
                                ) == PackageManager.PERMISSION_GRANTED
                                if (fine || coarse) centerOnCurrentLocation()
                                else locationPermission.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.55f),
                                    contentColor = Color(0xFF616161)
                                )
                            ) {
                                Icon(Icons.Default.MyLocation, contentDescription = "موقعي",
                                    modifier = Modifier.size(26.dp), tint = Color(0xFF616161))
                            }
                            FilledTonalButton(
                                onClick = { showLayers = true },
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.55f),
                                    contentColor = Color(0xFF616161)
                                )
                            ) {
                                Icon(Icons.Default.Layers, contentDescription = "طبقات الخرائط",
                                    modifier = Modifier.size(26.dp), tint = Color(0xFF616161))
                            }
                            // Compass always visible; tap returns map to north.
                            FilledTonalButton(
                                onClick = {
                                    mapInstance?.let { map ->
                                        map.animateCamera(
                                            org.maplibre.android.camera.CameraUpdateFactory.newCameraPosition(
                                                CameraPosition.Builder(map.cameraPosition).bearing(0.0).build()
                                            )
                                        )
                                    }
                                },
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.55f),
                                    contentColor = Color(0xFF616161)
                                )
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("N", style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFB71C1C))
                                    // The Navigation icon itself points
                                    // north-east; offset it so the arrow
                                    // truly points north on the rotated
                                    // map instead of 45 degrees off.
                                    Icon(Icons.Default.Navigation, contentDescription = "البوصلة",
                                        modifier = Modifier.size(22.dp).rotate((-45.0 - mapBearing).toFloat()),
                                        tint = Color(0xFFB71C1C))
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(
                                onClick = { if (showSearch) hideSearch() else showSearch = true },
                                modifier = Modifier.size(44.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.55f),
                                    contentColor = Color(0xFF616161)
                                )
                            ) {
                                Icon(Icons.Default.Search, contentDescription = "بحث",
                                    modifier = Modifier.size(22.dp), tint = Color(0xFF616161))
                            }
                            FilledTonalButton(
                                onClick = { showSettings = true },
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.55f),
                                    contentColor = Color(0xFF616161)
                                )
                            ) {
                                Icon(Icons.Default.Menu, contentDescription = "الإعدادات",
                                    modifier = Modifier.size(26.dp), tint = Color(0xFF616161))
                            }
                        }
                    }
                    }

                    if (searchStatus.isNotBlank()) {
                        Text(searchStatus, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp))
                    }
                    lastDeletedSavedPlace?.let { deleted ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("حُذف «" + deleted.name + "» وحده",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 8.dp))
                            TextButton(onClick = {
                                var restored = deleted
                                while (savedPlaces.any { it.id == restored.id })
                                    restored = restored.copy(id = restored.id + 1)
                                persistSavedPlaces(savedPlaces + restored)
                                lastDeletedSavedPlace = null
                                searchStatus = "استُعيد «" + deleted.name + "»"
                            }) { Text("تراجع عن الحذف") }
                        }
                    }
                    if (offlineSearchResults.isNotEmpty()) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            )
                        ) {
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
                                contentPadding = PaddingValues(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(offlineSearchResults) { place ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            selectOfflinePlace(place)
                                        },
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                                        )
                                    ) {
                                        Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                            Text(place.displayName, style = MaterialTheme.typography.titleSmall)
                                            if (!place.nameArabic.isNullOrBlank() &&
                                                place.nameArabic != place.name) {
                                                Text(place.name, style = MaterialTheme.typography.bodySmall)
                                            }
                                            val details = listOf(place.category, place.countryCode)
                                                .filter { it.isNotBlank() }.joinToString(" • ")
                                            if (details.isNotBlank()) {
                                                Text(details, style = MaterialTheme.typography.bodySmall)
                                            }
                                            Button(
                                                onClick = {
                                                    startGoTo(place.displayName,
                                                        LatLng(place.latitude, place.longitude))
                                                },
                                                contentPadding = PaddingValues(
                                                    horizontal = 12.dp, vertical = 4.dp)
                                            ) {
                                                Icon(Icons.Default.Navigation,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("الاتجاه إلى هنا",
                                                    style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    selectedMapCoordinate?.let { coordinate ->
                        Card(
                            modifier = Modifier.widthIn(max = 300.dp).align(Alignment.End),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.58f)
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp, androidx.compose.ui.graphics.Color(0xFF8B5A2B)
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    String.format(Locale.US, "%.6f, %.6f", coordinate.latitude, coordinate.longitude),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = { selectedMapCoordinate = null },
                                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                                    ) { Text("إغلاق", style = MaterialTheme.typography.labelSmall) }
                                    OutlinedButton(
                                        onClick = {
                                            placeBeingEdited = null
                                            builtInBeingEdited = null
                                            placeNameDraft = ""
                                            showPlaceNameDialog = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
                                    ) { Text("إضافة اسم هنا", style = MaterialTheme.typography.labelSmall) }
                                    Button(
                                        onClick = {
                                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            val coordinates = String.format(Locale.US, "%.6f, %.6f", coordinate.latitude, coordinate.longitude)
                                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Map coordinates", coordinates))
                                            locationMessage = "تم نسخ الإحداثيات"
                                        },
                                        contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
                                    ) { Text("نسخ الإحداثيات", style = MaterialTheme.typography.labelSmall) }
                                }
                                Button(
                                    onClick = {
                                        val targetName = savedPlaces.firstOrNull {
                                            it.id == selectedUserPlaceId
                                        }?.name ?: selectedBuiltInLabel?.first
                                            ?: nearestLineLabel?.displayName
                                            ?: nearestBuiltInPlace?.displayName
                                            ?: "النقطة المحددة"
                                        startGoTo(targetName, coordinate)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 3.dp)
                                ) {
                                    Icon(Icons.Default.Navigation, contentDescription = null,
                                        modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("الاتجاه إلى هنا",
                                        style = MaterialTheme.typography.labelMedium)
                                }
                                val nearestUserPlace = savedPlaces.firstOrNull {
                                    it.id == selectedUserPlaceId
                                }
                                nearestUserPlace?.let { userPlace ->
                                    Text("اسم أضفته أنت: " + userPlace.name +
                                            if (userPlace.hidden) " (مخفي)" else "",
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("حذف اسمك لا يخفي الاسم الأصلي، وإخفاء الأصلي لا يحذف اسمك.",
                                        style = MaterialTheme.typography.labelSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = {
                                            placeBeingEdited = userPlace
                                            builtInBeingEdited = null
                                            placeNameDraft = userPlace.name
                                            showPlaceNameDialog = true
                                        }) { Text("تعديل اسمي", style = MaterialTheme.typography.labelSmall) }
                                        TextButton(onClick = {
                                            setSavedPlaceHidden(userPlace, !userPlace.hidden)
                                        }) { Text(if (userPlace.hidden) "إظهار اسمي" else "إخفاء اسمي",
                                            style = MaterialTheme.typography.labelSmall) }
                                        TextButton(onClick = { savedPlacePendingDelete = userPlace }) {
                                            Text("حذف اسمي", color = MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                nearestLineLabel?.let { line ->
                                    val featureOverride = nameOverrides.firstOrNull { o ->
                                        o.sourceLayer == line.sourceLayer &&
                                            o.scope == "feature" &&
                                            o.featureId == line.featureId &&
                                            line.featureId.isNotBlank()
                                    }
                                    val allOverride = nameOverrides.firstOrNull { o ->
                                        o.sourceLayer == line.sourceLayer &&
                                            o.scope == "all-name" &&
                                            o.originalName == line.originalName
                                    }
                                    val existing = allOverride ?: featureOverride
                                    val kind = when (line.sourceLayer) {
                                        "waterways" -> "اسم مجرى مائي على الخريطة: "
                                        "roads" -> "اسم طريق على الخريطة: "
                                        else -> "اسم سكة على الخريطة: "
                                    }
                                    Text(
                                        kind + line.displayName +
                                            if (existing?.hidden == true)
                                                if (existing.scope == "all-name")
                                                    " (أخفيت كل مقاطعه)"
                                                else " (أخفيت هذا المقطع)"
                                            else if (!existing?.customName.isNullOrBlank())
                                                " (عدّلته إلى: " + existing!!.customName + ")"
                                            else "",
                                        style = MaterialTheme.typography.bodySmall)
                                    if (line.sourceLayer == "waterways" &&
                                        line.branchName.isNotBlank()) {
                                        Text(
                                            if (line.branchName == line.displayName)
                                                "المجرى الأصلي: " + line.branchName
                                            else
                                                "هذا الطرف فرع من المجرى الأصلي: " +
                                                    line.branchName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF1565C0))
                                    }
                                    if (existing == null) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(onClick = {
                                                lineLabelBeingEdited = line
                                                lineEditAllMatching = false
                                                placeBeingEdited = null
                                                builtInBeingEdited = null
                                                placeNameDraft = line.displayName
                                                showPlaceNameDialog = true
                                            }) { Text("تعديل هذا المقطع", style = MaterialTheme.typography.labelSmall) }
                                            TextButton(onClick = {
                                                setLineLabelOverride(line, "", true, false)
                                                searchStatus = "أُخفي هذا المقطع من «" + line.displayName + "»"
                                            }) { Text("إخفاء هذا المقطع", style = MaterialTheme.typography.labelSmall) }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(onClick = {
                                                lineLabelBeingEdited = line
                                                lineEditAllMatching = true
                                                placeBeingEdited = null
                                                builtInBeingEdited = null
                                                placeNameDraft = line.displayName
                                                showPlaceNameDialog = true
                                            }) { Text("تعديل كل الاسم", style = MaterialTheme.typography.labelSmall) }
                                            TextButton(onClick = {
                                                setLineLabelOverride(line, "", true, true)
                                                searchStatus = "أُخفي كل «" + line.displayName + "» من الخريطة والبحث"
                                            }) { Text("إخفاء كل الاسم", style = MaterialTheme.typography.labelSmall) }
                                        }
                                    } else {
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(onClick = {
                                                persistNameOverrides(removeExactlyOne(nameOverrides, existing))
                                                searchStatus = "استُعيد الاسم الأصلي: " + line.displayName
                                            }) { Text("استعادة الأصلي", style = MaterialTheme.typography.labelSmall) }
                                            TextButton(onClick = {
                                                overridePendingDelete = existing
                                            }) {
                                                Text(if (existing.hidden) "حذف الإخفاء" else "حذف التعديل",
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                                nearestBuiltInPlace?.takeIf { builtIn ->
                                    selectedUserPlaceId == null &&
                                    (selectedBuiltInLabel == null ||
                                        (kotlin.math.abs(builtIn.latitude -
                                            selectedBuiltInLabel!!.second) <= 0.02 &&
                                         kotlin.math.abs(builtIn.longitude -
                                            selectedBuiltInLabel!!.third) <= 0.02)) &&
                                    (nearestLineLabel == null ||
                                        OfflinePlaceSearchDatabase.normalize(builtIn.displayName) !=
                                        OfflinePlaceSearchDatabase.normalize(
                                            nearestLineLabel!!.displayName))
                                }?.let { builtIn ->
                                    val existingOverride = nameOverrides.firstOrNull {
                                        it.key == overrideKeyFor(builtIn)
                                    }
                                    Text(
                                        "أقرب اسم أصلي: " + builtIn.displayName +
                                            if (existingOverride?.hidden == true) " (مخفي عندك)"
                                            else if (!existingOverride?.customName.isNullOrBlank())
                                                " (عدّلته إلى: " + existingOverride!!.customName + ")"
                                            else "",
                                        style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = {
                                            builtInBeingEdited = builtIn
                                            placeBeingEdited = null
                                            placeNameDraft = existingOverride?.customName
                                                ?.takeIf { it.isNotBlank() } ?: builtIn.displayName
                                            showPlaceNameDialog = true
                                        }) { Text("تعديل الاسم الأصلي", style = MaterialTheme.typography.labelSmall) }
                                        if (existingOverride == null) {
                                            TextButton(onClick = {
                                                setBuiltInOverride(builtIn, "", true)
                                                searchStatus = "أُخفي الاسم الأصلي فقط؛ اسمك الذي أضفته باقٍ"
                                            }) { Text("إخفاء الأصلي فقط", style = MaterialTheme.typography.labelSmall) }
                                        } else {
                                            TextButton(onClick = {
                                                persistNameOverrides(removeExactlyOne(nameOverrides, existingOverride))
                                                searchStatus = "استُعيد الاسم الأصلي"
                                            }) { Text("استعادة الأصلي", style = MaterialTheme.typography.labelSmall) }
                                            TextButton(onClick = {
                                                overridePendingDelete = existingOverride
                                            }) {
                                                Text(if (existingOverride.hidden) "حذف الإخفاء" else "حذف التعديل",
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (tripPanelExpanded && !showAreaSelection) {
                        var dragDistance = 0f
                        Column(
                            Modifier.fillMaxWidth()
                                .onSizeChanged {
                                    tripPanelHeightPx = it.height
                                    if (it.height > tripPanelExpandedHeightPx) {
                                        tripPanelExpandedHeightPx = it.height
                                    }
                                }
                                .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onVerticalDrag = { _, amount -> dragDistance += amount },
                                    onDragEnd = {
                                        if (dragDistance > 48f) tripPanelExpanded = false
                                        dragDistance = 0f
                                    },
                                    onDragCancel = { dragDistance = 0f }
                                )
                            },
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Card(
                                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp,
                                    bottomStart = 16.dp, bottomEnd = 16.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White)
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { tripHistory = loadTripHistory(); showSavedTrips = true },
                                    modifier = Modifier.weight(1f).height(56.dp),
                                    shape = RoundedCornerShape(28.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = Color(0xFFE3F0FF),
                                        contentColor = Color(0xFF1565C0)
                                    )
                                ) {
                                    Icon(Icons.Default.Bookmark, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("الطرق المحفوظة (${tripHistory.size})")
                                }
                                FilledTonalButton(
                                    onClick = { showAccuracySettings = true },
                                    modifier = Modifier.weight(1f).height(56.dp),
                                    shape = RoundedCornerShape(28.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = Color(0xFFE6F4EA),
                                        contentColor = Color(0xFF137333)
                                    )
                                ) {
                                    Icon(Icons.Default.MyLocation, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (liveAccuracyMeters >= 0f &&
                                            System.currentTimeMillis() - liveAccuracyAt < 30_000L
                                        ) String.format(Locale.US, "دقة • ±%.0f م", liveAccuracyMeters)
                                        else "دقة • ${recordingAccuracy.intervalSeconds} ثوانٍ • ${recordingAccuracy.minDistanceMeters.toInt()} م"
                                    )
                                }
                            }
                            if (returnGuidanceTrip != null) {
                                Text(returnStatus.ifBlank {
                                    "الرجوع بالمسار يعمل مع الإرشاد الصوتي دون إنترنت" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFF1565C0))
                                Button(modifier = Modifier.fillMaxWidth().height(52.dp),
                                    shape = RoundedCornerShape(26.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF1565C0),
                                        contentColor = Color.White),
                                    onClick = { stopReturnGuidance() }) {
                                    Icon(Icons.Default.Close, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("إيقاف الرجوع", maxLines = 1)
                                }
                            }
                            if (goToTargetPoint != null) {
                                Text(goToStatus.ifBlank {
                                    "الاتجاه إلى " + goToTargetName +
                                        " يعمل مع الإرشاد الصوتي دون إنترنت" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFE65100))
                                Text("إرشاد الطريق مستقل عن تسجيل الرحلة • لكل نمط طرقه المسموحة ووقته التقديري • دون صوت عند بدء رسم الطريق، ثم الإرشاد الصوتي أثناء السير والمكتوب باقٍ",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF616161))
                                Text("نمط السفر",
                                    style = MaterialTheme.typography.labelLarge)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    RouteTravelMode.entries.forEach { mode ->
                                        val selected = goToTravelMode == mode
                                        Button(
                                            modifier = Modifier.weight(1f).height(46.dp),
                                            shape = RoundedCornerShape(23.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (selected)
                                                    Color(0xFFE65100)
                                                else Color(0xFFFFE0B2),
                                                contentColor = if (selected)
                                                    Color.White else Color(0xFF4E342E)),
                                            onClick = { changeGoToTravelMode(mode) }
                                        ) {
                                            Text(mode.arabicLabel, maxLines = 1)
                                        }
                                    }
                                }
                                Text(goToTravelMode.speedAssumptionArabic +
                                    " • الوقت تقديري وليس وعدًا بالوصول",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF616161))
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                Button(modifier = Modifier.weight(1f).height(52.dp),
                                    shape = RoundedCornerShape(26.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFFF6D00),
                                        contentColor = Color.White),
                                    onClick = { stopGoTo(speak = true) }) {
                                    Icon(Icons.Default.Close, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("إيقاف الاتجاه", maxLines = 1)
                                }
                                Button(modifier = Modifier.weight(1f).height(52.dp),
                                    shape = RoundedCornerShape(26.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFF9A825),
                                        contentColor = Color.White),
                                    onClick = {
                                        if (goToPaused) resumeGoTo() else pauseGoTo()
                                    }) {
                                    Icon(
                                        if (goToPaused) Icons.Default.PlayArrow
                                        else Icons.Default.Pause,
                                        contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (goToPaused) "استئناف" else "إيقاف مؤقت",
                                        maxLines = 1)
                                }
                                }
                            }
                            if (goToTargetPoint != null) {
                                OutlinedButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { directionNameDraft = goToTargetName; showDirectionNameDialog = true }
                                ) {
                                    Icon(Icons.Default.Bookmark, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("حفظ هذا الاتجاه", maxLines = 1)
                                }
                            }
                            // Hilal: pause sits beside stop and appears
                            // only after recording starts; before that
                            // the start button alone fills the row.
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                            Button(
                                modifier = Modifier.weight(1f).height(60.dp),
                                shape = RoundedCornerShape(30.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (tripRecording) Color(0xFFC62828) else Color(0xFF0A9D2E),
                                    contentColor = Color.White
                                ),
                                onClick = {
                                    if (tripRecording) {
                                        // Name first, then stop: the service
                                        // saves the route under this name.
                                        routeNameDraft = "طريق " + java.text.SimpleDateFormat(
                                            "yyyy-MM-dd HH:mm", Locale.getDefault()
                                        ).format(java.util.Date())
                                        routeModeDraft = suggestedSavedRouteMode(
                                            if (tripSeconds > 0)
                                                (tripDistanceMeters / 1000f) /
                                                    (tripSeconds / 3600f)
                                            else 0f)
                                        showRouteNameDialog = true
                                    } else {
                                        val fine = ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.ACCESS_FINE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                        val coarse = ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.ACCESS_COARSE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (fine || coarse) {
                                            stopReturnGuidance(speak = false)
                                            // Recording is separate: starting
                                            // it does not stop route guidance.
                                            displayedSavedTrip = null
                                            routeVisible = true
                                            appPreferences.edit()
                                                .putBoolean("route_visible", true).apply()
                                            routePoints = emptyList()
                                            tripSeconds = 0
                                            tripDistanceMeters = 0f
                                            tripDistanceTargetMeters = 0f
                                            savedRouteKeptOnMap = false
                                            tripSpeedKmh = 0f
                                            val startIntent = Intent(context, TripTrackingService::class.java)
                                                .setAction(TripTrackingService.ACTION_START)
                                            ContextCompat.startForegroundService(context, startIntent)
                                            tripPanelExpanded = false
                                            locationMessage = "بدأ تسجيل الرحلة في الخلفية"
                                        } else {
                                            locationMessage = "اضغط موقعي وامنح إذن الموقع قبل التسجيل"
                                        }
                                    }
                                }
                            ) {
                                if (!tripRecording) {
                                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (tripRecording) "إيقاف" else "يبدأ",
                                    style = MaterialTheme.typography.titleLarge)
                            }
                            if (tripRecording) {
                                Button(
                                    modifier = Modifier.weight(1f).height(60.dp),
                                    shape = RoundedCornerShape(30.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFFF9A825),
                                        contentColor = Color.White
                                    ),
                                    onClick = {
                                        val action = if (tripPaused) {
                                            TripTrackingService.ACTION_RESUME
                                        } else {
                                            TripTrackingService.ACTION_PAUSE
                                        }
                                        context.startService(
                                            Intent(context, TripTrackingService::class.java)
                                                .setAction(action)
                                        )
                                        locationMessage = if (tripPaused) {
                                            "استؤنف تسجيل الرحلة"
                                        } else {
                                            "أُوقف تسجيل الرحلة مؤقتًا"
                                        }
                                    }
                                ) {
                                    Icon(
                                        if (tripPaused) Icons.Default.PlayArrow
                                        else Icons.Default.Pause,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        if (tripPaused) "استئناف" else "إيقاف مؤقت",
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1
                                    )
                                }
                            }
                            }
                            // No delete button in this panel
                            // (Hilal: it appeared after return
                            // arrival beside the start button).
                            // Deleting a saved route stays in
                            // its details, list and Settings.
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(String.format(Locale.US, "%.1f كم/ساعة", tripSpeedKmh),
                                        style = MaterialTheme.typography.titleMedium)
                                    Text("سرعة", style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF616161))
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(String.format(Locale.US, "%02d:%02d:%02d",
                                        tripSeconds / 3600, (tripSeconds % 3600) / 60,
                                        tripSeconds % 60),
                                        style = MaterialTheme.typography.titleMedium)
                                    Text("مدة", style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF616161))
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(tripDistanceText(tripDistanceMeters),
                                        style = MaterialTheme.typography.titleMedium)
                                    Text("مسافة", style = MaterialTheme.typography.bodySmall,
                                        color = Color(0xFF616161))
                                }
                            }
                                }
                            }
                        }
                    } else if (!showAreaSelection) {
                        FilledTonalButton(
                            modifier = Modifier.fillMaxWidth()
                                .onSizeChanged { tripPanelHeightPx = it.height },
                            onClick = { tripPanelExpanded = true }
                        ) {
                            Icon(Icons.Default.KeyboardArrowUp, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("إظهار معلومات الرحلة")
                        }
                    }
                }
            }
        }
                regionPendingDelete?.let { region ->
    AlertDialog(
        onDismissRequest = { regionPendingDelete = null },
        title = { Text("حذف المنطقة نهائياً؟") },
        text = { Text("سيتم حذف بيانات الخريطة المحفوظة لهذه المنطقة من الهاتف. لا يمكن استعادتها دون تنزيلها مرة أخرى.") },
        confirmButton = {
            TextButton(onClick = {
                offlineRegionManager.delete(
                    region.id,
                    onDeleted = {
                        regionPendingDelete = null
                        offlineRegionsMessage = "تم حذف المنطقة وبياناتها"
                        refreshOfflineRegions()
                    },
                    onError = {
                        regionPendingDelete = null
                        offlineRegionsMessage = "تعذر حذف المنطقة: $it"
                    }
                )
            }) { Text("حذف نهائي", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = { regionPendingDelete = null }) { Text("إلغاء") }
        }
    )
}
                clearAreaPendingDelete?.let { area ->
    AlertDialog(
        onDismissRequest = { clearAreaPendingDelete = null },
        title = { Text("حذف المنطقة الواضحة نهائياً؟") },
        text = { Text("سيتم حذف بلاطات هذه المنطقة الواضحة من الهاتف. لا يمكن استعادتها دون تنزيلها مرة أخرى.") },
        confirmButton = {
            TextButton(onClick = {
                clearAreaPendingDelete = null
                Thread {
                    val deleted = clearAreaManager.delete(area.id)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (deleted) {
                            clearAreas = clearAreaManager.list()
                            clearAreaStyleTick++
                            clearAreaStatus = "حُذفت المنطقة الواضحة وبلاطاتها"
                        } else {
                            clearAreaStatus = "تعذر حذف المنطقة الواضحة"
                        }
                    }
                }.start()
            }) { Text("حذف نهائي", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(onClick = { clearAreaPendingDelete = null }) { Text("إلغاء") }
        }
    )
}
        clearAreaPendingRename?.let { area ->
            AlertDialog(
                onDismissRequest = { clearAreaPendingRename = null },
                title = { Text("اسم المنطقة المنزّلة") },
                text = {
                    OutlinedTextField(
                        value = clearAreaRenameDraft,
                        onValueChange = { clearAreaRenameDraft = it },
                        singleLine = true,
                        label = { Text("اسم المنطقة") }
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = clearAreaRenameDraft.isNotBlank(),
                        onClick = {
                            val newName = clearAreaRenameDraft.trim()
                            clearAreaPendingRename = null
                            Thread {
                                val renamed = clearAreaManager.rename(area.id, newName)
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    if (renamed) {
                                        clearAreas = clearAreaManager.list()
                                        clearAreaStatus = "حُفظ اسم المنطقة: $newName"
                                    } else {
                                        clearAreaStatus = "تعذر حفظ اسم المنطقة"
                                    }
                                }
                            }.start()
                        }
                    ) { Text("حفظ الاسم") }
                },
                dismissButton = {
                    TextButton(onClick = { clearAreaPendingRename = null }) {
                        Text("إلغاء")
                    }
                }
            )
        }
        if (showPlaceNameDialog) {
            AlertDialog(
                onDismissRequest = { showPlaceNameDialog = false },
                title = { Text(when {
                    lineLabelBeingEdited != null ->
                        if (lineEditAllMatching) "تعديل كل الاسم على الخريطة"
                        else "تعديل هذا المقطع على الخريطة"
                    builtInBeingEdited != null -> "تعديل الاسم الأصلي"
                    placeBeingEdited == null -> "إضافة اسم إلى الخريطة"
                    else -> "تعديل الاسم"
                }) },
                text = {
                    OutlinedTextField(
                        value = placeNameDraft,
                        onValueChange = { placeNameDraft = it },
                        singleLine = true,
                        label = { Text("اسم المكان") }
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = placeNameDraft.isNotBlank(),
                        onClick = {
                            val name = placeNameDraft.trim()
                            val overrideEdit = overrideBeingEdited
                            if (overrideEdit != null) {
                                persistNameOverrides(nameOverrides.map {
                                    if (it.key == overrideEdit.key)
                                        it.copy(customName = name, hidden = false) else it
                                })
                                showPlaceNameDialog = false
                                overrideBeingEdited = null
                                searchStatus = "حُفظ الاسم المعدّل على جهازك"
                                return@TextButton
                            }
                            val lineEdit = lineLabelBeingEdited
                            if (lineEdit != null) {
                                setLineLabelOverride(lineEdit, name, false, lineEditAllMatching)
                                showPlaceNameDialog = false
                                lineLabelBeingEdited = null
                                searchStatus = "حُفظ الاسم المعدّل على جهازك"
                                return@TextButton
                            }
                            val builtIn = builtInBeingEdited
                            if (builtIn != null) {
                                setBuiltInOverride(builtIn, name, false)
                                showPlaceNameDialog = false
                                builtInBeingEdited = null
                                searchStatus = "حُفظ الاسم المعدّل على جهازك"
                                return@TextButton
                            }
                            val editing = placeBeingEdited
                            // Same name may label different places: never drop one.
                            run {
                                val updated = if (editing == null) {
                                    val point = selectedMapCoordinate
                                    if (point == null) savedPlaces else {
                                        var newId = System.currentTimeMillis()
                                        while (savedPlaces.any { it.id == newId }) newId++
                                        savedPlaces + SavedPlace(newId, name, point.latitude, point.longitude)
                                    }
                                } else {
                                    savedPlaces.toMutableList().also { list ->
                                        val index = list.indexOf(editing)
                                        if (index >= 0) list[index] = editing.copy(name = name)
                                    }
                                }
                                persistSavedPlaces(updated)
                                showPlaceNameDialog = false
                                placeBeingEdited = null
                            }
                        }
                    ) { Text("حفظ") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showPlaceNameDialog = false; builtInBeingEdited = null
                        overrideBeingEdited = null; lineLabelBeingEdited = null
                    }) { Text("إلغاء") }
                }
            )
        }
        if (showSavedPlaces) {
            AlertDialog(
                onDismissRequest = { showSavedPlaces = false },
                title = { Text("إدارة أسماء الخريطة") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    lastDeletedSavedPlace?.let { deleted ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("حُذف «" + deleted.name + "» وحده",
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                var restored = deleted
                                while (savedPlaces.any { it.id == restored.id })
                                    restored = restored.copy(id = restored.id + 1)
                                persistSavedPlaces(savedPlaces + restored)
                                lastDeletedSavedPlace = null
                                searchStatus = "استُعيد «" + deleted.name + "»"
                            }) { Text("تراجع عن الحذف") }
                        }
                    }
                    if (savedPlaces.isEmpty() && nameOverrides.isEmpty()) {
                        Text("لا توجد أسماء أضفتها أو عدّلتها بعد. اضغط مطوّلًا على الخريطة ثم «إضافة اسم هنا»، أو عدّل أقرب اسم أصلي أو أخفه. كل ذلك يحفظ على جهازك دون إنترنت.")
                    } else {
                        Column(
                            modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedTextField(
                                value = savedPlaceFilter,
                                onValueChange = { savedPlaceFilter = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                label = { Text("بحث في الأماكن المحفوظة") }
                            )
                            val filterText = savedPlaceFilter.trim()
                            val searchingSavedNames = filterText.isNotEmpty()
                            val matchingPlaces = savedPlaces
                                .filter { !searchingSavedNames ||
                                    it.name.contains(filterText, ignoreCase = true) }
                                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                            val matchingOverrides = nameOverrides.filter { o ->
                                !searchingSavedNames ||
                                    o.customName.contains(filterText, ignoreCase = true) ||
                                    o.originalName.contains(filterText, ignoreCase = true)
                            }
                            // Hilal's order: the manager list is folded by
                            // default and only the last two added names stay
                            // visible. New written names are appended, so
                            // takeLast(2) is added order (existing order is
                            // the fallback for names saved before this).
                            // Search reveals every match, and the button
                            // below shows or folds the whole list again.
                            val visiblePlaces = when {
                                searchingSavedNames || showAllSavedNames -> matchingPlaces
                                else -> savedPlaces.takeLast(2)
                            }
                            val visibleOverrides = when {
                                searchingSavedNames || showAllSavedNames -> matchingOverrides
                                savedPlaces.isEmpty() -> nameOverrides.takeLast(2)
                                else -> emptyList()
                            }
                            val hiddenFromNameList =
                                (savedPlaces.size + nameOverrides.size) -
                                    (visiblePlaces.size + visibleOverrides.size)
                            Text("كل أسمائك: ${savedPlaces.size} أضفتها، " +
                                "${nameOverrides.size} عدّلتها أو أخفيتها",
                                style = MaterialTheme.typography.bodySmall)
                            if (!searchingSavedNames &&
                                savedPlaces.size + nameOverrides.size > 2) {
                                Text(
                                    if (showAllSavedNames) "كل الأسماء ظاهرة في القائمة"
                                    else "يظهر آخر اسمين أضفتهما فقط، و" +
                                        "$hiddenFromNameList مخفية من القائمة",
                                    style = MaterialTheme.typography.bodySmall)
                                TextButton(
                                    modifier = Modifier.heightIn(min = 30.dp),
                                    contentPadding = PaddingValues(
                                        horizontal = 4.dp, vertical = 1.dp),
                                    onClick = {
                                        showAllSavedNames = !showAllSavedNames
                                    }
                                ) {
                                    Text(
                                        if (showAllSavedNames)
                                            "إخفاء الأسماء والاكتفاء بآخر اسمين"
                                        else "إظهار كل الأسماء",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1)
                                }
                            }
                            if (searchingSavedNames &&
                                matchingPlaces.isEmpty() && matchingOverrides.isEmpty()) {
                                Text("لا توجد أماكن تطابق البحث")
                            }
                            if (visibleOverrides.isNotEmpty()) {
                                Text("أسماء أصلية عدّلتها أو أخفيتها",
                                    style = MaterialTheme.typography.titleSmall)
                                visibleOverrides.forEach { o ->
                                    // Compact rectangle fitting its info: no huge empty box.
                                    Card(modifier = Modifier.fillMaxWidth().wrapContentHeight().heightIn(max = 248.dp)) {
                                        Column(
                                            Modifier.fillMaxWidth().wrapContentHeight()
                                                .padding(horizontal = 6.dp, vertical = 4.dp),
                                            verticalArrangement = Arrangement.spacedBy(1.dp)
                                        ) {
                                            Text(
                                                (if (o.hidden) builtInOriginalDisplay(o) + " (مخفي)"
                                                else o.customName + " (الأصلي: " +
                                                    builtInOriginalDisplay(o) + ")") +
                                                    when (o.scope) {
                                                        "all-name" -> " • كل المقاطع"
                                                        "feature" -> " • مقطع واحد"
                                                        else -> ""
                                                    },
                                                style = MaterialTheme.typography.titleSmall)
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                    openSavedPlace(SavedPlace(0L,
                                                        if (o.hidden) builtInOriginalDisplay(o)
                                                        else o.customName,
                                                        o.latitude, o.longitude))
                                                }) { Text("عرض على الخريطة", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                                TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                    startGoTo(
                                                        if (o.hidden) builtInOriginalDisplay(o)
                                                        else o.customName,
                                                        LatLng(o.latitude, o.longitude))
                                                }) { Text("الاتجاه إلى هنا", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                                TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                    overrideBeingEdited = o
                                                    placeNameDraft =
                                                        if (o.hidden) builtInOriginalDisplay(o)
                                                            .takeUnless { it == "اسم مجرى عام" } ?: ""
                                                        else o.customName
                                                    showPlaceNameDialog = true
                                                }) { Text("تعديل الاسم", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                    persistNameOverrides(removeExactlyOne(nameOverrides, o))
                                                    searchStatus = "استُعيد الاسم الأصلي: " + builtInOriginalDisplay(o)
                                                }) { Text("استعادة الأصلي", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                                TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                    overridePendingDelete = o
                                                }) { Text(if (o.hidden) "حذف الإخفاء" else "حذف التعديل",
                                                    color = MaterialTheme.colorScheme.error) }
                                            }
                                        }
                                    }
                                }
                                Text("أسماء أضفتها", style = MaterialTheme.typography.titleSmall)
                            }
                            visiblePlaces.forEach { place ->
                                // Compact rectangle fitting name/coords/buttons.
                                Card(modifier = Modifier.fillMaxWidth().wrapContentHeight().heightIn(max = 248.dp)) {
                                    Column(
                                        Modifier.fillMaxWidth().wrapContentHeight()
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(place.name + if (place.hidden) " (مخفي)" else "",
                                            fontSize = place.textSizeSp.sp,
                                            color = Color(android.graphics.Color.parseColor(place.colorHex)),
                                            maxLines = 1)
                                        Text(
                                            String.format(Locale.US, "%.5f, %.5f", place.latitude, place.longitude),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = { openSavedPlace(place) }) { Text("عرض على الخريطة", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                            TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                startGoTo(place.name,
                                                    LatLng(place.latitude, place.longitude))
                                            }) { Text("الاتجاه إلى هنا", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                            TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                placeBeingEdited = place
                                                placeNameDraft = place.name
                                                showPlaceNameDialog = true
                                            }) { Text("تعديل الاسم", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                setSavedPlaceHidden(place, !place.hidden)
                                            }) { Text(if (place.hidden) "إظهار اسمي" else "إخفاء اسمي") }
                                            TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = {
                                                val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                                val coordinates = String.format(Locale.US, "%.6f, %.6f", place.latitude, place.longitude)
                                                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(place.name, coordinates))
                                                searchStatus = "تم نسخ إحداثيات ${place.name}"
                                            }) { Text("نسخ الإحداثيات", style = MaterialTheme.typography.bodySmall, maxLines = 1) }
                                            TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = { savedPlacePendingDelete = place }) {
                                                Text("حذف اسمي", style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text("حجم الخط:", style = MaterialTheme.typography.bodySmall)
                                            WRITTEN_NAME_SIZES.forEach { size ->
                                                TextButton(
                                                    modifier = Modifier.heightIn(min = 28.dp),
                                                    contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp),
                                                    onClick = { setSavedPlaceStyle(place, size, place.colorHex) }
                                                ) {
                                                    Text(size.toInt().toString(),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = if (place.textSizeSp == size)
                                                            androidx.compose.ui.text.font.FontWeight.Bold else null,
                                                        color = if (place.textSizeSp == size)
                                                            MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.onSurface)
                                                }
                                            }
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("لون الاسم:", style = MaterialTheme.typography.bodySmall)
                                            WRITTEN_NAME_COLORS.forEach { (hex, label) ->
                                                Box(
                                                    modifier = Modifier.size(24.dp)
                                                        .background(
                                                            Color(android.graphics.Color.parseColor(hex)),
                                                            CircleShape)
                                                        .border(
                                                            if (place.colorHex == hex) 3.dp else 1.dp,
                                                            if (place.colorHex == hex)
                                                                MaterialTheme.colorScheme.primary
                                                            else MaterialTheme.colorScheme.outline,
                                                            CircleShape)
                                                        .clickable {
                                                            setSavedPlaceStyle(place, place.textSizeSp, hex)
                                                        }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                },
                confirmButton = {
                    TextButton(modifier = Modifier.heightIn(min = 30.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 1.dp), onClick = { showSavedPlaces = false }) { Text("إغلاق") }
                }
            )
        }
        savedPlacePendingDelete?.let { place ->
            AlertDialog(
                onDismissRequest = { savedPlacePendingDelete = null },
                title = { Text("حذف الاسم؟") },
                text = { Text("سيتم حذف \"${place.name}\" وحده من أسمائك على هذا الجهاز والخريطة والبحث. الأسماء القريبة أو المشابهة تبقى، ويمكنك التراجع بعد الحذف.") },
                confirmButton = {
                    TextButton(onClick = {
                        persistSavedPlaces(removeExactlyOne(savedPlaces, place))
                        lastDeletedGeneration++
                        lastDeletedSavedPlace = place
                        savedPlacePendingDelete = null
                        searchStatus = "حُذف «" + place.name + "» وحده"
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
                },
                dismissButton = {
                    TextButton(onClick = { savedPlacePendingDelete = null }) { Text("إلغاء") }
                }
            )
        }
        overridePendingDelete?.let { o ->
            AlertDialog(
                onDismissRequest = { overridePendingDelete = null },
                title = { Text(if (o.hidden) "حذف الإخفاء؟" else "حذف التعديل؟") },
                text = { Text(
                    if (o.hidden)
                        "سيُحذف إخفاء \"" + builtInOriginalDisplay(o) + "\" ويعود الاسم الأصلي إلى الخريطة والبحث. الاسم الذي أضفته أنت لا يُحذف."
                    else
                        "سيُحذف تعديل \"" + builtInOriginalDisplay(o) + "\" إلى \"" + o.customName +
                            "\" ويعود الاسم الأصلي. الاسم الذي أضفته أنت لا يُحذف.") },
                confirmButton = {
                    TextButton(onClick = {
                        persistNameOverrides(removeExactlyOne(nameOverrides, o))
                        overridePendingDelete = null
                        searchStatus = "حُذف التعديل/الإخفاء واستُعيد الاسم الأصلي: " + builtInOriginalDisplay(o)
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
                },
                dismissButton = {
                    TextButton(onClick = { overridePendingDelete = null }) { Text("إلغاء") }
                }
            )
        }
        if (showRouteNameDialog) {
            AlertDialog(
                onDismissRequest = { showRouteNameDialog = false },
                title = { Text("حفظ الطريق المسجل") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("اكتب اسم الطريق ثم احفظه، وسيظهر في الطرق المحفوظة.")
                        OutlinedTextField(
                            value = routeNameDraft,
                            onValueChange = { routeNameDraft = it },
                            singleLine = true,
                            label = { Text("اسم الطريق") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        // Hilal: coding at save is immediate and
                        // automatic, with no choice delaying the
                        // save; he edits it to any mode afterwards
                        // from Settings (saved routes list).
                        Text("سيُرمَّز المسار تلقائيًا «" +
                            savedRouteModeLabel(routeModeDraft) +
                            "» من متوسط سرعتك، وتستطيع تعديله إلى أي وضع " +
                            "من الإعدادات بعد الحفظ.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showRouteNameDialog = false
                        context.startService(
                            Intent(context, TripTrackingService::class.java)
                                .setAction(TripTrackingService.ACTION_STOP)
                                .putExtra(TripTrackingService.EXTRA_ROUTE_NAME, routeNameDraft.trim())
                                .putExtra(TripTrackingService.EXTRA_ROUTE_MODE, routeModeDraft)
                        )
                        // Saved: the route stays visible on the
                        // map with its flags; hiding it is from
                        // Settings only.
                        savedRouteKeptOnMap = routePoints.size >= 2
                        routeVisible = true
                        appPreferences.edit()
                            .putBoolean("route_visible", true).apply()
                        displayedSavedTrip = null
                        tripSpeedKmh = 0f
                        tripDistanceMeters = 0f
                        tripDistanceTargetMeters = 0f
                        tripSeconds = 0
                        locationMessage = "تم إيقاف التسجيل وحفظ الطريق"
                    }) { Text("حفظ الطريق") }
                },
                dismissButton = {
                    Row {
                        // Hilal: delete the route beside save in this
                        // dialog too, with confirmation before the
                        // unsaved recording is thrown away.
                        TextButton(onClick = { showDiscardRouteDialog = true }) {
                            Text("حذف المسار", color = Color(0xFFC62828))
                        }
                        TextButton(onClick = { showRouteNameDialog = false }) { Text("إلغاء") }
                    }
                }
            )
        }
        if (showDiscardRouteDialog) {
            AlertDialog(
                onDismissRequest = { showDiscardRouteDialog = false },
                title = { Text("حذف المسار؟") },
                text = {
                    Text("سيتوقف التسجيل ويُحذف هذا المسار وخطه من الخريطة دون حفظه في الطرق المحفوظة، ولا يمكن استرجاعه.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        showDiscardRouteDialog = false
                        showRouteNameDialog = false
                        context.startService(
                            Intent(context, TripTrackingService::class.java)
                                .setAction(TripTrackingService.ACTION_DISCARD)
                        )
                        // Clear the drawn line at once; the service
                        // clears the stored points so the poll does
                        // not redraw it, and nothing is saved.
                        routePoints = emptyList()
                        savedRouteKeptOnMap = false
                        displayedSavedTrip = null
                        tripSpeedKmh = 0f
                        tripDistanceMeters = 0f
                        tripDistanceTargetMeters = 0f
                        tripSeconds = 0
                        locationMessage = "تم حذف المسار دون حفظ"
                    }) { Text("حذف المسار", color = Color(0xFFC62828)) }
                },
                dismissButton = {
                    TextButton(onClick = { showDiscardRouteDialog = false }) { Text("إلغاء") }
                }
            )
        }
        if (showDeleteRouteDialog) {
            AlertDialog(
                onDismissRequest = { showDeleteRouteDialog = false; tripPendingDelete = null },
                title = { Text("حذف المسار؟") },
                text = {
                    Text(
                        if ((tripPendingDelete ?: displayedSavedTrip) != null) {
                            "سيُحذف هذا الطريق المحفوظ ويختفي خطه من الخريطة فورًا."
                        } else {
                            "سيختفي خط المسار الحالي من الخريطة فورًا."
                        }
                    )
                },
                confirmButton = {
                    TextButton(onClick = { deleteDisplayedRoute() }) {
                        Text("حذف المسار", color = Color(0xFFC62828))
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showDeleteRouteDialog = false; tripPendingDelete = null
                    }) { Text("إلغاء") }
                }
            )
        }
        tripBeingRenamed?.let { trip ->
            AlertDialog(
                onDismissRequest = { tripBeingRenamed = null },
                title = { Text("إعادة تسمية المسار وتصنيفه") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = tripRenameDraft,
                            onValueChange = { tripRenameDraft = it },
                            singleLine = true,
                            label = { Text("اسم المسار") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("تصنيف المسار:",
                            style = MaterialTheme.typography.bodySmall)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("walking", "driving", "cycling").forEach { modeKey ->
                                val selected = tripRenameModeDraft == modeKey
                                Button(
                                    modifier = Modifier.weight(1f).height(44.dp),
                                    shape = RoundedCornerShape(22.dp),
                                    // Hilal: default button padding clipped
                                    // the final ة, showing السيار/الدراج
                                    // instead of السيارة/الدراجة.
                                    contentPadding = PaddingValues(
                                        horizontal = 2.dp, vertical = 0.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected)
                                            Color(0xFF1565C0) else Color(0xFFE3F2FD),
                                        contentColor = if (selected)
                                            Color.White else Color(0xFF0D47A1)),
                                    onClick = { tripRenameModeDraft = modeKey }
                                ) {
                                    Text(savedRouteModeLabel(modeKey),
                                        maxLines = 1, softWrap = false,
                                        fontSize = 15.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        renameSavedTrip(trip, tripRenameDraft, tripRenameModeDraft)
                        tripBeingRenamed = null
                    }) { Text("حفظ") }
                },
                dismissButton = {
                    TextButton(onClick = { tripBeingRenamed = null }) {
                        Text("إلغاء")
                    }
                }
            )
        }
        selectedTrip?.let { trip ->
            AlertDialog(
                onDismissRequest = { selectedTrip = null },
                title = { Text(trip.name.ifBlank { "تفاصيل الرحلة المحفوظة" }) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        String.format(
                            Locale.US,
                            "%s\nالتصنيف: %s\nالمسافة: %s\nالمدة: %02d:%02d:%02d\nمتوسط السرعة: %.1f كم/س",
                            trip.savedAt,
                            savedRouteModeLabel(trip.travelMode),
                            tripDistanceText(trip.distanceMeters),
                            trip.durationSeconds / 3600,
                            (trip.durationSeconds % 3600) / 60,
                            trip.durationSeconds % 60,
                            trip.averageSpeedKmh
                        )
                    )
                                        Button(modifier = Modifier.fillMaxWidth(),
                            onClick = { startReturnGuidance(trip) }) {
                            Icon(Icons.Default.Navigation, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("الرجوع بالمسار مع الإرشاد الصوتي", maxLines = 1)
                        }
                        Text("يرشدك صوتيًا دون إنترنت على خط المسار نفسه حتى بدايته.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                tripBeingRenamed = trip
                                tripRenameDraft = trip.name
                                tripRenameModeDraft = trip.travelMode
                            }) {
                            Text("إعادة تسمية المسار وتصنيفه", maxLines = 1)
                        }
                    }
                },
                confirmButton = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = {
                                // Older saved routes carry no points of
                                // their own; the live copy still holds
                                // the line, so fall back to it.
                                val points = trip.routePoints.ifEmpty { routePoints }
                                if (!tripRecording && points.isNotEmpty()) {
                                    routePoints = points
                                    displayedSavedTrip = trip
                                    routeVisible = true
                                    appPreferences.edit().putBoolean("route_visible", true).apply()
                                    selectedTrip = null
                                    if (points.size >= 2) {
                                        val bounds = org.maplibre.android.geometry.LatLngBounds.Builder()
                                            .includes(points).build()
                                        mapInstance?.moveCamera(
                                            org.maplibre.android.camera.CameraUpdateFactory
                                                .newLatLngBounds(bounds, 80)
                                        )
                                    } else {
                                        mapInstance?.moveCamera(
                                            org.maplibre.android.camera.CameraUpdateFactory
                                                .newLatLngZoom(points.first(), 15.0)
                                        )
                                    }
                                    locationMessage = "يظهر الطريق المحفوظ على الخريطة"
                                } else if (tripRecording) {
                                    locationMessage = "أوقف التسجيل أولًا لعرض طريق محفوظ"
                                } else {
                                    selectedTrip = null
                                    locationMessage = "هذا الطريق المحفوظ بلا نقاط مسار"
                                }
                            }
                        ) {
                            Text("فتح المسار")
                        }
                        TextButton(onClick = { selectedTrip = null }) { Text("إغلاق") }
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        tripPendingDelete = trip
                        selectedTrip = null
                        showDeleteRouteDialog = true
                    }) { Text("حذف المسار", color = Color(0xFFC62828)) }
                }
            )
        }

        if (showSavedTrips) {
            AlertDialog(
                onDismissRequest = { showSavedTrips = false },
                title = { Text("الطرق المحفوظة (${tripHistory.size})") },
                text = {
                    if (tripHistory.isEmpty()) {
                        Text("لا توجد طرق محفوظة بعد")
                    } else {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            tripHistory.forEachIndexed { index, item ->
                                ListItem(
                                    modifier = Modifier.clickable { openSavedTrip(item) },
                                    headlineContent = {
                                        Text(item.name.ifBlank { "رحلة ${index + 1}" } + " • ${item.savedAt}")
                                    },
                                    supportingContent = {
                                        Text(String.format(
                                            Locale.US, "%s • %s • %02d:%02d:%02d • متوسط %.1f كم/س",
                                            savedRouteModeLabel(item.travelMode),
                                            tripDistanceText(item.distanceMeters),
                                            item.durationSeconds / 3600,
                                            (item.durationSeconds % 3600) / 60,
                                            item.durationSeconds % 60,
                                            item.averageSpeedKmh
                                        ))
                                    },
                                    trailingContent = {
                                        TextButton(onClick = {
                                            tripBeingRenamed = item
                                            tripRenameDraft = item.name
                                            tripRenameModeDraft = item.travelMode
                                        }) { Text("الاسم والتصنيف") }
                                    }
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSavedTrips = false }) { Text("إغلاق") }
                }
            )
        }
        if (showAccuracySettings) {
            // Real measurement while the dialog is open: GPS updates are
            // requested with the selected profile's exact interval/distance,
            // and the accuracy radius below is the device's own reported
            // value for the latest fix, not a decorative number.
            DisposableEffect(recordingAccuracy) {
                val manager = context.getSystemService(LocationManager::class.java)
                val listener = android.location.LocationListener { location ->
                    if (location.hasAccuracy()) {
                        liveAccuracyMeters = location.accuracy
                        liveAccuracyAt = System.currentTimeMillis()
                    }
                }
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    runCatching {
                        manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { last ->
                            if (last.hasAccuracy()) {
                                liveAccuracyMeters = last.accuracy
                                liveAccuracyAt = last.time
                            }
                        }
                        manager.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER,
                            recordingAccuracy.intervalMs,
                            recordingAccuracy.minDistanceMeters,
                            listener
                        )
                    }
                }
                onDispose { runCatching { manager.removeUpdates(listener) } }
            }
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { showAccuracySettings = false },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(24.dp).clickable { },
                    shape = RoundedCornerShape(24.dp), color = Color.White
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("إعدادات التسجيل", style = MaterialTheme.typography.headlineSmall)
                            IconButton(onClick = { showAccuracySettings = false }) {
                                Icon(Icons.Default.Close, contentDescription = "إغلاق")
                            }
                        }
                        Text(
                            "اختر دقة المسار واستخدام البطارية.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF616161)
                        )
                        val accuracyOptions = listOf(
                            Triple(RecordingAccuracy.HIGH, "دقة عالية", "أفضل التفاصيل، المزيد من البطارية"),
                            Triple(RecordingAccuracy.BALANCED, "متوازن", "يوصى به لمعظم الطرق"),
                            Triple(RecordingAccuracy.BATTERY_SAVER, "توفير البطارية", "للرحلات الطويلة")
                        )
                        accuracyOptions.forEach { (profile, title, subtitle) ->
                            val selected = recordingAccuracy == profile
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    recordingAccuracy = profile
                                    appPreferences.edit()
                                        .putString(RecordingAccuracy.KEY, profile.id).apply()
                                    if (tripRecording) {
                                        context.startService(
                                            Intent(context, TripTrackingService::class.java)
                                                .setAction(TripTrackingService.ACTION_UPDATE_PROFILE)
                                        )
                                    }
                                    locationMessage =
                                        "دقة التسجيل: كل ${profile.intervalSeconds} ثوانٍ أو ${profile.minDistanceMeters.toInt()} م"
                                },
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (selected) Color(0xFFF2F7FF) else Color.White
                                ),
                                border = BorderStroke(
                                    if (selected) 2.dp else 1.dp,
                                    if (selected) Color(0xFF1565C0) else Color(0xFFE0E0E0)
                                )
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    RadioButton(selected = selected, onClick = null)
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(title, style = MaterialTheme.typography.titleMedium)
                                            if (profile == RecordingAccuracy.BALANCED) {
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = Color(0xFFE3F0FF)
                                                ) {
                                                    Text(
                                                        "مُستحسن",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color(0xFF1565C0),
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                        Text(
                                            "${profile.intervalSeconds} ثوانٍ • ${profile.minDistanceMeters.toInt()} م",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color(0xFF424242)
                                        )
                                        Text(
                                            subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color(0xFF616161)
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(28.dp),
                                        color = when (profile) {
                                            RecordingAccuracy.HIGH -> Color(0xFFE3F0FF)
                                            RecordingAccuracy.BALANCED -> Color(0xFFE6F4EA)
                                            RecordingAccuracy.BATTERY_SAVER -> Color(0xFFFFF3E0)
                                        }
                                    ) {
                                        Icon(
                                            when (profile) {
                                                RecordingAccuracy.HIGH -> Icons.Default.MyLocation
                                                RecordingAccuracy.BALANCED -> Icons.Default.Balance
                                                RecordingAccuracy.BATTERY_SAVER -> Icons.Default.BatteryChargingFull
                                            },
                                            contentDescription = null,
                                            tint = when (profile) {
                                                RecordingAccuracy.HIGH -> Color(0xFF1565C0)
                                                RecordingAccuracy.BALANCED -> Color(0xFF137333)
                                                RecordingAccuracy.BATTERY_SAVER -> Color(0xFFEF6C00)
                                            },
                                            modifier = Modifier.padding(14.dp).size(28.dp)
                                        )
                                    }
                                }
                            }
                        }
                        Text(
                            if (liveAccuracyMeters >= 0f) String.format(
                                Locale.US,
                                "الدقة المقاسة الآن من الجهاز: ±%.0f م%s",
                                liveAccuracyMeters,
                                if (liveAccuracyMeters <= recordingAccuracy.maxAccuracyMeters)
                                    " — تُقبل في التسجيل" else " — أضعف من حدّ هذا الوضع فلا تُسجَّل"
                            ) else "الدقة المقاسة الآن: بانتظار إشارة GPS…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF137333)
                        )
                    }
                }
            }
        }
        if (showDirectionNameDialog) {
            AlertDialog(
                onDismissRequest = { showDirectionNameDialog = false },
                title = { Text("حفظ الاتجاه") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("اكتب اسمًا لهذا الاتجاه ثم احفظه، وسيظهر في «اتجاهات محفوظة» بالإعدادات ويمكنك تغيير اسمه لاحقًا.")
                        OutlinedTextField(
                            value = directionNameDraft,
                            onValueChange = { directionNameDraft = it },
                            singleLine = true,
                            label = { Text("اسم الاتجاه") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showDirectionNameDialog = false
                        saveCurrentDirection(directionNameDraft)
                    }) { Text("حفظ الاتجاه") }
                },
                dismissButton = {
                    TextButton(onClick = { showDirectionNameDialog = false }) {
                        Text("إلغاء")
                    }
                }
            )
        }
        savedDirectionBeingRenamed?.let { direction ->
            AlertDialog(
                onDismissRequest = { savedDirectionBeingRenamed = null },
                title = { Text("إعادة تسمية الاتجاه") },
                text = {
                    OutlinedTextField(
                        value = savedDirectionNameDraft,
                        onValueChange = { savedDirectionNameDraft = it },
                        singleLine = true,
                        label = { Text("اسم الاتجاه") }
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = savedDirectionNameDraft.trim()
                        if (name.isNotBlank()) {
                            persistSavedDirections(savedDirections.toMutableList().also { list ->
                                val index = list.indexOf(direction)
                                if (index >= 0) list[index] = direction.copy(name = name)
                            })
                        }
                        savedDirectionBeingRenamed = null
                    }) { Text("حفظ") }
                },
                dismissButton = {
                    TextButton(onClick = { savedDirectionBeingRenamed = null }) {
                        Text("إلغاء")
                    }
                }
            )
        }
        savedDirectionPendingDelete?.let { direction ->
            AlertDialog(
                onDismissRequest = { savedDirectionPendingDelete = null },
                title = { Text("حذف الاتجاه المحفوظ؟") },
                text = { Text("سيُحذف اتجاه \"" + direction.name +
                    "\" من «اتجاهات محفوظة». الطرق المسجلة والمناطق الواضحة لا تُمس.") },
                confirmButton = {
                    TextButton(onClick = {
                        persistSavedDirections(
                            removeExactlyOne(savedDirections, direction))
                        savedDirectionPendingDelete = null
                    }) { Text("حذف", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false) }
                },
                dismissButton = {
                    TextButton(onClick = { savedDirectionPendingDelete = null }) {
                        Text("إلغاء")
                    }
                }
            )
        }
        pendingBackupImport?.let { parsed ->
            if (!backupReplaceConfirm) {
                AlertDialog(
                    onDismissRequest = {
                        if (!backupBusy) pendingBackupImport = null
                    },
                    title = { Text("استعادة النسخة الاحتياطية") },
                    text = {
                        Text(
                            "المصدر: $pendingBackupSource\n" +
                                backupSummaryText(parsed.summary) + "\n\n" +
                                "الدمج يضيف النسخة إلى بياناتك الحالية ويحدّث " +
                                "تعديل الاسم نفسه، ويطبّق إعدادات النسخة. " +
                                "الاستبدال يستبدل الأسماء والاتجاهات والمسارات " +
                                "والإعدادات الحالية. في الحالتين لا تُحذف حزم " +
                                "الخرائط ولا بلاطات المناطق الواضحة، وتظهر " +
                                "الأسماء تلقائيًا في الطبقات الأربع."
                        )
                    },
                    confirmButton = {
                        Column {
                            TextButton(
                                enabled = !backupBusy,
                                onClick = {
                                    performBackupRestore(
                                        BackupRestoreMode.MERGE
                                    )
                                }
                            ) { Text("دمج مع بياناتي") }
                            TextButton(
                                enabled = !backupBusy,
                                onClick = { backupReplaceConfirm = true }
                            ) {
                                Text(
                                    "استبدال بياناتي",
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !backupBusy,
                            onClick = { pendingBackupImport = null }
                        ) { Text("إلغاء") }
                    }
                )
            } else {
                AlertDialog(
                    onDismissRequest = {
                        if (!backupBusy) backupReplaceConfirm = false
                    },
                    title = { Text("تأكيد الاستبدال") },
                    text = {
                        Text(
                            "ستُستبدل الأسماء والاتجاهات والمسارات والإعدادات " +
                                "الحالية بما في النسخة. لن تُحذف حزم الخرائط ولا " +
                                "بلاطات المناطق الواضحة المنزّلة. هل أنت متأكد؟"
                        )
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !backupBusy,
                            onClick = {
                                performBackupRestore(
                                    BackupRestoreMode.REPLACE
                                )
                            }
                        ) {
                            Text(
                                "نعم، استبدل",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !backupBusy,
                            onClick = { backupReplaceConfirm = false }
                        ) { Text("رجوع") }
                    }
                )
            }
        }
        if (showSettings) {
            key(settingsResumeTick) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding()
                            .verticalScroll(settingsScrollState)
                            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 56.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("إعدادات التطبيق", style = MaterialTheme.typography.headlineSmall)
                            TextButton(onClick = { showSettings = false }) { Text("تم") }
                        }
                        Text("الأماكن والمسار", style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(
                            enabled = !placeImportRunning,
                            onClick = { placeDatasetPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "text/*", "text/tab-separated-values", "application/octet-stream")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (placeImportRunning) "جارٍ الاستيراد..." else "استيراد بيانات الأماكن") }
                        if (placeImportStatus.isNotBlank()) {
                            Text(placeImportStatus, style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(
                            onClick = { savedPlaceFilter = ""; showAllSavedNames = false; showSettings = false; showSavedPlaces = true },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("إدارة أسماء الخريطة (${savedPlaces.size + nameOverrides.size})") }
                        Divider()
                        Text("النسخ الاحتياطي والاستعادة",
                            style = MaterialTheme.typography.titleMedium)
                        Text(
                            "اختياري تمامًا، والتطبيق يعمل دون إنترنت ودون حساب. " +
                                "النسخة تشمل أسماءك المكتوبة والمعدّلة والمخفية، " +
                                "والاتجاهات والمسارات المحفوظة، وأسماء المناطق " +
                                "الواضحة وحدودها وإعدادات التطبيق. لا تشمل حزم " +
                                "الخرائط ولا بلاطات المناطق الواضحة؛ تُنزّل من جديد " +
                                "على هاتف جديد. بعد الاستعادة تظهر الأسماء تلقائيًا " +
                                "في الطبقات الأربع، وبعد تنزيل الحزم أيضًا دون تفعيل إضافي.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedButton(
                            enabled = !backupBusy,
                            onClick = {
                                backupExportLauncher.launch(backupFileName())
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("تصدير ملف نسخة احتياطية دون حساب") }
                        OutlinedButton(
                            enabled = !backupBusy,
                            onClick = { shareBackupFile() },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("مشاركة ملف النسخة الاحتياطية") }
                        OutlinedButton(
                            enabled = !backupBusy,
                            onClick = {
                                backupImportLauncher.launch(
                                    arrayOf(
                                        "application/json",
                                        "text/plain",
                                        "application/octet-stream"
                                    )
                                )
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("استيراد واستعادة من ملف") }
                        OutlinedButton(
                            enabled = !backupBusy,
                            onClick = { startGoogleDriveBackup("backup") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("حفظ نسخة في Google Drive") }
                        OutlinedButton(
                            enabled = !backupBusy,
                            onClick = { startGoogleDriveBackup("restore") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("استعادة نسخة من Google Drive") }
                        Text(
                            lastBackupText("آخر نسخة ملف", lastFileBackupAt) +
                                "\n" + lastBackupText(
                                    "آخر نسخة في Google Drive", lastDriveBackupAt
                                ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            "Google Drive اختياري ويستخدم مجلد التطبيق الخاص فقط " +
                                "(drive.appdata)، ولا يرى التطبيق ملفاتك الأخرى. " +
                                "يُحفظ البريد المتصل على هذا الهاتف للعرض فقط، " +
                                "ولا يدخل ملف النسخة الاحتياطية.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (googleDriveConnectedEmail.isNotBlank()) {
                            SelectionContainer {
                                Text(
                                    "الحساب المتصل: $googleDriveConnectedEmail",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            TextButton(
                                enabled = !backupBusy,
                                onClick = {
                                    googleDriveConnectedEmail = ""
                                    googleDriveAccountConnectedNoEmail = false
                                    appPreferences.edit()
                                        .remove("google_drive_connected_email")
                                        .apply()
                                    backupStatus =
                                        "أُخفي البريد من العرض على هذا الهاتف. " +
                                            "الحفظ أو الاستعادة التالية تُظهر " +
                                            "الحساب المستخدم حينها."
                                }
                            ) { Text("إخفاء البريد المتصل") }
                        } else if (googleDriveAccountConnectedNoEmail) {
                            Text(
                                "حساب Google متصل، ولم يُظهر Google البريد.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (backupStatus.isNotBlank()) {
                            Text(backupStatus,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Divider()
                        Text("اتجاهات محفوظة (${savedDirections.size})",
                            style = MaterialTheme.typography.titleMedium)
                        val savedDirectionsSummary = if (savedDirections.isEmpty())
                            "اتجاهات حفظتها بنفسك لتبدأها من جديد، منفصلة عن الطرق المسجلة والمناطق الواضحة."
                        else "لديك " + savedDirections.size +
                            " اتجاه محفوظ، منفصلة عن الطرق المسجلة والمناطق الواضحة."
                        Text(savedDirectionsSummary,
                            style = MaterialTheme.typography.bodySmall)
                        if (savedDirections.isEmpty()) {
                            Text("لا توجد اتجاهات محفوظة بعد. ابدأ اتجاهًا إلى مكان ثم اضغط «حفظ هذا الاتجاه».",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        savedDirections.forEach { direction ->
                            Card {
                                Column(
                                    Modifier.fillMaxWidth().padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(direction.name,
                                        style = MaterialTheme.typography.titleSmall)
                                    val detail = listOf(
                                        "نمط السفر: " + RouteTravelMode
                                            .fromKey(direction.travelMode).arabicLabel,
                                        direction.routeKind,
                                        if (direction.distanceMeters > 0f)
                                            goToDistanceText(direction.distanceMeters.toDouble())
                                        else "",
                                        if (direction.estimatedSeconds > 0L)
                                            "الوقت التقديري " +
                                                goToDurationText(direction.estimatedSeconds)
                                        else ""
                                    ).filter { it.isNotBlank() }.joinToString(" • ")
                                    if (detail.isNotBlank()) {
                                        Text(detail, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = {
                                            val point = LatLng(
                                                direction.latitude, direction.longitude)
                                            showSettings = false
                                            mapView.getMapAsync { map ->
                                                map.animateCamera(
                                                    org.maplibre.android.camera
                                                        .CameraUpdateFactory
                                                        .newLatLngZoom(point, 15.0))
                                                showSearchMarker(map, point, direction.name)
                                            }
                                        }) { Text("فتح") }
                                        TextButton(onClick = {
                                            startGoTo(direction.name, LatLng(
                                                direction.latitude, direction.longitude),
                                                direction.travelMode)
                                        }) { Text("بدء الاتجاه") }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(onClick = {
                                            savedDirectionBeingRenamed = direction
                                            savedDirectionNameDraft = direction.name
                                        }) { Text("إعادة تسمية") }
                                        TextButton(onClick = {
                                            savedDirectionPendingDelete = direction
                                        }) {
                                            Text("حذف",
                                                color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedButton(
                            enabled = routePoints.size >= 2,
                            onClick = {
                                routeVisible = !routeVisible
                                appPreferences.edit().putBoolean("route_visible", routeVisible).apply()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (routeVisible) "إخفاء المسار من الخريطة" else "إظهار المسار على الخريطة") }
                        OutlinedButton(
                            enabled = routePoints.size >= 2 && !tripRecording,
                            onClick = {
                                tripPendingDelete = displayedSavedTrip
                                showDeleteRouteDialog = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = Color(0xFFC62828)
                            )
                        ) { Text("حذف المسار") }
                        Divider()
                        Text("الإرشاد الصوتي", style = MaterialTheme.typography.titleMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (voiceAvailable) "الصوت العربي متاح" else "الصوت العربي غير جاهز على الجهاز")
                            Switch(
                                checked = voiceEnabled,
                                onCheckedChange = {
                                    voiceEnabled = it
                                    appPreferences.edit().putBoolean("voice_enabled", it).apply()
                                    if (it) navigationVoice("تم تفعيل الإرشاد الصوتي")
                                }
                            )
                        }
                        Divider()
                        Text("نمط التنقّل", style = MaterialTheme.typography.titleMedium)
                        Text("يغيّر الطرق المسموحة والمسافة والوقت التقديري والإرشاد الصوتي للاتجاه الحالي.",
                            style = MaterialTheme.typography.bodySmall)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            RouteTravelMode.entries.forEach { mode ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        changeGoToTravelMode(mode)
                                    },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = travelMode == mode.key,
                                        onClick = { changeGoToTravelMode(mode) }
                                    )
                                    Column {
                                        Text(mode.arabicLabel)
                                        Text(mode.speedAssumptionArabic,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Divider()
                        Text("مظهر الخريطة", style = MaterialTheme.typography.titleMedium)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("day" to "نهاري", "night" to "ليلي", "auto" to "تلقائي حسب الشروق والغروب").forEach { (appearance, label) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        mapAppearance = appearance
                                        appPreferences.edit().putString("map_appearance", appearance).apply()
                                    },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = mapAppearance == appearance,
                                        onClick = {
                                            mapAppearance = appearance
                                            appPreferences.edit().putString("map_appearance", appearance).apply()
                                        }
                                    )
                                    Text(label)
                                }
                            }
                        }
                        Divider()
                        Text("وحدة المسافة", style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = distanceUnit == "km", onClick = {
                                distanceUnit = "km"
                                appPreferences.edit().putString("distance_unit", "km").apply()
                            })
                            Text("كيلومتر")
                            Spacer(Modifier.width(16.dp))
                            RadioButton(selected = distanceUnit == "mi", onClick = {
                                distanceUnit = "mi"
                                appPreferences.edit().putString("distance_unit", "mi").apply()
                            })
                            Text("ميل")
                        }
                        Text("وحدة السرعة", style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = speedUnit == "kmh", onClick = {
                                speedUnit = "kmh"
                                appPreferences.edit().putString("speed_unit", "kmh").apply()
                            })
                            Text("كم/س")
                            Spacer(Modifier.width(16.dp))
                            RadioButton(selected = speedUnit == "mph", onClick = {
                                speedUnit = "mph"
                                appPreferences.edit().putString("speed_unit", "mph").apply()
                            })
                            Text("ميل/س")
                        }
                        Divider()
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("المسارات المحفوظة", style = MaterialTheme.typography.titleMedium)
                                if (tripHistory.isEmpty()) {
                                    Text("لا توجد رحلات محفوظة بعد", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    tripHistory.forEachIndexed { index, item ->
                                        ListItem(
                                            modifier = Modifier.clickable { openSavedTrip(item) },
                                            headlineContent = { Text(item.name.ifBlank { "رحلة ${index + 1}" } + " • ${item.savedAt}") },
                                            supportingContent = {
                                                Text(String.format(
                                                    Locale.US, "%s • %s • %02d:%02d:%02d • متوسط %.1f كم/س",
                                            savedRouteModeLabel(item.travelMode),
                                                    tripDistanceText(item.distanceMeters),
                                                    item.durationSeconds / 3600,
                                                    (item.durationSeconds % 3600) / 60,
                                                    item.durationSeconds % 60,
                                                    item.averageSpeedKmh
                                                ))
                                            },
                                            trailingContent = {
                                                Row {
                                                    TextButton(onClick = {
                                                        tripBeingRenamed = item
                                                        tripRenameDraft = item.name
                                            tripRenameModeDraft = item.travelMode
                                                    }) { Text("الاسم والتصنيف") }
                                                    TextButton(onClick = {
                                                        tripPendingDelete = item
                                                        showSettings = false
                                                        showDeleteRouteDialog = true
                                                    }) {
                                                        Text("حذف", color = Color(0xFFC62828))
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        Divider()
                        Text("تنزيل الخرائط والحزم", style = MaterialTheme.typography.titleMedium)
                        LaunchedEffect(showSettings) {
                            if (showSettings) {
                                refreshOfflineRegions()
                                clearAreas = withContext(Dispatchers.IO) {
                                    clearAreaManager.list()
                                }
                                if (clearAreas.isNotEmpty() && !clearAreaRunning) {
                                    clearAreaStatus =
                                        "عدد المناطق الواضحة المحفوظة: ${clearAreas.size}"
                                }
                                installedMapPackages = withContext(Dispatchers.IO) {
                                    offlineMapPackageManager.listInstalled()
                                }
                                installedMapPackagesLoaded = true
                            }
                        }
                Text(
                    "حالة تنزيل البيانات",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
                val installedOmanLayers = installedMapPackages
                    .filter { it.region == "OM" && it.layerType in setOf("road", "satellite", "hybrid", "terrain") }
                    .map { it.layerType }.toSet().size
                Text(
                    "الطبقات المحلية المثبتة فعلياً: $installedOmanLayers من 4",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (installedOmanLayers == 4) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    "صورة القمر والهجين بدقة ١٠ أمتار؛ التكبير بعد حدّها يكبّر الصورة ولا يضيف تفاصيل جديدة.",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                Divider(Modifier.padding(vertical = 8.dp))
                Text("مناطق واضحة", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp))
                Text(
                    "حدّد مربعًا حتى 500 كم ونزّله بصور واضحة حتى تكبير 18 في وسط المربع (نحو 10 كم، وتكبير 17 في نحو 20 كم للمربعات حتى 120 كم) وتفاصيل أقل عند الأطراف لكن التكبير يصل إلى 18 في كل مكان والمربع كله مغطى؛ يظهر عدد البلاطات والحجم التقديري قبل التنزيل، وتُحفظ المنطقة على هاتفك دون إنترنت.",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        modifier = Modifier.weight(1f),
                        enabled = mapInstance != null && !clearAreaRunning,
                        onClick = {
                            // No selection box until the complete Oman pack is
                            // installed; show the notice for 3 seconds instead.
                            if (installedOmanLayers < 4) {
                                completePackNoticeTick++
                            } else {
                                showSettings = false
                                selectionConfirmLarge = false
                                selectionInitialFitDone = false
                                selectionAnchorPanelHeightPx = 0
                                showAreaSelection = true
                                selectionPanelExpanded = true
                            }
                        }
                    ) { Text("تحديد مربع على الخريطة وتنزيله") }
                    // Beside it, only while a download is running: go to
                    // the map with the same square, panel and download
                    // progress. Closing the selection never cancels the
                    // download, and reopening it here does not interrupt
                    // it either. Hidden when idle, completed or failed.
                    if (clearAreaRunning) OutlinedButton(
                        modifier = Modifier.weight(1f),
                        enabled = mapInstance != null,
                        onClick = {
                            if (installedOmanLayers < 4 && !clearAreaRunning) {
                                completePackNoticeTick++
                            } else {
                                // The selection fit frames the whole
                                // pinned square above the panel once;
                                // afterwards the map moves freely.
                                selectionInitialFitDone = false
                                selectionAnchorPanelHeightPx = 0
                                showSettings = false
                                showAreaSelection = true
                                selectionPanelExpanded = true
                            }
                        }
                    ) { Text("الذهاب إلى الخريطة") }
                }
                if (showCompletePackNotice) {
                    Card(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 4.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            "نزّل الحزمة كاملة أولًا",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(clearAreaStatus, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(
                        progress = { clearAreaProgress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "مصدر الصور الواضحة: " + ClearAreaImageryManager.ATTRIBUTION,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                // Optional whole-Oman backup: square stays default,
                // never forced (Hilal 2027-01-01).
                run {
                    val wholeArea = clearAreas.firstOrNull {
                        clearAreaManager.isWholeOman(it)
                    }
                    val wholeTiles = clearAreaManager.plannedWholeOmanTileCount()
                    val wholeEstimate = clearAreaManager.estimatedWholeOmanBytes()
                    Card(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "عُمان كاملة واضحة (احتياط اختياري)",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "صور واضحة حتى تكبير 15 لعُمان كاملة في القمر والهجين دون إنترنت. " +
                                    "$wholeTiles بلاطة • حجم تقديري " +
                                    String.format(
                                        java.util.Locale.US, "%.1f–%.1f GB",
                                        wholeEstimate.first / 1_000_000_000.0,
                                        wholeEstimate.last / 1_000_000_000.0
                                    ) +
                                    " (تقدير فقط؛ الحجم الفعلي يُقاس أثناء التنزيل). " +
                                    "المربع المحدد يبقى الأصل، وهذا لا يُنزَّل إلا بضغطك وتأكيدك.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (wholeArea?.complete == true) {
                                Text(
                                    "مكتملة دون إنترنت • ${wholeArea.tileCount} بلاطة • " +
                                        "${wholeArea.bytes / (1024 * 1024)} MB",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            } else if (wholeArea != null && wholeArea.tileCount > 0) {
                                Text(
                                    "جزئية محفوظة • ${wholeArea.tileCount} من $wholeTiles بلاطة؛ الاستئناف للناقص فقط.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            if (clearAreaRunning) {
                                OutlinedButton(onClick = {
                                    ClearAreaDownloadService.cancel(context)
                                    clearAreaStatus = "جارٍ إلغاء التنزيل؛ الجزء المنزّل محفوظ للاستئناف"
                                }) { Text("إلغاء التنزيل") }
                            } else if (wholeArea?.complete == true) {
                                // Downloaded: state shown above, no
                                // download button again.
                            } else if (!wholeOmanConfirm) {
                                Button(onClick = { wholeOmanConfirm = true }) {
                                    Text(
                                        if (wholeArea != null && wholeArea.tileCount > 0)
                                            "استئناف تنزيل عُمان كاملة"
                                        else "تنزيل عُمان كاملة احتياطًا"
                                    )
                                }
                            } else {
                                Text(
                                    "تأكيد: التنزيل كبير جدًا وقد يستهلك مساحة ورصيدًا كبيرين. " +
                                        "يمكن إلغاؤه في أي وقت ويُستأنف الناقص فقط.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = {
                                        wholeOmanConfirm = false
                                        clearAreaRunning = true
                                        clearAreaProgress = 0f
                                        clearAreaStatus =
                                            "جارٍ تنزيل عُمان كاملة واضحة (احتياط)..."
                                        val b = ClearAreaImageryManager.WHOLE_OMAN_BOUNDS
                                        ClearAreaDownloadService.start(
                                            context,
                                            west = b[0], south = b[1],
                                            east = b[2], north = b[3]
                                        )
                                    }) { Text("أؤكد تنزيل عُمان كاملة") }
                                    OutlinedButton(onClick = {
                                        wholeOmanConfirm = false
                                    }) { Text("تراجع") }
                                }
                            }
                        }
                    }
                }
                clearAreas.forEach { area ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                area.displayName,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                (if (clearAreaManager.isWholeOman(area))
                                    "عُمان كاملة واضحة (احتياط) • "
                                else "منطقة واضحة • مربع " +
                                    "${(if (area.widthKm > 0) area.widthKm else area.radiusKm * 2).toInt()} كم • ") +
                                    if (area.complete)
                                        "مكتملة دون إنترنت • ${area.tileCount} بلاطة • " +
                                            "${area.bytes / (1024 * 1024)} MB • حتى تكبير ${area.maxZoom}"
                                    else "غير مكتملة • ${area.tileCount} من ${area.plannedTiles} بلاطة موجودة فعليًا",
                                style = MaterialTheme.typography.bodySmall
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalArrangement = Arrangement.Center
                            ) {
                                // Upgrade a complete older-plan area:
                                // existing tiles stay, only the
                                // missing wider/deeper tiles fetch.
                                // Show the missing-tile count and a
                                // labelled size estimate first.
                                if (clearAreaManager.needsClarityUpgrade(area) &&
                                    !clearAreaRunning
                                ) {
                                    val plannedUpgradeTiles =
                                        clearAreaManager.plannedTileCountBounds(
                                            area.west, area.south, area.east, area.north
                                        )
                                    val missingUpgradeTiles =
                                        (plannedUpgradeTiles - area.tileCount)
                                            .coerceAtLeast(0L)
                                    val upgradeEstimate =
                                        clearAreaManager.estimatedPackageBytes(
                                            missingUpgradeTiles.toInt()
                                        )
                                    Text(
                                        "ترقية أوسع متاحة: نحو $missingUpgradeTiles بلاطة ناقصة • " +
                                            "حجم تقديري " + String.format(
                                                java.util.Locale.US, "%.1f–%.1f MB",
                                                upgradeEstimate.first / (1024.0 * 1024.0),
                                                upgradeEstimate.last / (1024.0 * 1024.0)
                                            ) + " (تقدير فقط؛ يُنزَّل الناقص فقط)",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    TextButton(onClick = {
                                        clearAreaRunning = true
                                        clearAreaProgress = 0f
                                        clearAreaStatus =
                                            "جارٍ توسيع الوضوح إلى تكبير 18؛ " +
                                                "تُستأنف البلاطات الموجودة ويُنزَّل الناقص فقط..."
                                        ClearAreaDownloadService.start(
                                            context,
                                            west = area.west, south = area.south,
                                            east = area.east, north = area.north
                                        )
                                    }) { Text("توسيع الوضوح إلى 18", maxLines = 1, softWrap = false) }
                                }
                                if (area.complete) {
                                    // Navigation only: the area already
                                    // works without enabling; the tick
                                    // rebuilds the style fresh so its
                                    // clarity is present on arrival.
                                    TextButton(onClick = {
                                        clearAreaStyleTick++
                                        val currentPack = installedMapPackages.firstOrNull {
                                            it.packageId == activeOfflineMapPackageId
                                        }
                                        val satellitePack =
                                            if (currentPack?.layerType in
                                                setOf("satellite", "hybrid")
                                            ) currentPack
                                            else installedMapPackages.firstOrNull {
                                                it.layerType == "satellite" && it.region == "OM"
                                            } ?: installedMapPackages.firstOrNull {
                                                it.layerType == "hybrid" && it.region == "OM"
                                            }
                                        if (satellitePack != null) {
                                            activeOfflineMapPackageId = satellitePack.packageId
                                            activeOfflineLayerType = satellitePack.layerType
                                            if (!mapStyleEverReady) mapStyleReady = false
                                            mapStartupTimedOut = false
                                            appPreferences.edit()
                                                .putString(
                                                    "active_offline_map_package",
                                                    satellitePack.packageId
                                                )
                                                .putString(
                                                    "active_offline_map_layer_type",
                                                    satellitePack.layerType
                                                )
                                                .remove("backup_pending_layer_type")
                                                .apply()
                                        }
                                        mapInstance?.animateCamera(
                                            org.maplibre.android.camera.CameraUpdateFactory
                                                .newLatLngZoom(
                                                    LatLng(area.centerLat, area.centerLon), 15.0
                                                )
                                        )
                                        showSettings = false
                                    }) { Text("عرض المنطقة", maxLines = 1, softWrap = false) }
                                }
                                if (!area.complete && !clearAreaRunning &&
                                    area.east > area.west && area.north > area.south
                                ) {
                                    TextButton(onClick = {
                                        clearAreaRunning = true
                                        clearAreaProgress = 0f
                                        clearAreaStatus =
                                            "جارٍ استئناف المنطقة؛ يُنزَّل الناقص فقط..."
                                        ClearAreaDownloadService.start(
                                            context,
                                            west = area.west, south = area.south,
                                            east = area.east, north = area.north
                                        )
                                    }) { Text("استئناف تنزيل الناقص", maxLines = 1, softWrap = false) }
                                }
                                TextButton(onClick = {
                                    clearAreaRenameDraft = area.displayName
                                    clearAreaPendingRename = area
                                }) { Text("تسمية المنطقة", maxLines = 1, softWrap = false) }
                                // No delete for the area downloading
                                // right now: its folder is being written.
                                // Other areas ask for confirmation first.
                                val isDownloadingArea = clearAreaRunning &&
                                    area.id == ClearAreaImageryManager.downloadAreaId
                                if (!isDownloadingArea) {
                                    TextButton(onClick = {
                                        clearAreaPendingDelete = area
                                    }) {
                                        Text("حذف", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
                Divider(Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("المناطق المحفوظة", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { refreshOfflineRegions() }) { Text("تحديث") }
                }
                Text(
                    offlineRegionsMessage,
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                if (savedOfflineRegions.isNotEmpty()) {
                    savedOfflineRegions.forEach { region ->
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(region.name.ifBlank { "منطقة بلا اسم" }, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "نوع الحزمة: " + when (region.layerType) {
                                        "road" -> "الطرق"
                                        "satellite" -> "القمر الصناعي"
                                        "hybrid" -> "هجين"
                                        "terrain" -> "التضاريس"
                                        else -> "غير معروف"
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    if (region.isComplete) "مكتملة ومتاحة للاستخدام دون اتصال • ${region.completedBytes / (1024 * 1024)} MB" else
                                        "غير مكتملة: ${region.completedResources} من ${region.requiredResources} مورد • ${region.completedBytes / (1024 * 1024)} MB",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = { regionPendingDelete = region }) {
                                        Text("حذف المنطقة نهائياً", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
                Divider(Modifier.padding(vertical = 8.dp))
                Text("حزم الخرائط المحلية", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp))
                Text(
                    "المعالم والتسميات مدمجة مع تنزيل عُمان كاملة.",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                // After the complete pack is installed, layer data
                // details hide so they take no space in settings; only
                // a compact status and short source attribution stay.
                // No map data is deleted.
                if (installedOmanLayers == 4) {
                    Text(
                        "عُمان كاملة مثبتة • الطبقات الأربع دون إنترنت • " +
                            installedMapPackages.joinToString("، ") {
                                it.layerType + " " + it.version
                            },
                        modifier = Modifier.padding(
                            horizontal = 24.dp, vertical = 4.dp
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val shortAttribution = installedMapPackages
                        .flatMap { it.attribution }.distinct().joinToString("؛ ")
                    if (shortAttribution.isNotBlank()) Text(
                        "المصادر: $shortAttribution",
                        modifier = Modifier.padding(horizontal = 24.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (installedOmanLayers < 4) Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(mapCatalogStatus, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { catalogRefreshToken++ }) { Text("تحديث الفهرس") }
                }
                val countryBundle = publishedMapCatalog?.countryBundle
                // Any pack download in flight blocks conflicting starts:
                // individual layers must not duplicate the complete pack
                // and waste the user's balance.
                val packDownloadActive = offlineDownloadWorkInfos.any { workInfo ->
                    workInfo.state == WorkInfo.State.ENQUEUED ||
                        workInfo.state == WorkInfo.State.RUNNING ||
                        workInfo.state == WorkInfo.State.BLOCKED
                }
                // Complete-pack counter directly above its download button.
                val visibleDownloadWorkInfos = offlineDownloadWorkInfos
                    .filter { workInfo ->
                        workInfo.tags.any { it.startsWith(OfflineAssetDownloadWorker.TAG_LAYER_PREFIX) } ||
                            workInfo.state == WorkInfo.State.ENQUEUED ||
                            workInfo.state == WorkInfo.State.RUNNING ||
                            workInfo.state == WorkInfo.State.BLOCKED
                    }
                    .groupBy { workInfo ->
                        workInfo.tags.firstOrNull { it.startsWith(OfflineAssetDownloadWorker.TAG_LAYER_PREFIX) }
                            ?: "other-" + workInfo.id
                    }
                    .values
                    .mapNotNull { group ->
                        group.maxByOrNull { workInfo ->
                            workInfo.tags.firstNotNullOfOrNull { tag ->
                                tag.removePrefix(OfflineAssetDownloadWorker.TAG_REQUESTED_AT_PREFIX)
                                    .takeIf { tag.startsWith(OfflineAssetDownloadWorker.TAG_REQUESTED_AT_PREFIX) }
                                    ?.toLongOrNull()
                            } ?: maxOf(
                                workInfo.outputData.getLong(OfflineAssetDownloadWorker.KEY_RESULT_STARTED_AT, 0L),
                                workInfo.progress.getLong(OfflineAssetDownloadWorker.KEY_PROGRESS_STARTED_AT, 0L)
                            )
                        }
                    }
                if (visibleDownloadWorkInfos.isNotEmpty()) {
                    visibleDownloadWorkInfos.forEach { workInfo ->
                        val downloaded = workInfo.progress.getLong(OfflineAssetDownloadWorker.KEY_PROGRESS_BYTES, 0L)
                        val total = workInfo.progress.getLong(OfflineAssetDownloadWorker.KEY_PROGRESS_TOTAL_BYTES, -1L)
                        val layerType = workInfo.tags.firstOrNull { it.startsWith(OfflineAssetDownloadWorker.TAG_LAYER_PREFIX) }
                            ?.removePrefix(OfflineAssetDownloadWorker.TAG_LAYER_PREFIX)
                        val layerName = when (layerType) {
                            "road" -> "الطرق"
                            "satellite" -> "صور الأقمار الصناعية"
                            "hybrid" -> "الخريطة الهجينة"
                            "terrain" -> "التضاريس"
                            "country" -> "عُمان كاملة"
                            else -> "بيانات الخرائط"
                        }
                        val stage = workInfo.progress.getString(OfflineAssetDownloadWorker.KEY_PROGRESS_STAGE)
                        val status = when (workInfo.state) {
                            WorkInfo.State.ENQUEUED -> "في قائمة الانتظار • $layerName"
                            WorkInfo.State.RUNNING -> if (stage == OfflineAssetDownloadWorker.STAGE_INSTALLING)
                                "جارٍ التثبيت • $layerName" else "جارٍ التنزيل • $layerName"
                            WorkInfo.State.SUCCEEDED -> "اكتمل التنزيل والتثبيت • $layerName"
                            WorkInfo.State.FAILED -> "فشل التنزيل أو التثبيت • $layerName"
                            WorkInfo.State.BLOCKED -> "بانتظار مهمة أخرى • $layerName"
                            WorkInfo.State.CANCELLED -> "أُلغي التنزيل • $layerName"
                        }
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(status, style = MaterialTheme.typography.bodyMedium)
                            if (workInfo.state == WorkInfo.State.RUNNING &&
                                stage == OfflineAssetDownloadWorker.STAGE_INSTALLING) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text("اكتمل التنزيل؛ يجري تجهيز الحزمة على هاتفك",
                                    style = MaterialTheme.typography.bodySmall)
                            } else if (workInfo.state == WorkInfo.State.RUNNING && total > 0L) {
                                val fraction = (downloaded.toFloat() / total).coerceIn(0f, 1f)
                                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                                val speedBps = workInfo.progress.getLong(
                                    OfflineAssetDownloadWorker.KEY_PROGRESS_SPEED_BPS, 0L)
                                // Honest speed: integer MB/s division
                                // showed 0 for any rate under 1 MB/s.
                                val speedText = when {
                                    speedBps >= 1024L * 1024L ->
                                        " • السرعة ${String.format(Locale.US, "%.1f", speedBps / 1048576.0)} MB/s"
                                    speedBps > 0L ->
                                        " • السرعة ${speedBps / 1024L} KB/s"
                                    else -> " • السرعة 0 KB/s"
                                }
                                Text("${(fraction * 100).toInt()}% • ${downloaded / (1024 * 1024)} / ${total / (1024 * 1024)} MB$speedText",
                                    style = MaterialTheme.typography.bodySmall)
                            } else if (workInfo.state == WorkInfo.State.RUNNING) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                if (downloaded > 0L) Text("تم تنزيل ${downloaded / (1024 * 1024)} MB",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (workInfo.state == WorkInfo.State.FAILED) {
                                workInfo.outputData.getString(OfflineAssetDownloadWorker.KEY_RESULT_ERROR)
                                    ?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                            // Explicit cancel for the complete pack and
                            // for individual layers. Partial segments
                            // stay on the phone and resume next start.
                            // Not offered while installing, so a verified
                            // package is never interrupted mid-activation.
                            val cancellable = workInfo.state == WorkInfo.State.ENQUEUED ||
                                workInfo.state == WorkInfo.State.BLOCKED ||
                                (workInfo.state == WorkInfo.State.RUNNING &&
                                    stage != OfflineAssetDownloadWorker.STAGE_INSTALLING)
                            if (cancellable) {
                                OutlinedButton(onClick = {
                                    WorkManager.getInstance(context)
                                        .cancelWorkById(workInfo.id)
                                    mapPackageStatus =
                                        "أُلغي تنزيل $layerName؛ الجزء المنزّل محفوظ ويُستأنف عند التنزيل من جديد"
                                }) { Text("إلغاء التنزيل") }
                            }
                        }
                    }
                }
                if (installedOmanLayers < 4) OutlinedButton(
                    onClick = {
                        val bundle = countryBundle ?: return@OutlinedButton
                        runCatching {
                            OfflineAssetDownloadWorker.enqueueCountryBundle(
                                context = context,
                                sourceUrl = bundle.url,
                                sha256 = bundle.sha256,
                                region = bundle.region
                            )
                        }.onSuccess {
                            mapPackageStatus = "بدأ تنزيل عُمان كاملة"
                        }.onFailure { error ->
                            mapPackageStatus = "تعذر بدء تنزيل الدولة: ${error.message ?: "تحقق من اتصال الشبكة"}"
                        }
                    },
                    enabled = !mapPackageImportRunning && !packDownloadActive &&
                        countryBundle != null,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                ) {
                    Text(if (countryBundle == null) "تنزيل عُمان كاملة • الحزمة غير منشورة"
                        else "تنزيل عُمان كاملة • الطبقات الأربع والمعالم والتسميات")
                }
                if (installedOmanLayers < 4) Text(
                    countryBundle?.let { "حجم الحزمة: ${it.sizeBytes / (1024L * 1024L)} MB" }
                        ?: "سيظهر تنزيل الدولة بعد نشر حزمة الطبقات الأربع.",
                    modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.bodySmall
                )
                val packagesWithUpdates = publishedMapCatalog?.packages.orEmpty().filter { published ->
                    installedMapPackages.any { installed -> isPublishedMapPackageNewer(published, installed) }
                }
                if (installedOmanLayers < 4 || packagesWithUpdates.isNotEmpty()) OutlinedButton(
                    onClick = {
                        val queued = runCatching {
                            packagesWithUpdates.forEach { pack ->
                                OfflineAssetDownloadWorker.enqueue(
                                    context = context, sourceUrl = pack.url,
                                    relativePath = "packages/${pack.layerType}.zip",
                                    expectedSha256 = pack.sha256, expectedLayerType = pack.layerType
                                )
                            }
                        }
                        queued.onSuccess {
                            mapPackageStatus = if (packagesWithUpdates.isEmpty()) {
                                "كل الطبقات المثبتة محدثة بالفعل"
                            } else "بدأ تحديث ${packagesWithUpdates.size} طبقة مثبتة"
                        }.onFailure { error ->
                            mapPackageStatus = "تعذر بدء التحديثات: ${error.message ?: "تحقق من اتصال الشبكة"}"
                        }
                    },
                    enabled = !mapPackageImportRunning && !packDownloadActive &&
                        packagesWithUpdates.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                ) { Text("تحديث جميع الطبقات المثبتة (${packagesWithUpdates.size})") }
                if (installedOmanLayers < 4) listOf("road", "satellite", "hybrid", "terrain").forEach { layerType ->
                    val layerLabel = when (layerType) {
                        "road" -> "الطرق"
                        "satellite" -> "صور الأقمار الصناعية"
                        "hybrid" -> "الخريطة الهجينة"
                        else -> "التضاريس"
                    }
                    val publishedPackage = publishedMapCatalog?.packages?.singleOrNull {
                        it.layerType == layerType && it.region == "OM"
                    }
                    val installedPackage = installedMapPackages.firstOrNull {
                        it.layerType == layerType && it.region == "OM" &&
                            it.packageId == publishedPackage?.packageId
                    }
                    val hasUpdate = publishedPackage != null && installedPackage != null &&
                        isPublishedMapPackageNewer(publishedPackage, installedPackage)
                    val alreadyCurrent = installedPackage != null && !hasUpdate
                    OutlinedButton(
                        onClick = {
                            val pack = publishedPackage ?: return@OutlinedButton
                            runCatching {
                                OfflineAssetDownloadWorker.enqueue(
                                    context = context, sourceUrl = pack.url,
                                    relativePath = "packages/$layerType.zip",
                                    expectedSha256 = pack.sha256, expectedLayerType = layerType
                                )
                            }.onSuccess {
                                mapPackageStatus = if (hasUpdate) "بدأ تحديث $layerLabel" else "بدأ تنزيل $layerLabel"
                            }.onFailure { error ->
                                mapPackageStatus = "تعذر بدء التنزيل: ${error.message ?: "تحقق من اتصال الشبكة"}"
                            }
                        },
                        enabled = !mapPackageImportRunning && !packDownloadActive &&
                            publishedPackage != null && !alreadyCurrent,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                    ) {
                        Text(when {
                            publishedPackage == null -> "$layerLabel • غير منشورة بعد"
                            hasUpdate -> "تحديث $layerLabel"
                            alreadyCurrent -> "$layerLabel • محدثة"
                            else -> "تنزيل $layerLabel"
                        })
                    }
                }
                Button(
                    onClick = { mapPackagePicker.launch(arrayOf("application/zip", "application/x-zip-compressed")) },
                    enabled = !mapPackageImportRunning && !packDownloadActive,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                ) { Text(if (mapPackageImportRunning) "جارٍ فحص الحزمة..." else "استيراد حزمة خرائط ZIP") }
                Text(mapPackageStatus, modifier = Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.bodySmall)
                if (installedOmanLayers < 4) installedMapPackages.forEach { pack ->
                    ListItem(
                        headlineContent = { Text("${pack.region} • ${pack.layerType} • ${pack.version}") },
                        supportingContent = { Text("ملفات: ${pack.assetCount} • ${pack.attribution.joinToString("؛ ")}") }
                    )
                }
                        Text("الإصدار 1.225.0")
                        Text("تُحفظ إعداداتك على هذا الجهاز.")
                    }
                }
            }
        }
        if (showLayers) {
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { showLayers = false }
            ) {
              Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .clickable { },
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.background
              ) {
                LaunchedEffect(showLayers) {
                    if (showLayers) {
                        refreshOfflineRegions()
                        installedMapPackages = withContext(Dispatchers.IO) {
                            offlineMapPackageManager.listInstalled()
                        }
                        installedMapPackagesLoaded = true
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("نوع الخريطة", style = MaterialTheme.typography.titleLarge)
                    val activeType = installedMapPackages
                        .firstOrNull { it.packageId == activeOfflineMapPackageId }?.layerType
                    val typeCards = listOf(
                        Triple("road", "خريطة الطريق", Icons.Default.Map),
                        Triple("satellite", "القمر الصناعي", Icons.Default.Public),
                        Triple("hybrid", "هجين", Icons.Default.Layers),
                        Triple("terrain", "التضاريس", Icons.Default.Terrain)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        typeCards.forEach { (type, label, icon) ->
                            val pack = installedMapPackages.firstOrNull {
                                it.layerType == type && it.region == "OM"
                            }
                            val selected = activeType == type
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Card(
                                    modifier = Modifier.fillMaxWidth().height(84.dp).clickable {
                                        if (pack != null) {
                                            activeOfflineMapPackageId = pack.packageId
                                            activeOfflineLayerType = pack.layerType
                                            if (!mapStyleEverReady) mapStyleReady = false
                                            mapStartupTimedOut = false
                                            styleFailureHandledFor = null
                                            appPreferences.edit()
                                                .putString("active_offline_map_package", pack.packageId)
                                                .putString("active_offline_map_layer_type", pack.layerType)
                                                .remove("backup_pending_layer_type")
                                                .apply()
                                            mapPackageStatus = "جارٍ عرض $label دون إنترنت..."
                                            showLayers = false
                                        } else {
                                            mapPackageStatus = "حزمة $label غير مثبتة بعد؛ نزّلها من الإعدادات"
                                        }
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (selected) Color(0xFFE3F0FF)
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                    border = if (selected) BorderStroke(2.dp, Color(0xFF1E88E5)) else null
                                ) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Icon(icon, contentDescription = label,
                                            modifier = Modifier.size(36.dp),
                                            tint = if (pack == null) Color(0xFF9E9E9E) else Color(0xFF616161))
                                    }
                                }
                                Text(label, style = MaterialTheme.typography.bodyMedium)
                                Text(if (pack == null) "غير مثبتة" else "مثبتة",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF616161))
                            }
                        }
                    }
                    if (mapPackageStatus.isNotBlank()) {
                        Text(mapPackageStatus, style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(
                        onClick = { showLayers = false; showSettings = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("تنزيل الخرائط والحزم في الإعدادات") }
                    TextButton(onClick = {
                        activeOfflineMapPackageId = null
                        activeOfflineLayerType = null
                        if (!mapStyleEverReady) mapStyleReady = false
                        mapStartupTimedOut = false
                        appPreferences.edit()
                            .remove("active_offline_map_package")
                            .remove("active_offline_map_layer_type")
                            .remove("backup_pending_layer_type")
                            .apply()
                        mapPackageStatus = "تم الرجوع إلى خريطة الإنترنت"
                        showLayers = false
                    }) { Text("العودة إلى خريطة الإنترنت") }
                    Spacer(Modifier.height(16.dp))
                }
              }
            }
        }
    }
}
