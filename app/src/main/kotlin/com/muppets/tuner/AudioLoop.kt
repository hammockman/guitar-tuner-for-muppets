package com.muppets.tuner

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File

/**
 * Reads the microphone on a background thread, keeps a sliding window of the
 * most recent samples, and hands each [Reading] (or null) to [onReading] on the
 * main thread. [onError] is called on the main thread if the mic can't open.
 */
class AudioLoop(
    private val context: Context,
    private val onReading: (Reading?) -> Unit,
    private val onStrum: (StrumResult) -> Unit,
    private val onError: () -> Unit,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var running = false

    /** String to lock the tuner to (null = auto). Safe to set from any thread. */
    @Volatile var locked: GuitarString? = null

    /** Debug builds only: keeps recent audio so it can be saved on request. */
    var recordingEnabled = false
    @Volatile private var saveRequest: ((File) -> Unit)? = null
    private var saveCount = 0

    /** Saves the last few seconds of audio; [done] gets the file on the main thread. */
    fun saveRecording(done: (File) -> Unit) {
        saveRequest = done
    }
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread(::run, "tuner-audio").apply { start() }
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    // The caller only starts us once RECORD_AUDIO has been granted.
    @SuppressLint("MissingPermission")
    private fun run() {
        // UNPROCESSED skips the phone's automatic gain and noise suppression,
        // which smear pitch. Fall back to VOICE_RECOGNITION, which is also
        // fairly raw on most phones.
        val source =
            if (audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true")
                MediaRecorder.AudioSource.UNPROCESSED
            else
                MediaRecorder.AudioSource.VOICE_RECOGNITION

        Log.i(TAG, "mic source: " + if (source == MediaRecorder.AudioSource.UNPROCESSED) "UNPROCESSED" else "VOICE_RECOGNITION")

        val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL, ENCODING)
        val record = try {
            AudioRecord(source, SAMPLE_RATE, CHANNEL, ENCODING, maxOf(minBytes, HOP * 4 * 4))
        } catch (e: Exception) {
            null
        }
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            record?.release()
            running = false
            main.post(onError)
            return
        }

        val tuner = Tuner(SAMPLE_RATE, WINDOW)
        val strumChecker = StrumChecker(SAMPLE_RATE)
        val strumSkip = (StrumChecker.SKIP_SECONDS * SAMPLE_RATE).toInt()
        val strum = FloatArray(strumSkip + (StrumChecker.MEASURE_SECONDS * SAMPLE_RATE).toInt())
        var strumFill = -1             // samples captured since the last onset; -1 = not capturing
        var showingStrum = false       // hide single-note readings until the next pluck
        val window = FloatArray(WINDOW)
        val hop = FloatArray(HOP)
        val recorder = if (recordingEnabled) Recorder(SAMPLE_RATE, RECORD_SECONDS) else null
        try {
            record.startRecording()
            while (running) {
                val n = record.read(hop, 0, HOP, AudioRecord.READ_BLOCKING)
                if (n <= 0) continue
                recorder?.add(hop, n)
                saveRequest?.let { done ->
                    saveRequest = null
                    val stamp = java.text.SimpleDateFormat("HHmmss", java.util.Locale.US).format(java.util.Date())
                    val file = File(context.filesDir, "recordings/rec-%02d-%s.wav".format(++saveCount, stamp))
                    recorder?.save(file)
                    Log.i(TAG, "saved ${file.name}")
                    main.post { done(file) }
                }
                // Slide the window left by n and append the new samples.
                System.arraycopy(window, n, window, 0, WINDOW - n)
                System.arraycopy(hop, 0, window, WINDOW - n, n)
                tuner.locked = locked
                val reading = tuner.process(window)

                // After every pluck, capture ~1.4 s and see if it was a strum of all six.
                if (tuner.onset) {
                    strumFill = 0
                    showingStrum = false
                }
                if (strumFill >= 0) {
                    val take = minOf(n, strum.size - strumFill)
                    System.arraycopy(hop, 0, strum, strumFill, take)
                    strumFill += take
                    if (strumFill == strum.size) {
                        strumFill = -1
                        strumChecker.check(strum.copyOfRange(strumSkip, strum.size))?.let { result ->
                            Log.i(TAG, "strum: " + result.cents.joinToString { c -> c?.let { "%+.1f".format(it) } ?: "?" })
                            showingStrum = true
                            main.post { if (running) onStrum(result) }
                        }
                    }
                }
                if (DEBUG_LOG) Log.d(TAG, "rms=%.4f raw=%s reading=%s".format(
                    tuner.lastRms,
                    tuner.lastRawFreq?.let { "%.2f".format(it) } ?: "-",
                    reading?.let { "%s%d %+.1f".format(it.string.note, it.string.octave, it.cents) } ?: "-",
                ))
                val shown = if (showingStrum) null else reading
                main.post { if (running) onReading(shown) }
            }
        } finally {
            record.stop()
            record.release()
        }
    }

    companion object {
        private const val TAG = "MuppetTuner"
        private const val DEBUG_LOG = false  // true: log every frame (level, pitch, reading)
        const val RECORD_SECONDS = 8
        const val SAMPLE_RATE = 44100   // the one rate every Android device must support
        const val WINDOW = 4096         // ~93 ms: several periods of low E
        const val HOP = 2048            // new reading ~21 times a second
        private const val CHANNEL = AudioFormat.CHANNEL_IN_MONO
        private const val ENCODING = AudioFormat.ENCODING_PCM_FLOAT
    }
}
