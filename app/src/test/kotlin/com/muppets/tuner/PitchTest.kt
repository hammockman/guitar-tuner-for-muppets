package com.muppets.tuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class PitchTest {
    private val sr = AudioLoop.SAMPLE_RATE
    private val n = AudioLoop.WINDOW

    /** Sum of harmonics with given amplitudes (index 0 = fundamental). */
    private fun tone(freq: Double, vararg amps: Double, decay: Double = 0.0): FloatArray =
        FloatArray(n) { i ->
            val t = i.toDouble() / sr
            var v = 0.0
            amps.forEachIndexed { k, a -> v += a * sin(2 * PI * freq * (k + 1) * t + k) }
            (0.3 * v * exp(-decay * t)).toFloat()
        }

    @Test fun pureSinesForEveryStringAreWithinACent() {
        val yin = YinPitchDetector(sr, n)
        for (s in STANDARD_TUNING) {
            val f = yin.detect(tone(s.frequency, 1.0))!!
            val err = centsBetween(f, s.frequency)
            assertTrue("${s.note}${s.octave}: off by $err cents", abs(err) < 1.0)
        }
    }

    @Test fun slightlyOutOfTuneIsMeasuredAccurately() {
        val yin = YinPitchDetector(sr, n)
        val target = STANDARD_TUNING[1].frequency                 // A2
        for (offset in listOf(-37.0, -12.0, -3.0, 4.0, 18.0, 45.0)) {
            val f = target * Math.pow(2.0, offset / 1200)
            val measured = centsBetween(yin.detect(tone(f, 1.0, 0.6, 0.3))!!, target)
            assertEquals("offset $offset", offset, measured, 1.0)
        }
    }

    @Test fun lowEWithWeakFundamentalIsNotAnOctaveError() {
        // Phone mics barely pick up 82 Hz; the harmonics dominate.
        val yin = YinPitchDetector(sr, n)
        val e2 = STANDARD_TUNING[0].frequency
        val f = yin.detect(tone(e2, 0.2, 1.0, 0.8, 0.6, 0.4, 0.3, decay = 1.5))!!
        assertEquals(0.0, centsBetween(f, e2), 2.0)
    }

    @Test fun noiseHasNoPitch() {
        val rnd = Random(42)
        val noise = FloatArray(n) { (rnd.nextFloat() - 0.5f) * 0.5f }
        assertNull(YinPitchDetector(sr, n).detect(noise))
    }

    @Test fun silenceGivesNoReading() {
        assertNull(Tuner(sr, n).process(FloatArray(n)))
    }

    @Test fun tunerSkipsPluckThenReports() {
        val tuner = Tuner(sr, n)
        val g = tone(STANDARD_TUNING[3].frequency * Math.pow(2.0, 10.0 / 1200), 1.0, 0.5)
        repeat(Tuner.ONSET_SKIP_FRAMES) { assertNull(tuner.process(g)) }
        val r = tuner.process(g)!!
        assertEquals("G", r.string.note)
        assertEquals(10.0, r.cents, 1.0)
    }

    @Test fun picksNearestString() {
        val r = Tuner(sr, n).addFrequency(112.0)
        assertEquals("A", r.string.note)
        assertEquals(31.0, r.cents, 0.5)
    }

    @Test fun hysteresisKeepsCurrentStringNearTheBoundary() {
        // B3 = 246.94 Hz and G3 = 196.00 Hz are 400 cents apart; midpoint ~220 Hz.
        val t = Tuner(sr, n)
        fun feed(f: Double) = (1..5).map { t.addFrequency(f) }.last().string.note
        assertEquals("B", feed(246.94))
        // 218.5 Hz: ~24 cents nearer G than B, under the 40-cent margin -> stays B.
        assertEquals("B", feed(218.5))
        // A fresh tuner with no history picks G for the same pitch.
        assertEquals("G", Tuner(sr, n).addFrequency(218.5).string.note)
        // Clearly G -> switches.
        assertEquals("G", feed(196.0))
    }

    @Test fun decayingLowEDoesNotJumpUpAnOctave() {
        // Seen on a real guitar: low E read 80.9 Hz, then 161-162 Hz as it faded.
        val t = Tuner(sr, n)
        repeat(5) { assertEquals("E", t.acceptPitch(80.9).string.note) }
        repeat(10) {
            val r = t.acceptPitch(161.8)
            assertEquals("E", r.string.note)
            assertEquals(centsBetween(80.9, STANDARD_TUNING[0].frequency), r.cents, 0.5)
        }
        // A flat A string (95 Hz) fading to its 2nd harmonic, likewise.
        val a = Tuner(sr, n)
        a.acceptPitch(95.3)
        assertEquals(95.3, STANDARD_TUNING[1].frequency * Math.pow(2.0, a.acceptPitch(190.5).cents / 1200), 0.5)
    }

    @Test fun aNewPluckMayChangeOctave() {
        val t = Tuner(sr, n)
        repeat(5) { t.acceptPitch(82.4) }
        t.newNote()
        repeat(5) { t.acceptPitch(164.8) }
        assertEquals("D", t.acceptPitch(164.8).string.note)   // E3 is nearest D3 + far sharp
    }

    @Test fun replayOfRealLowEDecay() {
        // Low E plucked, fundamental fades faster than the 2nd harmonic.
        val t = Tuner(sr, n)
        val f0 = 80.9
        val total = sr * 3
        val signal = FloatArray(total) { i ->
            val s = i.toDouble() / sr
            (0.05 * exp(-4 * s) * sin(2 * PI * f0 * s) +
                0.03 * exp(-0.8 * s) * sin(2 * PI * 2 * f0 * s + 1) +
                0.01 * exp(-1.5 * s) * sin(2 * PI * 3 * f0 * s + 2)).toFloat()
        }
        val notes = mutableSetOf<String>()
        var start = 0
        while (start + n <= total) {
            t.process(signal.copyOfRange(start, start + n))?.let { notes += it.string.note + it.string.octave }
            start += AudioLoop.HOP
        }
        assertEquals(setOf("E2"), notes)
    }

    @Test fun lockedStringMeasuresAgainstThatStringHoweverFarOff() {
        val t = Tuner(sr, n)
        t.locked = STANDARD_TUNING[3]                            // G3, 196 Hz
        val r = t.acceptPitch(151.0)                             // the real G string, way flat
        assertEquals("G", r.string.note)
        assertEquals(centsBetween(151.0, 196.0), r.cents, 0.5)   // about -450
        t.locked = null
        repeat(5) { t.acceptPitch(151.0) }
        assertEquals("D", t.acceptPitch(151.0).string.note)      // auto picks nearest again
    }

    @Test fun centsMath() {
        assertEquals(100.0, centsBetween(440.0 * Math.pow(2.0, 1 / 12.0), 440.0), 1e-9)
        assertEquals(82.4069, STANDARD_TUNING[0].frequency, 1e-3)
        assertEquals(329.6276, STANDARD_TUNING[5].frequency, 1e-3)
    }
}
