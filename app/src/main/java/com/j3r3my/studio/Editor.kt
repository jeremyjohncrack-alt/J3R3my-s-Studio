package com.j3r3my.studio

import android.media.MediaPlayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val scope = rememberCoroutineScope()

    fun stop() {
        player?.release()
        player = null
    }
    fun play(file: File) {
        stop()
        try {
            player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
            }
        } catch (e: Exception) {
            message = "Couldn't play that file."
        }
    }
    DisposableEffect(Unit) { onDispose { stop() } }

    val current = take
    if (current == null) {
        Text("Record something on Home, then edit it here.", color = Color.White)
        return
    }

    Text("Choose a take", color = Color.White)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        takes.forEachIndexed { i, file ->
            val label = if (file.name.startsWith("take_")) "Take ${takes.size - i}" else file.nameWithoutExtension
            FilterChip(file == current, { stop(); take = file; message = "" }, { Text(label) }, enabled = !busy)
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

    val edited = File(current.parentFile, "${current.nameWithoutExtension}.wav")
    Button(enabled = !busy, onClick = {
        stop()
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
                play(edited)
                message = "Done. Export it from My Recordings."
            } catch (e: Throwable) {
                message = "Couldn't process that take. Try a shorter one."
            }
            busy = false
        }
    }) { Text(if (busy) "Processing\u2026" else "Apply and play") }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !busy, onClick = { play(current) }) { Text("Original") }
        OutlinedButton(enabled = !busy && edited.exists(), onClick = { play(edited) }) { Text("Edited") }
        TextButton(onClick = { stop() }) { Text("Stop") }
    }
    if (message.isNotEmpty()) Text(message, color = Soft)
}
