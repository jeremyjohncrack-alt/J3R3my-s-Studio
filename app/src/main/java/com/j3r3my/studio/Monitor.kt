package com.j3r3my.studio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.concurrent.thread

// Plays the mic straight into the headphones
class Monitor(context: Context) {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    @Volatile private var running = false
    private var worker: Thread? = null

    // Without headphones the speaker would feed back into the mic
    fun headphones() = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
    }

    @SuppressLint("MissingPermission")
    fun start(lost: () -> Unit): Boolean {
        stop()
        return try {
            val rate = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toInt() ?: 44100
            val inSize = AudioRecord.getMinBufferSize(
                rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val outSize = AudioTrack.getMinBufferSize(
                rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val input = AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, inSize)
            val output = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(outSize)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            input.startRecording()
            output.play()
            running = true
            worker = thread {
                val buffer = ShortArray(256)
                var blocks = 0
                try {
                    while (running) {
                        val n = input.read(buffer, 0, buffer.size)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        if (++blocks % 50 == 0 && !headphones()) break
                    }
                } finally {
                    input.release()
                    output.release()
                    if (running) {
                        running = false
                        lost()
                    }
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun stop() {
        running = false
        worker?.join(500)
        worker = null
    }
}
