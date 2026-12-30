package com.j3r3my.studio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

// Reads a take, processes the vocal and writes a WAV file next to it
fun makeStudioVersion(take: File, out: File) {
    val extractor = MediaExtractor()
    extractor.setDataSource(take.absolutePath)
    val format = extractor.getTrackFormat(0)
    extractor.selectTrack(0)
    var sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
    var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
    val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    var samples = FloatArray(sr * 30)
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
                sr = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else if (o >= 0) {
                val pcm = codec.getOutputBuffer(o)!!
                pcm.position(info.offset)
                pcm.limit(info.offset + info.size)
                val shorts = pcm.order(ByteOrder.nativeOrder()).asShortBuffer()
                val frames = shorts.remaining() / channels
                require(count + frames <= sr * 300) { "Take is longer than 5 minutes" }
                if (count + frames > samples.size) samples = samples.copyOf((count + frames) * 2)
                for (f in 0 until frames) samples[count++] = shorts.get(f * channels) / 32768f
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        }
    } finally {
        codec.release()
        extractor.release()
    }
    val cleaned = deEss(Denoise.clean(samples.copyOf(count)), sr)
    writeWav(out, Dsp.process(cleaned, sr), sr)
}

private fun writeWav(file: File, x: FloatArray, sr: Int) {
    val data = x.size * 2
    val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray())
    b.putInt(16).putShort(1).putShort(1).putInt(sr).putInt(sr * 2).putShort(2).putShort(16)
    b.put("data".toByteArray()).putInt(data)
    for (v in x) b.putShort((v.coerceIn(-1f, 1f) * 32767).toInt().toShort())
    val temp = File(file.path + ".tmp")
    temp.writeBytes(b.array())
    check(temp.renameTo(file))
}
