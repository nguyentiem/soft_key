package com.softkey.ime

import java.util.concurrent.ArrayBlockingQueue

enum class RealtimeAudioSource(
    val id: Int,
    val shortLabel: String,
    val fullLabel: String,
    val description: String,
) {
    MIC(0, "🎙 Mic", "Micro (Giọng nói trực tiếp)", "Thu âm qua micro máy hoặc tai nghe"),
    DEVICE(1, "🔊 Máy", "Âm thanh từ máy", "Thu âm thanh đang phát từ video, cuộc họp, ứng dụng (Android 10+)"),
    BOTH(2, "🎙+🔊", "Micro + Âm thanh máy", "Thu đồng thời cả micro và âm thanh phát từ máy");

    companion object {
        fun fromId(id: Int): RealtimeAudioSource = entries.firstOrNull { it.id == id } ?: MIC
    }
}

/**
 * In-process lock-free PCM bus & state notifier linking AudioCaptureForegroundService
 * (MediaProjection / AudioPlaybackCapture) with RealtimeTranslateController.
 */
object RealtimeAudioBus {
    // 250 * 40ms = 10 seconds of 16kHz mono PCM safety buffer
    val pcmQueue: ArrayBlockingQueue<ShortArray> = ArrayBlockingQueue(250)

    @Volatile
    var isDeviceCaptureActive: Boolean = false

    @Volatile
    var statusListener: ((event: String, detail: String) -> Unit)? = null

    fun clearQueue() {
        pcmQueue.clear()
    }

    fun offerPcm(frame: ShortArray) {
        if (!pcmQueue.offer(frame)) {
            pcmQueue.poll()
            pcmQueue.offer(frame)
        }
    }

    fun notifyStatus(event: String, detail: String = "") {
        statusListener?.invoke(event, detail)
    }
}
