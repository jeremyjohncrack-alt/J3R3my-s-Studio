package com.j3r3my.studio

import android.media.MediaPlayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Adds one WAV on top of another. Every WAV the app writes is 16-bit mono with a 44-byte header
private fun layer(base: File, extra: File, gain: Float, delay: Int, out: File) {
    fun read(file: File) = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    val a = read(base)
    val b = read(extra)
    val rate = a.getInt(24)
    require(b.getInt(24) == rate) { "Different sample rates" }
    val aSize = (a.capacity() - 44) / 2
    val bSize = (b.capacity() - 44) / 2
    val shift = (delay.toLong() * rate / 1000).toInt()
    val length = max(aSize, bSize + shift)
    val mix = FloatArray(length) { i ->
        var v = if (i < aSize) a.getShort(44 + i * 2).toFloat() else 0f
        val j = i - shift
        if (j >= 0 && j < bSize) v += b.getShort(44 + j * 2) * gain
        v
    }
    var peak = 32767f
    for (v in mix) peak = max(peak, abs(v))
    val result = ByteBuffer.allocate(44 + length * 2).order(ByteOrder.LITTLE_ENDIAN)
    result.put(a.array(), 0, 44)
    result.putInt(4, 36 + length * 2)
    result.putInt(40, length * 2)
    for (v in mix) result.putShort((v * 32767f / peak).toInt().toShort())
    val temp = File(out.path + ".tmp")
    temp.writeBytes(result.array())
    check(temp.renameTo(out))
}

@Composable
fun Layers(vocal: File, added: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf<File?>(null) }
    var gain by remember { mutableStateOf(0.5f) }
    var delay by remember { mutableStateOf(30f) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stop() {
        player?.release()
        player = null
    }
    fun close() {
        stop()
        open = false
    }
    DisposableEffect(Unit) { onDispose { stop() } }

    fun mix(keep: Boolean) {
        val extra = source ?: return
        stop()
        working = true
        message = ""
        scope.launch {
            try {
                val out = if (keep) vocal else File(context.cacheDir, "preview.wav")
                withContext(Dispatchers.Default) {
                    var other = extra
                    // Doubling the vocal itself: read a copy, not the file being replaced
                    if (extra == vocal) other = extra.copyTo(File(context.cacheDir, "double.wav"), true)
                    if (keep) {
                        vocal.copyTo(File(vocal.path + ".undo"), true)
                        File(vocal.path + ".redo").delete()
                    }
                    layer(vocal, other, gain, delay.toInt(), out)
                }
                if (keep) {
                    close()
                    added()
                } else {
                    player = MediaPlayer().apply {
                        setDataSource(out.absolutePath)
                        prepare()
                        start()
                    }
                }
            } catch (e: Throwable) {
                message = "Couldn't add that layer. Try a shorter take."
            }
            working = false
        }
    }

    OutlinedButton(onClick = { open = true }) { Text("+ Add vocal layer") }
    if (open) {
        val choices = remember {
            context.filesDir.listFiles { f -> f.extension == "wav" }
                ?.sortedByDescending { it.lastModified() } ?: emptyList()
        }
        AlertDialog(
            onDismissRequest = { if (!working) close() },
            title = { Text("Add vocal layer") },
            text = {
                Column {
                    Text("Pick a recording (or this vocal, to double it)")
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        choices.forEachIndexed { i, file ->
                            val name = when {
                                file == vocal -> "This vocal"
                                file.name.startsWith("take_") -> "Recording ${choices.size - i}"
                                else -> file.nameWithoutExtension
                            }
                            FilterChip(source == file, { source = file }, { Text(name) })
                        }
                    }
                    Text("Layer volume")
                    Slider(gain, { gain = it })
                    Text("Starts ${delay.toInt()} ms after your vocal")
                    Slider(delay, { delay = it }, valueRange = 0f..2000f)
                    OutlinedButton(enabled = source != null && !working, onClick = { mix(false) }) {
                        Text(if (working) "Working\u2026" else "Preview")
                    }
                    if (message.isNotEmpty()) Text(message)
                }
            },
            confirmButton = {
                TextButton(enabled = source != null && !working, onClick = { mix(true) }) { Text("Add layer") }
            },
            dismissButton = { TextButton(enabled = !working, onClick = { close() }) { Text("Cancel") } }
        )
    }
}
