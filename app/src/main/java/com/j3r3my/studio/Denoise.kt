package com.j3r3my.studio

import kotlin.math.*

// Learns the background noise from the quietest moments, then subtracts it
object Denoise {
    private const val N = 1024
    private const val HOP = 256

    private fun fft(re: FloatArray, im: FloatArray) {
        var j = 0
        for (i in 1 until N) {
            var bit = N / 2
            while (j and bit != 0) {
                j = j xor bit
                bit = bit / 2
            }
            j = j or bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var len = 2
        while (len <= N) {
            for (k in 0 until len / 2) {
                val c = cos(-2 * PI * k / len).toFloat()
                val s = sin(-2 * PI * k / len).toFloat()
                for (a in k until N step len) {
                    val b = a + len / 2
                    val x = re[b] * c - im[b] * s
                    val y = re[b] * s + im[b] * c
                    re[b] = re[a] - x
                    im[b] = im[a] - y
                    re[a] += x
                    im[a] += y
                }
            }
            len *= 2
        }
    }

    fun clean(x: FloatArray): FloatArray {
        if (x.size < N * 20) return x
        val window = FloatArray(N) { (0.5 - 0.5 * cos(2 * PI * it / N)).toFloat() }
        val frames = (x.size - N) / HOP + 1
        val energy = FloatArray(frames) { f ->
            var sum = 0f
            for (i in 0 until N) sum += x[f * HOP + i] * x[f * HOP + i]
            sum
        }
        // Ignore pure digital silence when learning the noise
        val order = (0 until frames).filter { energy[it] > 1e-7f }.sortedBy { energy[it] }
        if (order.size < 20) return x
        val quiet = order.take(max(10, order.size / 10))
        // No real pause in the take: leave it alone instead of eating the voice
        if (energy[quiet.last()] > energy[order[order.size * 9 / 10]] * 0.1f) return x

        val re = FloatArray(N)
        val im = FloatArray(N)
        fun load(f: Int) {
            for (i in 0 until N) {
                re[i] = x[f * HOP + i] * window[i]
                im[i] = 0f
            }
            fft(re, im)
        }
        val noise = FloatArray(N)
        for (f in quiet) {
            load(f)
            for (k in 0 until N) noise[k] += hypot(re[k], im[k]) / quiet.size
        }
        val out = FloatArray(x.size)
        val weight = FloatArray(x.size)
        val last = FloatArray(N) { 1f }
        for (f in 0 until frames) {
            load(f)
            for (k in 0 until N) {
                val mag = hypot(re[k], im[k])
                val wanted = max(0.1f, 1f - 2f * noise[k] / (mag + 1e-9f))
                // Smoothing avoids watery-sounding artifacts
                last[k] = max(wanted, last[k] * 0.7f)
                re[k] *= last[k]
                im[k] *= -last[k]
            }
            fft(re, im) // conjugate + FFT = inverse FFT
            for (i in 0 until N) {
                val at = f * HOP + i
                out[at] += re[i] / N * window[i]
                weight[at] += window[i] * window[i]
            }
        }
        for (i in out.indices) out[i] = if (weight[i] > 0.01f) out[i] / weight[i] else x[i] * 0.1f
        return out
    }
}
