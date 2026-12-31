package com.softkey.ime

import android.Manifest
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class SoftKeyImeService : InputMethodService() {

    private var enginePtr: Long = 0L
    private lateinit var prefs: SoftKeyPrefs
    private lateinit var rootLayout: LinearLayout
    private lateinit var toolbarRow: LinearLayout
    private lateinit var suggestionScroll: HorizontalScrollView
    private lateinit var suggestionContainer: LinearLayout
    private lateinit var voicePreviewScroll: HorizontalScrollView
    private lateinit var voicePreviewText: TextView
    private lateinit var micBtn: TextView
    private lateinit var emojiBtn: TextView
    private lateinit var settingsBtn: TextView
    private lateinit var shieldBadge: TextView
    private lateinit var keyboardView: SoftKeyboardView
    private lateinit var emojiPanel: LinearLayout
    private var emojiPanelVisible: Boolean = false

    private var isPasswordField: Boolean = false
    private var isLiveSpeechActive: Boolean = false
    private val isRecordingFlag = AtomicBoolean(false)
    private val commitOnStopFlag = AtomicBoolean(false)
    private val voiceSessionSeq = AtomicInteger(0)
    private var voiceThread: Thread? = null

    // Voice preview buffer + silence auto-commit + 60s idle RAM unload
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingVoiceText: String = ""
    private val silenceCommitRunnable = Runnable {
        finishVoiceSessionAndCommit()
    }
    private val idleUnloadRunnable = Runnable {
        if (!isLiveSpeechActive && !isRecordingFlag.get()) {
            Thread { RustBridge.nativeAsrUnload() }.start()
        }
    }

    private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureClipboardSafely()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = SoftKeyPrefs(this)
        enginePtr = RustBridge.nativeCreate()
        syncPrefsToRust()

        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.addPrimaryClipChangedListener(clipboardListener)
    }

    override fun onDestroy() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.removePrimaryClipChangedListener(clipboardListener)
        stopLiveSpeech(commitPending = false)
        if (enginePtr != 0L) {
            RustBridge.nativeDestroy(enginePtr)
            enginePtr = 0L
        }
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val d = resources.displayMetrics.density
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        // Clean, uncluttered top bar: [Mic] [Suggestions / Quick-Paste / Live Voice Preview] [Settings]
        // (No language badge on top bar — active language is displayed cleanly on the Spacebar!)
        toolbarRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
            minimumHeight = (42 * d).toInt()
        }

        micBtn = makePill("🎙", true) { onMicTapped() }
        emojiBtn = makePill("☺", false) { toggleEmojiPanel() }
        settingsBtn = makePill("⚙", false) {
            commitPendingVoiceText(stopListeningAfter = true)
            val intent = Intent(this, SettingsActivity::class.java).apply {
                setClassName(packageName, SettingsActivity::class.java.name)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP,
                )
            }
            startActivity(intent)
        }

        shieldBadge = TextView(this).apply {
            text = "🔒 Không lưu mật khẩu"
            textSize = 11.5f
            setTextColor(Color.WHITE)
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
            background = pillDrawable(Color.rgb(176, 68, 68), 10 * d)
            visibility = View.GONE
        }

        // Live voice preview bar — full width, traces the currently spoken words, auto-scrolls right
        voicePreviewText = TextView(this).apply {
            textSize = 14f
            setSingleLine(true)
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (6 * d).toInt())
            setOnClickListener {
                // Tap preview to commit immediately at cursor
                commitPendingVoiceText(stopListeningAfter = true)
            }
        }
        voicePreviewScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            visibility = View.GONE
            addView(
                voicePreviewText,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        suggestionContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        suggestionScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(suggestionContainer)
        }

        val voicePreviewParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = (4 * d).toInt()
            marginEnd = 0
        }
        val centerParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = (6 * d).toInt()
            marginEnd = (6 * d).toInt()
        }

        toolbarRow.addView(micBtn, pillParams(d))
        toolbarRow.addView(shieldBadge, pillParams(d))
        toolbarRow.addView(voicePreviewScroll, voicePreviewParams)
        toolbarRow.addView(suggestionScroll, centerParams)
        toolbarRow.addView(emojiBtn, pillParams(d))
        toolbarRow.addView(settingsBtn)

        keyboardView = SoftKeyboardView(
            context = this,
            prefs = prefs,
            onKeyAction = { keyId -> handleKeyPress(keyId) },
            onBackspaceRepeat = { deleteWord, count -> handleAcceleratedBackspace(deleteWord, count) },
            onSpaceSwipeSwitchLang = { _ -> onQuickSwitchLanguage() },
        )

        emojiPanel = buildEmojiPanel(d)
        emojiPanel.visibility = View.GONE

        rootLayout.addView(toolbarRow)
        rootLayout.addView(keyboardView)
        rootLayout.addView(emojiPanel)

        applyToolbarTheme()
        refreshToolbarDynamic()
        return rootLayout
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        // User changed focus to another field: commit any pending spoken voice text to previous cursor first!
        if (!restarting && pendingVoiceText.isNotEmpty()) {
            commitPendingVoiceText(stopListeningAfter = true)
        }
        super.onStartInput(attribute, restarting)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        syncPrefsToRust()

        // OS-LEVEL ZERO-PASSWORD GUARD
        isPasswordField = isPasswordEditor(info)
        val noLearn = info != null &&
            (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

        val ctxCode = when {
            isPasswordField -> 1 // Password
            noLearn -> 3         // Incognito
            else -> 0            // Normal
        }
        RustBridge.nativeSetContext(enginePtr, ctxCode)

        if (isPasswordField) {
            stopLiveSpeech(commitPending = false)
            if (emojiPanelVisible) {
                emojiPanelVisible = false
                emojiPanel.visibility = View.GONE
                keyboardView.visibility = View.VISIBLE
            }
        }

        keyboardView.reloadSettings()
        applyToolbarTheme()
        refreshToolbarDynamic()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (pendingVoiceText.isNotEmpty() && !isPasswordField) {
            commitPendingVoiceText(stopListeningAfter = true)
        } else {
            stopLiveSpeech(commitPending = false)
        }
        if (isPasswordField && enginePtr != 0L) {
            RustBridge.nativeSetContext(enginePtr, 1)
        }
        super.onFinishInputView(finishingInput)
    }

    private fun isPasswordEditor(info: EditorInfo?): Boolean {
        if (info == null) return false
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return (cls == InputType.TYPE_CLASS_TEXT && (
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            )) ||
            (cls == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    private fun syncPrefsToRust() {
        if (enginePtr == 0L) return
        RustBridge.nativeSetInputMethod(enginePtr, prefs.inputMethod)
        RustBridge.nativeSetConfigFlags(
            enginePtr,
            prefs.autocorrect,
            prefs.suggestions,
            prefs.macros,
            prefs.quickPaste,
        )
        val ready = prefs.readyLanguages
        for ((code, _, _) in SoftKeyPalettes.VOICE_CATALOG) {
            RustBridge.nativeSetVoiceLangReady(enginePtr, code, code in ready)
        }
        RustBridge.nativeSelectVoiceLang(enginePtr, prefs.activeVoiceLang)
    }

    private fun handleKeyPress(id: String) {
        // If user starts typing manually while voice preview has text, commit voice text first
        if (pendingVoiceText.isNotEmpty() && id != "lang_switch") {
            commitPendingVoiceText(stopListeningAfter = true)
        }
        when (id) {
            "shift" -> {
                if (keyboardView.shiftActive) {
                    keyboardView.capsLock = !keyboardView.capsLock
                    keyboardView.shiftActive = keyboardView.capsLock
                } else if (keyboardView.capsLock) {
                    keyboardView.capsLock = false
                } else {
                    keyboardView.shiftActive = true
                }
                return
            }
            "symbols_0" -> {
                keyboardView.keyboardPage = 0
                return
            }
            "symbols_1" -> {
                keyboardView.keyboardPage = 1
                return
            }
            "symbols_2" -> {
                keyboardView.keyboardPage = 2
                return
            }
            "lang_switch" -> {
                onQuickSwitchLanguage()
                return
            }
            "space" -> {
                applyRustResponse(RustBridge.nativeOnSpace(enginePtr))
            }
            "backspace" -> {
                if (!deleteSelectedTextIfAny()) {
                    applyRustResponse(RustBridge.nativeOnBackspace(enginePtr))
                }
            }
            "enter" -> {
                val resp = RustBridge.nativeOnEnter(enginePtr)
                if (resp.startsWith("ENTER|")) {
                    sendDefaultEditorAction(true)
                } else {
                    applyRustResponse(resp)
                }
            }
            else -> {
                val ch = if (keyboardView.shiftActive || keyboardView.capsLock) id.uppercase() else id
                if (keyboardView.shiftActive && !keyboardView.capsLock) {
                    keyboardView.shiftActive = false
                }
                applyRustResponse(RustBridge.nativeOnKeyChar(enginePtr, ch))
            }
        }
        refreshToolbarDynamic()
    }

    /// Deletes highlighted/selected text (e.g. after Select All) if present. Returns true if selection was deleted.
    private fun deleteSelectedTextIfAny(): Boolean {
        val ic = currentInputConnection ?: return false
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            // Clear any Rust composing state and replace selection with empty string
            RustBridge.nativeSetContext(enginePtr, if (isPasswordField) 1 else 0)
            ic.commitText("", 1)
            refreshToolbarDynamic()
            return true
        }
        return false
    }

    /// Accelerated delete when holding backspace: deletes faster and switches to whole-word delete on long hold.
    private fun handleAcceleratedBackspace(deleteWord: Boolean, count: Int) {
        if (deleteSelectedTextIfAny()) return
        val ic = currentInputConnection ?: return
        if (deleteWord) {
            // Clear any composing word first, then delete one whole word before cursor
            val resp = RustBridge.nativeOnBackspace(enginePtr)
            if (!resp.startsWith("DEL|")) {
                applyRustResponse(resp)
            } else {
                val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
                if (before.isNotEmpty()) {
                    var idx = before.length
                    while (idx > 0 && before[idx - 1].isWhitespace()) idx--
                    while (idx > 0 && !before[idx - 1].isWhitespace()) idx--
                    val delLen = (before.length - idx).coerceAtLeast(1)
                    ic.deleteSurroundingText(delLen, 0)
                }
            }
        } else {
            repeat(count) {
                applyRustResponse(RustBridge.nativeOnBackspace(enginePtr))
            }
        }
        refreshToolbarDynamic()
    }

    private fun applyRustResponse(raw: String) {
        val ic = currentInputConnection ?: return
        val parts = raw.split("|", limit = 3)
        val action = parts.getOrElse(0) { "COMP" }
        val payload = parts.getOrElse(1) { "" }
        val composing = parts.getOrElse(2) { "" }

        when (action) {
            "COMP" -> ic.setComposingText(composing, 1)
            "COMMIT" -> {
                ic.commitText(payload, 1)
                if (composing.isNotEmpty()) {
                    ic.setComposingText(composing, 1)
                }
            }
            "DEL" -> ic.deleteSurroundingText(1, 0)
            "ENTER" -> ic.commitText("\n", 1)
        }
    }

    private fun onQuickSwitchLanguage() {
        val next = RustBridge.nativeSwitchNextVoiceLang(enginePtr)
        prefs.activeVoiceLang = next
        // If user switched to English/other Latin language, keep Spacebar showing active language cleanly
        if (isLiveSpeechActive) {
            commitPendingVoiceText(stopListeningAfter = false)
            startLiveSpeech()
        }
        refreshToolbarDynamic()
    }

    private fun onMicTapped() {
        if (isPasswordField) {
            Toast.makeText(this, "🔒 Không dùng nhập giọng nói trong ô mật khẩu.", Toast.LENGTH_SHORT).show()
            return
        }

        if (isLiveSpeechActive) {
            finishVoiceSessionAndCommit()
            return
        }

        val hasAudioPerm = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!hasAudioPerm) {
            Toast.makeText(
                this,
                "Cần cấp quyền Micro trong Cài đặt → Giọng nói để dùng TinyASR offline.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        startLiveSpeech()
    }

    private fun startLiveSpeech() {
        stopLiveSpeech(commitPending = false)
        mainHandler.removeCallbacks(idleUnloadRunnable)

        val langCode = prefs.activeVoiceLang
        val langName = SoftKeyPalettes.VOICE_CATALOG
            .firstOrNull { it.first == langCode }?.second ?: langCode.uppercase()

        if (!TinyAsrModelManager.isLanguageAvailableOffline(this, langCode)) {
            Toast.makeText(
                this,
                "Chưa tải gói offline TinyASR cho $langName. Vào ⚙ Cài đặt → Giọng nói để tải.",
                Toast.LENGTH_LONG,
            ).show()
            refreshToolbarDynamic()
            return
        }

        val sessionId = voiceSessionSeq.incrementAndGet()
        isLiveSpeechActive = true
        isRecordingFlag.set(true)
        commitOnStopFlag.set(false)
        pendingVoiceText = ""
        updateVoicePreview("● Đang khởi động TinyASR...")
        refreshToolbarDynamic()

        val worker = Thread({
            var recorder: AudioRecord? = null
            var lastEmitted = ""
            try {
                val dirResult = TinyAsrModelManager.ensureReadyForLang(this, langCode)
                if (dirResult.isFailure) {
                    val msg = dirResult.exceptionOrNull()?.message ?: "Lỗi gói model offline"
                    postVoiceError(sessionId, msg)
                    return@Thread
                }
                val modelDir = dirResult.getOrThrow()

                val startResp = RustBridge.nativeAsrStart(modelDir.absolutePath, langCode)
                if (startResp != "OK") {
                    postVoiceError(sessionId, startResp.removePrefix("ERR|"))
                    return@Thread
                }

                if (!isRecordingFlag.get() || voiceSessionSeq.get() != sessionId) {
                    RustBridge.nativeAsrCancel()
                    return@Thread
                }

                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(3200)
                val bufBytes = (minBuf * 2).coerceAtLeast(6400)

                val rec = createAudioRecorder(sampleRate, bufBytes)
                if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                    RustBridge.nativeAsrCancel()
                    postVoiceError(sessionId, "Không thể mở Micro trên thiết bị.")
                    return@Thread
                }
                recorder = rec
                rec.startRecording()

                mainHandler.post {
                    if (voiceSessionSeq.get() == sessionId && isLiveSpeechActive) {
                        updateVoicePreview("● Đang nghe ($langName)...")
                        refreshToolbarDynamic()
                    }
                }

                // 100 ms chunks at 16 kHz mono = 1600 i16 samples
                val chunk = ShortArray(1600)
                while (isRecordingFlag.get() && voiceSessionSeq.get() == sessionId) {
                    val read = rec.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        val live = RustBridge.nativeAsrPushPcm(chunk, read).trim()
                        if (live.isNotEmpty() && live != lastEmitted) {
                            lastEmitted = live
                            mainHandler.post {
                                if (voiceSessionSeq.get() == sessionId && isLiveSpeechActive) {
                                    pendingVoiceText = live
                                    updateVoicePreview("● $live")
                                    scheduleSilenceCommit()
                                }
                            }
                        }
                    } else if (read < 0) {
                        break
                    }
                }

                try {
                    rec.stop()
                } catch (_: Throwable) {
                }
                rec.release()
                recorder = null

                if (commitOnStopFlag.getAndSet(false)) {
                    val finalized = RustBridge.nativeAsrFinish().trim().ifEmpty { lastEmitted }
                    mainHandler.post {
                        mainHandler.removeCallbacks(silenceCommitRunnable)
                        if (finalized.isNotEmpty() && !isPasswordField) {
                            currentInputConnection?.commitText("$finalized ", 1)
                        }
                        pendingVoiceText = ""
                        if (voiceSessionSeq.get() == sessionId) {
                            isLiveSpeechActive = false
                        }
                        scheduleIdleUnload()
                        refreshToolbarDynamic()
                    }
                } else {
                    RustBridge.nativeAsrCancel()
                    mainHandler.post {
                        if (voiceSessionSeq.get() == sessionId) {
                            isLiveSpeechActive = false
                        }
                        scheduleIdleUnload()
                        refreshToolbarDynamic()
                    }
                }
            } catch (e: Throwable) {
                try {
                    recorder?.stop()
                } catch (_: Throwable) {
                }
                try {
                    recorder?.release()
                } catch (_: Throwable) {
                }
                RustBridge.nativeAsrCancel()
                postVoiceError(sessionId, e.message ?: "Lỗi nhận diện giọng nói offline")
            }
        }, "softkey-tinyasr-audio")
        voiceThread = worker
        worker.start()
    }

    @Suppress("MissingPermission")
    private fun createAudioRecorder(sampleRate: Int, bufferBytes: Int): AudioRecord? {
        val sources = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
        )
        for (src in sources) {
            try {
                val rec = AudioRecord(
                    src,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferBytes,
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    return rec
                }
                rec.release()
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun postVoiceError(sessionId: Int, message: String) {
        mainHandler.post {
            if (voiceSessionSeq.get() == sessionId) {
                isLiveSpeechActive = false
                isRecordingFlag.set(false)
                pendingVoiceText = ""
                refreshToolbarDynamic()
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun scheduleSilenceCommit() {
        mainHandler.removeCallbacks(silenceCommitRunnable)
        mainHandler.postDelayed(silenceCommitRunnable, prefs.voiceSilenceMs)
    }

    private fun scheduleIdleUnload() {
        mainHandler.removeCallbacks(idleUnloadRunnable)
        mainHandler.postDelayed(idleUnloadRunnable, 60_000L)
    }

    /** Graceful stop triggered by Stop button or silence timeout: runs TinyASR full-context finish() and commits. */
    private fun finishVoiceSessionAndCommit() {
        mainHandler.removeCallbacks(silenceCommitRunnable)
        if (isRecordingFlag.get()) {
            commitOnStopFlag.set(true)
            isRecordingFlag.set(false)
            updateVoicePreview("● Đang hoàn tất...")
        } else {
            commitPendingVoiceText(stopListeningAfter = true)
        }
    }

    /** Immediate commit used when user taps preview, switches field, or starts typing a key. */
    private fun commitPendingVoiceText(stopListeningAfter: Boolean) {
        mainHandler.removeCallbacks(silenceCommitRunnable)
        val textToPaste = pendingVoiceText.trim()
        pendingVoiceText = ""

        if (textToPaste.isNotEmpty() && !isPasswordField) {
            currentInputConnection?.commitText("$textToPaste ", 1)
        }
        if (stopListeningAfter) {
            stopLiveSpeech(commitPending = false)
        }
        refreshToolbarDynamic()
    }

    private fun stopLiveSpeech(commitPending: Boolean) {
        mainHandler.removeCallbacks(silenceCommitRunnable)
        if (commitPending && pendingVoiceText.isNotEmpty() && !isPasswordField) {
            currentInputConnection?.commitText("${pendingVoiceText.trim()} ", 1)
        }
        pendingVoiceText = ""
        commitOnStopFlag.set(false)
        isRecordingFlag.set(false)
        isLiveSpeechActive = false
        voiceSessionSeq.incrementAndGet()
        scheduleIdleUnload()
    }

    private fun updateVoicePreview(display: String) {
        if (!::voicePreviewText.isInitialized) return
        val pal = prefs.resolvedPalette()
        voicePreviewText.text = display
        voicePreviewText.setTextColor(pal.textPrimary)
        voicePreviewScroll.post {
            voicePreviewScroll.fullScroll(View.FOCUS_RIGHT)
        }
    }

    private fun captureClipboardSafely() {
        if (enginePtr == 0L || isPasswordField) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = cm.primaryClip ?: return
        if (clip.itemCount == 0) return

        val isSensitive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        } else {
            false
        }
        val text = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        if (text.isNotEmpty()) {
            RustBridge.nativePushClipboard(enginePtr, text, isSensitive)
            refreshToolbarDynamic()
        }
    }

    private fun toggleEmojiPanel() {
        if (isPasswordField) return
        emojiPanelVisible = !emojiPanelVisible
        emojiPanel.visibility = if (emojiPanelVisible) View.VISIBLE else View.GONE
        keyboardView.visibility = if (emojiPanelVisible) View.GONE else View.VISIBLE
        applyToolbarTheme()
    }

    private fun buildEmojiPanel(d: Float): LinearLayout {
        val emojis = listOf(
            "😄", "😊", "😂", "🤣", "🥰", "😍", "😘", "🤭",
            "😢", "😭", "😔", "😤", "😠", "😮", "😴", "🤔",
            "👍", "👌", "🙏", "👏", "👋", "💪", "❤️", "💖",
            "🔥", "✨", "⭐", "🎉", "🥳", "🌸", "💐", "☕",
            "✅", "📌", "📅", "💼", "📊", "📝", "📩", "⚡",
        )
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
        }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (190 * d).toInt(),
            )
        }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        emojis.chunked(8).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            rowItems.forEach { icon ->
                row.addView(TextView(this).apply {
                    text = icon
                    textSize = 24f
                    gravity = Gravity.CENTER
                    setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
                    setOnClickListener {
                        currentInputConnection?.commitText(icon, 1)
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            grid.addView(row)
        }
        scroll.addView(grid)
        panel.addView(scroll)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt(), (2 * d).toInt())
        }
        val backBtn = makePill("ABC", false) { toggleEmojiPanel() }
        val delBtn = makePill("⌫", false) {
            if (!deleteSelectedTextIfAny()) {
                currentInputConnection?.deleteSurroundingText(1, 0)
            }
        }
        bottomBar.addView(backBtn)
        bottomBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bottomBar.addView(delBtn)
        panel.addView(bottomBar)
        return panel
    }

    private fun applyToolbarTheme() {
        if (!::toolbarRow.isInitialized) return
        val pal = prefs.resolvedPalette()
        val d = resources.displayMetrics.density
        rootLayout.setBackgroundColor(pal.boardBg)
        toolbarRow.setBackgroundColor(pal.toolbarBg)
        if (::emojiPanel.isInitialized) {
            emojiPanel.setBackgroundColor(pal.boardBg)
        }

        val topInk = if (pal.isDark) Color.rgb(230, 234, 241) else Color.rgb(40, 44, 50)
        emojiBtn.setTextColor(if (emojiPanelVisible) pal.accentText else topInk)
        emojiBtn.background = pillDrawable(if (emojiPanelVisible) pal.accent else pal.keyFnBg, 8 * d)
        settingsBtn.setTextColor(topInk)
        settingsBtn.background = pillDrawable(pal.keyFnBg, 8 * d)
        voicePreviewText.background = pillDrawable(pal.keyFnBg, 10 * d, strokeColor = pal.accent)
        voicePreviewText.setTextColor(topInk)
    }

    private fun refreshToolbarDynamic() {
        if (!::suggestionContainer.isInitialized || enginePtr == 0L) return
        val pal = prefs.resolvedPalette()
        val d = resources.displayMetrics.density

        val voiceInfo = RustBridge.nativeGetVoiceInfo(enginePtr).split("|")
        val activeCode = voiceInfo.getOrElse(0) { prefs.activeVoiceLang }
        val rustListening = voiceInfo.getOrElse(2) { "0" } == "1"
        val listening = isLiveSpeechActive || rustListening || pendingVoiceText.isNotEmpty()

        // Active language is displayed ONLY on the Spacebar (clean & Laban-Key style)
        val langNative = SoftKeyPalettes.VOICE_CATALOG
            .firstOrNull { it.first == activeCode }?.second ?: activeCode.uppercase()
        val imeLabel = SoftKeyPalettes.IME_NAMES.getOrElse(prefs.inputMethod) { "Telex" }
        keyboardView.spaceCaption = if (activeCode == "vi") "$langNative · $imeLabel" else langNative

        micBtn.text = if (listening) "⏹" else "🎙"
        micBtn.background = pillDrawable(
            if (listening) Color.rgb(192, 72, 72) else pal.accent,
            8 * d,
        )
        micBtn.setTextColor(if (listening) Color.WHITE else pal.accentText)

        shieldBadge.visibility = if (isPasswordField) View.VISIBLE else View.GONE
        micBtn.visibility = if (isPasswordField) View.GONE else View.VISIBLE
        // Hide Emoji & Settings buttons while voice preview is active so preview expands to maximum width!
        val hideRightControls = listening && !isPasswordField
        emojiBtn.visibility = if (hideRightControls || isPasswordField) View.GONE else View.VISIBLE
        settingsBtn.visibility = if (hideRightControls) View.GONE else View.VISIBLE

        if (listening && !isPasswordField) {
            voicePreviewScroll.visibility = View.VISIBLE
            suggestionScroll.visibility = View.GONE
            if (pendingVoiceText.isNotEmpty()) {
                updateVoicePreview("● $pendingVoiceText")
            }
            return
        }

        voicePreviewScroll.visibility = View.GONE
        suggestionScroll.visibility = if (isPasswordField) View.GONE else View.VISIBLE

        suggestionContainer.removeAllViews()
        if (isPasswordField) return

        val sugsRaw = RustBridge.nativeGetSuggestions(enginePtr)
        if (sugsRaw.isNotEmpty()) {
            for (line in sugsRaw.split("\n")) {
                if (line.isBlank()) continue
                val isAuto = line.startsWith("*")
                val word = if (isAuto) line.drop(1) else line
                val label = if (isAuto) "✨ $word" else word
                val pill = makePill(label, false) {
                    applyRustResponse(RustBridge.nativeApplySuggestion(enginePtr, word))
                    refreshToolbarDynamic()
                }
                pill.setTextColor(pal.textPrimary)
                pill.background = pillDrawable(pal.keyBg, 12 * d)
                suggestionContainer.addView(pill, pillParams(d))
            }
        } else {
            val clipRaw = RustBridge.nativeGetQuickPaste(enginePtr)
            if (clipRaw.isNotEmpty()) {
                val parts = clipRaw.split("|", limit = 3)
                val kind = parts.getOrElse(0) { "Paste" }
                val preview = parts.getOrElse(1) { "" }
                val fullText = parts.getOrElse(2) { "" }
                val pill = makePill("📋 $kind: $preview", false) {
                    currentInputConnection?.commitText(fullText, 1)
                }
                pill.setTextColor(pal.textPrimary)
                pill.background = pillDrawable(pal.keyBg, 12 * d, strokeColor = pal.accent)
                suggestionContainer.addView(pill, pillParams(d))
            }
        }
    }

    private fun makePill(text: String, isAccent: Boolean, onClick: () -> Unit): TextView {
        val d = resources.displayMetrics.density
        val pal = prefs.resolvedPalette()
        return TextView(this).apply {
            this.text = text
            textSize = 13f
            typeface = Typeface.DEFAULT
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
            setTextColor(if (isAccent) pal.accentText else pal.textPrimary)
            background = pillDrawable(if (isAccent) pal.accent else pal.keyBg, 8 * d)
            setOnClickListener { onClick() }
        }
    }

    private fun pillParams(d: Float) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.WRAP_CONTENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply {
        marginEnd = (5 * d).toInt()
    }

    private fun pillDrawable(fill: Int, radius: Float, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius
            if (strokeColor != 0) {
                setStroke((1.2f * resources.displayMetrics.density).toInt(), strokeColor)
            }
        }
}
