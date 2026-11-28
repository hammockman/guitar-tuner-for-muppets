package com.muppets.tuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

class StrumTest {
    private val sr = AudioLoop.SAMPLE_RATE

    /** Loads a test recording (32-bit float mono WAV, starting at the strum). */
    private fun recording(name: String): FloatArray {
        val bytes = javaClass.getResourceAsStream("/recordings/$name.wav")!!.readBytes()
        val buf = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray((bytes.size - 44) / 4) { buf.float }
    }

    private fun measured(x: FloatArray): FloatArray {
        val from = (StrumChecker.SKIP_SECONDS * sr).toInt()
        return x.copyOfRange(from, from + (StrumChecker.MEASURE_SECONDS * sr).toInt())
    }

    /** Six strings with decaying harmonics; [offsets] in cents per string. */
    private fun syntheticStrum(offsets: DoubleArray): FloatArray = FloatArray(sr * 2) { i ->
        val t = i.toDouble() / sr
        var v = 0.0
        STANDARD_TUNING.forEachIndexed { s, gs ->
            val f = gs.frequency * 2.0.pow(offsets[s] / 1200)
            for (h in 1..6) v += 0.004 / h * exp(-1.2 * t) * sin(2 * PI * f * h * t + s + h)
        }
        v.toFloat()
    }

    // Measured on the real guitar with single plucks just before these strums:
    // E ~+5..10, A -3, D -6, G 0, B +11, e drifting flat (-1 .. -10).
    @Test fun realStrumsFindAllSixStringsWithSensibleOffsets() {
        for (name in listOf("strum1", "strum2", "strum3", "strum4")) {
            val r = StrumChecker(sr).check(measured(recording(name)))
            assertNotNull("$name not recognised as a strum", r)
            r!!
            assertEquals("$name strings found", 6, r.found)
            val ranges = listOf(2.0..13.0, -9.0..0.0, -9.0..0.0, -5.0..5.0, 6.0..20.0, -20.0..-6.0)
            r.cents.forEachIndexed { i, c ->
                assertTrue("$name ${STANDARD_TUNING[i].note}: $c", c!! in ranges[i])
            }
        }
    }

    @Test fun realSingleLowEIsNotAStrum() {
        assertNull(StrumChecker(sr).check(measured(recording("low-e-only"))))
    }

    @Test fun inTuneSyntheticStrumPasses() {
        val r = StrumChecker(sr).check(measured(syntheticStrum(DoubleArray(6))))!!
        assertTrue(r.cents.toString(), r.allInTune)
        r.cents.forEach { assertEquals(0.0, it!!, 1.0) }
    }

    @Test fun oneDetunedStringFailsAndIsMeasured() {
        val offsets = doubleArrayOf(0.0, 3.0, -4.0, -30.0, 6.0, -2.0)   // G 30 cents flat
        val r = StrumChecker(sr).check(measured(syntheticStrum(offsets)))!!
        assertFalse(r.allInTune)
        assertFalse(r.passes(3))
        for (i in listOf(0, 1, 2, 4, 5)) assertTrue("string $i", r.passes(i))
        r.cents.forEachIndexed { i, c -> assertEquals("string $i", offsets[i], c!!, 1.5) }
    }

    @Test fun silenceIsNotAStrum() {
        assertNull(StrumChecker(sr).check(FloatArray(sr)))
    }
}
