package com.muppets.tuner

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** How far each string was from pitch in a strum; null = couldn't hear it. */
data class StrumResult(val cents: List<Double?>) {
    val found: Int get() = cents.count { it != null }
    fun passes(i: Int): Boolean = cents[i]?.let { abs(it) <= PASS_CENTS } ?: false
    val allInTune: Boolean get() = cents.indices.all { passes(it) }

    companion object {
        /** Looser than the needle's ±5: strummed strings ring a touch sharp. */
        const val PASS_CENTS = 12.0
    }
}

/**
 * Checks all six open strings at once from one strum. The single-note
 * detector can't do chords, so this uses an FFT and, since it knows which six
 * pitches to expect, just measures the spectral peak near each one.
 *
 * Some strings' overtones land on other strings' notes (low E's 3rd ≈ B, its
 * 4th ≈ high e), so B and high e are measured by their 2nd harmonic, which
 * nothing else shares strongly.
 */
class StrumChecker(private val sampleRate: Int) {
    private val n = 1 shl 17                  // ~0.34 Hz per bin at 44.1 kHz
    private val re = DoubleArray(n)
    private val im = DoubleArray(n)
    private val db = DoubleArray(n / 2 + 1)

    /**
     * [segment]: about a second of audio starting ~0.4 s after the strum (once
     * the initial sharp "twang" has settled). Returns null if fewer than
     * [MIN_STRINGS] strings are audible, i.e. it wasn't a strum.
     */
    fun check(segment: FloatArray): StrumResult? {
        val len = min(segment.size, n)
        re.fill(0.0)
        im.fill(0.0)
        for (i in 0 until len) re[i] = segment[i] * (0.5 - 0.5 * cos(2 * PI * i / (len - 1)))
        fft(re, im)
        for (k in db.indices) db[k] = 10 * log10(re[k] * re[k] + im[k] * im[k] + 1e-24)

        val result = StrumResult(STANDARD_TUNING.indices.map { measure(it) })
        return if (result.found >= MIN_STRINGS) result else null
    }

    private fun measure(stringIndex: Int): Double? {
        val target = STANDARD_TUNING[stringIndex].frequency
        val harmonics = if (stringIndex >= 4) intArrayOf(2) else intArrayOf(1, 2)
        var bestProminence = MIN_PROMINENCE_DB
        var bestCents: Double? = null
        for (h in harmonics) {
            val peak = peakNear(target * h) ?: continue
            if (peak.second >= bestProminence) {
                bestProminence = peak.second
                bestCents = centsBetween(peak.first / h, target)
            }
        }
        return bestCents
    }

    /** (interpolated frequency, dB above local median) of the peak near [f]. */
    private fun peakNear(f: Double): Pair<Double, Double>? {
        val lo = bin(f * 2.0.pow(-SEARCH_CENTS / 1200))
        val hi = bin(f * 2.0.pow(SEARCH_CENTS / 1200)) + 1
        var i = lo
        for (k in lo..hi) if (db[k] > db[i]) i = k
        if (i == lo || i == hi) return null   // still climbing at the edge: real peak is further away

        val a = db[i - 1]; val b = db[i]; val c = db[i + 1]
        val denom = a - 2 * b + c
        val p = if (denom != 0.0) 0.5 * (a - c) / denom else 0.0
        val freq = (i + p) * sampleRate / n

        val around = db.copyOfRange(bin(f * 2.0.pow(-1.0 / 12)), bin(f * 2.0.pow(1.0 / 12)))
        around.sort()
        return freq to (b - around[around.size / 2])
    }

    private fun bin(f: Double) = (f * n / sampleRate).toInt()

    /** In-place iterative radix-2 FFT. */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2 * PI / len
            val wr = cos(ang); val wi = sin(ang)
            val half = len / 2
            var start = 0
            while (start < n) {
                var cr = 1.0; var ci = 0.0
                for (k in 0 until half) {
                    val a = start + k; val b = a + half
                    val xr = re[b] * cr - im[b] * ci
                    val xi = re[b] * ci + im[b] * cr
                    re[b] = re[a] - xr; im[b] = im[a] - xi
                    re[a] += xr; im[a] += xi
                    val t = cr * wr - ci * wi
                    ci = cr * wi + ci * wr
                    cr = t
                }
                start += len
            }
            len = len shl 1
        }
    }

    companion object {
        const val MIN_STRINGS = 5             // a single low E only lights up 3
        const val MIN_PROMINENCE_DB = 25.0
        const val SEARCH_CENTS = 80.0
        const val SKIP_SECONDS = 0.4          // let the strum settle first
        const val MEASURE_SECONDS = 1.0
    }
}
