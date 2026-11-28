package com.muppets.tuner

import kotlin.math.ceil
import kotlin.math.floor

/**
 * YIN pitch detector (de Cheveigné & Kawahara, 2002).
 *
 * Finds the period of a signal by asking "how similar is the signal to itself
 * shifted by tau samples?" for every candidate tau, and picking the first
 * shift where it's very similar. Unlike an FFT peak, this doesn't get fooled
 * when a harmonic is louder than the fundamental (common for the low E).
 *
 * Not thread-safe: reuses internal buffers between calls.
 */
class YinPitchDetector(
    private val sampleRate: Int,
    private val windowSize: Int,
    minFrequency: Double = 70.0,
    maxFrequency: Double = 400.0,
    private val threshold: Double = 0.15,
) {
    private val tauMin = floor(sampleRate / maxFrequency).toInt()
    private val tauMax = ceil(sampleRate / minFrequency).toInt()

    // Samples compared at each lag. We compute lags up to tauMax + 1 (for
    // interpolation), so the furthest sample read is compare + tauMax + 1.
    private val compare = windowSize - tauMax - 1

    private val diff = DoubleArray(tauMax + 2)   // raw difference d(tau)
    private val cmnd = DoubleArray(tauMax + 2)   // normalised d'(tau)

    init {
        require(compare >= tauMax) {
            "window of $windowSize samples is too short for ${minFrequency}Hz at ${sampleRate}Hz"
        }
    }

    /** Returns the fundamental frequency in Hz, or null if no clear pitch. */
    fun detect(samples: FloatArray): Double? {
        require(samples.size >= windowSize)

        // Step 1: difference function d(tau) = sum (x[j] - x[j + tau])^2
        for (tau in 1..tauMax + 1) {
            var sum = 0.0
            for (j in 0 until compare) {
                val d = samples[j] - samples[j + tau]
                sum += d * d
            }
            diff[tau] = sum
        }

        // Step 2: cumulative mean normalised difference. Makes the threshold
        // meaningful regardless of loudness, and suppresses the trivial dip at
        // tau = 0.
        cmnd[0] = 1.0
        var running = 0.0
        for (tau in 1..tauMax + 1) {
            running += diff[tau]
            cmnd[tau] = if (running == 0.0) 1.0 else diff[tau] * tau / running
        }

        // Step 3: first lag below threshold, then slide down to its local min.
        var best = -1
        var tau = tauMin
        while (tau <= tauMax) {
            if (cmnd[tau] < threshold) {
                while (tau + 1 <= tauMax && cmnd[tau + 1] < cmnd[tau]) tau++
                best = tau
                break
            }
            tau++
        }
        if (best < 0) return null

        // Step 4: parabolic interpolation on the raw difference for sub-sample
        // accuracy (one cent at high E is less than a tenth of a sample).
        val y0 = diff[best - 1]
        val y1 = diff[best]
        val y2 = diff[best + 1]
        val denom = y0 - 2 * y1 + y2
        val shift = if (denom > 0.0) 0.5 * (y0 - y2) / denom else 0.0
        return sampleRate / (best + shift)
    }
}
