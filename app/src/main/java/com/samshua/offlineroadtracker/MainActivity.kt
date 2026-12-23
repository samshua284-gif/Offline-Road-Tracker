package com.samshua.offlineroadtracker

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import org.json.JSONArray
import org.json.JSONObject
import android.location.LocationManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import java.util.Locale

private data class TripSummary(
    val durationSeconds: Int,
    val distanceMeters: Float,
    val averageSpeedKmh: Float,
    val savedAt: String
)

class MainActivity : ComponentActivity() {
    private var arabicTts: TextToSpeech? = null
    private var ttsReady by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        arabicTts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = arabicTts?.setLanguage(Locale("ar"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        setContent {
            RoadTrackerApp(
                onSpeak = { message ->
                    if (ttsReady) arabicTts?.speak(
                        message, TextToSpeech.QUEUE_FLUSH, null, "road-guide"
                    )
                },
                voiceAvailable = ttsReady
            )
        }
    }

    override fun onDestroy() {
        arabicTts?.stop()
        arabicTts?.shutdown()
        arabicTts = null
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoadTrackerApp(
    onSpeak: (String) -> Unit,
    voiceAvailable: Boolean
) {
    val context = LocalContext.current
    var showLayers by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    val appPreferences = remember {
        context.getSharedPreferences("app_settings", android.content.Context.MODE_PRIVATE)
    }
    var voiceEnabled by remember {
        mutableStateOf(appPreferences.getBoolean("voice_enabled", true))
    }
    var locationMessage by remember { mutableStateOf("الخريطة جاهزة") }
    var tripRecording by remember { mutableStateOf(false) }
    var tripSeconds by remember { mutableIntStateOf(0) }
    var tripDistanceMeters by remember { mutableFloatStateOf(0f) }
    var tripSpeedKmh by remember { mutableFloatStateOf(0f) }
    var previousTripLocation by remember { mutableStateOf<Location?>(null) }
    var tripHistory by remember {
        mutableStateOf(
            runCatching {
                val saved = context.getSharedPreferences("trip_history", android.content.Context.MODE_PRIVATE)
                    .getString("items", "[]") ?: "[]"
                val array = JSONArray(saved)
                (0 until array.length()).map { index ->
                    val item = array.getJSONObject(index)
                    TripSummary(item.optInt("duration"), item.optDouble("distance").toFloat(),
                        item.optDouble("averageSpeed").toFloat(), item.optString("savedAt"))
                }
            }.getOrDefault(emptyList())
        )
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync { map ->
                // Temporary online style for validating the native map renderer.
                map.setStyle("https://tiles.openfreemap.org/styles/liberty")
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(23.5880, 58.3829))
                    .zoom(6.0)
                    .build()
            }
        }
    }

    fun centerOnCurrentLocation() {
        try {
            val manager = context.getSystemService(LocationManager::class.java)
            val location = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (location == null) {
                locationMessage = "لم يتوفر موقع حديث بعد. تأكد من تشغيل GPS وانتظر قليلاً."
                return
            }
            mapView.getMapAsync { map ->
                map.animateCamera(
                    org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                        LatLng(location.latitude, location.longitude), 15.0
                    )
                )
            }
            locationMessage = "تم تحديد موقعك الحالي"
        } catch (_: SecurityException) {
            locationMessage = "يرجى السماح بالوصول إلى الموقع"
        } catch (_: Exception) {
            locationMessage = "تعذر تحديد الموقع حالياً"
        }
    }

