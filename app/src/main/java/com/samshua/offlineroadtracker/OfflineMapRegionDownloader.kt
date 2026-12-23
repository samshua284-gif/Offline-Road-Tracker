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

    fun download(
        name: String,
        styleUrl: String,
        bounds: LatLngBounds,
        minZoom: Double,
        maxZoom: Double,
        onProgress: (completedResources: Long, requiredResources: Long, completedBytes: Long, isComplete: Boolean) -> Unit,
        onError: (String) -> Unit,
        onCreated: (Long) -> Unit
    ) {
        if (!styleUrl.startsWith("https://", ignoreCase = true)) {
            onError("يجب استخدام مصدر خرائط آمن عبر HTTPS")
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
            .put("name", name)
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
                        override fun onStatusChanged(status: OfflineRegionStatus) {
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
