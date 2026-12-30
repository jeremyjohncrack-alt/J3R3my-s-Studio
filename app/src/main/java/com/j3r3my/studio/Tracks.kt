package com.j3r3my.studio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Clip(val samples: ShortArray, val rate: Int) {
    val millis = (samples.size * 1000L / rate).toInt()
}

// Reads any audio file as mono samples
private fun decode(file: File): Clip {
    val extractor = MediaExtractor()
    extractor.setDataSource(file.absolutePath)
    val format = extractor.getTrackFormat(0)
    extractor.selectTrack(0)
    var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    var samples = ShortArray(rate * 30)
    var count = 0
    try {
        codec.configure(format, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        while (true) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(10000)
                if (i >= 0) {
                    val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else if (o >= 0) {
                val pcm = codec.getOutputBuffer(o)!!
                pcm.position(info.offset)
                pcm.limit(info.offset + info.size)
                val shorts = pcm.order(ByteOrder.nativeOrder()).asShortBuffer()
                val frames = shorts.remaining() / channels
                require(count + frames <= rate * 360) { "Longer than 6 minutes" }
                if (count + frames > samples.size) samples = samples.copyOf((count + frames) * 3 / 2)
                for (f in 0 until frames) {
                    var sum = 0
                    for (c in 0 until channels) sum += shorts.get(f * channels + c)
                    samples[count++] = (sum / channels).toShort()
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
    } finally {
        codec.release()
        extractor.release()
    }
    return Clip(samples.copyOf(count), rate)
}

// Mixes both tracks into one WAV file
private fun writeMix(out: OutputStream, vocal: Clip, beat: Clip?, vocalGain: Float, beatGain: Float) {
    val rate = vocal.rate
    val beatLength = if (beat == null) 0 else (beat.samples.size.toLong() * rate / beat.rate).toInt()
    val length = max(vocal.samples.size, beatLength)
    fun sample(i: Int): Float {
        var v = if (i < vocal.samples.size) vocal.samples[i] * vocalGain else 0f
        if (beat != null && i < beatLength) {
            v += beat.samples[(i.toLong() * beat.rate / rate).toInt()] * beatGain
        }
        return v
    }
    var peak = 32767f
    for (i in 0 until length) peak = max(peak, abs(sample(i)))
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray()).putInt(36 + length * 2).put("WAVEfmt ".toByteArray())
    header.putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    header.put("data".toByteArray()).putInt(length * 2)
    out.write(header.array())
    val chunk = ByteBuffer.allocate(8192).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until length) {
        chunk.putShort((sample(i) * 32767f / peak).toInt().toShort())
        if (!chunk.hasRemaining() || i == length - 1) {
            out.write(chunk.array(), 0, chunk.position())
            chunk.clear()
        }
    }
}

@Composable
fun Tracks(vocalFile: File) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val beatFile = remember { File(context.filesDir, "beat.track") }
    var beatStamp by remember { mutableStateOf(beatFile.lastModified()) }
    var vocal by remember { mutableStateOf<Clip?>(null) }
    var beat by remember { mutableStateOf<Clip?>(null) }
    var message by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0) }
    var volumes by remember { mutableStateOf(listOf(1f, 0.6f)) }
    var muted by remember { mutableStateOf(listOf(false, false)) }
    var solo by remember { mutableStateOf(-1) }
    val players = remember { mutableMapOf<Int, MediaPlayer>() }
    val total = max(vocal?.millis ?: 0, beat?.millis ?: 0).coerceAtLeast(1)

    fun gain(i: Int) = if (muted[i] || (solo >= 0 && solo != i)) 0f else volumes[i]
    fun applyGains() = players.forEach { (i, p) -> p.setVolume(gain(i), gain(i)) }
    fun pause() {
        players.values.forEach { it.release() }
        players.clear()
        playing = false
    }
    fun play() {
        pause()
        try {
            listOf(vocalFile to vocal, beatFile to beat).forEachIndexed { i, (file, clip) ->
                if (clip != null && position < clip.millis) {
                    players[i] = MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        prepare()
                        seekTo(position)
                    }
                }
            }
            applyGains()
            players.values.forEach { it.start() }
            playing = players.isNotEmpty()
        } catch (e: Exception) {
            pause()
            message = "Couldn't play the tracks."
        }
    }
    fun seek(to: Int) {
        val resume = playing
        pause()
        position = to
        if (resume) play()
    }

    DisposableEffect(Unit) { onDispose { pause() } }
    LaunchedEffect(vocalFile.path, vocalFile.lastModified(), beatStamp) {
        pause()
        position = 0
        message = "Loading tracks\u2026"
        vocal = null
        beat = null
        try {
            vocal = withContext(Dispatchers.Default) { decode(vocalFile) }
            if (beatFile.exists()) beat = withContext(Dispatchers.Default) { decode(beatFile) }
            message = ""
        } catch (e: Exception) {
            message = "Couldn't load a track. Try a shorter audio file."
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            val active = players.values.filter { it.isPlaying }
            if (active.isEmpty()) {
                pause()
                position = 0
            } else {
                position = active.maxOf { it.currentPosition }
            }
            delay(50)
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        beatFile.outputStream().use { input.copyTo(it) }
                    }
                }
                beatStamp = System.currentTimeMillis()
            } catch (e: Exception) {
                message = "Couldn't import that beat."
            }
        }
    }
    val export = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/wav")
    ) { uri ->
        val voice = vocal
        if (uri != null && voice != null) scope.launch {
            message = "Exporting\u2026"
            message = try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)!!.use {
                        writeMix(it, voice, beat, gain(0), gain(1))
                    }
                }
                "Song exported."
            } catch (e: Throwable) {
                "Couldn't export the song."
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { seek(0) }) { Icon(Icons.Default.SkipPrevious, "Start", tint = Soft) }
        IconButton(enabled = vocal != null, onClick = { if (playing) pause() else play() }) {
            Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play", tint = Soft)
        }
        Text("%02d:%02d.%d".format(position / 60000, position / 1000 % 60, position / 100 % 10),
            color = Color.White)
        Spacer(Modifier.width(12.dp))
        Button(enabled = vocal != null, onClick = { export.launch("J3R3MY song.wav") }) { Text("Export song") }
    }
    listOf("Vocals" to vocal, "Beats" to beat).forEachIndexed { i, (name, clip) ->
        Row(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(10.dp)).background(Panel)) {
            Column(Modifier.width(112.dp).padding(6.dp)) {
                Text(name, color = Color.White)
                Slider(volumes[i], { v ->
                    volumes = volumes.mapIndexed { j, old -> if (j == i) v else old }
                    applyGains()
                })
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("M" to muted[i], "S" to (solo == i)).forEach { (label, on) ->
                        TextButton(
                            modifier = Modifier.size(46.dp, 36.dp).background(
                                if (on) Color(0xFF55555C) else Night, RoundedCornerShape(8.dp)),
                            contentPadding = PaddingValues(0.dp),
                            onClick = {
                                if (label == "M") muted = muted.mapIndexed { j, old -> if (j == i) !old else old }
                                else solo = if (solo == i) -1 else i
                                applyGains()
                            }
                        ) { Text(label, color = Color.White) }
                    }
                }
            }
            val peaks = remember(clip) {
                if (clip == null) emptyList() else List(160) { b ->
                    var top = 0
                    val from = (clip.samples.size.toLong() * b / 160).toInt()
                    val to = (clip.samples.size.toLong() * (b + 1) / 160).toInt()
                    for (s in from until to) top = max(top, abs(clip.samples[s].toInt()))
                    top / 32768f
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()
                .background(if (i == 0) Color(0xFF3A3A40) else Color(0xFF2C2C31))
                .pointerInput(total) {
                    detectTapGestures { seek((it.x / size.width * total).toInt()) }
                }) {
                Canvas(Modifier.fillMaxSize()) {
                    val width = size.width * (clip?.millis ?: 0) / total
                    peaks.forEachIndexed { b, peak ->
                        val x = width * b / peaks.size
                        val h = max(size.height * peak * 0.9f, 1f)
                        drawLine(if (i == 0) Soft else Accent, Offset(x, (size.height - h) / 2),
                            Offset(x, (size.height + h) / 2), width / peaks.size * 0.8f)
                    }
                    val head = size.width * position / total
                    drawLine(Color.White, Offset(head, 0f), Offset(head, size.height), 2.dp.toPx())
                }
                if (i == 1 && !beatFile.exists()) {
                    TextButton(onClick = { picker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.align(Alignment.Center)) { Text("+ Add beat") }
                }
            }
        }
    }
    if (beatFile.exists()) OutlinedButton(onClick = { pause(); picker.launch(arrayOf("audio/*")) }) {
        Text("Change beat")
    }
    if (message.isNotEmpty()) Text(message, color = Soft, fontSize = 12.sp)
}
