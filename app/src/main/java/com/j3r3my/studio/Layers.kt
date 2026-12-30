package com.j3r3my.studio

import android.content.Context
import android.media.MediaPlayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// One movable clip: plays part (from..to) of a file, beginning at "start". Times in ms
private data class Piece(val file: String, val start: Int, val from: Int, val to: Int, val gain: Float)

private fun parse(text: String?) = text.orEmpty().split(";").filter { it.isNotEmpty() }.map {
    val p = it.split(",")
    Piece(p[0], p[1].toInt(), p[2].toInt(), p[3].toInt(), p[4].toFloat())
}

private fun pack(list: List<Piece>) =
    list.joinToString(";") { "${it.file},${it.start},${it.from},${it.to},${it.gain}" }

// Every WAV the app writes is 16-bit mono with a 44-byte header
private fun wavData(file: File) = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)

private fun millisOf(file: File): Int {
    val header = wavData(file)
    return ((header.capacity() - 44) / 2 * 1000L / header.getInt(24)).toInt()
}

// Writes the main vocal plus every clip into one WAV
private fun mixdown(base: File, folder: File, pieces: List<Piece>, out: File) {
    val main = wavData(base)
    val rate = main.getInt(24)
    fun samples(ms: Int) = (ms.toLong() * rate / 1000).toInt()
    var mix = FloatArray((main.capacity() - 44) / 2) { main.getShort(44 + it * 2).toFloat() }
    for (piece in pieces) {
        val data = wavData(File(folder, piece.file))
        require(data.getInt(24) == rate)
        val from = samples(piece.from)
        val to = min(samples(piece.to), (data.capacity() - 44) / 2)
        val start = samples(piece.start)
        if (start + to - from > mix.size) mix = mix.copyOf(start + to - from)
        for (i in from until to) mix[start + i - from] += data.getShort(44 + i * 2) * piece.gain
    }
    var peak = 32767f
    for (v in mix) peak = max(peak, abs(v))
    val result = ByteBuffer.allocate(44 + mix.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    result.put(main.array(), 0, 44)
    result.putInt(4, 36 + mix.size * 2)
    result.putInt(40, mix.size * 2)
    for (v in mix) result.putShort((v * 32767f / peak).toInt().toShort())
    val temp = File(out.path + ".tmp")
    temp.writeBytes(result.array())
    check(temp.renameTo(out))
}

@Composable
fun Layers(vocal: File, added: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("layers", Context.MODE_PRIVATE) }
    var pieces by remember { mutableStateOf(parse(prefs.getString(vocal.name, null))) }
    var selected by remember { mutableStateOf(-1) }
    var cut by remember { mutableStateOf(0.5f) }
    var adding by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val players = remember { mutableListOf<MediaPlayer>() }
    val length = remember(vocal.lastModified()) { millisOf(vocal) }
    val total = max(length, pieces.maxOfOrNull { it.start + it.to - it.from } ?: 0) + 1000

    fun update(list: List<Piece>) {
        pieces = list
        prefs.edit().putString(vocal.name, pack(list)).apply()
    }
    fun change(piece: Piece) = update(pieces.mapIndexed { i, old -> if (i == selected) piece else old })
    fun stop() {
        job?.cancel()
        job = null
        players.forEach { it.release() }
        players.clear()
    }
    DisposableEffect(Unit) { onDispose { stop() } }

    fun player(file: File) = MediaPlayer().apply {
        players.add(this)
        setDataSource(file.absolutePath)
        prepare()
    }
    fun play() {
        stop()
        job = scope.launch {
            try {
                val preview = File(context.cacheDir, "layers.wav")
                withContext(Dispatchers.Default) { mixdown(vocal, context.filesDir, pieces, preview) }
                val mix = context.getSharedPreferences("tracks", Context.MODE_PRIVATE)
                val offset = mix.getInt("offset_${vocal.nameWithoutExtension}", 0)
                val voice = player(preview)
                val beatFile = File(context.filesDir, "beat.track")
                if (beatFile.exists() && !mix.getBoolean("m1", false)) {
                    val beat = player(beatFile)
                    val level = mix.getFloat("v1", 0.6f)
                    beat.setVolume(level, level)
                    beat.start()
                }
                if (offset < 0) voice.seekTo(-offset) else delay(offset.toLong())
                voice.start()
            } catch (e: Exception) {
                message = "Couldn't play the layers."
            }
        }
    }
    fun merge() {
        stop()
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.Default) {
                    vocal.copyTo(File(vocal.path + ".undo"), true)
                    File(vocal.path + ".redo").delete()
                    mixdown(vocal, context.filesDir, pieces, vocal)
                }
                prefs.edit().putString(vocal.name + "_merged", pack(pieces)).apply()
                update(emptyList())
                added()
            } catch (e: Throwable) {
                message = "Couldn't merge. Try shorter layers."
            }
            working = false
        }
    }

    @Composable
    fun Bar(label: String, start: Int, duration: Int, chosen: Boolean, tap: () -> Unit) {
        Text(label, color = if (chosen) Color.White else Accent)
        Canvas(Modifier.fillMaxWidth().height(34.dp).background(Panel).clickable(onClick = tap)) {
            val x = size.width * start / total
            val width = size.width * duration / total
            drawRect(if (chosen) Soft else Color(0xFF66666E), Offset(x, 0f), Size(width, size.height))
            if (chosen) {
                val line = x + width * cut
                drawLine(Night, Offset(line, 0f), Offset(line, size.height), 3.dp.toPx())
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Text("Layers", color = Color.White)
        Bar("Main vocal", 0, length, false) { selected = -1 }
        pieces.forEachIndexed { i, piece ->
            Bar("Layer ${i + 1}", piece.start, piece.to - piece.from, i == selected) { selected = i }
        }
        val piece = pieces.getOrNull(selected)
        if (piece != null) {
            val span = piece.to - piece.from
            Text("Move: starts at ${"%.2f".format(piece.start / 1000f)} s", color = Color.White)
            Slider(piece.start.toFloat(), { stop(); change(piece.copy(start = it.toInt())) },
                valueRange = 0f..max(length + 5000, piece.start).toFloat())
            Row {
                TextButton(onClick = { change(piece.copy(start = max(piece.start - 20, 0))) }) { Text("-20 ms") }
                TextButton(onClick = { change(piece.copy(start = piece.start + 20)) }) { Text("+20 ms") }
            }
            Text("Layer volume", color = Color.White)
            Slider(piece.gain, { stop(); change(piece.copy(gain = it)) })
            Text("Split point (dark line)", color = Color.White)
            Slider(cut, { cut = it }, valueRange = 0.02f..0.98f)
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(enabled = span > 100, onClick = {
                    stop()
                    val at = (span * cut).toInt()
                    val left = piece.copy(to = piece.from + at)
                    val right = piece.copy(start = piece.start + at, from = piece.from + at)
                    update(pieces.take(selected) + left + right + pieces.drop(selected + 1))
                    cut = 0.5f
                }) { Text("Split") }
                OutlinedButton(onClick = {
                    stop()
                    update(pieces + piece.copy(start = piece.start + span))
                    selected = pieces.lastIndex
                }) { Text("Copy") }
                OutlinedButton(onClick = {
                    stop()
                    update(pieces.filterIndexed { i, _ -> i != selected })
                    selected = -1
                }) { Text("Delete") }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { adding = true }) { Text("+ Add layer") }
            if (pieces.isNotEmpty()) {
                Button(onClick = { play() }) { Text("Play layers") }
                TextButton(onClick = { stop() }) { Text("Stop") }
                Button(enabled = !working, onClick = { merge() }) {
                    Text(if (working) "Merging\u2026" else "Merge for export")
                }
            }
        }
        val merged = prefs.getString(vocal.name + "_merged", null)
        if (pieces.isEmpty() && merged != null) TextButton(onClick = { update(parse(merged)) }) {
            Text("Bring back last layers (Undo the merge first)")
        }
        if (message.isNotEmpty()) Text(message, color = Soft)
    }

    if (adding) {
        val choices = remember {
            context.filesDir.listFiles { f -> f.extension == "wav" }
                ?.sortedByDescending { it.lastModified() } ?: emptyList()
        }
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Add a layer") },
            text = {
                Column {
                    choices.take(8).forEachIndexed { i, file ->
                        val name = when {
                            file == vocal -> "Double this vocal"
                            file.name.startsWith("take_") -> "Recording ${choices.size - i}"
                            else -> file.nameWithoutExtension
                        }
                        TextButton(onClick = {
                            adding = false
                            stop()
                            try {
                                // A private copy, so later changes to the source don't affect the layer
                                val copy = File(context.filesDir, "layer_${System.currentTimeMillis()}.layer")
                                file.copyTo(copy)
                                val start = if (file == vocal) 30 else 0
                                update(pieces + Piece(copy.name, start, 0, millisOf(copy), 0.5f))
                                selected = pieces.lastIndex
                            } catch (e: Exception) {
                                message = "Couldn't add that layer."
                            }
                        }) { Text(name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
        )
    }
}
