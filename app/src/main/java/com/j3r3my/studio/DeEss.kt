package com.j3r3my.studio

import kotlin.math.*

// Turns down harsh "s" sounds
fun deEss(x: FloatArray, sr: Int): FloatArray {
    val a = exp(-2.0 * PI * 5000 / sr).toFloat()
    val release = exp(-1.0 / (0.01 * sr)).toFloat()
    var low = 0f
    var all = 0f
    var sharp = 0f
    return FloatArray(x.size) {
        low = x[it] + a * (low - x[it])
        val high = x[it] - low
        all = max(abs(x[it]), all * release)
        sharp = max(abs(high), sharp * release)
        val ratio = sharp / (all + 1e-6f)
        low + high * if (ratio > 0.4f) max(0.4f, 0.4f / ratio) else 1f
    }
}