    DisposableEffect(tripRecording) {
        if (!tripRecording) {
            onDispose { }
        } else {
            val fineGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarseGranted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!fineGranted && !coarseGranted) {
                tripRecording = false
                locationMessage = "امنح إذن الموقع أولاً من زر موقعي"
                onDispose { }
            } else {
                val manager = context.getSystemService(LocationManager::class.java)
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        val previous = previousTripLocation
                        if (location.hasAccuracy() && location.accuracy <= 50f) {
                            if (previous != null) {
                                val segment = previous.distanceTo(location)
                                if (segment in 1f..500f) tripDistanceMeters += segment
                            }
                            previousTripLocation = location
                            tripSpeedKmh = if (location.hasSpeed()) {
                                location.speed * 3.6f
                            } else 0f
                        }
                    }
                }
                try {
                    manager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER, 1000L, 0f, listener
                    )
                } catch (_: SecurityException) {
                    tripRecording = false
                    locationMessage = "تعذر بدء تسجيل GPS؛ تحقق من إذن الموقع"
                } catch (_: Exception) {
                    tripRecording = false
                    locationMessage = "تعذر تشغيل GPS حالياً"
                }
                onDispose {
                    try { manager.removeUpdates(listener) } catch (_: Exception) { }
                }
            }
        }
    }

    LaunchedEffect(tripRecording) {
        while (tripRecording) {
            delay(1000L)
            tripSeconds += 1
        }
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
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("مسجل الطريق") },
                    actions = {
                        IconButton(onClick = { showLayers = true }) {
                            Icon(Icons.Default.Layers, contentDescription = "طبقات الخرائط")
                        }
                    }
                )
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
                Column(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchText,
                        onValueChange = { searchText = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("ابحث عن مدينة أو قرية أو مكان") },
                        trailingIcon = {
                            Icon(Icons.Default.Search, contentDescription = "بحث")
                        }
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
                        }) {
                            Icon(Icons.Default.MyLocation, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("موقعي")
                        }
                    }
                    Card {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                if (tripRecording) "تسجيل الرحلة جارٍ" else "تسجيل الرحلة",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("المدة")
                                    Text(String.format(Locale.US, "%02d:%02d:%02d",
                                        tripSeconds / 3600, (tripSeconds % 3600) / 60,
                                        tripSeconds % 60))
                                }
                                Column {
                                    Text("المسافة")
                                    Text(String.format(Locale.US, "%.2f كم", tripDistanceMeters / 1000f))
                                }
                                Column {
                                    Text("السرعة")
                                    Text(String.format(Locale.US, "%.1f كم/س", tripSpeedKmh))
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    enabled = !tripRecording,
                                    onClick = {
                                        val fine = ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.ACCESS_FINE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                        val coarse = ContextCompat.checkSelfPermission(
                                            context, Manifest.permission.ACCESS_COARSE_LOCATION
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (fine || coarse) {
                                            tripSeconds = 0
                                            tripDistanceMeters = 0f
                                            tripSpeedKmh = 0f
                                            previousTripLocation = null
                                            tripRecording = true
                                            locationMessage = "بدأ تسجيل الرحلة"
                                        } else {
                                            locationMessage = "اضغط موقعي وامنح إذن الموقع قبل التسجيل"
                                        }
                                    }
                                ) { Text("بدء الرحلة") }
                                OutlinedButton(
                                    enabled = tripRecording,
                                    onClick = {
                                        tripRecording = false
                                        tripSpeedKmh = 0f
                                        previousTripLocation = null
                                        if (tripSeconds > 0) {
                                            val average = (tripDistanceMeters / 1000f) /
                                                (tripSeconds / 3600f)
                                            val summary = TripSummary(
                                                tripSeconds, tripDistanceMeters, average,
                                                java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                                                    .format(java.util.Date())
                                            )
                                            val updated = (listOf(summary) + tripHistory).take(30)
                                            tripHistory = updated
                                            val array = JSONArray()
                                            updated.forEach { item ->
                                                array.put(JSONObject().apply {
                                                    put("duration", item.durationSeconds)
                                                    put("distance", item.distanceMeters.toDouble())
                                                    put("averageSpeed", item.averageSpeedKmh.toDouble())
                                                    put("savedAt", item.savedAt)
                                                })
                                            }
                                            context.getSharedPreferences(
                                                "trip_history", android.content.Context.MODE_PRIVATE
                                            ).edit().putString("items", array.toString()).apply()
                                        }
                                        locationMessage = "تم إيقاف التسجيل وحفظ ملخص الرحلة"
                                    }
                                ) { Text("إيقاف") }
                            }
                            Text(
                                "يعمل التسجيل أثناء فتح التطبيق حالياً، ويتم حفظ ملخص آخر 30 رحلة محلياً على هذا الهاتف.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (tripHistory.isNotEmpty()) {
                        Card {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text("الرحلات المحفوظة", style = MaterialTheme.typography.titleMedium)
                                tripHistory.forEachIndexed { index, item ->
                                    ListItem(
                                        headlineContent = { Text("رحلة ${index + 1} • ${item.savedAt}") },
                                        supportingContent = {
                                            Text(String.format(
                                                Locale.US, "%.2f كم • %02d:%02d:%02d • متوسط %.1f كم/س",
                                                item.distanceMeters / 1000f,
                                                item.durationSeconds / 3600,
                                                (item.durationSeconds % 3600) / 60,
                                                item.durationSeconds % 60,
                                                item.averageSpeedKmh
                                            ))
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Card {
                        Column(Modifier.fillMaxWidth().padding(10.dp)) {
                            Text(locationMessage, style = MaterialTheme.typography.bodySmall)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row {
                                    Text("الصوت العربي")
                                    Switch(
                                        checked = voiceEnabled,
                                        onCheckedChange = {
                                            voiceEnabled = it
                                            appPreferences.edit().putBoolean("voice_enabled", it).apply()
                                        }
                                    )
                                }
                                IconButton(
                                    enabled = voiceEnabled && voiceAvailable,
                                    onClick = { onSpeak("أنت تعرض الخريطة. تم تجهيز اختبار الصوت العربي.") }
                                ) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = "اختبار الإرشاد الصوتي")
                                }
                            }
                        }
                    }
                }
            }
        }
        if (showLayers) {
            ModalBottomSheet(onDismissRequest = { showLayers = false }) {
                Text(
                    "طبقات الخرائط",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 24.dp)
                )
                listOf("خريطة الطريق", "القمر الصناعي", "هجين", "التضاريس").forEach { layer ->
                    ListItem(
                        headlineContent = { Text(layer) },
                        supportingContent = {
                            Text("سيتم تفعيل مصدر هذه الطبقة ضمن مرحلة الخرائط غير المتصلة")
                        }
                    )
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
