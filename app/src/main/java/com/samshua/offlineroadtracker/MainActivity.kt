package com.samshua.offlineroadtracker

import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var arabicTts: TextToSpeech? = null
    private var ttsReady by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                    if (ttsReady) {
                        arabicTts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "road-guide")
                    }
                },
                voiceAvailable = { ttsReady }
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
    voiceAvailable: () -> Boolean
) {
    var selectedLayer by remember { mutableStateOf("خريطة الطريق") }
    var showLayers by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var searchMessage by remember { mutableStateOf("") }
    var voiceEnabled by remember { mutableStateOf(true) }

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
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                OutlinedTextField(
                    value = searchText,
                    onValueChange = { searchText = it; searchMessage = "" },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("ابحث عن مدينة أو مكان أو طريق") },
                    trailingIcon = {
                        IconButton(onClick = {
                            searchMessage = if (searchText.isBlank()) {
                                "اكتب اسم المكان أولاً"
                            } else {
                                "سيتم البحث في بيانات الخرائط المحمّلة على الهاتف"
                            }
                        }) {
                            Icon(Icons.Default.Search, contentDescription = "بحث")
                        }
                    }
                )
                if (searchMessage.isNotBlank()) {
                    Text(searchMessage, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(24.dp))
                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("مرحباً بك في مسجل الطريق", style = MaterialTheme.typography.headlineSmall)
                Text("الطبقة المحددة: $selectedLayer")
                Spacer(Modifier.height(20.dp))
                Button(onClick = { showLayers = true }) { Text("اختيار طبقة الخريطة") }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("الإرشاد الصوتي العربي")
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = voiceEnabled, onCheckedChange = { voiceEnabled = it })
                }
                OutlinedButton(
                    onClick = {
                        if (voiceEnabled) {
                            onSpeak("مرحباً بك في مسجل الطريق. الإرشاد الصوتي العربي جاهز للاختبار.")
                        }
                    },
                    enabled = voiceEnabled && voiceAvailable()
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("اختبار الصوت العربي")
                }
                Text(
                    "البحث الفعلي في الأماكن والطرق سيرتبط بفهرس الخرائط بعد دمج محرك الخرائط غير المتصل.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
        if (showLayers) {
            ModalBottomSheet(onDismissRequest = { showLayers = false }) {
                Text("نوع الخريطة", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
                listOf("خريطة الطريق", "القمر الصناعي", "هجين", "التضاريس").forEach { layer ->
                    TextButton(
                        onClick = { selectedLayer = layer; showLayers = false },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    ) { Text(if (selectedLayer == layer) "✓  $layer" else layer) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
