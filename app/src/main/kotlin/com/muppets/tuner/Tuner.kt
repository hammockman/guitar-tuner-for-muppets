package com.muppets.tuner

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

data class GuitarString(val note: String, val octave: Int, val midi: Int) {
    /** Equal temperament, A4 = 440 Hz. */
    val frequency: Double = 440.0 * 2.0.pow((midi - 69) / 12.0)
}

/** Standard tuning, low to high: E2 A2 D3 G3 B3 E4. */
val STANDARD_TUNING = listOf(
    GuitarString("E", 2, 40),
    GuitarString("A", 2, 45),
    GuitarString("D", 3, 50),
    GuitarString("G", 3, 55),
    GuitarString("B", 3, 59),
    GuitarString("E", 4, 64),
)

/** How far [freq] is from [target], in cents (100 cents = one semitone). */
fun centsBetween(freq: Double, target: Double): Double = 1200.0 * ln(freq / target) / ln(2.0)

data class Reading(val string: GuitarString, val cents: Double)

/**
 * Turns windows of audio into calm, stable readings: noise gate, skip the
 * pluck transient, median-filter the pitch, and don't flip-flop between
 * strings.
 */
class Tuner(sampleRate: Int, windowSize: Int) {
    private val detector = YinPitchDetector(sampleRate, windowSize)
    private val recent = ArrayDeque<Double>()
    private var current: GuitarString? = null
    private var loudFrames = 0
    private var prevRms = 0.0
    private var noteFreq: Double? = null   // pitch of the note currently ringing

    /** When set, every reading is measured against this string. */
    var locked: GuitarString? = null

    // Diagnostics: last frame's level and raw pitch (null = none detected).
    var lastRms = 0.0
        private set
    var lastRawFreq: Double? = null
        private set

    /** True if the last frame processed was the start of a pluck or strum. */
    var onset = false
        private set

    /** Returns a reading, or null when there's nothing clear to show. */
    fun process(window: FloatArray): Reading? {
        val level = rms(window)
        val rising = level > prevRms * ONSET_RISE
        prevRms = level
        lastRms = level
        lastRawFreq = null
        onset = false
        if (level < SILENCE_RMS) {
            reset()
            return null
        }
        // Loud after silence, or a sudden jump while a note rings: a fresh pluck.
        if (rising && (loudFrames == 0 || loudFrames > ONSET_SKIP_FRAMES)) {
            onset = true
            newNote()
        }
        // The first instant of a pluck is sharp and messy; ignore it.
        if (++loudFrames <= ONSET_SKIP_FRAMES) return null
        val raw = detector.detect(window) ?: return null
        lastRawFreq = raw
        return acceptPitch(raw)
    }

    /**
     * A ringing string can slide in pitch (someone turning the peg) but can't
     * jump an octave. As a low string decays its fundamental fades faster than
     * its harmonics, and the detector can lock onto 2x or 3x the real pitch.
     * Within one note, fold those back down.
     */
    internal fun acceptPitch(raw: Double): Reading {
        val ref = noteFreq
        var f = raw
        if (ref != null) {
            for (k in 2..3) {
                if (abs(centsBetween(raw / k, ref)) < HARMONIC_TOLERANCE_CENTS) {
                    f = raw / k
                    break
                }
            }
        }
        noteFreq = f
        return addFrequency(f)
    }

    internal fun addFrequency(freq: Double): Reading {
        recent.addLast(freq)
        if (recent.size > MEDIAN_OF) recent.removeFirst()
        val median = recent.sorted()[recent.size / 2]
        val string = locked ?: chooseString(median).also { current = it }
        return Reading(string, centsBetween(median, string.frequency))
    }

    private fun chooseString(freq: Double): GuitarString {
        val nearest = STANDARD_TUNING.minBy { abs(centsBetween(freq, it.frequency)) }
        val cur = current ?: return nearest
        // Only switch if the new string is clearly closer than the current one.
        val margin = abs(centsBetween(freq, cur.frequency)) - abs(centsBetween(freq, nearest.frequency))
        return if (margin > HYSTERESIS_CENTS) nearest else cur
    }

    /** A new pluck: forget the previous note's pitch, keep the string. */
    internal fun newNote() {
        recent.clear()
        noteFreq = null
        loudFrames = 0
    }

    fun reset() {
        newNote()
        current = null
    }

    private fun rms(x: FloatArray): Double {
        var sum = 0.0
        for (v in x) sum += v * v
        return sqrt(sum / x.size)
    }

    companion object {
        /** Below this level (full scale = 1.0) we treat input as silence. */
        const val SILENCE_RMS = 0.003  // OPPO A60: quiet room 0.0002-0.002, guitar 0.01-0.03
        const val ONSET_SKIP_FRAMES = 2
        const val MEDIAN_OF = 5
        const val HYSTERESIS_CENTS = 40.0
        const val ONSET_RISE = 2.0                // level x2 in one hop = new pluck
        const val HARMONIC_TOLERANCE_CENTS = 50.0
    }
}
