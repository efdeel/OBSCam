package com.example.obscam.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.obscam.MainActivity
import com.example.obscam.R
import com.example.obscam.camera.CameraManager
import com.example.obscam.server.MjpegServer

class StreamingService : Service() {

    private val binder = LocalBinder()

    val mjpegServer = MjpegServer(port = 8080)
    lateinit var cameraManager: CameraManager
        private set

    private val CHANNEL_ID = "obs_cam_streaming_channel"
    private val NOTIFICATION_ID = 1001

    inner class LocalBinder : Binder() {
        fun getService(): StreamingService = this@StreamingService
    }

    override fun onCreate() {
        super.onCreate()
        cameraManager = CameraManager(applicationContext)

        cameraManager.onFrameAvailable = { jpegBytes ->
            mjpegServer.onNewFrame(jpegBytes)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startStreamingService()
            ACTION_STOP -> stopStreamingService()
        }
        return START_STICKY
    }

    fun startStreamingService() {
        createNotificationChannel()
        val notification = buildNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        mjpegServer.start()
    }

    fun stopStreamingService() {
        mjpegServer.stop()
        cameraManager.stopCamera()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder {
        return binder
    }

    override fun onDestroy() {
        super.onDestroy()
        mjpegServer.stop()
        cameraManager.stopCamera()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "OBS Cam Streaming Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notifikasi status streaming OBS Cam"
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("📷 OBS Cam Streaming Active")
            .setContentText("Kamera HP sedang melakukan streaming ke OBS Studio (Port 8080)")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val ACTION_START = "ACTION_START_STREAMING"
        const val ACTION_STOP = "ACTION_STOP_STREAMING"
    }
}
