package com.softkey.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight 100% offline continuous Speech-to-Text controller supporting selectable
 * language and audio source (Mic / Device Audio / Both) with 2-layer DSP & transcript noise filtering.
 */
class RealtimeTranslateController(
    private val context: Context,
    private val prefs: SoftKeyPrefs,
    private val listener: Listener,
) {
    interface Listener {
        fun onUiStateChanged(state: UiState)
    }

    data class UiState(
        val isRunning: Boolean = false,
        val statusText: String = "",
        val sourceLangCode: String = "vi",
        val audioSource: RealtimeAudioSource = RealtimeAudioSource.MIC,
        val committedText: String = "",
        val partialText: String = "",
    )

    companion object {
        private const val TAG = "SoftKeyLiveStt"
        private const val SEGMENT_PAUSE_MS = 950L
        private const val SEGMENT_MAX_CHARS = 135
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val runningFlag = AtomicBoolean(false)
    private val sessionSeq = AtomicInteger(0)
    private val transcriptHistory = StringBuilder()

    @Volatile
    private var currentState = UiState(
        sourceLangCode = prefs.translateSourceLang,
        audioSource = RealtimeAudioSource.fromId(prefs.translateAudioSource),
    )

    init {
        RealtimeAudioBus.statusListener = { event, detail ->
            mainHandler.post { handleAudioBusEvent(event, detail) }
        }
    }

    fun getState(): UiState = currentState

    fun refreshState() {
        updateState {
            it.copy(
                sourceLangCode = prefs.translateSourceLang,
                audioSource = RealtimeAudioSource.fromId(prefs.translateAudioSource),
            )
        }
    }

    fun onPanelOpened() {
        refreshState()
        // Automatically start listening right away if using Mic and permission is already granted
        val audioSrc = RealtimeAudioSource.fromId(prefs.translateAudioSource)
        val hasMicPerm = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!runningFlag.get() && audioSrc == RealtimeAudioSource.MIC && hasMicPerm) {
            start()
        }
    }

    fun onPanelClosed() {
        stop()
    }

    fun destroy() {
        RealtimeAudioBus.statusListener = null
        stop()
    }

    fun setSourceLang(code: String) {
        if (prefs.translateSourceLang == code) return
        prefs.translateSourceLang = code
        val wasRunning = runningFlag.get()
        if (wasRunning) stop()
        updateState { it.copy(sourceLangCode = code, partialText = "", statusText = "") }
        if (wasRunning) start()
    }

    fun setAudioSource(source: RealtimeAudioSource) {
        if (source != RealtimeAudioSource.MIC && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            updateState { it.copy(statusText = "⚠ Thu âm thanh máy yêu cầu Android 10 trở lên.") }
            return
        }
        prefs.translateAudioSource = source.id
        val wasRunning = runningFlag.get()
        if (wasRunning) stop()
        updateState { it.copy(audioSource = source, statusText = "") }
        if (wasRunning) start()
    }

    fun clearTranscripts() {
        transcriptHistory.setLength(0)
        updateState {
            it.copy(
                committedText = "",
                partialText = "",
            )
        }
    }

    fun getFullTranscriptText(): String {
        val sb = StringBuilder()
        if (transcriptHistory.isNotEmpty()) sb.append(transcriptHistory.toString().trim())
        val partial = currentState.partialText.trim()
        if (partial.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append(" ")
            sb.append(partial)
        }
        return sb.toString().trim()
    }

    fun toggleStartStop() {
        if (runningFlag.get()) {
            stop()
        } else {
            start()
        }
    }

    fun start() {
        val audioSrc = RealtimeAudioSource.fromId(prefs.translateAudioSource)
        val hasMicPerm = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) {
            launchPermissionActivity(audioSrc)
            updateState { it.copy(statusText = "Cần cấp quyền Micro để bắt đầu...") }
            return
        }

        if (audioSrc != RealtimeAudioSource.MIC && !RealtimeAudioBus.isDeviceCaptureActive) {
            launchPermissionActivity(audioSrc)
            updateState { it.copy(statusText = "Đang xin quyền thu âm thanh từ máy...") }
            return
        }

        startContinuousPipeline(audioSrc)
    }

    fun stop() {
        val wasRunning = runningFlag.getAndSet(false)
        sessionSeq.incrementAndGet()
        AudioCaptureForegroundService.stop(context)
        RealtimeAudioBus.clearQueue()
        if (wasRunning) {
            updateState {
                it.copy(
                    isRunning = false,
                    statusText = "Đã tạm dừng",
                )
            }
        }
    }

    private fun launchPermissionActivity(source: RealtimeAudioSource) {
        val intent = Intent(context, AudioCapturePermissionActivity::class.java).apply {
            putExtra(AudioCapturePermissionActivity.EXTRA_AUDIO_SOURCE_ID, source.id)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        context.startActivity(intent)
    }

    private fun handleAudioBusEvent(event: String, detail: String) {
        when (event) {
            "MIC_GRANTED" -> {
                if (RealtimeAudioSource.fromId(prefs.translateAudioSource) == RealtimeAudioSource.MIC) {
                    start()
                }
            }
            "PROJECTION_GRANTED", "CAPTURE_STARTED" -> {
                if (!runningFlag.get()) {
                    startContinuousPipeline(RealtimeAudioSource.fromId(prefs.translateAudioSource))
                }
            }
            "PERM_DENIED", "PROJECTION_DENIED", "UNSUPPORTED", "ERROR" -> {
                stop()
                updateState { it.copy(statusText = "⚠ $detail") }
            }
        }
    }

    private fun startContinuousPipeline(audioSrc: RealtimeAudioSource) {
        val sid = sessionSeq.incrementAndGet()
        runningFlag.set(true)

        val srcLang = prefs.translateSourceLang
        val srcLangName = SoftKeyPalettes.VOICE_CATALOG.firstOrNull { it.first == srcLang }?.second ?: srcLang.uppercase()
        updateState {
            it.copy(
                isRunning = true,
                statusText = "● Đang nghe (${audioSrc.shortLabel} · ${srcLang.uppercase()})...",
            )
        }

        if (audioSrc == RealtimeAudioSource.MIC) {
            RealtimeAudioBus.clearQueue()
            startMicCaptureThread(sid)
        }

        startContinuousAsrThread(sid, srcLang, srcLangName)
    }

    @Suppress("MissingPermission")
    private fun startMicCaptureThread(sessionId: Int) {
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            var recorder: AudioRecord? = null
            try {
                var preferredInput: AudioDeviceInfo? = null
                if (audioManager != null) {
                    val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    preferredInput = inputs.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                    } ?: inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
                }

                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(3200)
                val bufBytes = maxOf(minBuf * 4, 32_000)

                val sources = intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
                for (src in sources) {
                    try {
                        val rec = AudioRecord(
                            src,
                            sampleRate,
                            AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            bufBytes,
                        )
                        if (rec.state == AudioRecord.STATE_INITIALIZED) {
                            recorder = rec
                            break
                        }
                        rec.release()
                    } catch (_: Throwable) {
                    }
                }

                val rec = recorder
                if (rec == null) {
                    updateState { it.copy(statusText = "⚠ Không thể mở Micro.", isRunning = false) }
                    runningFlag.set(false)
                    return@Thread
                }
                if (preferredInput != null) rec.setPreferredDevice(preferredInput)
                rec.startRecording()

                val frameSize = 640
                while (runningFlag.get() && sessionSeq.get() == sessionId) {
                    val frame = ShortArray(frameSize)
                    val read = rec.read(frame, 0, frameSize)
                    if (read > 0) {
                        val payload = if (read == frameSize) frame else frame.copyOf(read)
                        RealtimeAudioBus.offerPcm(payload)
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Mic capture error: ${e.message}")
            } finally {
                try { recorder?.stop() } catch (_: Throwable) {}
                try { recorder?.release() } catch (_: Throwable) {}
            }
        }, "softkey-rt-mic-capture").start()
    }

    private fun startContinuousAsrThread(sessionId: Int, srcLang: String, srcLangName: String) {
        Thread({
            try {
                if (!TinyAsrModelManager.isLanguageAvailableOffline(context, srcLang)) {
                    updateState { it.copy(statusText = "⬇ Đang tải gói ngôn ngữ $srcLangName (0%)...") }
                    val dlRes = TinyAsrModelManager.downloadPack(context, srcLang) { pct ->
                        if (sessionSeq.get() == sessionId && runningFlag.get()) {
                            updateState { it.copy(statusText = "⬇ Đang tải gói ngôn ngữ $srcLangName ($pct%)...") }
                        }
                    }
                    if (dlRes.isFailure) {
                        runningFlag.set(false)
                        updateState {
                            it.copy(
                                isRunning = false,
                                statusText = "⚠ Không tải được gói ngôn ngữ $srcLangName.",
                            )
                        }
                        return@Thread
                    }
                }

                val dirRes = TinyAsrModelManager.ensureReadyForLang(context, srcLang)
                if (dirRes.isFailure) {
                    runningFlag.set(false)
                    updateState {
                        it.copy(
                            isRunning = false,
                            statusText = "⚠ Chưa thể khởi tạo nhận diện giọng nói.",
                        )
                    }
                    return@Thread
                }
                val modelDir = dirRes.getOrThrow().absolutePath

                if (!runningFlag.get() || sessionSeq.get() != sessionId) return@Thread

                var startResp = RustBridge.nativeAsrStart(modelDir, srcLang)
                if (startResp != "OK") {
                    runningFlag.set(false)
                    updateState {
                        it.copy(isRunning = false, statusText = "⚠ Không thể bắt đầu nhận diện giọng nói.")
                    }
                    return@Thread
                }

                val audioLabel = RealtimeAudioSource.fromId(prefs.translateAudioSource).shortLabel
                updateState {
                    it.copy(statusText = "● Đang nghe ($audioLabel · ${srcLang.uppercase()})...")
                }

                val batchCap = 6400
                val batch = ShortArray(batchCap)
                var lastPartial = ""
                var lastChangeMs = System.currentTimeMillis()
                val noiseFilter = PcmNoiseFilter(
                    isMicSource = RealtimeAudioSource.fromId(prefs.translateAudioSource) != RealtimeAudioSource.DEVICE,
                )

                while (runningFlag.get() && sessionSeq.get() == sessionId) {
                    val first = RealtimeAudioBus.pcmQueue.poll(60, TimeUnit.MILLISECONDS)
                    if (first != null) {
                        var total = 0
                        val copyFirst = first.size.coerceAtMost(batchCap)
                        System.arraycopy(first, 0, batch, 0, copyFirst)
                        total += copyFirst
                        while (total < batchCap) {
                            val next = RealtimeAudioBus.pcmQueue.peek() ?: break
                            if (total + next.size > batchCap) break
                            RealtimeAudioBus.pcmQueue.poll()
                            System.arraycopy(next, 0, batch, total, next.size)
                            total += next.size
                        }

                        noiseFilter.processInPlace(batch, total)

                        val live = RustBridge.nativeAsrPushPcm(batch, total).trim()
                        if (live.isNotEmpty() && live != lastPartial && isMeaningfulTranscript(live, srcLang)) {
                            lastPartial = live
                            lastChangeMs = System.currentTimeMillis()
                            updateState { it.copy(partialText = live) }
                        }
                    }

                    val now = System.currentTimeMillis()
                    val shouldFinalize = lastPartial.isNotEmpty() && (
                        (now - lastChangeMs >= SEGMENT_PAUSE_MS) ||
                            (lastPartial.length >= SEGMENT_MAX_CHARS)
                        )
                    if (shouldFinalize) {
                        val finalized = RustBridge.nativeAsrFinish().trim().ifEmpty { lastPartial }
                        lastPartial = ""
                        lastChangeMs = now

                        if (finalized.isNotEmpty()) {
                            commitSegment(finalized)
                        }

                        if (runningFlag.get() && sessionSeq.get() == sessionId) {
                            startResp = RustBridge.nativeAsrStart(modelDir, srcLang)
                            if (startResp != "OK") break
                        }
                    }
                }

                if (lastPartial.isNotEmpty()) {
                    val finalized = RustBridge.nativeAsrFinish().trim().ifEmpty { lastPartial }
                    if (finalized.isNotEmpty()) {
                        commitSegment(finalized)
                    }
                } else {
                    RustBridge.nativeAsrCancel()
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Continuous STT error: ${e.message}")
                RustBridge.nativeAsrCancel()
            }
        }, "softkey-rt-stt").start()
    }

    private fun commitSegment(segment: String) {
        val cleaned = segment.trim()
        if (!isMeaningfulTranscript(cleaned, prefs.translateSourceLang)) {
            updateState { it.copy(partialText = "") }
            return
        }
        if (transcriptHistory.isNotEmpty()) transcriptHistory.append("\n")
        transcriptHistory.append(cleaned)
        val committed = transcriptHistory.toString()
        updateState { it.copy(committedText = committed, partialText = "") }
    }

    private fun isMeaningfulTranscript(text: String, langCode: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false
        val letters = trimmed.count { it.isLetterOrDigit() }
        if (letters == 0) return false
        val isCjk = langCode == "zh" || langCode == "ja" || langCode == "ko"
        if (!isCjk && letters < 2) return false
        return true
    }

    /**
     * Lightweight real-time DSP noise filter for 16 kHz mono PCM:
     * 1) 1st-order High-Pass Filter (~100 Hz cutoff) removes AC hum, wind, fan rumble, and DC offset.
     * 2) Adaptive RMS Noise Gate with 280 ms hangover suppresses steady background noise while preserving
     *    soft consonant endings.
     */
    private class PcmNoiseFilter(isMicSource: Boolean) {
        private var prevX = 0f
        private var prevY = 0f
        private var noiseFloor = if (isMicSource) 220f else 90f
        private val minGateRms = if (isMicSource) 340f else 130f
        private val maxNoiseFloor = if (isMicSource) 1100f else 450f
        private var hangoverSamples = 0
        private val hangoverDuration = 4480 // 280 ms at 16 kHz

        fun processInPlace(samples: ShortArray, count: Int) {
            if (count <= 0) return
            var sumSq = 0.0
            for (i in 0 until count) {
                val x = samples[i].toFloat()
                val y = 0.96f * (prevY + x - prevX)
                prevX = x
                prevY = y
                val clamped = y.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                samples[i] = clamped.toShort()
                sumSq += clamped.toDouble() * clamped.toDouble()
            }

            val rms = kotlin.math.sqrt(sumSq / count).toFloat()
            val threshold = maxOf(minGateRms, noiseFloor * 2.15f)
            if (rms >= threshold) {
                hangoverSamples = hangoverDuration
            } else {
                noiseFloor = (noiseFloor * 0.94f + rms * 0.06f).coerceIn(60f, maxNoiseFloor)
                if (hangoverSamples > 0) {
                    hangoverSamples = (hangoverSamples - count).coerceAtLeast(0)
                } else {
                    for (i in 0 until count) {
                        samples[i] = 0
                    }
                }
            }
        }
    }

    private fun updateState(transform: (UiState) -> UiState) {
        val next = transform(currentState)
        currentState = next
        mainHandler.post { listener.onUiStateChanged(next) }
    }
}
