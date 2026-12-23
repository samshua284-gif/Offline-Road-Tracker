package com.samshua.offlineroadtracker

import android.content.Context
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.json.JSONObject

/**
 * Creates a persistent MapLibre offline region for a user-selected area.
 *
 * The caller must only pass a style whose provider permits offline downloads.
 * This class deliberately does not choose a tile provider or a geographic area.
 */
internal class OfflineMapRegionDownloader(context: Context) {
    private val appContext = context.applicationContext
    private val offlineManager = OfflineManager.getInstance(appContext)

    private companion object {
        const val MAX_TILES_PER_DOWNLOAD = 3_000L
        const val MAX_BYTES_PER_DOWNLOAD = 50L * 1024L * 1024L
    }

    fun download(
        name: String,
        layerType: String = "road",
        styleUrl: String,
        bounds: LatLngBounds,
        minZoom: Double,
        maxZoom: Double,
        onProgress: (completedResources: Long, requiredResources: Long, completedBytes: Long, isComplete: Boolean) -> Unit,
        onError: (String) -> Unit,
        onCreated: (Long) -> Unit
    ) {
        // Only the verified OpenFreeMap road style is currently enabled for
        // MapLibre offline packs. Satellite, hybrid and terrain require their
        // own real data pipelines; never label an arbitrary style as one of them.
        if (layerType != "road") {
            onError("تنزيل هذه الطبقة غير مفعّل بعد؛ لم يُعتمد لها مصدر وبيانات Offline موثوقة.")
            return
        }
        // A region name is optional. Keep it empty when the user leaves it
        // blank; do not invent a geographic label without a verified name.
        val sourceStyle = when (styleUrl) {
            "https://tiles.openfreemap.org/styles/bright" -> "bright"
            "https://tiles.openfreemap.org/styles/dark" -> "dark"
            else -> null
        }
        if (sourceStyle == null) {
            onError("مصدر تنزيل الطرق غير معتمد. استخدم نمط OpenFreeMap النهاري أو الليلي الرسمي.")
            return
        }
        if (minZoom < 0.0 || maxZoom < minZoom || !minZoom.isFinite() || !maxZoom.isFinite()) {
            onError("مستويات التكبير المحددة غير صالحة")
            return
        }

        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            bounds,
            minZoom,
            maxZoom,
            1.0f
        )
        val metadata = JSONObject()
            .put("schemaVersion", 2)
            .put("name", name)
            .put("layerType", "road")
            .put("sourceId", "openfreemap")
            .put("sourceStyle", sourceStyle)
            .put("createdAt", System.currentTimeMillis())
            .put("providerStyle", styleUrl)
            .toString()
            .toByteArray(Charsets.UTF_8)

        offlineManager.createOfflineRegion(
            definition,
            metadata,
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(region: OfflineRegion) {
                    onCreated(region.id)
                    region.setObserver(object : OfflineRegion.OfflineRegionObserver {
                        private var limitExceeded = false

                        override fun onStatusChanged(status: OfflineRegionStatus) {
                            if (!limitExceeded && (status.requiredResourceCount > MAX_TILES_PER_DOWNLOAD ||
                                    status.completedResourceSize > MAX_BYTES_PER_DOWNLOAD)) {
                                limitExceeded = true
                                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                                    override fun onDelete() {
                                        onError("تجاوزت المنطقة حد التنزيل المسموح (3000 بلاطة أو 50 MB)، أُلغي التنزيل وحُذفت المنطقة الجزئية.")
                                    }
                                    override fun onError(error: String) {
                                        onError("تجاوزت المنطقة حد التنزيل المسموح؛ أُوقف التنزيل لكن تعذر حذف النسخة الجزئية: $error")
                                    }
                                })
                                return
                            }
                            onProgress(
                                status.completedResourceCount,
                                status.requiredResourceCount,
                                status.completedResourceSize,
                                status.isComplete
                            )
                            if (status.isComplete) {
                                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            }
                        }

                        override fun onError(error: OfflineRegionError) {
                            onError(error.message ?: "تعذر تنزيل بيانات المنطقة")
                        }

                        override fun mapboxTileCountLimitExceeded(limit: Long) {
                            onError("تم بلوغ حد البلاطات المسموح به: $limit")
                        }
                    })
                    region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                }

                override fun onError(error: String) {
                    onError(error)
                }
            }
        )
    }
}
