package com.muppets.tuner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var dial: DialView
    private lateinit var audio: AudioLoop

    /** True once the user has denied in a way that stops the dialog showing. */
    private var mustUseSettings = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        dial = DialView(this)
        dial.setOnClickListener { onTap() }
        dial.onStringTapped = { tapped ->
            // Tap a string to lock to it; tap it again to go back to auto.
            val lock = if (dial.locked == tapped) null else tapped
            dial.locked = lock
            audio.locked = lock
        }
        setContentView(dial)

        audio = AudioLoop(
            this,
            onReading = dial::show,
            onStrum = dial::showStrum,
            onError = { dial.message = "Can't open the microphone" },
        )

        // Debug builds: long-press saves the last few seconds of audio.
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            audio.recordingEnabled = true
            dial.onLongPress = {
                audio.saveRecording { file ->
                    Toast.makeText(this, "Saved ${file.name}", Toast.LENGTH_SHORT).show()
                }
            }
        }

        if (savedInstanceState == null && !hasMic()) askForMic()
    }

    override fun onResume() {
        super.onResume()
        if (hasMic()) {
            dial.message = null
            audio.start()
        } else {
            dial.message = "Tap to let me hear your guitar"
        }
    }

    override fun onPause() {
        audio.stop()   // never hold the mic in the background
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (code != REQUEST_MIC) return
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            dial.message = null
            audio.start()
        } else {
            mustUseSettings = !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun onTap() {
        if (hasMic()) return
        if (mustUseSettings) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        } else {
            askForMic()
        }
    }

    private fun hasMic() =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun askForMic() = requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)

    private companion object {
        const val REQUEST_MIC = 1
    }
}
