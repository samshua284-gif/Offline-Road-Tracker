package com.samshua.offlineroadtracker

import android.content.Context
import org.json.JSONObject
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion

internal data class OfflineMapRegionInfo(
    val id: Long,
    val name: String,
    val completedResources: Long,
    val requiredResources: Long,
    val isComplete: Boolean,
    val completedBytes: Long = 0L,
    val layerType: String = "road"
)

internal class OfflineMapRegionManager(context: Context) {
    private val manager = OfflineManager.getInstance(context.applicationContext)

    fun list(
        onRegions: (List<OfflineMapRegionInfo>) -> Unit,
        onError: (String) -> Unit
    ) {
        val reportError = onError
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val regions = offlineRegions ?: emptyArray()
                if (regions.isEmpty()) {
                    onRegions(emptyList())
                    return
                }
                val results = java.util.Collections.synchronizedList(
                    MutableList<OfflineMapRegionInfo?>(regions.size) { null }
                )
                var remaining = regions.size
                regions.forEachIndexed { index, region ->
                    val metadata = runCatching {
                        JSONObject(String(region.metadata, Charsets.UTF_8))
                    }.getOrNull()
                    // Preserve an unnamed region as unnamed; do not invent a geographic label.
                    val name = metadata?.optString("name")?.takeIf { !it.isNullOrBlank() } ?: ""
                    val schemaVersion = metadata?.optInt("schemaVersion", 0) ?: -1
                    // Legacy packs are trusted only when their metadata is valid and named.
                    // For schema v2, all provenance fields must agree with the approved source.
                    val layerType = when {
                        metadata != null &&
                            metadata.optString("name").isNotBlank() &&
                            schemaVersion in 0..1 -> "road"
                        schemaVersion == 2 &&
                            metadata != null &&
                            metadata.optString("sourceId") == "openfreemap" &&
                            metadata.optString("layerType") == "road" &&
                            metadata.optString("sourceStyle") in setOf("bright", "dark") &&
                            metadata.optString("providerStyle") ==
                                "https://tiles.openfreemap.org/styles/${metadata.optString("sourceStyle")}" -> "road"
                        else -> "unknown"
                    }
                    region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                        override fun onStatus(status: org.maplibre.android.offline.OfflineRegionStatus?) {
                            results[index] = OfflineMapRegionInfo(
                                region.id,
                                name,
                                status?.completedResourceCount ?: 0L,
                                status?.requiredResourceCount ?: 0L,
                                status?.isComplete ?: false,
                                status?.completedResourceSize ?: 0L,
                                layerType
                            )
                            remaining--
                            if (remaining == 0) onRegions(results.filterNotNull())
                        }

                        override fun onError(error: String?) {
                            results[index] = OfflineMapRegionInfo(region.id, name, 0L, 0L, false, 0L, layerType)
                            remaining--
                            if (remaining == 0) onRegions(results.filterNotNull())
                        }
                    })
                }
            }

            override fun onError(error: String) = reportError(error)
        })
    }

    fun delete(id: Long, onDeleted: () -> Unit, onError: (String) -> Unit) {
        val reportError = onError
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) {
                val region = offlineRegions?.firstOrNull { it.id == id }
                if (region == null) {
                    reportError("المنطقة غير موجودة")
                    return
                }
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = onDeleted()
                    override fun onError(error: String) = reportError(error)
                })
            }

            override fun onError(error: String) = reportError(error)
        })
    }
}
