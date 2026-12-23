package com.pyerox.recorder

import android.app.*
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast

class RecordService : Service() {
    companion object {
        var running = false
        var onChange: (() -> Unit)? = null
    }

    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var display: VirtualDisplay? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (running) return START_NOT_STICKY
        val mic = intent.getBooleanExtra("mic", false)
        try {
            goForeground(mic)
            start(intent, mic)
            running = true
            onChange?.invoke()
        } catch (e: Exception) {
            Toast.makeText(this, "Recording start nahi hui: ${e.message}", Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun goForeground(mic: Boolean) {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, RecordService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "rec")
            .setContentTitle("Screen recording chal rahi hai")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setUsesChronometer(true)
            .addAction(Notification.Action.Builder(null, "STOP", stop).build())
            .build()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (mic && Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        startForeground(1, note, type)
    }

    @Suppress("DEPRECATION")
    private fun start(intent: Intent, mic: Boolean) {
        val metrics = DisplayMetrics()
        getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        // max 1080 short side; encoder ke liye 16 ke multiple
        val scale = minOf(1f, 1080f / minOf(metrics.widthPixels, metrics.heightPixels))
        val w = (metrics.widthPixels * scale).toInt() / 16 * 16
        val h = (metrics.heightPixels * scale).toInt() / 16 * 16

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "REC_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/PyeroXRecorder")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        file = contentResolver.openFileDescriptor(uri!!, "rw")!!

        val data = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra("data", Intent::class.java)!!
                   else intent.getParcelableExtra<Intent>("data")!!
        projection = getSystemService(MediaProjectionManager::class.java)
            .getMediaProjection(intent.getIntExtra("code", 0), data)
        projection!!.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, Handler(Looper.getMainLooper()))

        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        recorder = r
        if (mic) r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        if (mic) {
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(128_000)
        }
        r.setVideoSize(w, h)
        r.setVideoFrameRate(30)
        r.setVideoEncodingBitRate(8_000_000)
        r.setOutputFile(file!!.fileDescriptor)
        r.prepare()
        display = projection!!.createVirtualDisplay("rec", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
        r.start()
        started = true
    }

    override fun onDestroy() {
        val saved = started && runCatching { recorder?.stop() }.isSuccess
        recorder?.release()
        display?.release()
        projection?.stop()
        file?.close()
        uri?.let {
            if (saved) {
                contentResolver.update(it, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                Toast.makeText(this, "Video save ho gayi", Toast.LENGTH_SHORT).show()
            } else contentResolver.delete(it, null, null)
        }
        running = false
        onChange?.invoke()
        super.onDestroy()
    }
}
