package com.samshua.offlineroadtracker

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import java.util.Locale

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
    var showLayers by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var voiceEnabled by remember { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            getMapAsync { map ->
                // Temporary online style for validating the native map renderer.
                // Offline country packages and licensed imagery sources are a later stage.
                map.setStyle("https://tiles.openfreemap.org/styles/liberty")
                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(23.5880, 58.3829))
                    .zoom(6.0)
                    .build()
            }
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
                AndroidView(
                    factory = { mapView },
                    modifier = Modifier.fillMaxSize()
                )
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
                    Card {
                        Column(Modifier.fillMaxWidth().padding(10.dp)) {
                            Text(
                                "معاينة الخريطة في عُمان",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "هذه المعاينة تحتاج إلى الإنترنت حالياً. تنزيل الخرائط والعمل دون اتصال قيد التطوير.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row {
                                    Text("الصوت العربي")
                                    Switch(
                                        checked = voiceEnabled,
                                        onCheckedChange = { voiceEnabled = it }
                                    )
                                }
                                IconButton(
                                    enabled = voiceEnabled && voiceAvailable,
                                    onClick = { onSpeak("أنت تعرض خريطة سلطنة عُمان.") }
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
