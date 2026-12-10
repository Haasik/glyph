package com.example.glyph

import kotlin.math.*

class SpectrumAnalyzer(
    private val bands: Int,
    sampleRate: Int,
    private val n: Int = 1024
) {
    companion object {
        /** Pod touto hlasitostí je „ticho". */
        const val NOISE_GATE = 6000f

        /** Nejnižší „strop" v dB, aby se tiché šumy nezesilovaly. */
        const val FLOOR_DB = 85f

        /** Kolik váhy má strop konkrétního pásma (zbytek je společný strop). 0..1 */
        const val BAND_WEIGHT = 0.6f
    }

    private val re = FloatArray(n)
    private val im = FloatArray(n)
    private val window = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / (n - 1))).toFloat() }
    private val edges = IntArray(bands + 1)
    private val levels = FloatArray(bands)
    private val bandPeak = FloatArray(bands)
    private var peakDb = 0f

    init {
        val fMin = 60.0
        val fMax = 10000.0
        for (i in 0..bands) {
            val f = fMin * (fMax / fMin).pow(i.toDouble() / bands)
            var bin = (f * n / sampleRate).roundToInt()
            if (i > 0 && bin <= edges[i - 1]) bin = edges[i - 1] + 1
            edges[i] = bin.coerceAtMost(n / 2)
        }
    }

    fun process(samples: ShortArray): FloatArray {
        for (i in 0 until n) {
            re[i] = samples[i] * window[i]
            im[i] = 0f
        }
        fft()

        var frameMaxMag = 0f
        var frameMaxDb = -100f
        val db = FloatArray(bands)
        for (b in 0 until bands) {
            val lo = edges[b]
            val hi = max(edges[b + 1], lo + 1).coerceAtMost(n / 2)
            var sum = 0f
            for (k in lo until hi) sum += hypot(re[k], im[k])
            val mag = sum / (hi - lo)
            frameMaxMag = max(frameMaxMag, mag)
            db[b] = 20f * log10(mag + 1f)
            frameMaxDb = max(frameMaxDb, db[b])
        }

        if (frameMaxMag < NOISE_GATE) {
            for (b in 0 until bands) levels[b] *= 0.8f
            return levels
        }

        peakDb = max(frameMaxDb, peakDb - 0.15f)
        val range = GlyphSettings.rangeDb

        for (b in 0 until bands) {
            bandPeak[b] = max(db[b], bandPeak[b] - 0.12f)
            val ref = max(BAND_WEIGHT * bandPeak[b] + (1f - BAND_WEIGHT) * peakDb, FLOOR_DB)
            val x = ((db[b] - (ref - range)) / range).coerceIn(0f, 1f)
            val target = x.pow(1.6f)
            levels[b] = if (target > levels[b]) {
                levels[b] + (target - levels[b]) * 0.7f
            } else {
                max(target, levels[b] * 0.85f)
            }
        }
        return levels
    }

    private fun fft() {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang).toFloat()
            val wi = sin(ang).toFloat()
            var i = 0
            while (i < n) {
                var cr = 1f
                var ci = 0f
                for (k in 0 until len / 2) {
                    val a = i + k
                    val b = i + k + len / 2
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val ncr = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = ncr
                }
                i += len
            }
            len = len shl 1
        }
    }
}