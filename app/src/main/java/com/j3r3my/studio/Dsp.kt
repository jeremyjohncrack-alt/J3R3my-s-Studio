package com.j3r3my.studio

import kotlin.math.*

object Dsp {
    // Edit settings, chosen on the Studio tab
    var strength = 1f
    var key = -1 // -1 = every semitone, 0 = C ... 11 = B
    var minor = false
    var reverb = 0.05f
    var echo = 0f
    var bass = 0f // EQ, lows
    var treble = 0.35f // EQ, highs
    var compression = 0.66f

    fun process(input: FloatArray, sr: Int): FloatArray {
        val x = input.copyOf()
        highPass(x, sr)
        gate(x, sr)
        val y = tune(x, sr)
        polish(y, sr)
        return y
    }

    // Removes rumble below about 80 Hz
    private fun highPass(x: FloatArray, sr: Int) {
        val a = exp(-2.0 * PI * 80 / sr).toFloat()
        repeat(2) {
            var prevIn = 0f
            var out = 0f
            for (i in x.indices) {
                out = a * (out + x[i] - prevIn)
                prevIn = x[i]
                x[i] = out
            }
        }
    }

    // Turns down background noise between phrases
    private fun gate(x: FloatArray, sr: Int) {
        var peak = 0f
        for (v in x) peak = max(peak, abs(v))
        val threshold = peak * 0.03f
        val release = exp(-1.0 / (0.08 * sr)).toFloat()
        var env = 0f
        var gain = 1f
        for (i in x.indices) {
            env = max(abs(x[i]), env * release)
            gain += ((if (env > threshold) 1f else 0.15f) - gain) * 0.005f
            x[i] *= gain
        }
    }

    // Length of one pitch cycle in samples, or 0 if there's no clear note
    fun period(x: FloatArray, start: Int, sr: Int): Int {
        val size = 1024
        val minLag = sr / 800
        val maxLag = sr / 70
        if (start + size + maxLag >= x.size) return 0
        val score = FloatArray(maxLag + 1)
        var best = 0f
        for (lag in minLag..maxLag) {
            var ab = 0f
            var aa = 0f
            var bb = 0f
            for (i in start until start + size step 2) {
                val a = x[i]
                val b = x[i + lag]
                ab += a * b
                aa += a * a
                bb += b * b
            }
            score[lag] = if (aa > 0.001f && bb > 0f) ab / sqrt(aa * bb) else 0f
            best = max(best, score[lag])
        }
        if (best < 0.6f) return 0
        // First strong peak, so we don't jump down an octave
        var lag = minLag
        while (lag < maxLag && score[lag] < best * 0.9f) lag++
        while (lag < maxLag && score[lag + 1] > score[lag]) lag++
        return lag
    }

    // The note to pull towards, in the chosen key
    private fun target(note: Double): Int {
        val base = round(note).toInt()
        if (key < 0) return base
        val scale = if (minor) listOf(0, 2, 3, 5, 7, 8, 10) else listOf(0, 2, 4, 5, 7, 9, 11)
        return (base - 2..base + 2)
            .filter { ((it - key) % 12 + 12) % 12 in scale }
            .minByOrNull { abs(it - note) } ?: base
    }

    // Pitch-synchronous overlap-add
    fun tune(x: FloatArray, sr: Int): FloatArray {
        val hop = 512
        val periods = IntArray(x.size / hop + 1) { period(x, it * hop, sr) }
        val marks = ArrayList<Int>()
        var m = 0
        while (m < x.size) {
            marks.add(m)
            val p = periods[m / hop]
            if (p == 0) {
                m += 256
            } else {
                // Line the next mark up with the loudest point of the cycle
                var next = m + p
                for (i in m + p * 4 / 5..m + p * 6 / 5) {
                    if (i < x.size && next < x.size && x[i] > x[next]) next = i
                }
                m = next
            }
        }
        val out = FloatArray(x.size)
        val weight = FloatArray(x.size)
        var s = 0.0
        var k = 0
        while (s < x.size) {
            while (k + 1 < marks.size && abs(marks[k + 1] - s) <= abs(marks[k] - s)) k++
            val p = periods[min(s.toInt() / hop, periods.lastIndex)]
            var half = 256
            var step = 256.0
            if (p > 0) {
                // MIDI note numbers: 69 = A, multiples of 12 = C
                val note = 69 + 12 * log2(sr.toDouble() / p / 440)
                half = p
                step = p / 2.0.pow((target(note) - note) * strength / 12)
            }
            for (j in -half until half) {
                val from = marks[k] + j
                val to = s.toInt() + j
                if (from in x.indices && to in x.indices) {
                    val w = (0.5 + 0.5 * cos(PI * j / half)).toFloat()
                    out[to] += x[from] * w
                    weight[to] += w
                }
            }
            s += step
        }
        for (i in out.indices) if (weight[i] > 0.001f) out[i] /= weight[i]
        return out
    }

    // Compression, EQ, echo, reverb, then level
    private fun polish(x: FloatArray, sr: Int) {
        val attack = exp(-1.0 / (0.005 * sr)).toFloat()
        val release = exp(-1.0 / (0.12 * sr)).toFloat()
        var peak = 0.0001f
        for (v in x) peak = max(peak, abs(v))
        val air = exp(-2.0 * PI * 3500 / sr).toFloat()
        val warm = exp(-2.0 * PI * 200 / sr).toFloat()
        val combs = intArrayOf(1557, 1617, 1491).map { FloatArray(it * sr / 44100) }
        val delay = FloatArray(sr * 28 / 100)
        var env = 0f
        var low = 0f
        var lows = 0f
        var top = 0.0001f
        for (i in x.indices) {
            var v = x[i] / peak
            val c = if (abs(v) > env) attack else release
            env = abs(v) + c * (env - abs(v))
            if (env > 0.2f) v *= (0.2f / env).pow(compression)
            low = v + air * (low - v)
            lows = v + warm * (lows - v)
            v += (v - low) * treble + lows * bass
            val d = i % delay.size
            val repeated = delay[d]
            delay[d] = v + repeated * 0.35f
            v += repeated * echo
            var wet = 0f
            for (line in combs) {
                val n = i % line.size
                wet += line[n]
                line[n] = v + line[n] * 0.72f
            }
            x[i] = v + wet * reverb
            top = max(top, abs(x[i]))
        }
        for (i in x.indices) x[i] *= 0.89f / top
    }
}
