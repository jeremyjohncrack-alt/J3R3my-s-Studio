package com.j3r3my.studio

import android.content.Context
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// Only one vocal is processed at a time
private val processing = Mutex()

@Composable
fun Editor() {
    // Opening a project rebuilds the editor with its files
    var opened by remember { mutableStateOf(0) }
    key(opened) { EditorContent { opened++ } }
}

@Composable
private fun EditorContent(reload: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("takes", Context.MODE_PRIVATE) }
    val takes = remember {
        context.filesDir.listFiles { f -> f.extension == "m4a" }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()
    }
    var take by remember { mutableStateOf(takes.firstOrNull()) }
    val current = take
    if (current == null) {
        Text("Record something on Home, then edit it here.", color = Color.White)
        Projects(null, true, reload)
        return
    }

    // Each take remembers its own settings
    val saved = remember(current.path) { prefs.getString(current.name, null)?.split(",") }
    fun number(i: Int, fallback: Float) = saved?.getOrNull(i)?.toFloat() ?: fallback
    var strength by remember(current.path) { mutableStateOf(number(0, 1f)) }
    var key by remember(current.path) { mutableStateOf(saved?.get(1)?.toInt() ?: -1) }
    var minor by remember(current.path) { mutableStateOf(saved?.get(2)?.toBoolean() ?: false) }
    var reverb by remember(current.path) { mutableStateOf(number(3, 0.05f)) }
    var echo by remember(current.path) { mutableStateOf(number(4, 0f)) }
    var bass by remember(current.path) { mutableStateOf(number(5, 0f)) }
    var treble by remember(current.path) { mutableStateOf(number(6, 0.35f)) }
    var compression by remember(current.path) { mutableStateOf(number(7, 0.66f)) }
    var changes by remember(current.path) { mutableStateOf(0) }
    var useTuned by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var version by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf("") }
    val edited = File(current.parentFile, "${current.nameWithoutExtension}.wav")

    // Apply a moment after the last change, so dragging a slider processes once
    LaunchedEffect(current.path, changes) {
        if (changes == 0) return@LaunchedEffect
        delay(700)
        message = ""
        busy = true
        try {
            processing.withLock {
                withContext(Dispatchers.Default) {
                    // Keep the previous version for "Undo"
                    if (edited.exists()) edited.copyTo(File(edited.path + ".undo"), overwrite = true)
                    Dsp.strength = strength
                    Dsp.key = key
                    Dsp.minor = minor
                    Dsp.reverb = reverb
                    Dsp.echo = echo
                    Dsp.bass = bass
                    Dsp.treble = treble
                    Dsp.compression = compression
                    makeStudioVersion(current, edited)
                    prefs.edit().putString(current.name,
                        "$strength,$key,$minor,$reverb,$echo,$bass,$treble,$compression").apply()
                }
            }
            useTuned = true
            version++
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            message = "Couldn't process that take. Try a shorter one."
        } finally {
            busy = false
        }
    }

    Projects(current, !busy, reload)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        takes.forEachIndexed { i, file ->
            val label = if (file.name.startsWith("take_")) "Take ${takes.size - i}" else file.nameWithoutExtension
            FilterChip(file == current, { take = file; message = "" }, { Text(label) })
        }
    }

    key(current.path, version) { Tracks(if (useTuned && edited.exists()) edited else current) }
    Text(if (busy) "Applying your changes\u2026" else "Changes apply automatically.", color = Soft)
    if (message.isNotEmpty()) Text(message, color = Soft)
    if (edited.exists()) Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Use tuned vocal  ", color = Color.White)
        Switch(useTuned, { useTuned = it })
    }
    if (edited.exists() && !busy) {
        key(current.path) { Layers(edited) { useTuned = true; version++ } }
    } else if (!busy) {
        Text("Pick a vocal preset first to add layers.", color = Soft)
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
                changes++
            }, { Text(name) })
        }
    }

    Text("Auto-Tune strength: ${(strength * 100).toInt()}%", color = Color.White)
    Slider(strength, { strength = it; changes++ })
    Text("Song key", color = Color.White)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Any", "C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
            .forEachIndexed { i, name ->
                FilterChip(key == i - 1, { key = i - 1; changes++ }, { Text(name) })
            }
    }
    if (key >= 0) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!minor, { minor = false; changes++ }, { Text("Major") })
        FilterChip(minor, { minor = true; changes++ }, { Text("Minor") })
    }
    Text("Bass", color = Color.White)
    Slider(bass, { bass = it; changes++ }, valueRange = -0.6f..0.8f)
    Text("Treble", color = Color.White)
    Slider(treble, { treble = it; changes++ })
    Text("Compression", color = Color.White)
    Slider(compression, { compression = it; changes++ }, valueRange = 0f..0.85f)
    Text("Reverb", color = Color.White)
    Slider(reverb, { reverb = it; changes++ }, valueRange = 0f..0.15f)
    Text("Echo", color = Color.White)
    Slider(echo, { echo = it; changes++ }, valueRange = 0f..0.5f)
}
