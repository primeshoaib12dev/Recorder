package com.pyerox.recorder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private lateinit var button: Button
    private lateinit var mic: CheckBox

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        mic = CheckBox(this).apply { text = "Mic audio record karo"; isChecked = true }
        button = Button(this).apply { textSize = 20f; setOnClickListener { toggle() } }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(button)
            addView(mic)
            addView(TextView(context).apply { text = "Videos: Movies/PyeroXRecorder"; gravity = Gravity.CENTER })
        })
    }

    override fun onResume() {
        super.onResume()
        RecordService.onChange = { refresh() }
        refresh()
    }

    override fun onPause() {
        RecordService.onChange = null
        super.onPause()
    }

    private fun refresh() {
        button.text = if (RecordService.running) "■ Stop Recording" else "● Start Recording"
        mic.isEnabled = !RecordService.running
    }

    private fun toggle() {
        if (RecordService.running) {
            stopService(Intent(this, RecordService::class.java))
            return
        }
        val needed = mutableListOf<String>()
        if (mic.isChecked) needed += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33) needed += Manifest.permission.POST_NOTIFICATIONS
        val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) askCapture() else requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (mic.isChecked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            mic.isChecked = false
            Toast.makeText(this, "Mic permission nahi mili, bina audio record hoga", Toast.LENGTH_LONG).show()
        }
        askCapture()
    }

    private fun askCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(manager.createScreenCaptureIntent(), 2)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (request != 2 || result != RESULT_OK || data == null) return
        startForegroundService(Intent(this, RecordService::class.java)
            .putExtra("code", result).putExtra("data", data).putExtra("mic", mic.isChecked))
    }
}
