package com.softkey.ime

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle

/**
 * Transparent helper activity launched from SoftKeyImeService when the user selects
 * "Âm thanh từ máy" (Device Audio) or "Micro + Âm thanh máy", because InputMethodService
 * cannot directly invoke startActivityForResult for MediaProjection consent.
 */
class AudioCapturePermissionActivity : Activity() {

    companion object {
        const val EXTRA_AUDIO_SOURCE_ID = "extra_audio_source_id"
        private const val REQ_AUDIO_PERM = 2101
        private const val REQ_MEDIA_PROJECTION = 2102
    }

    private var requestedSource: RealtimeAudioSource = RealtimeAudioSource.DEVICE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedSource = RealtimeAudioSource.fromId(
            intent?.getIntExtra(EXTRA_AUDIO_SOURCE_ID, RealtimeAudioSource.DEVICE.id)
                ?: RealtimeAudioSource.DEVICE.id,
        )

        val needAudioPerm = checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        if (needAudioPerm) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_PERM)
        } else {
            proceedAfterAudioPerm()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_AUDIO_PERM) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            if (granted) {
                proceedAfterAudioPerm()
            } else {
                RealtimeAudioBus.notifyStatus("PERM_DENIED", "Cần quyền Micro để thu âm thanh.")
                finish()
            }
        }
    }

    private fun proceedAfterAudioPerm() {
        if (requestedSource == RealtimeAudioSource.MIC) {
            RealtimeAudioBus.notifyStatus("MIC_GRANTED")
            finish()
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            RealtimeAudioBus.notifyStatus("UNSUPPORTED", "Thu âm thanh từ máy yêu cầu Android 10 trở lên.")
            finish()
            return
        }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mpm == null) {
            RealtimeAudioBus.notifyStatus("ERROR", "Thiết bị không hỗ trợ thu âm thanh từ máy.")
            finish()
            return
        }
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_MEDIA_PROJECTION)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_MEDIA_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                val svcIntent = Intent(this, AudioCaptureForegroundService::class.java).apply {
                    action = AudioCaptureForegroundService.ACTION_START
                    putExtra(AudioCaptureForegroundService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(AudioCaptureForegroundService.EXTRA_RESULT_DATA, data)
                    putExtra(AudioCaptureForegroundService.EXTRA_MIX_MIC, requestedSource == RealtimeAudioSource.BOTH)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svcIntent)
                } else {
                    startService(svcIntent)
                }
                RealtimeAudioBus.notifyStatus("PROJECTION_GRANTED")
            } else {
                RealtimeAudioBus.notifyStatus("PROJECTION_DENIED", "Bạn đã hủy quyền thu âm thanh từ máy.")
            }
            finish()
        }
    }
}
