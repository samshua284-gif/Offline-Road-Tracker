package com.samshua.offlineroadtracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RoadTrackerApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoadTrackerApp() {
    var selectedLayer by remember { mutableStateOf("خريطة الطريق") }
    var showLayers by remember { mutableStateOf(false) }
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
                Icon(Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(12.dp))
                Text("مرحباً بك في مسجل الطريق", style = MaterialTheme.typography.headlineSmall)
                Text("الطبقة المحددة: $selectedLayer")
                Spacer(Modifier.height(24.dp))
                Button(onClick = { showLayers = true }) { Text("اختيار طبقة الخريطة") }
                Text("سيتم إضافة التسجيل والخرائط غير المتصلة في المراحل التالية.", style = MaterialTheme.typography.bodySmall)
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
