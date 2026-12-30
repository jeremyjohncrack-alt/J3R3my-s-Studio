package com.j3r3my.studio

import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
fun TakeRow(take: File, enabled: Boolean, play: () -> Unit, changed: () -> Unit,
            beforeChange: () -> Unit, report: (String) -> Unit) {
    val context = LocalContext.current
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(take.nameWithoutExtension) }
    val studio = File(take.parentFile, "${take.nameWithoutExtension}.wav")
    var ready by remember { mutableStateOf(studio.exists()) }
    var busy by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val scope = rememberCoroutineScope()

    fun stopStudio() {
        player?.release()
        player = null
    }
    DisposableEffect(Unit) { onDispose { stopStudio() } }
    LaunchedEffect(enabled) { if (!enabled) stopStudio() }

    fun save(source: File, uri: android.net.Uri) {
        report(try {
            context.contentResolver.openOutputStream(uri)!!.use { out ->
                source.inputStream().use { it.copyTo(out) }
            }
            "File saved."
        } catch (e: Exception) { "Couldn't save the file. Try another folder." })
    }
    val export = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/mp4")
    ) { uri -> if (uri != null) save(take, uri) }
    val exportStudio = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri -> if (uri != null) save(studio, uri) }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = enabled, onClick = { stopStudio(); play() }) {
                Icon(Icons.Default.PlayArrow, "Play original")
            }
            Text(take.nameWithoutExtension, Modifier.weight(1f), color = Color.White, maxLines = 1)
            IconButton(enabled = enabled && !busy, onClick = { name = take.nameWithoutExtension; renaming = true }) {
                Icon(Icons.Default.Edit, "Rename")
            }
            IconButton(enabled = enabled, onClick = { export.launch(take.name) }) {
                Icon(Icons.Default.Download, "Export original")
            }
            IconButton(enabled = enabled && !busy, onClick = { deleting = true }) {
                Icon(Icons.Default.Delete, "Delete")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!ready) {
                Button(enabled = enabled && !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.Default) { makeStudioVersion(take, studio) }
                            ready = true
                        } catch (e: Throwable) {
                            report("Couldn't process that take. Try a shorter one.")
                        }
                        busy = false
                    }
                }) { Text(if (busy) "Processing…" else "Studio sound") }
            } else {
                Button(enabled = enabled, onClick = {
                    beforeChange()
                    stopStudio()
                    try {
                        player = MediaPlayer().apply {
                            setDataSource(studio.absolutePath)
                            prepare()
                            start()
                        }
                    } catch (e: Exception) {
                        report("Couldn't play the studio version.")
                    }
                }) { Text("Play studio") }
                OutlinedButton(enabled = enabled, onClick = {
                    exportStudio.launch("${take.nameWithoutExtension} studio.wav")
                }) { Text("Export WAV") }
            }
        }
    }

    if (renaming) AlertDialog(
        onDismissRequest = { renaming = false },
        title = { Text("Rename take") },
        text = { OutlinedTextField(name, { name = it.take(40) }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = {
                val clean = name.filter { it.isLetterOrDigit() || it in " -_" }.trim()
                val target = File(take.parentFile, "$clean.m4a")
                beforeChange()
                stopStudio()
                if (clean.isEmpty() || target.exists() || !take.renameTo(target)) {
                    report("Choose a different name.")
                } else if (studio.exists()) {
                    studio.renameTo(File(take.parentFile, "$clean.wav"))
                }
                renaming = false
                changed()
            }) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } }
    )

    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete ${take.nameWithoutExtension}?") },
        text = { Text("This can't be undone.") },
        confirmButton = {
            TextButton(onClick = {
                beforeChange()
                stopStudio()
                if (take.delete()) studio.delete() else report("Couldn't delete the take.")
                deleting = false
                changed()
            }) { Text("Delete") }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } }
    )
}
