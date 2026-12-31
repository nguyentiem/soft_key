package com.softkey.ime

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class SettingsActivity : Activity() {

    companion object {
        const val EXTRA_REQUEST_MIC_PERMISSION = "com.softkey.ime.EXTRA_REQUEST_MIC_PERMISSION"
    }

    private enum class Page(val title: String, val subtitle: String) {
        Home("SoftKey", "Bàn phím mềm văn phòng tối giản"),
        Style("Phong cách phím", "Chủ đề, ảnh nền, hiệu ứng và kích thước"),
        Typing("Kiểu gõ và Gợi ý", "Bộ gõ tiếng Việt, chính tả và dán nhanh"),
        Voice("Giọng nói và Ngôn ngữ", "Micro, thời gian ngắt câu và ngôn ngữ"),
        Security("Bảo mật", "Quyền riêng tư và bảo vệ mật khẩu"),
        Sandbox("Gõ thử bàn phím", "Kiểm tra trực tiếp trên văn bản và mật khẩu"),
    }

    // Fixed Samsung One UI–inspired refined office theme for the Settings App itself
    private val appBg = Color.rgb(245, 244, 240)
    private val appCardBg = Color.WHITE
    private val appBorder = Color.rgb(228, 224, 216)
    private val appTextPrimary = Color.rgb(28, 32, 38)
    private val appTextSecondary = Color.rgb(106, 113, 124)
    private val appAccent = Color.rgb(66, 102, 132)
    private val appAccentSoft = Color.rgb(232, 239, 246)

    // Samsung One UI–like clean sans-serif typefaces
    private val fontRegular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val fontMedium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val fontBold: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)

    private lateinit var prefs: SoftKeyPrefs
    private var currentPage: Page = Page.Home
    private var mainScrollView: ScrollView? = null
    private var savedScrollY: Int = 0

    // Live keyboard + TopBar preview references
    private var livePreviewKeyboard: SoftKeyboardView? = null
    private var livePreviewTopBar: LinearLayout? = null
    private var livePreviewMic: TextView? = null
    private var livePreviewTranslate: TextView? = null
    private var livePreviewSug1: TextView? = null
    private var livePreviewSug2: TextView? = null
    private var livePreviewEmoji: TextView? = null
    private var livePreviewGear: TextView? = null

    private val REQ_PICK_IMAGE = 1001
    private val REQ_AUDIO_PERM = 1002
    private var returnAfterMicGrant: Boolean = false
    private var downloadingPackCode: String? = null
    private var downloadingPercent: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = SoftKeyPrefs(this)
        handleActionIntent(intent)
        render()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleActionIntent(intent)
        render()
    }

    private fun handleActionIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_REQUEST_MIC_PERMISSION, false) == true) {
            intent.removeExtra(EXTRA_REQUEST_MIC_PERMISSION)
            currentPage = Page.Voice
            savedScrollY = 0
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                returnAfterMicGrant = true
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_PERM)
            } else {
                returnAfterMicGrant = false
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (currentPage != Page.Home) {
            navigateTo(Page.Home)
        } else {
            super.onBackPressed()
        }
    }

    private fun navigateTo(page: Page) {
        currentPage = page
        savedScrollY = 0
        render()
    }

    private fun render(preserveScroll: Boolean = false) {
        if (preserveScroll) {
            savedScrollY = mainScrollView?.scrollY ?: savedScrollY
        }
        val d = resources.displayMetrics.density
        @Suppress("DEPRECATION")
        window.statusBarColor = appBg

        livePreviewKeyboard = null
        livePreviewTopBar = null

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(appBg)
        }

        outer.addView(buildHeader(d))

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
        }
        mainScrollView = scroll
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((18 * d).toInt(), (4 * d).toInt(), (18 * d).toInt(), (32 * d).toInt())
        }

        when (currentPage) {
            Page.Home -> buildHomeHub(body, d)
            Page.Style -> buildStylePage(body, d)
            Page.Typing -> buildTypingPage(body, d)
            Page.Voice -> buildVoicePage(body, d)
            Page.Security -> buildSecurityPage(body, d)
            Page.Sandbox -> buildSandboxPage(body, d)
        }

        scroll.addView(body)
        outer.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        if (currentPage == Page.Style) {
            outer.addView(buildLivePreviewDock(d))
            refreshLivePreview()
        }

        setContentView(outer)
        if (preserveScroll && savedScrollY > 0) {
            val targetY = savedScrollY
            scroll.post { scroll.scrollTo(0, targetY) }
        }
    }

    // =========================================================================
    // LEVEL 1: FIELD SETTING HEADER (Samsung One UI airy typography)
    // =========================================================================
    private fun buildHeader(d: Float): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(appBg)
            setPadding((20 * d).toInt(), (18 * d).toInt(), (20 * d).toInt(), (12 * d).toInt())

            val topRow = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            if (currentPage != Page.Home) {
                topRow.addView(TextView(this@SettingsActivity).apply {
                    text = "Quay lại"
                    textSize = 15f
                    typeface = fontMedium
                    setTextColor(appAccent)
                    setPadding(0, (4 * d).toInt(), (16 * d).toInt(), (4 * d).toInt())
                    setOnClickListener {
                        navigateTo(Page.Home)
                    }
                })
            }

            topRow.addView(View(this@SettingsActivity), LinearLayout.LayoutParams(0, 1, 1f))

            if (currentPage == Page.Home) {
                topRow.addView(TextView(this@SettingsActivity).apply {
                    text = "Gõ thử"
                    textSize = 14f
                    typeface = fontMedium
                    setTextColor(Color.WHITE)
                    setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
                    background = roundedBox(appAccent, 0, 20 * d)
                    setOnClickListener {
                        navigateTo(Page.Sandbox)
                    }
                })
            }
            addView(topRow)

            addView(TextView(this@SettingsActivity).apply {
                text = currentPage.title
                textSize = if (currentPage == Page.Home) 28f else 23f
                typeface = fontBold
                setTextColor(appTextPrimary)
                setPadding(0, (4 * d).toInt(), 0, (2 * d).toInt())
            })
            addView(TextView(this@SettingsActivity).apply {
                text = currentPage.subtitle
                textSize = 14f
                typeface = fontRegular
                setTextColor(appTextSecondary)
            })
        }
    }

    // =========================================================================
    // LIVE KEYBOARD + TOPBAR PREVIEW DOCK
    // =========================================================================
    private fun buildLivePreviewDock(d: Float): LinearLayout {
        val kbPal = prefs.resolvedPalette()
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(kbPal.boardBg)
        }

        dock.addView(View(this).apply {
            setBackgroundColor(appBorder)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1f * d).toInt())
        })

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * d).toInt(), (6 * d).toInt(), (8 * d).toInt(), (6 * d).toInt())
        }
        val mic = TextView(this).apply {
            text = "🎙"
            textSize = 13f
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
        }
        val translate = TextView(this).apply {
            text = "CC"
            textSize = 12.5f
            setPadding((9 * d).toInt(), (5 * d).toInt(), (9 * d).toInt(), (5 * d).toInt())
        }
        val sug1 = TextView(this).apply {
            text = "xin chào"
            textSize = 13f
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
        }
        val sug2 = TextView(this).apply {
            text = "cảm ơn"
            textSize = 13f
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
        }
        val emoji = TextView(this).apply {
            text = "☺"
            textSize = 13.5f
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
        }
        val gear = TextView(this).apply {
            text = "⚙"
            textSize = 13.5f
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
        }

        val pillLp = { endMargin: Int ->
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginEnd = (endMargin * d).toInt() }
        }
        topBar.addView(mic, pillLp(5))
        topBar.addView(translate, pillLp(6))
        topBar.addView(sug1, pillLp(6))
        topBar.addView(sug2, pillLp(6))
        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        topBar.addView(emoji, pillLp(5))
        topBar.addView(gear)

        livePreviewTopBar = topBar
        livePreviewMic = mic
        livePreviewTranslate = translate
        livePreviewSug1 = sug1
        livePreviewSug2 = sug2
        livePreviewEmoji = emoji
        livePreviewGear = gear

        val kbView = SoftKeyboardView(
            context = this,
            prefs = prefs,
            onKeyAction = { id ->
                when (id) {
                    "symbols_0" -> livePreviewKeyboard?.keyboardPage = 0
                    "symbols_1" -> livePreviewKeyboard?.keyboardPage = 1
                    "symbols_2" -> livePreviewKeyboard?.keyboardPage = 2
                    "shift" -> {
                        val pv = livePreviewKeyboard ?: return@SoftKeyboardView
                        pv.shiftActive = !pv.shiftActive
                    }
                }
            },
            onBackspaceRepeat = { _, _ -> },
            onSpaceSwipeSwitchLang = { _ -> },
        ).apply {
            val imeLabel = SoftKeyPalettes.IME_NAMES.getOrElse(prefs.inputMethod) { "Telex" }
            spaceCaption = "Tiếng Việt · $imeLabel"
        }
        livePreviewKeyboard = kbView

        dock.addView(topBar)
        dock.addView(kbView)
        return dock
    }

    private fun refreshLivePreview() {
        val d = resources.displayMetrics.density
        val kbPal = prefs.resolvedPalette()

        livePreviewTopBar?.setBackgroundColor(kbPal.toolbarBg)
        val topBtnText = if (kbPal.isDark) Color.rgb(230, 234, 241) else Color.rgb(40, 44, 50)
        livePreviewMic?.apply {
            setTextColor(kbPal.accentText)
            background = roundedBox(kbPal.accent, 0, 8 * d)
        }
        livePreviewTranslate?.apply {
            setTextColor(topBtnText)
            background = roundedBox(kbPal.keyFnBg, 0, 8 * d)
        }
        livePreviewSug1?.apply {
            setTextColor(topBtnText)
            background = roundedBox(kbPal.keyFnBg, 0, 12 * d)
        }
        livePreviewSug2?.apply {
            setTextColor(topBtnText)
            background = roundedBox(kbPal.keyFnBg, 0, 12 * d)
        }
        livePreviewEmoji?.apply {
            setTextColor(topBtnText)
            background = roundedBox(kbPal.keyFnBg, 0, 8 * d)
        }
        livePreviewGear?.apply {
            setTextColor(topBtnText)
            background = roundedBox(kbPal.keyFnBg, 0, 8 * d)
        }
        livePreviewKeyboard?.reloadSettings()
    }

    // =========================================================================
    // HOME HUB (Samsung One UI clean grouped sections)
    // =========================================================================
    private fun buildHomeHub(body: LinearLayout, d: Float) {
        val setupCard = sectionCard(d, padV = 14)
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        quickRow.addView(
            actionPill("Bật SoftKey", appBg, appTextPrimary, appBorder, d) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (8 * d).toInt()
            },
        )
        quickRow.addView(
            actionPill("Chọn bàn phím", appAccent, Color.WHITE, 0, d) {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showInputMethodPicker()
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (8 * d).toInt()
            },
        )
        setupCard.addView(quickRow)
        body.addView(setupCard)

        body.addView(subFieldTitle("Thiết kế bàn phím", d))
        val styleGroup = sectionCard(d, padV = 6)
        val fontName = SoftKeyPalettes.FONT_STYLE_NAMES.getOrElse(prefs.keyFontStyle) { "Mặc định" }
        val opacityPct = (prefs.keyOpacity * 100).toInt()
        val styleSummary = "Chữ ${prefs.keyTextSizeSp.toInt()}sp / $fontName / Độ mờ phím $opacityPct%"
        styleGroup.addView(menuPropertyRow("Phong cách phím", styleSummary, d) {
            navigateTo(Page.Style)
        })
        body.addView(styleGroup)

        body.addView(subFieldTitle("Nhập liệu và Ngôn ngữ", d))
        val inputGroup = sectionCard(d, padV = 6)
        val imeName = SoftKeyPalettes.IME_NAMES.getOrElse(prefs.inputMethod) { "Telex" }
        val typingSummary = buildString {
            append(imeName)
            if (prefs.autocorrect) append(" / Sửa chính tả")
            if (prefs.macros) append(" / Gõ tắt")
        }
        inputGroup.addView(menuPropertyRow("Kiểu gõ và Gợi ý", typingSummary, d) {
            navigateTo(Page.Typing)
        })
        inputGroup.addView(hairlineDivider(d))
        val readyNames = SoftKeyPalettes.VOICE_CATALOG
            .filter { it.first in prefs.readyLanguages }
            .joinToString(", ") { it.second }
        val silenceSec = String.format("%.1fs", prefs.voiceSilenceMs / 1000f)
        inputGroup.addView(menuPropertyRow("Giọng nói và Ngôn ngữ", "$readyNames / Ngắt câu $silenceSec", d) {
            navigateTo(Page.Voice)
        })
        body.addView(inputGroup)

        body.addView(subFieldTitle("An toàn và Kiểm thử", d))
        val secGroup = sectionCard(d, padV = 6)
        secGroup.addView(menuPropertyRow("Bảo mật và Quyền riêng tư", "Không lưu mật khẩu / Xử lý cục bộ", d) {
            navigateTo(Page.Security)
        })
        secGroup.addView(hairlineDivider(d))
        secGroup.addView(menuPropertyRow("Gõ thử bàn phím", "Kiểm tra văn bản thường và ô mật khẩu", d) {
            navigateTo(Page.Sandbox)
        })
        body.addView(secGroup)
    }

    // =========================================================================
    // SUB-PAGE: PHONG CÁCH PHÍM (Field -> Sub Field -> Properties + Circular 3D Carousels)
    // =========================================================================
    private fun buildStylePage(body: LinearLayout, d: Float) {
        // --- SUB FIELD 1: CHỮ VÀ MÀU PHÍM (Centerpiece: Font Style, Font Size, Key Color, Key Transparency) ---
        body.addView(subFieldTitle("Chữ và Màu phím", d))
        val fontZone = sectionCard(d, padV = 16)

        fontZone.addView(propertyLabel("Kiểu chữ trên phím", d))
        fontZone.addView(circularCarousel3D(
            d = d,
            itemCount = SoftKeyPalettes.FONT_STYLE_NAMES.size,
            selectedIndex = prefs.keyFontStyle,
            itemWidthDp = 128,
        ) { idx, isStart ->
            val name = SoftKeyPalettes.FONT_STYLE_NAMES[idx]
            val selected = prefs.keyFontStyle == idx
            val sampleTypeface = when (idx) {
                1 -> Typeface.create("sans-serif-medium", Typeface.BOLD)
                2 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
                3 -> Typeface.SERIF
                4 -> Typeface.MONOSPACE
                5 -> Typeface.create("sans-serif", Typeface.ITALIC)
                else -> Typeface.create("sans-serif", Typeface.NORMAL)
            }
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
                background = roundedBox(
                    if (selected) appAccentSoft else appBg,
                    if (selected) appAccent else appBorder,
                    16 * d,
                    if (selected) 2.2f else 1f,
                )
                setOnClickListener {
                    prefs.keyFontStyle = idx
                    render(preserveScroll = true)
                }
                if (isStart) {
                    addView(TextView(this@SettingsActivity).apply {
                        text = "Bắt đầu"
                        textSize = 10f
                        typeface = fontMedium
                        setTextColor(appAccent)
                    })
                }
                addView(TextView(this@SettingsActivity).apply {
                    text = "Aa"
                    textSize = 22f
                    typeface = sampleTypeface
                    setTextColor(if (selected) appAccent else appTextPrimary)
                    gravity = Gravity.CENTER
                })
                addView(TextView(this@SettingsActivity).apply {
                    text = name
                    textSize = 13f
                    typeface = if (selected) fontBold else fontRegular
                    setTextColor(if (selected) appAccent else appTextSecondary)
                    gravity = Gravity.CENTER
                })
            }
        })

        fontZone.addView(space(10, d))
        fontZone.addView(hairlineDivider(d))
        fontZone.addView(oneUiSliderRow(
            "Kích thước chữ trên phím",
            "${prefs.keyTextSizeSp.toInt()} sp",
            (prefs.keyTextSizeSp - 13f).toInt(),
            13,
            d,
        ) { p, valTv ->
            prefs.keyTextSizeSp = 13f + p
            valTv.text = "${prefs.keyTextSizeSp.toInt()} sp"
            refreshLivePreview()
        })

        fontZone.addView(hairlineDivider(d))
        fontZone.addView(space(12, d))
        fontZone.addView(propertyLabel("Màu mặt phím", d))
        val selectedKeyColorIdx = SoftKeyPalettes.KEY_COLOR_SWATCHES
            .indexOfFirst { it.first == prefs.customKeyColor }
            .coerceAtLeast(0)
        fontZone.addView(circularCarousel3D(
            d = d,
            itemCount = SoftKeyPalettes.KEY_COLOR_SWATCHES.size,
            selectedIndex = selectedKeyColorIdx,
            itemWidthDp = 114,
        ) { idx, isStart ->
            val (colorVal, label) = SoftKeyPalettes.KEY_COLOR_SWATCHES[idx]
            val selected = prefs.customKeyColor == colorVal
            val fill = if (colorVal == 0) appCardBg else colorVal
            val isDarkCap = colorVal != 0 && (0.299 * Color.red(colorVal) + 0.587 * Color.green(colorVal) + 0.114 * Color.blue(colorVal)) < 130.0
            val fg = if (isDarkCap) Color.WHITE else appTextPrimary
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
                background = roundedBox(fill, if (selected) appAccent else appBorder, 14 * d, if (selected) 2.2f else 1f)
                setOnClickListener {
                    prefs.customKeyColor = colorVal
                    render(preserveScroll = true)
                }
                if (isStart) {
                    addView(TextView(this@SettingsActivity).apply {
                        text = "Bắt đầu"
                        textSize = 10f
                        typeface = fontMedium
                        setTextColor(if (isDarkCap) Color.argb(210, 255, 255, 255) else appAccent)
                    })
                }
                addView(TextView(this@SettingsActivity).apply {
                    text = label
                    textSize = 14f
                    typeface = if (selected) fontBold else fontMedium
                    setTextColor(fg)
                    gravity = Gravity.CENTER
                })
            }
        })

        fontZone.addView(space(10, d))
        fontZone.addView(hairlineDivider(d))
        val transparencyPct = ((1f - prefs.keyOpacity) * 100f).toInt().coerceIn(0, 100)
        fontZone.addView(oneUiSliderRow(
            "Độ trong suốt của phím",
            "$transparencyPct%",
            transparencyPct,
            100,
            d,
        ) { p, valTv ->
            prefs.keyOpacity = 1f - (p / 100f)
            valTv.text = "$p%"
            refreshLivePreview()
        })
        body.addView(fontZone)

        // --- SUB FIELD 2: ẢNH NỀN PHÍM ---
        body.addView(subFieldTitle("Ảnh nền phím", d))
        val bgZone = sectionCard(d, padV = 16)
        bgZone.addView(propertyLabel("Mẫu ảnh nền mặc định", d))

        val bgColors = listOf(
            Color.rgb(240, 238, 233),
            Color.rgb(245, 241, 233),
            Color.rgb(227, 236, 246),
            Color.rgb(231, 238, 231),
            Color.rgb(242, 242, 240),
            Color.rgb(39, 46, 59),
            Color.rgb(232, 229, 222),
        )
        bgZone.addView(circularCarousel3D(
            d = d,
            itemCount = SoftKeyPalettes.BACKGROUND_NAMES.size,
            selectedIndex = prefs.backgroundPreset,
            itemWidthDp = 142,
        ) { idx, isStart ->
            val name = SoftKeyPalettes.BACKGROUND_NAMES[idx]
            val selected = prefs.backgroundPreset == idx
            val isDarkTile = idx == 5
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.BOTTOM
                setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
                minimumHeight = (82 * d).toInt()
                background = roundedBox(
                    bgColors.getOrElse(idx) { appBg },
                    if (selected) appAccent else appBorder,
                    16 * d,
                    if (selected) 2.2f else 1f,
                )
                setOnClickListener {
                    if (idx == 6) {
                        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                        }
                        startActivityForResult(intent, REQ_PICK_IMAGE)
                    } else {
                        prefs.backgroundPreset = idx
                        render(preserveScroll = true)
                    }
                }
                addView(buildStartMarkerRow(
                    isStart,
                    selected,
                    if (isDarkTile) Color.rgb(156, 198, 232) else appAccent,
                    if (isDarkTile) Color.rgb(176, 188, 204) else appTextSecondary,
                    d,
                ))
                addView(space(6, d))
                addView(TextView(this@SettingsActivity).apply {
                    text = name.substringBefore(" (")
                    textSize = 14f
                    typeface = if (selected) fontBold else fontMedium
                    setTextColor(if (isDarkTile) Color.rgb(235, 239, 245) else appTextPrimary)
                    maxLines = 2
                })
            }
        })

        bgZone.addView(space(10, d))
        bgZone.addView(hairlineDivider(d))
        bgZone.addView(oneUiSliderRow(
            "Lớp phủ làm dịu ảnh nền",
            "${(prefs.bgDim * 100).toInt()}%",
            (prefs.bgDim * 100f).toInt(),
            65,
            d,
        ) { p, valTv ->
            prefs.bgDim = p / 100f
            valTv.text = "${(prefs.bgDim * 100).toInt()}%"
            refreshLivePreview()
        })
        body.addView(bgZone)

        // --- SUB FIELD 3: HIỆU ỨNG TƯƠNG TÁC ---
        body.addView(subFieldTitle("Hiệu ứng tương tác", d))
        val effZone = sectionCard(d, padV = 16)
        effZone.addView(propertyLabel("Hiệu ứng khi ấn phím", d))
        effZone.addView(circularCarousel3D(
            d = d,
            itemCount = SoftKeyPalettes.EFFECT_NAMES.size,
            selectedIndex = prefs.keyEffect,
            itemWidthDp = 148,
        ) { idx, isStart ->
            val name = SoftKeyPalettes.EFFECT_NAMES[idx]
            val selected = prefs.keyEffect == idx
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding((14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt(), (14 * d).toInt())
                background = roundedBox(
                    if (selected) appAccent else appBg,
                    if (selected) appAccent else appBorder,
                    16 * d,
                    if (selected) 2f else 1f,
                )
                setOnClickListener {
                    prefs.keyEffect = idx
                    render(preserveScroll = true)
                }
                if (isStart) {
                    addView(TextView(this@SettingsActivity).apply {
                        text = "Bắt đầu"
                        textSize = 10.5f
                        typeface = fontMedium
                        setTextColor(if (selected) Color.argb(220, 255, 255, 255) else appAccent)
                        setPadding(0, 0, 0, (2 * d).toInt())
                    })
                }
                addView(TextView(this@SettingsActivity).apply {
                    text = name
                    textSize = 14.5f
                    typeface = if (selected) fontBold else fontMedium
                    setTextColor(if (selected) Color.WHITE else appTextPrimary)
                    gravity = Gravity.CENTER
                    maxLines = 2
                })
            }
        })

        effZone.addView(space(10, d))
        effZone.addView(hairlineDivider(d))
        effZone.addView(switchPropertyRow(
            "Rung nhẹ khi chạm phím",
            "Phản hồi xúc giác êm tay khi gõ",
            prefs.hapticEnabled,
            d,
        ) {
            prefs.hapticEnabled = it
        })
        body.addView(effZone)

        // --- SUB FIELD 4: BỐ CỤC VÀ KÍCH THƯỚC PHÍM ---
        body.addView(subFieldTitle("Bố cục và Kích thước phím", d))
        val sizeZone = sectionCard(d, padV = 12)
        sizeZone.addView(switchPropertyRow(
            "Hiển thị hàng phím số phía trên",
            "Hiện hàng số 1 đến 0 giữa thanh công cụ và phím chữ",
            prefs.showNumberRow,
            d,
        ) {
            prefs.showNumberRow = it
            refreshLivePreview()
        })
        sizeZone.addView(hairlineDivider(d))
        sizeZone.addView(oneUiSliderRow(
            "Chiều cao phím",
            "${prefs.keyHeightDp.toInt()} dp",
            (prefs.keyHeightDp - 40f).toInt(),
            26,
            d,
        ) { p, valTv ->
            prefs.keyHeightDp = 40f + p
            valTv.text = "${prefs.keyHeightDp.toInt()} dp"
            refreshLivePreview()
        })
        sizeZone.addView(hairlineDivider(d))
        sizeZone.addView(oneUiSliderRow(
            "Khoảng cách giữa các phím",
            "${prefs.keyGapDp.toInt()} dp",
            (prefs.keyGapDp - 2f).toInt(),
            8,
            d,
        ) { p, valTv ->
            prefs.keyGapDp = 2f + p
            valTv.text = "${prefs.keyGapDp.toInt()} dp"
            refreshLivePreview()
        })
        sizeZone.addView(hairlineDivider(d))
        sizeZone.addView(oneUiSliderRow(
            "Padding từng phím",
            "${prefs.keyPaddingDp.toInt()} dp",
            prefs.keyPaddingDp.toInt(),
            6,
            d,
        ) { p, valTv ->
            prefs.keyPaddingDp = p.toFloat()
            valTv.text = "$p dp"
            refreshLivePreview()
        })
        sizeZone.addView(hairlineDivider(d))
        sizeZone.addView(oneUiSliderRow(
            "Độ bo góc phím",
            "${prefs.keyRadiusDp.toInt()} dp",
            (prefs.keyRadiusDp - 4f).toInt(),
            14,
            d,
        ) { p, valTv ->
            prefs.keyRadiusDp = 4f + p
            valTv.text = "${prefs.keyRadiusDp.toInt()} dp"
            refreshLivePreview()
        })
        body.addView(sizeZone)
    }

    // =========================================================================
    // SUB-PAGE: TYPING & SUGGESTIONS
    // =========================================================================
    private fun buildTypingPage(body: LinearLayout, d: Float) {
        body.addView(subFieldTitle("Kiểu gõ tiếng Việt", d))
        val imeCard = sectionCard(d, padV = 14)
        val segRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        SoftKeyPalettes.IME_NAMES.forEachIndexed { idx, name ->
            val selected = prefs.inputMethod == idx
            val pill = TextView(this).apply {
                text = name
                textSize = 15f
                typeface = if (selected) fontBold else fontMedium
                gravity = Gravity.CENTER
                setPadding((10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt())
                setTextColor(if (selected) Color.WHITE else appTextPrimary)
                background = roundedBox(if (selected) appAccent else appBg, appBorder, 12 * d)
                setOnClickListener {
                    prefs.inputMethod = idx
                    render()
                }
            }
            segRow.addView(pill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (idx < 3) (8 * d).toInt() else 0
            })
        }
        imeCard.addView(segRow)
        body.addView(imeCard)

        body.addView(subFieldTitle("Hỗ trợ gõ thông minh", d))
        val optCard = sectionCard(d, padV = 6)
        optCard.addView(switchPropertyRow("Sửa lỗi chính tả tự động", "Tự sửa lỗi gõ nhầm phổ biến", prefs.autocorrect, d) {
            prefs.autocorrect = it
        })
        optCard.addView(hairlineDivider(d))
        optCard.addView(switchPropertyRow("Gợi ý từ và biểu tượng cảm xúc", "Hiển thị từ dự đoán và gợi ý cảm xúc theo từ đang gõ", prefs.suggestions, d) {
            prefs.suggestions = it
        })
        optCard.addView(hairlineDivider(d))
        optCard.addView(switchPropertyRow("Gõ tắt văn phòng", "k thành không, dc thành được, tks thành cảm ơn", prefs.macros, d) {
            prefs.macros = it
        })
        optCard.addView(hairlineDivider(d))
        optCard.addView(switchPropertyRow("Gợi ý dán nhanh", "Tự nhận diện mã OTP, liên kết và email", prefs.quickPaste, d) {
            prefs.quickPaste = it
        })
        body.addView(optCard)
    }

    // =========================================================================
    // SUB-PAGE: VOICE, SILENCE TIMEOUT & READY LANGUAGES
    // =========================================================================
    private fun buildVoicePage(body: LinearLayout, d: Float) {
        body.addView(subFieldTitle("Quyền Micro", d))
        val micCard = sectionCard(d, padV = 16)
        val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        micCard.addView(TextView(this).apply {
            text = if (granted) {
                "Đã cấp quyền Micro. Văn bản đang nói sẽ hiện ở thanh trên cùng và tự động dán vào vị trí con trỏ sau khi ngắt quãng hoặc đổi ô nhập."
            } else {
                "Cần cấp quyền Micro để nhập liệu bằng giọng nói trực tiếp trên bàn phím."
            }
            textSize = 14.5f
            typeface = fontRegular
            setTextColor(appTextSecondary)
        })
        if (!granted) {
            micCard.addView(space(14, d))
            micCard.addView(actionPill("Cấp quyền Micro", appAccent, Color.WHITE, 0, d) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_PERM)
            })
        }
        body.addView(micCard)

        body.addView(subFieldTitle("Thời gian ngắt câu tự dán", d))
        val silenceCard = sectionCard(d, padV = 14)
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(600L to "0.6s", 900L to "0.9s", 1200L to "1.2s", 1500L to "1.5s").forEachIndexed { idx, (ms, label) ->
            val active = prefs.voiceSilenceMs == ms
            val btn = TextView(this).apply {
                text = label
                textSize = 14.5f
                typeface = if (active) fontBold else fontMedium
                gravity = Gravity.CENTER
                setPadding((8 * d).toInt(), (11 * d).toInt(), (8 * d).toInt(), (11 * d).toInt())
                setTextColor(if (active) Color.WHITE else appTextPrimary)
                background = roundedBox(if (active) appAccent else appBg, appBorder, 10 * d)
                setOnClickListener {
                    prefs.voiceSilenceMs = ms
                    render()
                }
            }
            presetRow.addView(btn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = if (idx < 3) (8 * d).toInt() else 0
            })
        }
        silenceCard.addView(presetRow)
        silenceCard.addView(space(10, d))
        silenceCard.addView(hairlineDivider(d))
        val initProgress = ((prefs.voiceSilenceMs - 400L) / 100L).toInt().coerceIn(0, 21)
        silenceCard.addView(oneUiSliderRow(
            "Tùy chỉnh thời gian ngắt quãng",
            "${prefs.voiceSilenceMs} ms",
            initProgress,
            21,
            d,
        ) { p, valTv ->
            val ms = 400L + p * 100L
            prefs.voiceSilenceMs = ms
            valTv.text = "$ms ms"
        })
        body.addView(silenceCard)

        body.addView(subFieldTitle("Danh sách ngôn ngữ giọng nói", d))
        val langCard = sectionCard(d, padV = 12)
        langCard.addView(TextView(this).apply {
            text = "Nhận diện giọng nói hoạt động trực tiếp trên thiết bị, không cần Internet. Tiếng Việt được tích hợp sẵn; các ngôn ngữ khác chỉ cần tải 1 lần."
            textSize = 13.5f
            typeface = fontRegular
            setTextColor(appTextSecondary)
            setPadding(0, 0, 0, (10 * d).toInt())
        })
        val readySet = prefs.readyLanguages
        SoftKeyPalettes.VOICE_CATALOG.forEachIndexed { idx, (code, nativeName, _) ->
            val packInfo = TinyAsrModelManager.packForLang(code)
            val isOfflineReady = TinyAsrModelManager.isLanguageAvailableOffline(this, code)
            val isDownloadingThis = downloadingPackCode == code

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
            }
            val leftCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            val cb = CheckBox(this).apply {
                text = "$nativeName (${code.uppercase()})"
                textSize = 15.5f
                typeface = fontMedium
                isChecked = code in readySet
                setTextColor(appTextPrimary)
                setOnCheckedChangeListener { _, checked ->
                    val next = prefs.readyLanguages.toMutableSet()
                    if (checked) {
                        next.add(code)
                    } else if (next.size > 1) {
                        next.remove(code)
                    } else {
                        isChecked = true
                        Toast.makeText(this@SettingsActivity, "Cần giữ ít nhất 1 ngôn ngữ.", Toast.LENGTH_SHORT).show()
                    }
                    prefs.readyLanguages = next
                }
            }
            val statusLabel = TextView(this).apply {
                text = when {
                    isDownloadingThis -> "Đang tải gói offline... $downloadingPercent%"
                    isOfflineReady && packInfo.bundledInApk -> "Sẵn sàng Offline (Tích hợp sẵn)"
                    isOfflineReady -> "Sẵn sàng Offline (Đã tải)"
                    else -> "Chưa tải gói offline (~${packInfo.sizeMb} MB)"
                }
                textSize = 12f
                typeface = fontRegular
                setTextColor(if (isOfflineReady) Color.rgb(60, 128, 86) else appTextSecondary)
                setPadding((32 * d).toInt(), 0, 0, 0)
            }
            leftCol.addView(cb)
            leftCol.addView(statusLabel)
            row.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            if (!isOfflineReady) {
                row.addView(TextView(this).apply {
                    text = if (isDownloadingThis) "$downloadingPercent%" else "Tải"
                    textSize = 13.5f
                    typeface = fontMedium
                    setTextColor(Color.WHITE)
                    setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
                    background = roundedBox(if (isDownloadingThis) appTextSecondary else appAccent, 0, 14 * d)
                    setOnClickListener {
                        if (downloadingPackCode != null) {
                            Toast.makeText(this@SettingsActivity, "Đang tải một gói ngôn ngữ khác...", Toast.LENGTH_SHORT).show()
                            return@setOnClickListener
                        }
                        downloadingPackCode = code
                        downloadingPercent = 0
                        render(preserveScroll = true)
                        Thread {
                            val res = TinyAsrModelManager.downloadPack(this@SettingsActivity, code) { pct ->
                                runOnUiThread {
                                    downloadingPercent = pct
                                    statusLabel.text = "Đang tải gói offline... $pct%"
                                    this.text = "$pct%"
                                }
                            }
                            runOnUiThread {
                                downloadingPackCode = null
                                downloadingPercent = 0
                                if (res.isSuccess) {
                                    val next = prefs.readyLanguages.toMutableSet()
                                    next.add(code)
                                    prefs.readyLanguages = next
                                    Toast.makeText(this@SettingsActivity, "Đã tải gói offline cho $nativeName!", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(
                                        this@SettingsActivity,
                                        "Lỗi tải $nativeName: ${res.exceptionOrNull()?.message ?: "Cần mạng để tải gói lần đầu"}",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                                render(preserveScroll = true)
                            }
                        }.start()
                    }
                })
            } else {
                val isActive = prefs.activeVoiceLang == code
                row.addView(TextView(this).apply {
                    text = if (isActive) "Đang dùng" else "Chọn"
                    textSize = 13.5f
                    typeface = fontMedium
                    setTextColor(if (isActive) Color.WHITE else appAccent)
                    setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (6 * d).toInt())
                    background = roundedBox(if (isActive) appAccent else appAccentSoft, 0, 14 * d)
                    setOnClickListener {
                        val next = prefs.readyLanguages.toMutableSet()
                        next.add(code)
                        prefs.readyLanguages = next
                        prefs.activeVoiceLang = code
                        render(preserveScroll = true)
                    }
                })
            }
            langCard.addView(row)
            if (idx < SoftKeyPalettes.VOICE_CATALOG.lastIndex) langCard.addView(hairlineDivider(d))
        }
        body.addView(langCard)
    }

    // =========================================================================
    // SUB-PAGE: SECURITY & PRIVACY
    // =========================================================================
    private fun buildSecurityPage(body: LinearLayout, d: Float) {
        body.addView(subFieldTitle("Tiêu chuẩn an toàn", d))
        val card = sectionCard(d, padV = 14)
        listOf(
            "Tuyệt đối không lưu mật khẩu" to "Tự động phát hiện mọi ô nhập mật khẩu từ Android, tắt học từ, tắt gợi ý, tắt lịch sử dán nhanh và xóa sạch bộ nhớ đệm ngay lập tức.",
            "Xử lý hoàn toàn trên thiết bị" to "Toàn bộ bộ gõ, chính tả và bộ lọc an toàn chạy cục bộ trên thiết bị, không gửi dữ liệu gõ phím ra máy chủ.",
            "Bảo vệ lịch sử dán nhanh" to "Tôn trọng cờ nhạy cảm Android 13 trở lên và tự động chặn lưu chuỗi có cấu trúc mật khẩu hoặc mã khóa bí mật.",
        ).forEachIndexed { idx, (title, desc) ->
            card.addView(TextView(this).apply {
                text = title
                textSize = 16f
                typeface = fontBold
                setTextColor(appTextPrimary)
                setPadding(0, (8 * d).toInt(), 0, (4 * d).toInt())
            })
            card.addView(TextView(this).apply {
                text = desc
                textSize = 14f
                typeface = fontRegular
                setTextColor(appTextSecondary)
                setPadding(0, 0, 0, (12 * d).toInt())
            })
            if (idx < 2) card.addView(hairlineDivider(d))
        }
        body.addView(card)
    }

    // =========================================================================
    // SUB-PAGE: SANDBOX TEST
    // =========================================================================
    private fun buildSandboxPage(body: LinearLayout, d: Float) {
        body.addView(subFieldTitle("Văn bản thường", d))
        val normalCard = sectionCard(d, padV = 14)
        normalCard.addView(EditText(this).apply {
            hint = "Nhập thử văn bản tiếng Việt, giữ nút xóa để xóa nhanh hoặc thử nhập giọng nói..."
            textSize = 15.5f
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            setTextColor(appTextPrimary)
            setHintTextColor(appTextSecondary)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            background = roundedBox(appBg, appBorder, 14 * d)
        })
        body.addView(normalCard)

        body.addView(subFieldTitle("Ô mật khẩu (Không lưu)", d))
        val passCard = sectionCard(d, padV = 14)
        passCard.addView(EditText(this).apply {
            hint = "Nhập thử mật khẩu để kiểm tra chế độ tự động bảo vệ"
            textSize = 15.5f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(appTextPrimary)
            setHintTextColor(appTextSecondary)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            background = roundedBox(appBg, Color.rgb(176, 68, 68), 14 * d)
        })
        body.addView(passCard)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    prefs.customBackgroundFile().outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
                prefs.backgroundPreset = 6
                Toast.makeText(this, "Đã áp dụng ảnh nền bàn phím.", Toast.LENGTH_SHORT).show()
                render()
            } catch (e: Exception) {
                Toast.makeText(this, "Không thể nạp ảnh: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_AUDIO_PERM) {
            val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
            val shouldReturn = returnAfterMicGrant
            returnAfterMicGrant = false
            if (granted && shouldReturn) {
                Toast.makeText(this, "Đã cấp quyền Micro — chạm 🎙 để bắt đầu nói.", Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            if (!granted && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                Toast.makeText(
                    this,
                    "Vui lòng bật quyền Micro trong Cài đặt ứng dụng → Quyền.",
                    Toast.LENGTH_LONG,
                ).show()
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null),
                    ),
                )
            }
            render()
        }
    }

    // =========================================================================
    // INFINITE CIRCULAR 3D WHEEL CAROUSEL (Hero Center + Shrink Sides + Start Marker)
    // =========================================================================
    private class CircularCarousel3DView(
        context: Context,
        private val itemCount: Int,
        private val initialIndex: Int,
    ) : HorizontalScrollView(context) {
        private val density = resources.displayMetrics.density
        private var initializedScroll = false
        private var cycleWidthPx = 0

        init {
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            overScrollMode = OVER_SCROLL_NEVER
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength((44 * density).toInt())
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            val container = getChildAt(0) as? LinearLayout ?: return
            if (container.childCount >= itemCount * 2 && itemCount > 0) {
                val firstCycleStart = container.getChildAt(0).left
                val secondCycleStart = container.getChildAt(itemCount).left
                cycleWidthPx = (secondCycleStart - firstCycleStart).coerceAtLeast(1)

                if (!initializedScroll && width > 0) {
                    initializedScroll = true
                    val targetChild = container.getChildAt(itemCount + initialIndex.coerceIn(0, itemCount - 1))
                    val targetScroll = (targetChild.left + targetChild.width / 2) - width / 2
                    scrollTo(targetScroll.coerceAtLeast(0), 0)
                }
            }
            apply3DWheelTransforms()
        }

        override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
            super.onScrollChanged(l, t, oldl, oldt)
            // Seamless infinite circular loop wrap
            if (cycleWidthPx > 0) {
                if (l < cycleWidthPx * 0.45f) {
                    scrollTo(l + cycleWidthPx, t)
                    return
                } else if (l > cycleWidthPx * 1.55f) {
                    scrollTo(l - cycleWidthPx, t)
                    return
                }
            }
            apply3DWheelTransforms()
        }

        fun apply3DWheelTransforms() {
            val container = getChildAt(0) as? LinearLayout ?: return
            val vw = width.toFloat()
            if (vw <= 0f) return
            val centerX = scrollX + vw * 0.5f
            val halfW = vw * 0.48f

            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                val childCenter = child.left + child.width * 0.5f
                val norm = ((childCenter - centerX) / halfW).coerceIn(-1.2f, 1.2f)
                val dist = abs(norm).coerceIn(0f, 1f)

                // Hero center item is larger (1.10x), smoothly shrinking to 0.78x & fading toward edges
                child.cameraDistance = 9500f * density
                child.rotationY = -norm * 26f
                val scale = 1.10f - dist * 0.32f
                child.scaleX = scale
                child.scaleY = scale
                child.alpha = (1.0f - dist * 0.58f).coerceIn(0.38f, 1.0f)
                child.elevation = (1f - dist) * 6f * density
            }
        }
    }

    private fun circularCarousel3D(
        d: Float,
        itemCount: Int,
        selectedIndex: Int,
        itemWidthDp: Int,
        buildItem: (index: Int, isStartMarker: Boolean) -> View,
    ): LinearLayout {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding((24 * d).toInt(), (14 * d).toInt(), (24 * d).toInt(), (14 * d).toInt())
        }

        // Repeat 3 cycles so circular scrolling wraps seamlessly in both directions
        for (cycle in 0 until 3) {
            for (idx in 0 until itemCount) {
                val view = buildItem(idx, idx == 0)
                val lp = LinearLayout.LayoutParams(
                    (itemWidthDp * d).toInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginStart = (7 * d).toInt()
                    marginEnd = (7 * d).toInt()
                }
                inner.addView(view, lp)
            }
        }

        val carousel = CircularCarousel3DView(this, itemCount, selectedIndex).apply {
            addView(inner)
            post { apply3DWheelTransforms() }
        }
        wrapper.addView(carousel)

        // Subtle loop progress dots below carousel (dot 0 is pill-shaped to mark the start of the loop)
        val dotRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, (2 * d).toInt(), 0, (4 * d).toInt())
        }
        for (idx in 0 until itemCount) {
            val isStart = idx == 0
            val isSel = idx == selectedIndex
            val w = when {
                isSel -> (18 * d).toInt()
                isStart -> (10 * d).toInt()
                else -> (6 * d).toInt()
            }
            val h = (6 * d).toInt()
            val color = when {
                isSel -> appAccent
                isStart -> Color.rgb(154, 174, 192)
                else -> appBorder
            }
            dotRow.addView(View(this).apply {
                background = roundedBox(color, 0, 4 * d)
                layoutParams = LinearLayout.LayoutParams(w, h).apply {
                    marginStart = (3 * d).toInt()
                    marginEnd = (3 * d).toInt()
                }
            })
        }
        wrapper.addView(dotRow)
        return wrapper
    }

    private fun buildStartMarkerRow(
        isStart: Boolean,
        selected: Boolean,
        accentColor: Int,
        mutedColor: Int,
        d: Float,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        if (isStart) {
            addView(View(this@SettingsActivity).apply {
                background = roundedBox(accentColor, 0, 4 * d)
                layoutParams = LinearLayout.LayoutParams((7 * d).toInt(), (7 * d).toInt()).apply {
                    marginEnd = (5 * d).toInt()
                }
            })
            addView(TextView(this@SettingsActivity).apply {
                text = "Bắt đầu"
                textSize = 10.5f
                typeface = fontMedium
                setTextColor(accentColor)
            })
        } else {
            addView(TextView(this@SettingsActivity).apply {
                text = if (selected) "Đang chọn" else ""
                textSize = 10.5f
                typeface = fontMedium
                setTextColor(if (selected) accentColor else mutedColor)
            })
        }
    }

    // =========================================================================
    // SAMSUNG ONE UI–STYLE COMPONENT HELPERS (Field -> Sub Field -> Properties)
    // =========================================================================
    private fun subFieldTitle(title: String, d: Float): TextView = TextView(this).apply {
        text = title
        textSize = 15f
        typeface = fontBold
        setTextColor(appAccent)
        setPadding((8 * d).toInt(), (20 * d).toInt(), (8 * d).toInt(), (8 * d).toInt())
    }

    private fun propertyLabel(title: String, d: Float): TextView = TextView(this).apply {
        text = title
        textSize = 15.5f
        typeface = fontMedium
        setTextColor(appTextPrimary)
        setPadding((2 * d).toInt(), 0, (2 * d).toInt(), (4 * d).toInt())
    }

    private fun sectionCard(d: Float, padV: Int = 14): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        setPadding((18 * d).toInt(), (padV * d).toInt(), (18 * d).toInt(), (padV * d).toInt())
        background = roundedBox(appCardBg, appBorder, 22 * d)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = (6 * d).toInt() }
    }

    private fun menuPropertyRow(
        title: String,
        subtitle: String,
        d: Float,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((2 * d).toInt(), (15 * d).toInt(), (2 * d).toInt(), (15 * d).toInt())
        setOnClickListener { onClick() }

        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@SettingsActivity).apply {
                text = title
                textSize = 16.5f
                typeface = fontMedium
                setTextColor(appTextPrimary)
            })
            addView(TextView(this@SettingsActivity).apply {
                text = subtitle
                textSize = 13.5f
                typeface = fontRegular
                setTextColor(appTextSecondary)
                setPadding(0, (2 * d).toInt(), 0, 0)
                maxLines = 2
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        addView(TextView(this@SettingsActivity).apply {
            text = "Mở"
            textSize = 13.5f
            typeface = fontMedium
            setTextColor(appAccent)
            setPadding((12 * d).toInt(), 0, 0, 0)
        })
    }

    private fun switchPropertyRow(
        title: String,
        subtitle: String,
        checked: Boolean,
        d: Float,
        onChanged: (Boolean) -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((2 * d).toInt(), (14 * d).toInt(), (2 * d).toInt(), (14 * d).toInt())

        addView(LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@SettingsActivity).apply {
                text = title
                textSize = 16f
                typeface = fontMedium
                setTextColor(appTextPrimary)
            })
            addView(TextView(this@SettingsActivity).apply {
                text = subtitle
                textSize = 13f
                typeface = fontRegular
                setTextColor(appTextSecondary)
                setPadding(0, (2 * d).toInt(), (10 * d).toInt(), 0)
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        addView(Switch(this@SettingsActivity).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onChanged(v) }
        })
    }

    /// Large, well-spaced Samsung One UI–style SeekBar row with custom thick track & 22dp thumb
    private fun oneUiSliderRow(
        label: String,
        initialValueText: String,
        initial: Int,
        maxVal: Int,
        d: Float,
        onChanged: (Int, TextView) -> Unit,
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding((2 * d).toInt(), (16 * d).toInt(), (2 * d).toInt(), (16 * d).toInt())

        val valueTv = TextView(this@SettingsActivity).apply {
            text = initialValueText
            textSize = 15f
            typeface = fontBold
            setTextColor(appAccent)
        }
        val header = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (12 * d).toInt())
            addView(TextView(this@SettingsActivity).apply {
                text = label
                textSize = 16f
                typeface = fontMedium
                setTextColor(appTextPrimary)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(valueTv)
        }
        addView(header)

        val trackBg = GradientDrawable().apply {
            setColor(appBorder)
            cornerRadius = 4 * d
            setSize(-1, (6 * d).toInt())
        }
        val trackProgress = ClipDrawable(
            GradientDrawable().apply {
                setColor(appAccent)
                cornerRadius = 4 * d
                setSize(-1, (6 * d).toInt())
            },
            Gravity.START,
            ClipDrawable.HORIZONTAL,
        )
        val progressLayer = LayerDrawable(arrayOf(trackBg, trackProgress)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
        val thumbDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(appAccent)
            setStroke((3 * d).toInt(), Color.WHITE)
            setSize((24 * d).toInt(), (24 * d).toInt())
        }

        addView(SeekBar(this@SettingsActivity).apply {
            max = maxVal
            progress = initial.coerceIn(0, maxVal)
            progressDrawable = progressLayer
            thumb = thumbDrawable
            splitTrack = false
            minimumHeight = (36 * d).toInt()
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) onChanged(p, valueTv)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
    }

    private fun actionPill(
        label: String,
        bg: Int,
        fg: Int,
        stroke: Int,
        d: Float,
        onClick: () -> Unit,
    ): TextView = TextView(this).apply {
        text = label
        textSize = 15f
        typeface = fontMedium
        gravity = Gravity.CENTER
        setTextColor(fg)
        setPadding((14 * d).toInt(), (13 * d).toInt(), (14 * d).toInt(), (13 * d).toInt())
        background = roundedBox(bg, stroke, 14 * d)
        setOnClickListener { onClick() }
    }

    private fun hairlineDivider(d: Float): View = View(this).apply {
        setBackgroundColor(Color.argb(120, Color.red(appBorder), Color.green(appBorder), Color.blue(appBorder)))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (0.9f * d).toInt().coerceAtLeast(1),
        )
    }

    private fun space(dp: Int, d: Float): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, (dp * d).toInt())
    }

    private fun roundedBox(fill: Int, stroke: Int, radius: Float, strokeWidthDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius
            if (stroke != 0) {
                setStroke((strokeWidthDp * resources.displayMetrics.density).toInt().coerceAtLeast(1), stroke)
            }
        }
}
