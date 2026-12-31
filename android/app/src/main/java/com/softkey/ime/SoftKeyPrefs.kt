package com.softkey.ime

import android.content.Context
import android.graphics.Color
import java.io.File

data class OfficePalette(
    val id: Int,
    val name: String,
    val boardBg: Int,
    val keyBg: Int,
    val keyFnBg: Int,
    val keyBorder: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val accent: Int,
    val accentText: Int,
    val toolbarBg: Int,
    val isDark: Boolean,
)

object SoftKeyPalettes {
    val ALL = listOf(
        OfficePalette(
            id = 0,
            name = "Ivory Paper (Ngà văn phòng)",
            boardBg = Color.rgb(244, 242, 237),
            keyBg = Color.rgb(255, 255, 255),
            keyFnBg = Color.rgb(230, 226, 216),
            keyBorder = Color.rgb(214, 209, 198),
            textPrimary = Color.rgb(44, 48, 54),
            textSecondary = Color.rgb(108, 114, 124),
            accent = Color.rgb(74, 107, 130),
            accentText = Color.WHITE,
            toolbarBg = Color.rgb(237, 234, 227),
            isDark = false,
        ),
        OfficePalette(
            id = 1,
            name = "Morning Slate (Xanh sương)",
            boardBg = Color.rgb(234, 239, 245),
            keyBg = Color.rgb(249, 251, 253),
            keyFnBg = Color.rgb(215, 224, 235),
            keyBorder = Color.rgb(197, 209, 224),
            textPrimary = Color.rgb(31, 42, 55),
            textSecondary = Color.rgb(95, 109, 126),
            accent = Color.rgb(59, 94, 140),
            accentText = Color.WHITE,
            toolbarBg = Color.rgb(225, 232, 240),
            isDark = false,
        ),
        OfficePalette(
            id = 2,
            name = "Sage Mist (Xanh xô thơm)",
            boardBg = Color.rgb(238, 242, 238),
            keyBg = Color.rgb(250, 251, 249),
            keyFnBg = Color.rgb(220, 228, 220),
            keyBorder = Color.rgb(200, 212, 200),
            textPrimary = Color.rgb(36, 49, 42),
            textSecondary = Color.rgb(96, 114, 104),
            accent = Color.rgb(78, 116, 97),
            accentText = Color.WHITE,
            toolbarBg = Color.rgb(229, 235, 229),
            isDark = false,
        ),
        OfficePalette(
            id = 3,
            name = "Warm Sand (Cát ấm)",
            boardBg = Color.rgb(245, 239, 230),
            keyBg = Color.rgb(255, 253, 249),
            keyFnBg = Color.rgb(232, 221, 208),
            keyBorder = Color.rgb(216, 202, 186),
            textPrimary = Color.rgb(51, 43, 36),
            textSecondary = Color.rgb(122, 108, 95),
            accent = Color.rgb(140, 106, 74),
            accentText = Color.WHITE,
            toolbarBg = Color.rgb(238, 230, 219),
            isDark = false,
        ),
        OfficePalette(
            id = 4,
            name = "Twilight Ink (Tối dịu)",
            boardBg = Color.rgb(30, 34, 41),
            keyBg = Color.rgb(42, 48, 59),
            keyFnBg = Color.rgb(35, 40, 50),
            keyBorder = Color.rgb(56, 64, 78),
            textPrimary = Color.rgb(229, 233, 240),
            textSecondary = Color.rgb(148, 159, 176),
            accent = Color.rgb(122, 162, 196),
            accentText = Color.rgb(22, 26, 32),
            toolbarBg = Color.rgb(25, 29, 36),
            isDark = true,
        ),
    )

    val KEY_COLOR_SWATCHES = listOf(
        0 to "Mặc định",
        Color.WHITE to "Trắng tinh",
        Color.rgb(252, 248, 240) to "Ngà giấy",
        Color.rgb(238, 245, 252) to "Xanh sương",
        Color.rgb(238, 246, 240) to "Xô thơm",
        Color.rgb(248, 241, 232) to "Cát ấm",
        Color.rgb(52, 59, 71) to "Than dịu",
    )

    val FONT_STYLE_NAMES = listOf(
        "Mặc định",
        "Đậm rõ",
        "Mảnh thanh",
        "Cổ điển",
        "Kỹ thuật",
        "Nghiêng nhẹ",
    )

    val BACKGROUND_NAMES = listOf(
        "Màu chủ đề (Đơn sắc)",
        "Lụa Ngà (Ivory Silk)",
        "Sương Sớm (Morning Mist)",
        "Vải Xô Thơm (Sage Linen)",
        "Giấy Kẻ Ô Mờ (Office Grid)",
        "Hoàng Hôn Dịu (Twilight)",
        "Ảnh nền từ thư viện máy",
    )

    val EFFECT_NAMES = listOf(
        "Nhún nhẹ",
        "Sóng lan tỏa",
        "Mặt nước loang sóng",
        "Hoa đào",
        "Viền sáng dịu",
        "Phóng to phím",
        "Tắt hiệu ứng",
    )

