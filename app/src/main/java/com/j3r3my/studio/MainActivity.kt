package com.j3r3my.studio

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Night = Color(0xFF0B0B0C)
val Panel = Color(0xFF1A1A1D)
val Accent = Color(0xFFB9B9C2)
val Soft = Color(0xFFE4E4EA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Accent, onPrimary = Night, background = Night, surface = Panel,
                secondaryContainer = Color(0xFF39393F), onSecondaryContainer = Color.White
            )) {
                var page by remember { mutableStateOf("Home") }
                Scaffold(containerColor = Night, bottomBar = { BottomBar(page) { page = it } }) { pad ->
                    Column(
                        Modifier.padding(pad).fillMaxSize()
                            .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (page == "Studio") {
                            Header()
                            Editor()
                        } else {
                            RecorderPanel(page) { page = it }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Header() {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf("") }
    var used by remember { mutableStateOf(0L) }
    val prefs = remember { context.getSharedPreferences("lyrics", Context.MODE_PRIVATE) }
    var lyrics by remember { mutableStateOf(prefs.getString("text", "") ?: "") }
    var writing by remember { mutableStateOf(false) }
    fun measure() {
        used = context.filesDir.walk().filter { it.isFile }.sumOf { it.length() } / 1_000_000
    }
    Box(Modifier.fillMaxWidth()) {
        IconButton(onClick = { dialog = "tips" }, modifier = Modifier.align(Alignment.CenterStart)) {
            Icon(Icons.Default.Menu, "Help", Modifier.size(30.dp), tint = Soft)
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(42.dp, 22.dp)) {
                val w = size.width
                val h = size.height
                val crown = Path().apply {
                    moveTo(w * 0.12f, h)
                    lineTo(0f, h * 0.2f)
                    lineTo(w * 0.3f, h * 0.55f)
                    lineTo(w * 0.5f, 0f)
                    lineTo(w * 0.7f, h * 0.55f)
                    lineTo(w, h * 0.2f)
                    lineTo(w * 0.88f, h)
                    close()
                }
                drawPath(crown, Accent)
            }
            Text("J3R3MY'S", color = Soft, fontSize = 28.sp,
                fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            Text("Studio", color = Accent, fontSize = 30.sp, fontFamily = FontFamily.Cursive)
        }
        IconButton(onClick = { measure(); dialog = "settings" },
            modifier = Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Default.Settings, "Settings", Modifier.size(30.dp), tint = Soft)
        }
    }
    TextButton(onClick = { writing = !writing }) { Text(if (writing) "Hide lyrics" else "Lyrics") }
    if (writing) OutlinedTextField(
        value = lyrics,
        onValueChange = {
            lyrics = it
            prefs.edit().putString("text", it).apply()
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 220.dp),
        placeholder = { Text("Write your lyrics here") }
    )
    if (dialog == "tips") AlertDialog(
        onDismissRequest = { dialog = "" },
        title = { Text("How to get a clean vocal") },
        text = {
            Text(
                "1. Record in a quiet room with soft things around you.\n" +
                    "2. Wear wired headphones.\n" +
                    "3. Stay silent for 2 seconds at the start, so noise can be removed.\n" +
                    "4. Keep the mic a hand's width away.\n" +
                    "5. Set your song key in Studio, then cut and fade last."
            )
        },
        confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Got it") } }
    )
    if (dialog == "settings") AlertDialog(
        onDismissRequest = { dialog = "" },
        title = { Text("Settings") },
        text = {
            Text("Recordings and projects use about $used MB.\n\n" +
                "Clearing edit history frees space. You won't be able to undo earlier edits.")
        },
        confirmButton = {
            TextButton(onClick = {
                context.filesDir.listFiles()
                    ?.filter { it.extension in listOf("undo", "redo", "tmp") }
                    ?.forEach { it.delete() }
                measure()
            }) { Text("Clear edit history") }
        },
        dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Close") } }
    )
}

// Studio scene: speakers, ceiling lights, glowing ring and condenser mic
@Composable
fun Hero() {
    Box(Modifier.fillMaxWidth().height(160.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2
            for (x in listOf(w * 0.03f, w * 0.79f)) {
                drawRoundRect(Panel, Offset(x, h * 0.2f), Size(w * 0.18f, h * 0.75f), CornerRadius(8.dp.toPx()))
                val mid = x + w * 0.09f
                drawCircle(Color(0xFF34343A), w * 0.03f, Offset(mid, h * 0.38f))
                drawCircle(Color(0xFF34343A), w * 0.065f, Offset(mid, h * 0.7f))
                drawCircle(Night, w * 0.025f, Offset(mid, h * 0.7f))
            }
            for (x in listOf(w * 0.18f, w * 0.72f)) {
                drawLine(Soft, Offset(x, h * 0.08f), Offset(x + w * 0.1f, h * 0.12f), 5.dp.toPx(), StrokeCap.Round)
            }
            val ring = Offset(cx, h * 0.55f)
            drawCircle(Accent.copy(alpha = 0.15f), h * 0.43f, ring, style = Stroke(12.dp.toPx()))
            drawCircle(Accent, h * 0.43f, ring, style = Stroke(3.dp.toPx()))
            val mw = h * 0.34f
            val left = cx - mw / 2
            drawRoundRect(Color(0xFF77777F), Offset(left, h * 0.04f), Size(mw, h * 0.5f), CornerRadius(mw / 2))
            for (i in 1..7) {
                val y = h * (0.08f + i * 0.05f)
                drawLine(Night, Offset(left + 4.dp.toPx(), y), Offset(left + mw - 4.dp.toPx(), y), 2.dp.toPx())
            }
            drawRoundRect(Color(0xFF3C3C43), Offset(left, h * 0.52f), Size(mw, h * 0.48f), CornerRadius(6.dp.toPx()))
            drawLine(Soft, Offset(left - 8.dp.toPx(), h * 0.54f), Offset(left + mw + 8.dp.toPx(), h * 0.54f), 4.dp.toPx())
            drawLine(Accent, Offset(left - 14.dp.toPx(), h * 0.56f), Offset(left, h), 3.dp.toPx())
            drawLine(Accent, Offset(left + mw + 14.dp.toPx(), h * 0.56f), Offset(left + mw, h), 3.dp.toPx())
        }
        Column(
            Modifier.align(Alignment.BottomEnd).clip(RoundedCornerShape(12.dp))
                .background(Color(0xEE222226)).padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text("\u25CF Studio Ready", color = Color.White, fontSize = 12.sp)
            Text("Record \u2022 Edit \u2022 Mix", color = Accent, fontSize = 9.sp)
        }
    }
}

@Composable
fun Tile(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, tap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.clip(shape).background(if (selected) Color(0xFF39393F) else Panel)
            .border(1.dp, if (selected) Soft else Color(0xFF333338), shape)
            .clickable(onClick = tap).padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = Soft)
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White, fontSize = 9.sp, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
private fun BottomBar(page: String, go: (String) -> Unit) {
    NavigationBar(containerColor = Panel) {
        listOf(
            "Home" to Icons.Default.Home, "Studio" to Icons.Default.BarChart,
            "My Recordings" to Icons.Default.Folder, "Premium" to Icons.Default.WorkspacePremium
        ).forEach { (name, icon) ->
            NavigationBarItem(selected = name == page, onClick = { go(name) },
                icon = { Icon(icon, null) }, label = { Text(name, fontSize = 10.sp, maxLines = 1) })
        }
    }
}
