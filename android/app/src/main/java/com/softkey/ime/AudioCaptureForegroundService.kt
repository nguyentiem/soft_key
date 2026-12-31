package com.softkey.ime

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground Service (mediaProjection) that captures internal device playback audio
 * (and optionally mixes microphone input) at 16 kHz mono PCM for continuous Realtime Translation.
 */
class AudioCaptureForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.softkey.ime.ACTION_START_AUDIO_CAPTURE"
        const val ACTION_STOP = "com.softkey.ime.ACTION_STOP_AUDIO_CAPTURE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_MIX_MIC = "extra_mix_mic"

        private const val CHANNEL_ID = "softkey_realtime_audio"
        private const val NOTIF_ID = 4201
        private const val TAG = "SoftKeyAudioSvc"

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, AudioCaptureForegroundService::class.java))
            } catch (_: Throwable) {
            }
        }
    }

    private val running = AtomicBoolean(false)
    private var mediaProjection: MediaProjection? = null
    private var captureThread: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCaptureInternal()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
                @Suppress("DEPRECATION")
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val mixMic = intent.getBooleanExtra(EXTRA_MIX_MIC, false)
                if (resultData == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    RealtimeAudioBus.notifyStatus("ERROR", "Không thể khởi chạy thu âm thanh từ máy.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundSafe()
                startPlaybackCapture(resultCode, resultData, mixMic)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopCaptureInternal()
        super.onDestroy()
    }

    private fun startForegroundSafe() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Ghi lời nói trực tiếp (Âm thanh máy)",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Đang thu âm thanh từ máy để chuyển thành văn bản trực tiếp"
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }

        val notifBuilder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notif = notifBuilder
            .setContentTitle("SoftKey · Đang nghe trực tiếp")
            .setContentText("Đang thu âm thanh từ máy để chuyển thành văn bản")
            .setSmallIcon(R.drawable.ic_launcher_softkey)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    @Suppress("MissingPermission")
    private fun startPlaybackCapture(resultCode: Int, resultData: Intent, mixMic: Boolean) {
        stopCaptureInternal()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = try {
            mpm?.getMediaProjection(resultCode, resultData)
        } catch (e: Throwable) {
            Log.e(TAG, "getMediaProjection failed: ${e.message}")
            null
        }
        if (projection == null) {
            RealtimeAudioBus.notifyStatus("ERROR", "Không thể tạo phiên thu âm thanh từ máy.")
            stopSelf()
            return
        }

        mediaProjection = projection
        running.set(true)
        RealtimeAudioBus.isDeviceCaptureActive = true
        RealtimeAudioBus.clearQueue()

        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            var devRecorder: AudioRecord? = null
            var micRecorder: AudioRecord? = null
            try {
                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(3200)
                val bufBytes = maxOf(minBuf * 4, 32_000)

                val captureCfg = AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .addMatchingUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .build()

                val audioFmt = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()

                devRecorder = AudioRecord.Builder()
                    .setAudioFormat(audioFmt)
                    .setBufferSizeInBytes(bufBytes)
                    .setAudioPlaybackCaptureConfig(captureCfg)
                    .build()

                if (devRecorder.state != AudioRecord.STATE_INITIALIZED) {
                    RealtimeAudioBus.notifyStatus("ERROR", "Không thể khởi chạy thu âm thanh từ máy.")
                    return@Thread
                }

                if (mixMic) {
                    val mRec = AudioRecord(
                        MediaRecorder.AudioSource.VOICE_RECOGNITION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufBytes,
                    )
                    if (mRec.state == AudioRecord.STATE_INITIALIZED) {
                        micRecorder = mRec
                        mRec.startRecording()
                    } else {
                        mRec.release()
                    }
                }

                devRecorder.startRecording()
                RealtimeAudioBus.notifyStatus("CAPTURE_STARTED")

                val frameSize = 640 // 40ms at 16 kHz
                val micBuf = if (micRecorder != null) ShortArray(frameSize) else null
                while (running.get()) {
                    val devFrame = ShortArray(frameSize)
                    val read = devRecorder.read(devFrame, 0, frameSize)
                    if (read > 0) {
                        if (micRecorder != null && micBuf != null) {
                            val mRead = micRecorder.read(micBuf, 0, read)
                            if (mRead > 0) {
                                val mixLen = minOf(read, mRead)
                                for (i in 0 until mixLen) {
                                    val sum = devFrame[i].toInt() + micBuf[i].toInt()
                                    devFrame[i] = sum.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                }
                            }
                        }
                        val payload = if (read == frameSize) devFrame else devFrame.copyOf(read)
                        RealtimeAudioBus.offerPcm(payload)
                    } else if (read < 0) {
                        Log.e(TAG, "AudioRecord.read error: $read")
                        break
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Capture loop error: ${e.message}")
                RealtimeAudioBus.notifyStatus("ERROR", e.message ?: "Lỗi thu âm thanh từ máy")
            } finally {
                try { devRecorder?.stop() } catch (_: Throwable) {}
                try { devRecorder?.release() } catch (_: Throwable) {}
                try { micRecorder?.stop() } catch (_: Throwable) {}
                try { micRecorder?.release() } catch (_: Throwable) {}
                RealtimeAudioBus.isDeviceCaptureActive = false
            }
        }, "softkey-device-audio-capture")
        captureThread?.start()
    }

    private fun stopCaptureInternal() {
        running.set(false)
        RealtimeAudioBus.isDeviceCaptureActive = false
        try {
            captureThread?.join(300L)
        } catch (_: Throwable) {
        }
        captureThread = null
        try {
            mediaProjection?.stop()
        } catch (_: Throwable) {
        }
        mediaProjection = null
    }
}
