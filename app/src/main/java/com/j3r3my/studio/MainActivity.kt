package com.j3r3my.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Night = Color(0xFF07050C)
private val Panel = Color(0xFF12101A)
private val Violet = Color(0xFF8B14FF)
private val Lilac = Color(0xFFC9B8F5)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Violet, background = Night, surface = Panel,
                secondaryContainer = Color(0xFF2A0D52)
            )) { HomeScreen() }
        }
    }
}

@Composable
fun HomeScreen() {
    var tune by remember { mutableStateOf(true) }
    var monitor by remember { mutableStateOf(false) }
    var effect by remember { mutableStateOf("Pitch") }

    Scaffold(containerColor = Night, bottomBar = { BottomBar() }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize()
                .verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = {}) { Icon(Icons.Default.Menu, "Menu") }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("J3R3MY'S", color = Color.White, fontSize = 30.sp,
                        fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
                    Text("Studio", color = Violet, fontSize = 34.sp, fontFamily = FontFamily.Cursive)
                }
                IconButton(onClick = {}) { Icon(Icons.Default.Settings, "Settings") }
            }

            // Placeholder for your studio microphone artwork
            Box(Modifier.size(150.dp).border(3.dp, Violet, CircleShape), Alignment.Center) {
                Icon(Icons.Default.Mic, null, Modifier.size(96.dp), tint = Lilac)
            }

            RecorderPanel()

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Toggle("Pitch correct", tune, Modifier.weight(1f)) { tune = it }
                Toggle("Monitor", monitor, Modifier.weight(1f)) { monitor = it }
            }

            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Panel).padding(14.dp)) {
                Text("Voice effects", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Pitch" to Icons.Default.GraphicEq, "Reverb" to Icons.Default.ViewInAr,
                        "Echo" to Icons.Default.Sensors, "EQ" to Icons.Default.Tune,
                        "Compress" to Icons.Default.Equalizer, "Denoise" to Icons.Default.Grain
                    ).forEach { (name, icon) ->
                        Tile(name, icon, effect == name, Modifier.width(84.dp)) { effect = name }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("Multi-track", Icons.Default.Layers, false, Modifier.weight(1f)) {}
                Tile("Save project", Icons.Default.Save, false, Modifier.weight(1f)) {}
            }
        }
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, modifier: Modifier, change: (Boolean) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(16.dp)).background(Panel).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Color.White, fontSize = 13.sp)
        Switch(checked = on, onCheckedChange = change)
    }
}

@Composable
private fun Tile(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, tap: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).background(if (selected) Color(0xFF2A0D52) else Panel)
            .border(1.dp, if (selected) Violet else Color(0xFF2A2638), shape)
            .clickable(onClick = tap).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = Lilac)
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BottomBar() {
    NavigationBar(containerColor = Panel) {
        listOf(
            "Home" to Icons.Default.Home, "Studio" to Icons.Default.BarChart,
            "Recordings" to Icons.Default.Folder, "Premium" to Icons.Default.WorkspacePremium
        ).forEach { (name, icon) ->
            NavigationBarItem(selected = name == "Home", onClick = {},
                icon = { Icon(icon, null) }, label = { Text(name) })
        }
    }
}
