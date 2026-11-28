package com.muppets.tuner

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Debug aid: remembers the last few seconds of microphone audio so they can be
 * saved as a WAV file for offline analysis. Written only from the audio thread.
 */
class Recorder(private val sampleRate: Int, seconds: Int) {
    private val ring = FloatArray(sampleRate * seconds)
    private var pos = 0
    private var filled = false

    fun add(samples: FloatArray, count: Int) {
        for (i in 0 until count) {
            ring[pos] = samples[i]
            pos = (pos + 1) % ring.size
            if (pos == 0) filled = true
        }
    }

    /** Writes everything remembered so far, oldest first, as 32-bit float WAV. */
    fun save(file: File) {
        val n = if (filled) ring.size else pos
        val start = if (filled) pos else 0
        val data = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until n) data.putFloat(ring[(start + i) % ring.size])

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + n * 4); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16)
            putShort(3)                       // IEEE float
            putShort(1)                       // mono
            putInt(sampleRate); putInt(sampleRate * 4)
            putShort(4); putShort(32)
            put("data".toByteArray()); putInt(n * 4)
        }
        file.parentFile?.mkdirs()
        FileOutputStream(file).use {
            it.write(header.array())
            it.write(data.array())
        }
    }
}
