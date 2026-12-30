package com.j3r3my.studio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Turns a WAV made by this app (16-bit, 44-byte header) into a much smaller M4A
private fun wavToM4a(wav: ByteArray, out: File) {
    require(wav.size > 44 && String(wav, 0, 4) == "RIFF")
    val header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    val channels = header.getShort(22).toInt()
    val rate = header.getInt(24)
    require(header.getShort(34).toInt() == 16)
    val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels)
    format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
    format.setInteger(MediaFormat.KEY_BIT_RATE, 192000)
    format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
    val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
    val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val frame = 2 * channels
        var at = 44
        var inputDone = false
        var track = -1
        while (true) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(10000)
                if (i >= 0) {
                    val buffer = codec.getInputBuffer(i)!!
                    val n = min(buffer.capacity(), wav.size - at) / frame * frame
                    val time = (at - 44L) / frame * 1_000_000 / rate
                    buffer.clear()
                    buffer.put(wav, at, n)
                    at += n
                    inputDone = n == 0
                    codec.queueInputBuffer(i, 0, n, time,
                        if (inputDone) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (o >= 0) {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                    muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
        muxer.stop()
    } finally {
        codec.release()
        muxer.release()
    }
}

@Composable
fun Compress() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<Uri?>(null) }
    var message by remember { mutableStateOf("") }

    val save = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/mp4")
    ) { target ->
        val source = picked
        if (target != null && source != null) scope.launch {
            message = "Making a smaller copy\u2026"
            message = try {
                withContext(Dispatchers.IO) {
                    val temp = File(context.cacheDir, "small.m4a")
                    val wav = context.contentResolver.openInputStream(source)!!.use { it.readBytes() }
                    wavToM4a(wav, temp)
                    context.contentResolver.openOutputStream(target)!!.use { out ->
                        temp.inputStream().use { it.copyTo(out) }
                    }
                    temp.delete()
                }
                "Small copy saved."
            } catch (e: Throwable) {
                "Couldn't convert it. Pick a WAV exported by this app."
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            picked = uri
            save.launch("J3R3MY song.m4a")
        }
    }

    TextButton(onClick = { pick.launch(arrayOf("audio/*")) }) { Text("Make a small M4A from a WAV") }
    if (message.isNotEmpty()) Text(message, color = Soft)
}
