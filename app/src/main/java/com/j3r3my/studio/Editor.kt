package com.j3r3my.studio

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun Editor() {
    val context = LocalContext.current
    val takes = remember {
        context.filesDir.listFiles { f -> f.extension == "m4a" }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
    }
    var take by remember { mutableStateOf(takes.firstOrNull()) }
    var strength by remember { mutableStateOf(Dsp.strength) }
    var key by remember { mutableStateOf(Dsp.key) }
    var minor by remember { mutableStateOf(Dsp.minor) }
    var reverb by remember { mutableStateOf(Dsp.reverb) }
    var echo by remember { mutableStateOf(Dsp.echo) }
    var useTuned by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val current = take
    if (current == null) {
        Text("Record something on Home, then edit it here.", color = Color.White)
        return
    }

    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        takes.forEachIndexed { i, file ->
            val label = if (file.name.startsWith("take_")) "Take ${takes.size - i}" else file.nameWithoutExtension
            FilterChip(file == current, { take = file; message = "" }, { Text(label) }, enabled = !busy)
        }
    }

    val edited = File(current.parentFile, "${current.nameWithoutExtension}.wav")
    if (busy) {
        Text("Processing your vocal\u2026", color = Soft)
    } else {
        key(current.path) { Tracks(if (useTuned && edited.exists()) edited else current) }
    }
    if (edited.exists()) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Use tuned vocal  ", color = Color.White)
        Switch(useTuned, { useTuned = it })
    }

    Text("Vocal presets", color = Color.White)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            "Natural" to Triple(0.35f, 0.03f, 0f), "Hard tune" to Triple(1f, 0.05f, 0f),
            "Big hall" to Triple(0.7f, 0.12f, 0.2f), "Dry" to Triple(0f, 0f, 0f)
        ).forEach { (name, preset) ->
            FilterChip(Triple(strength, reverb, echo) == preset, {
                strength = preset.first
                reverb = preset.second
                echo = preset.third
            }, { Text(name) })
        }
    }

    Text("Auto-Tune strength: ${(strength * 100).toInt()}%", color = Color.White)
    Slider(strength, { strength = it })
    Text("Song key", color = Color.White)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Any", "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
            .forEachIndexed { i, name ->
                FilterChip(key == i - 1, { key = i - 1 }, { Text(name) })
            }
    }
    if (key >= 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!minor, { minor = false }, { Text("Major") })
        FilterChip(minor, { minor = true }, { Text("Minor") })
    }
    Text("Reverb", color = Color.White)
    Slider(reverb, { reverb = it }, valueRange = 0f..0.15f)
    Text("Echo", color = Color.White)
    Slider(echo, { echo = it }, valueRange = 0f..0.5f)

    Button(enabled = !busy, onClick = {
        busy = true
        message = ""
        Dsp.strength = strength
        Dsp.key = key
        Dsp.minor = minor
        Dsp.reverb = reverb
        Dsp.echo = echo
        scope.launch {
            try {
                withContext(Dispatchers.Default) { makeStudioVersion(current, edited) }
                useTuned = true
            } catch (e: Throwable) {
                message = "Couldn't process that take. Try a shorter one."
            }
            busy = false
        }
    }) { Text("Apply to vocal") }
    if (message.isNotEmpty()) Text(message, color = Soft)
}