    val IME_NAMES = listOf("Telex", "VNI", "VIQR", "EN")

    val VOICE_CATALOG = listOf(
        Triple("vi", "Tiếng Việt", "vi-VN"),
        Triple("en", "English", "en-US"),
        Triple("ja", "日本語", "ja-JP"),
        Triple("ko", "한국어", "ko-KR"),
        Triple("zh", "中文", "zh-CN"),
        Triple("fr", "Français", "fr-FR"),
        Triple("de", "Deutsch", "de-DE"),
        Triple("es", "Español", "es-ES"),
        Triple("th", "ไทย", "th-TH"),
    )

    fun localeFor(code: String): String =
        VOICE_CATALOG.firstOrNull { it.first == code }?.third ?: "vi-VN"
}

class SoftKeyPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("softkey_prefs", Context.MODE_PRIVATE)
    private val appContext = context.applicationContext

    init {
        if (!prefs.getBoolean("migrated_autocorrect_off_v1", false)) {
            prefs.edit()
                .putBoolean("autocorrect", false)
                .putBoolean("migrated_autocorrect_off_v1", true)
                .apply()
        }
    }

    var paletteId: Int
        get() = prefs.getInt("palette", 0)
        set(v) = prefs.edit().putInt("palette", v).apply()

    var customKeyColor: Int
        get() = prefs.getInt("custom_key_color", 0)
        set(v) = prefs.edit().putInt("custom_key_color", v).apply()

    var keyFontStyle: Int
        get() = prefs.getInt("key_font_style", 0)
        set(v) = prefs.edit().putInt("key_font_style", v.coerceIn(0, 5)).apply()

    var backgroundPreset: Int
        get() = prefs.getInt("bg_preset", 1) // Ivory Silk default
        set(v) = prefs.edit().putInt("bg_preset", v).apply()

    var keyOpacity: Float
        get() = prefs.getFloat("key_opacity", 0.92f)
        set(v) = prefs.edit().putFloat("key_opacity", v.coerceIn(0.0f, 1.0f)).apply()

    var bgDim: Float
        get() = prefs.getFloat("bg_dim", 0.15f)
        set(v) = prefs.edit().putFloat("bg_dim", v.coerceIn(0.0f, 0.7f)).apply()

    var keyEffect: Int
        get() = prefs.getInt("key_effect", 0) // SoftBounce
        set(v) = prefs.edit().putInt("key_effect", v).apply()

    var hapticEnabled: Boolean
        get() = prefs.getBoolean("haptic", true)
        set(v) = prefs.edit().putBoolean("haptic", v).apply()

    var keyHeightDp: Float
        get() = prefs.getFloat("key_height_dp", 50f)
        set(v) = prefs.edit().putFloat("key_height_dp", v.coerceIn(40f, 66f)).apply()

    var keyGapDp: Float
        get() = prefs.getFloat("key_gap_dp", 5f)
        set(v) = prefs.edit().putFloat("key_gap_dp", v.coerceIn(2f, 10f)).apply()

    var keyRadiusDp: Float
        get() = prefs.getFloat("key_radius_dp", 9f)
        set(v) = prefs.edit().putFloat("key_radius_dp", v.coerceIn(4f, 18f)).apply()

    var keyPaddingDp: Float
        get() = prefs.getFloat("key_padding_dp", 1f)
        set(v) = prefs.edit().putFloat("key_padding_dp", v.coerceIn(0f, 6f)).apply()

    var showNumberRow: Boolean
        get() = prefs.getBoolean("show_number_row", false)
        set(v) = prefs.edit().putBoolean("show_number_row", v).apply()

    var keyTextSizeSp: Float
        get() = prefs.getFloat("key_text_size_sp", 18f)
        set(v) = prefs.edit().putFloat("key_text_size_sp", v.coerceIn(13f, 26f)).apply()

    var voiceSilenceMs: Long
        get() = prefs.getLong("voice_silence_ms", 900L)
        set(v) = prefs.edit().putLong("voice_silence_ms", v.coerceIn(400L, 2500L)).apply()

    var inputMethod: Int
        get() = prefs.getInt("ime_method", 0) // Telex
        set(v) = prefs.edit().putInt("ime_method", v).apply()

    var autocorrect: Boolean
        get() = prefs.getBoolean("autocorrect", false)
        set(v) = prefs.edit().putBoolean("autocorrect", v).apply()

    var suggestions: Boolean
        get() = prefs.getBoolean("suggestions", true)
        set(v) = prefs.edit().putBoolean("suggestions", v).apply()

    var macros: Boolean
        get() = prefs.getBoolean("macros", true)
        set(v) = prefs.edit().putBoolean("macros", v).apply()

    var quickPaste: Boolean
        get() = prefs.getBoolean("quick_paste", true)
        set(v) = prefs.edit().putBoolean("quick_paste", v).apply()

    var readyLanguages: Set<String>
        get() = prefs.getStringSet("ready_langs", setOf("vi", "en", "ja")) ?: setOf("vi", "en", "ja")
        set(v) = prefs.edit().putStringSet("ready_langs", v.ifEmpty { setOf("vi") }).apply()

    var activeVoiceLang: String
        get() = prefs.getString("active_voice_lang", "vi") ?: "vi"
        set(v) = prefs.edit().putString("active_voice_lang", v).apply()

    var translateSourceLang: String
        get() = prefs.getString("rt_translate_src", "vi") ?: "vi"
        set(v) = prefs.edit().putString("rt_translate_src", v).apply()

    var translateAudioSource: Int
        get() = prefs.getInt("rt_translate_audio_src", 0) // 0=MIC, 1=DEVICE, 2=BOTH
        set(v) = prefs.edit().putInt("rt_translate_audio_src", v.coerceIn(0, 2)).apply()

    fun resolvedPalette(): OfficePalette {
        // Automatically harmonize boardBg, toolbarBg (TopBar), and keyFnBg (Shift/Backspace/Enter)
        // with the currently selected background preset!
        val bgBase = when (backgroundPreset) {
            1 -> OfficePalette( // Ivory Silk (Lụa Ngà)
                id = 0,
                name = "Ivory Silk",
                boardBg = Color.rgb(248, 245, 239),
                keyBg = Color.WHITE,
                keyFnBg = Color.rgb(233, 228, 218),
                keyBorder = Color.rgb(214, 208, 196),
                textPrimary = Color.rgb(44, 48, 54),
                textSecondary = Color.rgb(108, 114, 124),
                accent = Color.rgb(74, 107, 130),
                accentText = Color.WHITE,
                toolbarBg = Color.rgb(248, 245, 239),
                isDark = false,
            )
            2 -> OfficePalette( // Morning Mist (Sương Sớm)
                id = 1,
                name = "Morning Mist",
                boardBg = Color.rgb(235, 242, 249),
                keyBg = Color.rgb(250, 252, 255),
                keyFnBg = Color.rgb(212, 225, 240),
                keyBorder = Color.rgb(191, 208, 227),
                textPrimary = Color.rgb(31, 42, 55),
                textSecondary = Color.rgb(92, 108, 126),
                accent = Color.rgb(59, 94, 140),
                accentText = Color.WHITE,
                toolbarBg = Color.rgb(235, 242, 249),
                isDark = false,
            )
            3 -> OfficePalette( // Sage Linen (Vải Xô Thơm)
                id = 2,
                name = "Sage Linen",
                boardBg = Color.rgb(238, 243, 238),
                keyBg = Color.rgb(250, 252, 250),
                keyFnBg = Color.rgb(215, 227, 217),
                keyBorder = Color.rgb(194, 210, 196),
                textPrimary = Color.rgb(34, 48, 40),
                textSecondary = Color.rgb(94, 112, 102),
                accent = Color.rgb(78, 116, 97),
                accentText = Color.WHITE,
                toolbarBg = Color.rgb(238, 243, 238),
                isDark = false,
            )
            4 -> OfficePalette( // Office Grid (Giấy Kẻ Ô Mờ)
                id = 3,
                name = "Office Grid",
                boardBg = Color.rgb(244, 244, 242),
                keyBg = Color.WHITE,
                keyFnBg = Color.rgb(228, 229, 225),
                keyBorder = Color.rgb(208, 210, 206),
                textPrimary = Color.rgb(40, 44, 50),
                textSecondary = Color.rgb(106, 112, 120),
                accent = Color.rgb(74, 107, 130),
                accentText = Color.WHITE,
                toolbarBg = Color.rgb(244, 244, 242),
                isDark = false,
            )
            5 -> OfficePalette( // Twilight Horizon (Hoàng Hôn Dịu)
                id = 4,
                name = "Twilight Horizon",
                boardBg = Color.rgb(33, 39, 50),
                keyBg = Color.rgb(46, 54, 68),
                keyFnBg = Color.rgb(39, 46, 59),
                keyBorder = Color.rgb(64, 74, 92),
                textPrimary = Color.rgb(230, 234, 241),
                textSecondary = Color.rgb(152, 163, 180),
                accent = Color.rgb(122, 162, 196),
                accentText = Color.rgb(22, 26, 32),
                toolbarBg = Color.rgb(33, 39, 50),
                isDark = true,
            )
            else -> SoftKeyPalettes.ALL.getOrElse(paletteId) { SoftKeyPalettes.ALL[0] }.let {
                it.copy(toolbarBg = it.boardBg)
            }
        }

        if (customKeyColor == 0) return bgBase

        // Custom key color ONLY affects regular key caps; function keys stay harmonized with background
        val lum = (0.299 * Color.red(customKeyColor) + 0.587 * Color.green(customKeyColor) + 0.114 * Color.blue(customKeyColor))
        val isDarkKey = lum < 130.0
        val textOnKey = if (isDarkKey) Color.rgb(235, 239, 245) else Color.rgb(34, 38, 44)
        return bgBase.copy(keyBg = customKeyColor, textPrimary = textOnKey)
    }

    fun customBackgroundFile(): File = File(appContext.filesDir, "custom_bg.png")
}
