package com.softkey.ime

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Samsung One UI–styled continuous Speech-to-Text panel that replaces the keyboard area:
 * - Compact header bar with short language selector (VI / EN / ...) and audio source selector
 *   (Mic / Device Audio / Both).
 * - Spacious One UI Focus Block displaying live continuous transcript at standard system text size (15.5sp).
 * - Thumb-reachable bottom controls (Back to Keyboard, Clear, Insert, Start/Stop).
 */
class RealtimeTranslatePanelView(
    context: Context,
    private val prefs: SoftKeyPrefs,
    private val onBackToKeyboard: () -> Unit,
    private val onSelectSourceLang: (String) -> Unit,
    private val onSelectAudioSource: (RealtimeAudioSource) -> Unit,
    private val onToggleListen: () -> Unit,
    private val onClearTranscripts: () -> Unit,
    private val onInsertText: () -> Unit,
) : FrameLayout(context) {

    private enum class PickerMode { NONE, SOURCE_LANG, AUDIO_SOURCE }

    private val d = resources.displayMetrics.density
    private val fontRegular = Typeface.create("sans-serif", Typeface.NORMAL)
    private val fontMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val fontBold = Typeface.create("sans-serif-medium", Typeface.BOLD)

    private var pickerMode: PickerMode = PickerMode.NONE
    private var lastState: RealtimeTranslateController.UiState = RealtimeTranslateController.UiState()

    // Main live transcript container
    private val mainContainer: LinearLayout
    private val controlBar: LinearLayout
    private val langBtn: TextView
    private val audioSrcBtn: TextView
    private val statusLine: TextView

    private val transcriptCard: LinearLayout
    private val transcriptHeader: TextView
    private val transcriptScroll: ScrollView
    private val transcriptTextView: TextView

    private val bottomBar: LinearLayout
    private val backKbBtn: TextView
    private val clearBtn: TextView
    private val insertBtn: TextView
    private val listenBtn: TextView

    // Inline One UI picker overlay
    private val pickerOverlay: LinearLayout
    private val pickerTitle: TextView
    private val pickerCloseBtn: TextView
    private val pickerList: LinearLayout

    init {
        val screenH = resources.displayMetrics.heightPixels
        val panelHeight = minOf((336 * d).toInt(), (screenH * 0.44f).toInt().coerceAtLeast((290 * d).toInt()))
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, panelHeight)

        // =====================================================================
        // 1) MAIN CONTINUOUS LIVE TRANSCRIPT VIEW
        // =====================================================================
        mainContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((10 * d).toInt(), (6 * d).toInt(), (10 * d).toInt(), (8 * d).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, panelHeight)
        }

        // Top control bar: [VI ▾]   [🎙 Mic ▾]
        controlBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (2 * d).toInt(), 0, (6 * d).toInt())
        }
        langBtn = makeCompactPill("VI ▾") { openPicker(PickerMode.SOURCE_LANG) }
        audioSrcBtn = makeCompactPill("🎙 Mic ▾") { openPicker(PickerMode.AUDIO_SOURCE) }

        controlBar.addView(langBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        controlBar.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        controlBar.addView(audioSrcBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        statusLine = TextView(context).apply {
            text = ""
            textSize = 13f
            typeface = fontRegular
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            setPadding((4 * d).toInt(), 0, (4 * d).toInt(), (6 * d).toInt())
        }

        // Spacious Focus Block for live speech-to-text output
        transcriptCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        transcriptHeader = TextView(context).apply {
            text = "VĂN BẢN TRỰC TIẾP · VI"
            textSize = 12.5f
            typeface = fontBold
            setSingleLine(true)
            setPadding(0, 0, 0, (6 * d).toInt())
        }
        transcriptTextView = TextView(context).apply {
            text = ""
            hint = "Lời nói hoặc âm thanh từ máy sẽ tự động chuyển thành văn bản tại đây..."
            textSize = 15.5f
            typeface = fontRegular
            setLineSpacing(3.5f * d, 1.0f)
            setOnClickListener { onInsertText() }
        }
        transcriptScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(
                transcriptTextView,
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
            )
        }
        transcriptCard.addView(transcriptHeader)
        transcriptCard.addView(transcriptScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Bottom ergonomic action row (thumb-reachable, standard 14sp labels)
        bottomBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * d).toInt(), 0, 0)
        }
        backKbBtn = makeCompactPill("⌨") { onBackToKeyboard() }
        clearBtn = makeCompactPill("Xóa") { onClearTranscripts() }
        insertBtn = makeCompactPill("Chèn") { onInsertText() }
        listenBtn = makeCompactPill("▶ Bắt đầu") { onToggleListen() }

        bottomBar.addView(backKbBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        bottomBar.addView(clearBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * d).toInt()
        })
        bottomBar.addView(insertBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = (6 * d).toInt()
        })
        bottomBar.addView(listenBtn)

        mainContainer.addView(controlBar)
        mainContainer.addView(statusLine)
        mainContainer.addView(transcriptCard)
        mainContainer.addView(bottomBar)

        // =====================================================================
        // 2) INLINE PICKER OVERLAY (Language / Audio Source)
        // =====================================================================
        pickerOverlay = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, panelHeight)
            visibility = View.GONE
        }
        val pickerHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (10 * d).toInt())
        }
        pickerTitle = TextView(context).apply {
            text = "Chọn"
            textSize = 16f
            typeface = fontBold
        }
        pickerCloseBtn = makeCompactPill("Đóng") { closePicker() }
        pickerHeaderRow.addView(pickerTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        pickerHeaderRow.addView(pickerCloseBtn)

        pickerList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val pickerScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(pickerList)
        }
        pickerOverlay.addView(pickerHeaderRow)
        pickerOverlay.addView(pickerScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        addView(mainContainer)
        addView(pickerOverlay)

        applyTheme()
    }

    fun renderState(state: RealtimeTranslateController.UiState) {
        lastState = state
        mainContainer.visibility = if (pickerMode == PickerMode.NONE) View.VISIBLE else View.GONE

        val langCode = state.sourceLangCode.uppercase()
        langBtn.text = "$langCode ▾"
        audioSrcBtn.text = "${state.audioSource.shortLabel} ▾"

        transcriptHeader.text = if (state.isRunning) {
            "● ĐANG NGHE · $langCode"
        } else {
            "VĂN BẢN TRỰC TIẾP · $langCode"
        }

        statusLine.text = state.statusText.ifEmpty {
            if (state.isRunning) "● Đang chuyển giọng nói thành văn bản..." else "Chọn ngôn ngữ, nguồn âm thanh rồi bấm Bắt đầu"
        }

        val display = buildString {
            if (state.committedText.isNotEmpty()) append(state.committedText)
            if (state.partialText.isNotEmpty()) {
                if (isNotEmpty()) append("\n")
                append("● ")
                append(state.partialText)
            }
        }
        transcriptTextView.text = display
        transcriptScroll.post { transcriptScroll.fullScroll(View.FOCUS_DOWN) }

        listenBtn.text = if (state.isRunning) "⏹ Dừng" else "▶ Bắt đầu"
        applyTheme()
    }

    fun applyTheme() {
        val pal = prefs.resolvedPalette()
        setBackgroundColor(pal.boardBg)
        mainContainer.setBackgroundColor(pal.boardBg)
        pickerOverlay.setBackgroundColor(pal.boardBg)

        val cardBg = if (pal.isDark) Color.rgb(38, 44, 56) else Color.WHITE
        val ink = pal.textPrimary
        val subInk = pal.textSecondary

        langBtn.setTextColor(ink)
        langBtn.background = rounded(pal.keyFnBg, 999 * d)
        audioSrcBtn.setTextColor(pal.accentText)
        audioSrcBtn.background = rounded(pal.accent, 999 * d)
        statusLine.setTextColor(subInk)

        transcriptCard.background = rounded(cardBg, 20 * d, pal.keyBorder)
        transcriptHeader.setTextColor(if (lastState.isRunning) Color.rgb(196, 68, 68) else pal.accent)
        transcriptTextView.setTextColor(ink)
        transcriptTextView.setHintTextColor(subInk)

        backKbBtn.setTextColor(ink)
        backKbBtn.background = rounded(pal.keyFnBg, 999 * d)
        clearBtn.setTextColor(ink)
        clearBtn.background = rounded(pal.keyFnBg, 999 * d)
        insertBtn.setTextColor(pal.accent)
        insertBtn.background = rounded(cardBg, 999 * d, pal.accent)
        listenBtn.setTextColor(if (lastState.isRunning) Color.WHITE else pal.accentText)
        listenBtn.background = rounded(
            if (lastState.isRunning) Color.rgb(192, 72, 72) else pal.accent,
            999 * d,
        )

        pickerTitle.setTextColor(ink)
        pickerCloseBtn.setTextColor(ink)
        pickerCloseBtn.background = rounded(pal.keyFnBg, 999 * d)
    }

    private fun openPicker(mode: PickerMode) {
        pickerMode = mode
        mainContainer.visibility = View.GONE
        pickerOverlay.visibility = View.VISIBLE
        pickerList.removeAllViews()

        val pal = prefs.resolvedPalette()
        val cardBg = if (pal.isDark) Color.rgb(38, 44, 56) else Color.WHITE

        when (mode) {
            PickerMode.AUDIO_SOURCE -> {
                pickerTitle.text = "Chọn nguồn âm thanh"
                for (src in RealtimeAudioSource.entries) {
                    val active = src == lastState.audioSource
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
                        background = rounded(if (active) pal.accent else cardBg, 16 * d, if (active) 0 else pal.keyBorder)
                        setOnClickListener {
                            closePicker()
                            onSelectAudioSource(src)
                        }
                    }
                    row.addView(TextView(context).apply {
                        text = "${src.shortLabel}  ${src.fullLabel}"
                        textSize = 15f
                        typeface = fontBold
                        setTextColor(if (active) pal.accentText else pal.textPrimary)
                    })
                    row.addView(TextView(context).apply {
                        text = src.description
                        textSize = 13.5f
                        typeface = fontRegular
                        setTextColor(if (active) pal.accentText else pal.textSecondary)
                        setPadding(0, (3 * d).toInt(), 0, 0)
                    })
                    pickerList.addView(
                        row,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = (8 * d).toInt() },
                    )
                }
            }
            PickerMode.SOURCE_LANG -> {
                pickerTitle.text = "Chọn ngôn ngữ nhận diện"
                SoftKeyPalettes.VOICE_CATALOG.chunked(2).forEach { chunk ->
                    val row = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    chunk.forEachIndexed { idx, (code, nativeName, _) ->
                        val active = code == lastState.sourceLangCode
                        val chip = TextView(context).apply {
                            text = "${code.uppercase()} · $nativeName"
                            textSize = 14.5f
                            typeface = if (active) fontBold else fontMedium
                            gravity = Gravity.CENTER
                            setSingleLine(true)
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding((10 * d).toInt(), (11 * d).toInt(), (10 * d).toInt(), (11 * d).toInt())
                            setTextColor(if (active) pal.accentText else pal.textPrimary)
                            background = rounded(if (active) pal.accent else cardBg, 14 * d, if (active) 0 else pal.keyBorder)
                            setOnClickListener {
                                closePicker()
                                onSelectSourceLang(code)
                            }
                        }
                        row.addView(
                            chip,
                            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                                if (idx > 0) marginStart = (8 * d).toInt()
                            },
                        )
                    }
                    repeat(2 - chunk.size) {
                        row.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f).apply {
                            marginStart = (8 * d).toInt()
                        })
                    }
                    pickerList.addView(
                        row,
                        LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = (8 * d).toInt() },
                    )
                }
            }
            PickerMode.NONE -> Unit
        }
    }

    private fun closePicker() {
        pickerMode = PickerMode.NONE
        pickerOverlay.visibility = View.GONE
        mainContainer.visibility = View.VISIBLE
    }

    private fun makeCompactPill(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 14f
        typeface = fontMedium
        gravity = Gravity.CENTER
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.END
        setPadding((12 * d).toInt(), (7 * d).toInt(), (12 * d).toInt(), (7 * d).toInt())
        setOnClickListener { onClick() }
    }

    private fun rounded(fill: Int, radius: Float, strokeColor: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius
            if (strokeColor != 0) {
                setStroke((1f * d).toInt().coerceAtLeast(1), strokeColor)
            }
        }
}
