package com.j3r3my.studio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import java.io.File

private class Audio(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var file: File? = null
    private var beat: MediaPlayer? = null

    fun loadBeat(uri: Uri): Boolean {
        beat?.release()
        beat = try { MediaPlayer.create(context, uri) } catch (e: Exception) { null }
        beat?.isLooping = true
        return beat != null
    }

    fun takes(): List<File> = context.filesDir.listFiles { f -> f.extension == "m4a" }
        ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun start(): Boolean {
        stopPlayback()
        val out = File(context.filesDir, "take_${System.currentTimeMillis()}.m4a")
        @Suppress("DEPRECATION")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(192000)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = out
            beat?.seekTo(0)
            beat?.start()
            true
        } catch (e: Exception) {
            r.release()
            out.delete()
            false
        }
    }

    fun pause(paused: Boolean) {
        if (paused) {
            recorder?.pause()
            if (beat?.isPlaying == true) beat?.pause()
        } else {
            recorder?.resume()
            beat?.start()
        }
    }

    fun beatVolume(v: Float) { beat?.setVolume(v, v) }

    fun level(): Float = (recorder?.maxAmplitude ?: 0) / 32767f

    fun stop() {
        val r = recorder ?: return
        recorder = null
        if (beat?.isPlaying == true) beat?.pause()
        try { r.stop() } catch (e: RuntimeException) { file?.delete() }
        r.release()
    }

    fun play(take: File, pitch: Float, withBeat: Boolean): Boolean {
        stopPlayback()
        val p = MediaPlayer()
        return try {
            p.setDataSource(take.absolutePath)
            p.prepare()
            p.setOnCompletionListener { stopPlayback() }
            p.start()
            player = p
            p.playbackParams = PlaybackParams().setPitch(pitch)
            if (withBeat) { beat?.seekTo(0); beat?.start() }
            true
        } catch (e: Exception) {
            p.release()
            player = null
            false
        }
    }

    fun stopPlayback() {
        player?.release()
        player = null
        if (recorder == null && beat?.isPlaying == true) beat?.pause()
    }

    fun release() {
        stop()
        stopPlayback()
        beat?.release()
        beat = null
    }
}

@Composable
fun RecorderPanel() {
    val context = LocalContext.current
    val audio = remember { Audio(context.applicationContext) }
    var recording by remember { mutableStateOf(false) }
    var takes by remember { mutableStateOf(audio.takes()) }
    var levels by remember { mutableStateOf(List(64) { 0f }) }
    var message by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    var millis by remember { mutableStateOf(0L) }
    var volume by remember { mutableStateOf(0.7f) }
    var count by remember { mutableStateOf(0) }
    var countIn by remember { mutableStateOf(true) }
    var withBeat by remember { mutableStateOf(true) }
    var pitch by remember { mutableStateOf(1f) }
    var hasBeat by remember { mutableStateOf(false) }

    fun start() {
        millis = 0L
        paused = false
        recording = audio.start()
        message = if (recording) "" else "Couldn't start the mic. Close other audio apps and try again."
    }
    fun begin() {
        if (countIn) {
            audio.stopPlayback()
            count = 3
        } else {
            start()
        }
    }
    fun stop() {
        count = 0
        audio.stop()
        recording = false
        paused = false
        takes = audio.takes()
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) {
            begin()
        } else {
            message = "Allow microphone access in your phone's Settings to record."
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            hasBeat = audio.loadBeat(uri)
            audio.beatVolume(volume)
            message = if (hasBeat) "" else "Couldn't open that audio file."
        }
    }

    LaunchedEffect(recording, paused) {
        while (recording && !paused) {
            levels = levels.drop(1) + audio.level()
            delay(60)
            millis += 60
        }
    }

    LaunchedEffect(count) {
        if (count > 0) {
            delay(1000)
            if (count == 1) start()
            count--
        }
    }

    // Save the take if the app goes to the background
    DisposableEffect(Unit) {
        val lifecycle = (context as ComponentActivity).lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                stop()
                audio.stopPlayback()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            audio.release()
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF12101A))) {
            val step = size.width / (levels.size + 1)
            levels.forEachIndexed { i, level ->
                val h = size.height * (0.04f + 0.9f * level)
                val x = (i + 1) * step
                drawLine(Color(0xFF8B14FF), Offset(x, (size.height - h) / 2),
                    Offset(x, (size.height + h) / 2), 3.dp.toPx(), StrokeCap.Round)
            }
        }
        FilledIconButton(
            onClick = {
                if (recording || count > 0) stop()
                else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED) begin()
                else permission.launch(Manifest.permission.RECORD_AUDIO)
            },
            modifier = Modifier.size(96.dp).border(4.dp, Color(0xFFC9B8F5), CircleShape)
        ) {
            Icon(if (recording) Icons.Default.Stop else Icons.Default.Mic,
                if (recording) "Stop" else "Record", Modifier.size(44.dp))
        }
        val status = when {
            recording -> "%s %d:%02d".format(
                if (paused) "Paused" else "Recording", millis / 60000, millis / 1000 % 60)
            count > 0 -> "Starting in $count… tap to cancel"
            else -> "Tap to record"
        }
        Text(status, color = Color.White)
        if (recording) OutlinedButton(onClick = { paused = !paused; audio.pause(paused) }) {
            Text(if (paused) "Resume" else "Pause")
        }
        if (hasBeat) {
            Text("Beat volume", color = Color.White)
            Slider(volume, { volume = it; audio.beatVolume(it) })
        }
        if (!recording) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("3-second count-in  ", color = Color.White)
                Switch(countIn, { countIn = it })
            }
            if (takes.isNotEmpty()) {
                Text("Playback voice", color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Deep" to 0.8f, "Normal" to 1f, "High" to 1.25f).forEach { (label, value) ->
                        FilterChip(pitch == value, { pitch = value }, { Text(label) })
                    }
                }
                if (hasBeat) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Play takes with beat  ", color = Color.White)
                    Switch(withBeat, { withBeat = it })
                }
                TextButton(onClick = { audio.stopPlayback() }) { Text("Stop playback") }
            }
        }
        if (message.isNotEmpty()) Text(message, color = Color(0xFFFF8A8A))

        OutlinedButton(enabled = !recording, onClick = { picker.launch(arrayOf("audio/*")) }) {
            Icon(Icons.Default.MusicNote, null)
            Text(if (hasBeat) "Change beat (wear headphones)" else "Import beat")
        }

        takes.forEach { take ->
            key(take.path) {
                TakeRow(take, !recording && count == 0,
                    play = { message = if (audio.play(take, pitch, withBeat)) "" else "Couldn't play that take." },
                    changed = { takes = audio.takes() },
                    beforeChange = { audio.stopPlayback() },
                    report = { message = it })
            }
        }
    }
}
