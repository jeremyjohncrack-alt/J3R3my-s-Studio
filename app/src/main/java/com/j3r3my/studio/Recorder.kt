package com.j3r3my.studio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.media.ToneGenerator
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.sin

private class Audio(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var file: File? = null
    private var beat: MediaPlayer? = null
    // The same file the Studio tab uses
    val beatFile = File(context.filesDir, "beat.track")

    fun loadBeat(): Boolean {
        beat?.release()
        beat = if (!beatFile.exists()) null else
            try { MediaPlayer.create(context, Uri.fromFile(beatFile)) } catch (e: Exception) { null }
        beat?.isLooping = true
        return beat != null
    }

    fun removeBeat() {
        beat?.release()
        beat = null
        beatFile.delete()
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
fun RecorderPanel(page: String, go: (String) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val audio = remember { Audio(context.applicationContext) }
    var recording by remember { mutableStateOf(false) }
    var takes by remember { mutableStateOf(audio.takes()) }
    var levels by remember { mutableStateOf(List(72) { 0f }) }
    var message by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    var millis by remember { mutableStateOf(0L) }
    var volume by remember { mutableStateOf(0.7f) }
    var count by remember { mutableStateOf(0) }
    var countIn by remember { mutableStateOf(true) }
    var withBeat by remember { mutableStateOf(true) }
    var pitch by remember { mutableStateOf(1f) }
    var hasBeat by remember {
        mutableStateOf(audio.loadBeat().also { audio.beatVolume(0.7f) })
    }
    var autoTune by remember { mutableStateOf(true) }
    var reverbOn by remember { mutableStateOf(Dsp.reverb > 0f) }
    var echoOn by remember { mutableStateOf(Dsp.echo > 0f) }
    var tuning by remember { mutableStateOf(false) }
    var tuned by remember { mutableStateOf<File?>(null) }
    var version by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val beep = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull() }
    val monitor = remember { Monitor(context.applicationContext) }
    var monitoring by remember { mutableStateOf(false) }

    fun toggleMonitor() {
        if (monitoring) {
            monitor.stop()
            monitoring = false
            message = ""
        } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED) {
            message = "Tap record once to allow the microphone first."
        } else if (!monitor.headphones()) {
            message = "Plug in headphones to use Monitor."
        } else {
            monitoring = monitor.start {
                view.post {
                    monitoring = false
                    message = "Monitor turned off."
                }
            }
            message = if (monitoring) "Monitor on. Wired headphones have the least delay."
            else "This phone couldn't start Monitor."
        }
    }
    fun tune(take: File) {
        val out = File(take.parentFile, "${take.nameWithoutExtension}.wav")
        tuning = true
        tuned = null
        message = ""
        scope.launch {
            try {
                withContext(Dispatchers.Default) { makeStudioVersion(take, out) }
                tuned = out
                version++
            } catch (e: Throwable) {
                message = "Couldn't tune that take. Try a shorter one."
            }
            tuning = false
        }
    }
    fun start() {
        millis = 0L
        paused = false
        tuned = null
        recording = audio.start()
        message = if (recording) "" else "Couldn't start the mic. Close other audio apps and try again."
    }
    fun begin() {
        audio.stopPlayback()
        if (countIn) count = 3 else start()
    }
    fun stop() {
        count = 0
        val wasRecording = recording
        val before = takes
        audio.stop()
        recording = false
        paused = false
        takes = audio.takes()
        val new = takes.firstOrNull { it !in before }
        if (wasRecording && autoTune && new != null) tune(new)
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) {
            begin()
        } else {
            message = "Allow microphone access in your phone's Settings to record."
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        audio.beatFile.outputStream().use { input.copyTo(it) }
                    }
                }
                hasBeat = audio.loadBeat()
                audio.beatVolume(volume)
                message = if (hasBeat) "Beat loaded. Wear headphones." else "Couldn't open that audio file."
            } catch (e: Exception) {
                message = "Couldn't import that beat."
            }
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
            beep?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            delay(1000)
            if (count == 1) start()
            count--
        }
    }
    // Keep the screen on during a take
    DisposableEffect(recording) {
        view.keepScreenOn = recording
        onDispose { view.keepScreenOn = false }
    }
    DisposableEffect(Unit) {
        val lifecycle = (context as ComponentActivity).lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                stop()
                audio.stopPlayback()
                monitor.stop()
                monitoring = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            monitor.stop()
            audio.release()
            beep?.release()
        }
    }

    Header()
    if (page == "Home") {
        Hero()
        Canvas(Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(14.dp)).background(Panel)) {
            val step = size.width / (levels.size + 1)
            levels.forEachIndexed { i, level ->
                // Resting shape until you record
                val shown = if (recording) level else 0.6f * abs(sin(i * 0.9f) * sin(i * 0.23f))
                val h = size.height * (0.04f + 0.9f * shown)
                val x = (i + 1) * step
                drawLine(Accent, Offset(x, (size.height - h) / 2),
                    Offset(x, (size.height + h) / 2), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            SideToggle("Auto-Tune", Icons.Default.GraphicEq, autoTune, Modifier.weight(1f)) {
                autoTune = !autoTune
            }
            FilledIconButton(
                onClick = {
                    if (recording || count > 0) stop()
                    else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                        PackageManager.PERMISSION_GRANTED) begin()
                    else permission.launch(Manifest.permission.RECORD_AUDIO)
                },
                enabled = !tuning,
                modifier = Modifier.size(88.dp).border(4.dp, Soft, CircleShape)
            ) {
                Icon(if (recording) Icons.Default.Stop else Icons.Default.Mic,
                    if (recording) "Stop" else "Record", Modifier.size(42.dp))
            }
            SideToggle("Monitor", Icons.Default.Headphones, monitoring, Modifier.weight(1f)) {
                toggleMonitor()
            }
        }
        val status = when {
            recording -> "%s %d:%02d".format(
                if (paused) "Paused" else "Recording", millis / 60000, millis / 1000 % 60)
            count > 0 -> "Starting in $count\u2026 tap to cancel"
            tuning -> "Tuning your take\u2026"
            else -> "Tap to Record"
        }
        Text(status, color = Color.White, fontSize = 13.sp)
        if (recording) OutlinedButton(onClick = { paused = !paused; audio.pause(paused) }) {
            Text(if (paused) "Resume" else "Pause")
        }
        tuned?.let { file ->
            Button(onClick = {
                message = if (audio.play(file, 1f, hasBeat)) "" else "Couldn't play the tuned take."
            }) { Text("Play tuned take") }
        }
        if (message.isNotEmpty()) Text(message, color = Soft, fontSize = 12.sp)

        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(8.dp)) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoFixHigh, null, tint = Soft)
                Text("  Voice Effects", Modifier.weight(1f), color = Color.White)
                Text("See All >", color = Accent, fontSize = 12.sp,
                    modifier = Modifier.clickable { go("Studio") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tile("Auto-Tune", Icons.Default.GraphicEq, autoTune, Modifier.weight(1f)) {
                    autoTune = !autoTune
                }
                Tile("Reverb", Icons.Default.ViewInAr, reverbOn, Modifier.weight(1f)) {
                    reverbOn = !reverbOn
                    Dsp.reverb = if (reverbOn) 0.05f else 0f
                }
                Tile("Echo", Icons.Default.Sensors, echoOn, Modifier.weight(1f)) {
                    echoOn = !echoOn
                    Dsp.echo = if (echoOn) 0.25f else 0f
                }
                listOf(
                    "EQ" to Icons.Default.Tune, "Compress" to Icons.Default.Equalizer,
                    "Denoise" to Icons.Default.Grain
                ).forEach { (name, icon) ->
                    Tile(name, icon, true, Modifier.weight(1f)) {
                        message = "$name is always on in the tuned version."
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile(if (hasBeat) "Change Beat" else "Import Beat", Icons.Default.MusicNote, false, Modifier.weight(1f)) {
                if (!recording) picker.launch(arrayOf("audio/*"))
            }
            Tile("Multi-Track", Icons.Default.Layers, false, Modifier.weight(1f)) {
                go("Studio")
            }
            Tile("Save Project", Icons.Default.Save, false, Modifier.weight(1f)) {
                message = "Takes save automatically in My Recordings."
            }
        }
        if (hasBeat && !recording && count == 0) TextButton(onClick = {
            audio.removeBeat()
            hasBeat = false
            message = "Beat removed."
        }) { Text("Remove beat") }
    } else if (page == "My Recordings") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("3-second count-in  ", color = Color.White)
            Switch(countIn, { countIn = it })
        }
        if (hasBeat) {
            Text("Beat volume", color = Color.White)
            Slider(volume, { volume = it; audio.beatVolume(it) })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Play takes with beat  ", color = Color.White)
                Switch(withBeat, { withBeat = it })
            }
        }
        Text("Playback voice", color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Deep" to 0.8f, "Normal" to 1f, "High" to 1.25f).forEach { (label, value) ->
                FilterChip(pitch == value, { pitch = value }, { Text(label) })
            }
        }
        TextButton(onClick = { audio.stopPlayback() }) { Text("Stop playback") }
        if (message.isNotEmpty()) Text(message, color = Soft)
        if (takes.isEmpty()) Text("No recordings yet.", color = Accent)
        takes.forEach { take ->
            key(take.path, version) {
                TakeRow(take, !recording && count == 0,
                    play = { message = if (audio.play(take, pitch, withBeat)) "" else "Couldn't play that take." },
                    changed = { takes = audio.takes() },
                    beforeChange = { audio.stopPlayback() },
                    report = { message = it })
            }
        }
    } else {
        Text("Premium is coming later.", color = Accent)
    }
}

@Composable
private fun SideToggle(label: String, icon: ImageVector, on: Boolean, modifier: Modifier, tap: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Panel).clickable(onClick = tap).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(18.dp), tint = Soft)
            Text(" $label", color = Color.White, fontSize = 12.sp, maxLines = 1)
        }
        Switch(checked = on, onCheckedChange = { tap() })
    }
}
