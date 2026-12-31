package com.softkey.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

class SoftKeyboardView(
    context: Context,
    private val prefs: SoftKeyPrefs,
    private val onKeyAction: (id: String) -> Unit,
    private val onBackspaceRepeat: (deleteWord: Boolean, count: Int) -> Unit,
    private val onSpaceSwipeSwitchLang: (forward: Boolean) -> Unit,
) : View(context) {

    private data class KeyRect(
        val id: String,
        val label: String,
        val rect: RectF,
        val isFn: Boolean,
    )

    private data class ActiveAnim(
        val id: String,
        val label: String,
        val rect: RectF,
        val touchX: Float,
        val touchY: Float,
        val startMs: Long,
    )

    private data class FallingPetal(
        var x: Float,
        var y: Float,
        val vx: Float,
        val vy: Float,
        var swayPhase: Float,
        val swaySpeed: Float,
        val swayAmp: Float,
        var rot: Float,
        val vrot: Float,
        val size: Float,
        val variant: Int,
    )

    private val density = resources.displayMetrics.density
    private val keyRects = mutableListOf<KeyRect>()
    private val activeAnims = mutableListOf<ActiveAnim>()
    private val fallingPetals = mutableListOf<FallingPetal>()
    private var lastPetalTickMs = 0L
    private var petalSeed = 1
    private val petalPath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private var customBitmap: Bitmap? = null
    private var customBgLoadedMtime: Long = -1L

    // Accelerated hold-to-delete state
    private val handler = Handler(Looper.getMainLooper())
    private var isHoldingBackspace = false
    private var backspaceDownMs = 0L
    private var backspaceTickCount = 0

    // Per-pointer tracking for ultra-responsive multi-touch fast typing!
    private var backspacePointerId = MotionEvent.INVALID_POINTER_ID
    private var spacePointerId = MotionEvent.INVALID_POINTER_ID
    private var spaceDownX = 0f
    private var spaceSwiped = false

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (!isHoldingBackspace) return
            val elapsed = System.currentTimeMillis() - backspaceDownMs
            backspaceTickCount++

            // Progressive acceleration: the longer held, the faster it deletes!
            val (nextDelayMs, deleteWord, count) = when {
                elapsed < 850L -> Triple(80L, false, 1)
                elapsed < 1650L -> Triple(52L, false, 1)
                elapsed < 2600L -> Triple(38L, false, 2)
                else -> Triple(55L, true, 1) // Delete whole words smoothly when held > 2.6s
            }

            onBackspaceRepeat(deleteWord, count)

            // Subtle throttled haptic tick + visual pulse
            if (prefs.hapticEnabled && backspaceTickCount % 2 == 0) {
                triggerGentleHaptic(8, 35)
            }
            keyRects.firstOrNull { it.id == "backspace" }?.let { bk ->
                if (prefs.keyEffect != 6) {
                    activeAnims.removeAll { it.id == "backspace" }
                    activeAnims.add(
                        ActiveAnim("backspace", "⌫", RectF(bk.rect), bk.rect.centerX(), bk.rect.centerY(), System.currentTimeMillis()),
                    )
                    invalidate()
                }
            }

            handler.postDelayed(this, nextDelayMs)
        }
    }

    var shiftActive: Boolean = false
        set(value) {
            field = value
            rebuildLayout(width, height)
            invalidate()
        }

    var capsLock: Boolean = false
        set(value) {
            field = value
            rebuildLayout(width, height)
            invalidate()
        }

    /// 0 = ABC letters, 1 = ?123 symbols, 2 = =\< special characters
    var keyboardPage: Int = 0
        set(value) {
            field = value
            rebuildLayout(width, height)
            invalidate()
        }

    var spaceCaption: String = "Tiếng Việt · Telex"
        set(value) {
            field = value
            rebuildLayout(width, height)
            invalidate()
        }

    fun reloadSettings() {
        val file = prefs.customBackgroundFile()
        if (prefs.backgroundPreset == 6 && file.exists()) {
            if (file.lastModified() != customBgLoadedMtime) {
                customBitmap?.recycle()
                customBitmap = BitmapFactory.decodeFile(file.absolutePath)
                customBgLoadedMtime = file.lastModified()
            }
        }
        requestLayout()
        rebuildLayout(width, height)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        stopBackspaceHold()
        super.onDetachedFromWindow()
    }

    private fun stopBackspaceHold() {
        isHoldingBackspace = false
        backspacePointerId = MotionEvent.INVALID_POINTER_ID
        handler.removeCallbacks(backspaceRepeatRunnable)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val keyH = prefs.keyHeightDp * density
        val gap = prefs.keyGapDp * density
        val pad = 10f * density
        val numRowExtra = if (prefs.showNumberRow && keyboardPage == 0) (keyH * 0.78f + gap) else 0f
        val h = (numRowExtra + keyH * 4f + gap * 3f + pad * 2f).toInt()
        setMeasuredDimension(w, h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildLayout(w, h)
    }

    private fun rebuildLayout(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        keyRects.clear()

        val keyH = prefs.keyHeightDp * density
        val gap = prefs.keyGapDp * density
        val padH = 6f * density
        val padV = 10f * density
        val innerW = w - padH * 2f
        val keyPad = prefs.keyPaddingDp * density

        val upper = shiftActive || capsLock
        val hasNumRow = prefs.showNumberRow && keyboardPage == 0
        val numRowH = keyH * 0.78f

        val rows: List<Pair<Float, List<Triple<String, String, Float>>>> = when (keyboardPage) {
            0 -> {
                val list = mutableListOf<Pair<Float, List<Triple<String, String, Float>>>>()
                if (hasNumRow) {
                    list.add(numRowH to "1234567890".map { Triple("$it", "$it", 1f) })
                }
                val r1 = (if (upper) "QWERTYUIOP" else "qwertyuiop").map { Triple("$it", "$it", 1f) }
                val r2 = (if (upper) "ASDFGHJKL" else "asdfghjkl").map { Triple("$it", "$it", 1f) }
                val r3 = buildList {
                    add(Triple("shift", if (capsLock) "⇪" else "⇧", 1.45f))
                    (if (upper) "ZXCVBNM" else "zxcvbnm").forEach { add(Triple("$it", "$it", 1f)) }
                    add(Triple("backspace", "⌫", 1.45f))
                }
                val r4 = listOf(
                    Triple("symbols_1", "?123", 1.35f),
                    Triple(",", ",", 0.85f),
                    Triple("lang_switch", "🌐", 1.0f),
                    Triple("space", spaceCaption, 4.4f),
                    Triple(".", ".", 0.85f),
                    Triple("enter", "↵", 1.5f),
                )
                list.add(keyH to r1)
                list.add(keyH to r2)
                list.add(keyH to r3)
                list.add(keyH to r4)
                list
            }
            1 -> {
                val r1 = "1234567890".map { Triple("$it", "$it", 1f) }
                val r2 = "@#\$_&-+()/".map { Triple("$it", "$it", 1f) }
                val r3 = buildList {
                    add(Triple("symbols_2", "=\\<", 1.45f))
                    "*\"':;!?".forEach { add(Triple("$it", "$it", 1f)) }
                    add(Triple("backspace", "⌫", 1.45f))
                }
                val r4 = listOf(
                    Triple("symbols_0", "ABC", 1.35f),
                    Triple(",", ",", 0.85f),
                    Triple("lang_switch", "🌐", 1.0f),
                    Triple("space", spaceCaption, 4.4f),
                    Triple(".", ".", 0.85f),
                    Triple("enter", "↵", 1.5f),
                )
                listOf(keyH to r1, keyH to r2, keyH to r3, keyH to r4)
            }
            else -> {
                val r1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "∆").map { Triple(it, it, 1f) }
                val r2 = listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { Triple(it, it, 1f) }
                val r3 = buildList {
                    add(Triple("symbols_1", "?123", 1.45f))
                    listOf("%", "©", "®", "™", "✓", "[", "]", "<", ">").forEach { add(Triple(it, it, 1f)) }
                    add(Triple("backspace", "⌫", 1.45f))
                }
                val r4 = listOf(
                    Triple("symbols_0", "ABC", 1.35f),
                    Triple("<", "<", 0.85f),
                    Triple("lang_switch", "🌐", 1.0f),
                    Triple("space", spaceCaption, 4.4f),
                    Triple(">", ">", 0.85f),
                    Triple("enter", "↵", 1.5f),
                )
                listOf(keyH to r1, keyH to r2, keyH to r3, keyH to r4)
            }
        }

        val fnIds = setOf("shift", "backspace", "symbols_0", "symbols_1", "symbols_2", "lang_switch", "enter")
        val alphaRow2Index = if (hasNumRow) 2 else 1
        var y = padV
        rows.forEachIndexed { rowIdx, (rowH, row) ->
            val totalWeight = row.sumOf { it.third.toDouble() }.toFloat()
            val inset = if (rowIdx == alphaRow2Index && keyboardPage == 0) innerW * 0.04f else 0f
            val rowW = innerW - inset * 2f
            val totalGaps = gap * (row.size - 1)
            val unitW = (rowW - totalGaps) / totalWeight
            var x = padH + inset
            for ((id, label, weight) in row) {
                val kw = unitW * weight
                val cell = RectF(x, y, x + kw, y + rowH)
                if (keyPad > 0f) {
                    val maxInsetX = (cell.width() * 0.16f).coerceAtMost(keyPad)
                    val maxInsetY = (cell.height() * 0.16f).coerceAtMost(keyPad)
                    cell.inset(maxInsetX, maxInsetY)
                }
                keyRects.add(KeyRect(id, label, cell, id in fnIds))
                x += kw + gap
            }
            y += rowH + gap
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pal = prefs.resolvedPalette()
        val now = System.currentTimeMillis()
        val effect = prefs.keyEffect
        val animDuration = when (effect) {
            2 -> 1450f // Soft, silky water ripples gliding across the keyboard
            3 -> 240f
            else -> 210f
        }
        activeAnims.removeAll { (now - it.startMs) >= animDuration }
        if (effect != 3 && fallingPetals.isNotEmpty()) {
            fallingPetals.clear()
        }

        drawBackground(canvas, pal)

        val radius = prefs.keyRadiusDp * density
        val keyAlpha = (prefs.keyOpacity * 255f).toInt().coerceIn(0, 255)
        val shadowAlpha = ((if (pal.isDark) 60 else 24) * prefs.keyOpacity).toInt().coerceIn(0, 60)
        val borderAlpha = (150 * prefs.keyOpacity.coerceAtLeast(0.18f)).toInt().coerceIn(0, 150)
        textPaint.typeface = when (prefs.keyFontStyle) {
            1 -> Typeface.create("sans-serif-medium", Typeface.BOLD)
            2 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
            3 -> Typeface.SERIF
            4 -> Typeface.MONOSPACE
            5 -> Typeface.create("sans-serif", Typeface.ITALIC)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val maxWaterRadius = hypot(width.toDouble(), height.toDouble()).toFloat() * 1.08f
        val waterRingOffsets = floatArrayOf(0f, 0.14f, 0.28f)

        for (k in keyRects) {
            var drawRect = RectF(k.rect)
            var waterSheen = 0f

            if (effect == 0) { // SoftBounce
                val anim = activeAnims.firstOrNull { it.id == k.id }
                if (anim != null) {
                    val t = ((now - anim.startMs) / animDuration).coerceIn(0f, 1f)
                    val scale = 1f - 0.075f * sin(t * PI).toFloat()
                    val dx = drawRect.width() * (1f - scale) * 0.5f
                    val dy = drawRect.height() * (1f - scale) * 0.5f
                    drawRect.inset(dx, dy)
                }
            } else if (effect == 2 && activeAnims.isNotEmpty()) {
                // Feather-light water glide: ultra-gentle 0.9dp bob & whisper-soft sheen
                val bandWidth = 36f * density
                for (anim in activeAnims) {
                    val t = ((now - anim.startMs) / animDuration).coerceIn(0f, 1f)
                    val dist = hypot((k.rect.centerX() - anim.touchX).toDouble(), (k.rect.centerY() - anim.touchY).toDouble()).toFloat()
                    for (ri in 0..1) {
                        val off = waterRingOffsets[ri]
                        val rt = ((t - off) / (1f - off)).coerceIn(0f, 1f)
                        if (rt <= 0f || rt >= 1f) continue
                        val eased = 1f - (1f - rt) * (1f - rt)
                        val waveR = (4f * density) + eased * maxWaterRadius
                        val delta = abs(dist - waveR)
                        if (delta < bandWidth) {
                            val crest = cos((delta / bandWidth) * PI * 0.5).toFloat()
                            val damp = (1f - rt) * (1f - rt) * (if (ri == 0) 1f else 0.55f)
                            val strength = crest * damp
                            drawRect.offset(0f, -0.9f * density * strength)
                            waterSheen = max(waterSheen, strength)
                        }
                    }
                }
            }

            // Soft elevation shadow (fades smoothly with key transparency)
            if (shadowAlpha > 2) {
                paint.style = Paint.Style.FILL
                paint.shader = null
                paint.color = Color.argb(shadowAlpha, 0, 0, 0)
                canvas.drawRoundRect(
                    drawRect.left,
                    drawRect.top + 1.8f * density,
                    drawRect.right,
                    drawRect.bottom + 1.8f * density,
                    radius,
                    radius,
                    paint,
                )
            }

            // Key body: Enter shares the exact same color as Backspace & Shift (only active Shift uses accent)
            val isActiveShift = k.id == "shift" && (shiftActive || capsLock)
            val baseColor = when {
                isActiveShift -> pal.accent
                k.isFn -> pal.keyFnBg
                else -> pal.keyBg
            }
            if (keyAlpha > 0) {
                paint.style = Paint.Style.FILL
                paint.shader = null
                paint.color = withAlpha(baseColor, keyAlpha)
                canvas.drawRoundRect(drawRect, radius, radius, paint)
            }

            // Whisper-soft translucent water sheen as gentle wave passes over
            if (waterSheen > 0.03f) {
                paint.color = if (pal.isDark) {
                    Color.argb((waterSheen * 24f).toInt().coerceIn(0, 28), 190, 224, 248)
                } else {
                    Color.argb((waterSheen * 22f).toInt().coerceIn(0, 26), 140, 195, 232)
                }
                canvas.drawRoundRect(drawRect, radius, radius, paint)
            }

            // Subtle border
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f * density
            paint.color = withAlpha(pal.keyBorder, borderAlpha)
            canvas.drawRoundRect(drawRect, radius, radius, paint)

            // Key label: larger, clearer symbols for Enter, Shift, and Backspace
            // Function keys always use background-contrasting ink so they stay readable even if customKeyColor is dark/light
            val fnTextColor = if (pal.isDark) Color.rgb(230, 234, 241) else Color.rgb(40, 44, 50)
            textPaint.color = when {
                isActiveShift -> pal.accentText
                k.id == "space" -> pal.textSecondary
                k.isFn -> fnTextColor
                else -> pal.textPrimary
            }
            textPaint.textSize = when {
                k.id == "enter" || k.id == "shift" || k.id == "backspace" ->
                    (prefs.keyTextSizeSp * 1.32f).coerceIn(21f, 30f) * density
                k.id == "space" -> (prefs.keyTextSizeSp * 0.68f).coerceIn(11f, 16f) * density
                k.isFn -> (prefs.keyTextSizeSp * 0.86f).coerceIn(13f, 20f) * density
                else -> prefs.keyTextSizeSp * density
            }
            val fm = textPaint.fontMetrics
            val cy = drawRect.centerY() - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(k.label, drawRect.centerX(), cy, textPaint)
        }

        // Overlay effects: 1=Ripple, 2=WaterBubble, 3=CherryBlossom, 4=SubtleGlow, 5=KeyPopup
        if (effect in 1..5) {
            for (anim in activeAnims) {
                val t = ((now - anim.startMs) / animDuration).coerceIn(0f, 1f)
                val fade = 1f - t
                when (effect) {
                    1 -> { // Ripple
                        paint.style = Paint.Style.FILL
                        paint.shader = null
                        val maxR = max(anim.rect.width(), anim.rect.height()) * 0.65f
                        paint.color = withAlpha(pal.accent, (fade * 105f).toInt())
                        canvas.drawCircle(anim.rect.centerX(), anim.rect.centerY(), 8f + maxR * t, paint)
                    }
                    2 -> { // Delicate, soft, natural calm-water ripples gliding across the keyboard
                        val cx = anim.touchX
                        val cy = anim.touchY

                        // Whisper-soft touch mist
                        if (t < 0.16f) {
                            val mistFade = 1f - (t / 0.16f)
                            paint.style = Paint.Style.FILL
                            paint.shader = null
                            paint.color = withAlpha(pal.accent, (mistFade * 24f).toInt())
                            canvas.drawCircle(cx, cy, (6f + 16f * (t / 0.16f)) * density, paint)
                        }

                        // 3 silky, feathery concentric rings with gentle ease-out & muted water transparency
                        val ringStrengths = floatArrayOf(1.0f, 0.62f, 0.36f)
                        val ringWidths = floatArrayOf(1.5f, 1.1f, 0.8f)

                        for (i in waterRingOffsets.indices) {
                            val rt = ((t - waterRingOffsets[i]) / (1f - waterRingOffsets[i])).coerceIn(0f, 1f)
                            if (rt <= 0f || rt >= 1f) continue

                            val eased = 1f - (1f - rt) * (1f - rt)
                            val r = (5f * density) + eased * maxWaterRadius
                            val ringFade = (1f - rt) * (1f - rt * 0.5f) * ringStrengths[i]
                            val strokeW = ringWidths[i] * density

                            // Soft halo band
                            paint.style = Paint.Style.STROKE
                            paint.shader = null
                            paint.strokeWidth = strokeW * 3.0f
                            paint.color = withAlpha(pal.accent, (ringFade * 18f).toInt().coerceIn(0, 26))
                            canvas.drawCircle(cx, cy, r, paint)

                            // Delicate water rim
                            paint.strokeWidth = strokeW
                            paint.color = withAlpha(pal.accent, (ringFade * 54f).toInt().coerceIn(0, 68))
                            canvas.drawCircle(cx, cy, r, paint)

                            // Subtle soft white highlight
                            paint.strokeWidth = (strokeW * 0.6f).coerceAtLeast(0.8f)
                            paint.color = Color.argb((ringFade * 64f).toInt().coerceIn(0, 75), 255, 255, 255)
                            canvas.drawCircle(cx - 0.8f * density, cy - 0.8f * density, (r - strokeW).coerceAtLeast(1f), paint)
                        }
                    }
                    3 -> { // Subtle pink touch halo for CherryBlossom (falling petals drawn below)
                        paint.style = Paint.Style.FILL
                        paint.shader = null
                        paint.color = Color.argb((fade * 52f).toInt(), 246, 176, 194)
                        canvas.drawCircle(anim.touchX, anim.touchY, (10f + 16f * t) * density, paint)
                    }
                    4 -> { // SubtleGlow
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 2.4f * density
                        paint.color = withAlpha(pal.accent, (fade * 200f).toInt())
                        val r = RectF(anim.rect)
                        r.inset(-2f * density, -2f * density)
                        canvas.drawRoundRect(r, radius + 2f * density, radius + 2f * density, paint)
                    }
                    5 -> { // KeyPopup
                        if (anim.label.length <= 3 && anim.id != "space") {
                            val pw = max(anim.rect.width() * 1.2f, 44f * density)
                            val ph = anim.rect.height() * 1.15f
                            val cx = anim.rect.centerX().coerceIn(pw * 0.55f, width - pw * 0.55f)
                            val cy = (anim.rect.top - ph * 0.45f).coerceAtLeast(ph * 0.52f)
                            val pr = RectF(cx - pw / 2f, cy - ph / 2f, cx + pw / 2f, cy + ph / 2f)

                            paint.style = Paint.Style.FILL
                            paint.shader = null
                            paint.color = withAlpha(pal.accent, 238)
                            canvas.drawRoundRect(pr, 10f * density, 10f * density, paint)

                            textPaint.color = pal.accentText
                            textPaint.textSize = (prefs.keyTextSizeSp + 5f) * density
                            val fm = textPaint.fontMetrics
                            canvas.drawText(
                                anim.label,
                                pr.centerX(),
                                pr.centerY() - (fm.ascent + fm.descent) * 0.5f,
                                textPaint,
                            )
                        }
                    }
                }
            }
        }

        // Update & draw falling cherry blossom petals all the way down to the bottom edge
        if (effect == 3 && fallingPetals.isNotEmpty()) {
            val dt = if (lastPetalTickMs == 0L) 0.016f else ((now - lastPetalTickMs) / 1000f).coerceIn(0.004f, 0.045f)
            lastPetalTickMs = now
            val bottomLimit = height + 14f * density
            val fadeZone = 32f * density

            val iter = fallingPetals.iterator()
            while (iter.hasNext()) {
                val p = iter.next()
                p.swayPhase += p.swaySpeed * dt
                p.x += (p.vx + sin(p.swayPhase.toDouble()).toFloat() * p.swayAmp) * dt
                p.y += p.vy * dt
                p.rot += p.vrot * dt

                if (p.y > bottomLimit) {
                    iter.remove()
                    continue
                }

                // Only fade out gently right as it reaches the bottom of the keyboard
                val distToBottom = (bottomLimit - p.y).coerceAtLeast(0f)
                val alphaFactor = (distToBottom / fadeZone).coerceIn(0f, 1f)
                drawSakuraPetal(canvas, p.x, p.y, p.size, p.rot, p.variant, alphaFactor)
            }
            if (fallingPetals.isEmpty()) {
                lastPetalTickMs = 0L
            }
        } else {
            lastPetalTickMs = 0L
        }

        if (activeAnims.isNotEmpty() || fallingPetals.isNotEmpty()) {
            postInvalidateOnAnimation()
        }
    }

    private fun spawnCherryPetals(x: Float, y: Float) {
        val count = 4
        for (i in 0 until count) {
            if (fallingPetals.size >= 48) {
                fallingPetals.removeAt(0)
            }
            petalSeed = (petalSeed * 1103515245 + 12345) and 0x7fffffff
            val r1 = (petalSeed % 1000) / 1000f
            petalSeed = (petalSeed * 1103515245 + 12345) and 0x7fffffff
            val r2 = (petalSeed % 1000) / 1000f

            val offsetX = (r1 - 0.5f) * 26f * density
            val offsetY = (r2 - 0.5f) * 10f * density
            fallingPetals.add(
                FallingPetal(
                    x = x + offsetX,
                    y = y + offsetY,
                    vx = (r1 - 0.5f) * 28f * density,
                    vy = (88f + r2 * 56f) * density,
                    swayPhase = r1 * 6.28f,
                    swaySpeed = 3.2f + r2 * 2.4f,
                    swayAmp = (18f + r1 * 18f) * density,
                    rot = r2 * 360f,
                    vrot = (if (i % 2 == 0) 1f else -1f) * (65f + r1 * 95f),
                    size = (6.5f + (i % 3) * 1.4f) * density,
                    variant = i % 3,
                ),
            )
        }
        if (lastPetalTickMs == 0L) {
            lastPetalTickMs = System.currentTimeMillis()
        }
    }

    private fun drawSakuraPetal(
        canvas: Canvas,
        x: Float,
        y: Float,
        size: Float,
        rot: Float,
        variant: Int,
        alphaFactor: Float,
    ) {
        val alpha = (alphaFactor * 232f).toInt().coerceIn(0, 235)
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(rot)

        // Delicate notched sakura petal silhouette
        petalPath.reset()
        petalPath.moveTo(0f, -size * 0.65f)
        petalPath.cubicTo(size * 0.62f, -size * 0.55f, size * 0.58f, size * 0.35f, size * 0.14f, size * 0.65f)
        petalPath.lineTo(0f, size * 0.44f)
        petalPath.lineTo(-size * 0.14f, size * 0.65f)
        petalPath.cubicTo(-size * 0.58f, size * 0.35f, -size * 0.62f, -size * 0.55f, 0f, -size * 0.65f)
        petalPath.close()

        paint.style = Paint.Style.FILL
        paint.shader = null
        paint.color = when (variant) {
            0 -> Color.argb(alpha, 248, 178, 198)
            1 -> Color.argb(alpha, 253, 208, 222)
            else -> Color.argb(alpha, 242, 158, 184)
        }
        canvas.drawPath(petalPath, paint)

        // Soft rosy core vein
        paint.color = Color.argb((alpha * 0.65f).toInt(), 230, 118, 150)
        canvas.drawCircle(0f, -size * 0.2f, size * 0.16f, paint)
        canvas.restore()
    }

    private fun drawBackground(canvas: Canvas, pal: OfficePalette) {
        paint.style = Paint.Style.FILL
        paint.shader = null
        val wf = width.toFloat()
        val hf = height.toFloat()

        when (prefs.backgroundPreset) {
            0 -> { // Solid
                paint.color = pal.boardBg
                canvas.drawRect(0f, 0f, wf, hf, paint)
            }
            1 -> { // Ivory Silk
                paint.shader = LinearGradient(
                    0f, 0f, 0f, hf,
                    Color.rgb(248, 245, 239), Color.rgb(235, 230, 220), Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, wf, hf, paint)
                paint.shader = null
                paint.color = Color.argb(40, 212, 198, 178)
                canvas.drawCircle(wf * 0.82f, hf * 0.25f, hf * 0.65f, paint)
            }
            2 -> { // Morning Mist
                paint.shader = LinearGradient(
                    0f, 0f, 0f, hf,
                    Color.rgb(235, 242, 249), Color.rgb(218, 229, 242), Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, wf, hf, paint)
                paint.shader = null
                paint.color = Color.argb(38, 140, 175, 212)
                canvas.drawCircle(wf * 0.2f, hf, hf * 0.75f, paint)
            }
            3 -> { // Sage Linen
                paint.shader = LinearGradient(
                    0f, 0f, 0f, hf,
                    Color.rgb(238, 243, 238), Color.rgb(223, 232, 224), Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, wf, hf, paint)
                paint.shader = null
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1f * density
                paint.color = Color.argb(24, 120, 148, 130)
                var x = -hf
                while (x < wf) {
                    canvas.drawLine(x, hf, x + hf, 0f, paint)
                    x += 16f * density
                }
            }
            4 -> { // Office Grid
                paint.color = Color.rgb(244, 244, 242)
                canvas.drawRect(0f, 0f, wf, hf, paint)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1f * density
                paint.color = Color.argb(28, 150, 158, 168)
                val step = 20f * density
                var x = step
                while (x < wf) {
                    canvas.drawLine(x, 0f, x, hf, paint)
                    x += step
                }
                var y = step
                while (y < hf) {
                    canvas.drawLine(0f, y, wf, y, paint)
                    y += step
                }
            }
            5 -> { // Twilight Horizon
                paint.shader = LinearGradient(
                    0f, 0f, 0f, hf,
                    Color.rgb(33, 39, 50), Color.rgb(47, 56, 72), Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, wf, hf, paint)
                paint.shader = null
                paint.color = Color.argb(32, 122, 162, 196)
                canvas.drawCircle(wf * 0.5f, hf * 1.15f, wf * 0.45f, paint)
            }
            6 -> { // Custom Image
                val bmp = customBitmap
                if (bmp != null) {
                    val src = Rect(0, 0, bmp.width, bmp.height)
                    val dst = Rect(0, 0, width, height)
                    canvas.drawBitmap(bmp, src, dst, null)
                    val dimAlpha = (prefs.bgDim * 255f).toInt().coerceIn(0, 190)
                    paint.color = if (pal.isDark) Color.argb(dimAlpha, 15, 18, 24) else Color.argb(dimAlpha, 245, 243, 238)
                    canvas.drawRect(0f, 0f, wf, hf, paint)
                } else {
                    paint.color = pal.boardBg
                    canvas.drawRect(0f, 0f, wf, hf, paint)
                }
            }
        }
    }

    /// Zero-dead-zone hit testing: exact rect first, otherwise snap to nearest key (eliminates dropped taps in gaps!)
    private fun findHitKey(x: Float, y: Float): KeyRect? {
        keyRects.firstOrNull { it.rect.contains(x, y) }?.let { return it }
        var best: KeyRect? = null
        var bestDistSq = Float.MAX_VALUE
        val maxSnap = 26f * density
        val maxSnapSq = maxSnap * maxSnap
        for (k in keyRects) {
            val dx = when {
                x < k.rect.left -> k.rect.left - x
                x > k.rect.right -> x - k.rect.right
                else -> 0f
            }
            val dy = when {
                y < k.rect.top -> k.rect.top - y
                y > k.rect.bottom -> y - k.rect.bottom
                else -> 0f
            }
            val dSq = dx * dx + dy * dy
            if (dSq < bestDistSq && dSq <= maxSnapSq) {
                bestDistSq = dSq
                best = k
            }
        }
        return best
    }

    private fun handlePointerDown(pointerId: Int, x: Float, y: Float) {
        val hit = findHitKey(x, y) ?: return

        if (prefs.keyEffect != 6) {
            if (prefs.keyEffect != 2) {
                activeAnims.removeAll { it.id == hit.id }
            } else if (activeAnims.size >= 8) {
                activeAnims.removeAt(0)
            }
            activeAnims.add(
                ActiveAnim(hit.id, hit.label, RectF(hit.rect), x, y, System.currentTimeMillis()),
            )
            if (prefs.keyEffect == 3) {
                spawnCherryPetals(x, y)
            }
            invalidate()
        }
        if (prefs.hapticEnabled) {
            triggerGentleHaptic(12, 48)
        }

        when (hit.id) {
            "backspace" -> {
                stopBackspaceHold()
                onKeyAction("backspace")
                isHoldingBackspace = true
                backspacePointerId = pointerId
                backspaceDownMs = System.currentTimeMillis()
                backspaceTickCount = 0
                handler.postDelayed(backspaceRepeatRunnable, 300L)
            }
            "space" -> {
                // If another space tap was pending without swipe, commit it first
                if (spacePointerId != MotionEvent.INVALID_POINTER_ID && !spaceSwiped) {
                    onKeyAction("space")
                }
                spacePointerId = pointerId
                spaceDownX = x
                spaceSwiped = false
            }
            else -> {
                // If user tapped a letter while holding space without swiping, commit space immediately in order
                if (spacePointerId != MotionEvent.INVALID_POINTER_ID && !spaceSwiped) {
                    onKeyAction("space")
                    spacePointerId = MotionEvent.INVALID_POINTER_ID
                }
                onKeyAction(hit.id)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                handlePointerDown(pid, event.getX(idx), event.getY(idx))
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (isHoldingBackspace && backspacePointerId != MotionEvent.INVALID_POINTER_ID) {
                    val idx = event.findPointerIndex(backspacePointerId)
                    if (idx >= 0) {
                        val bk = keyRects.firstOrNull { it.id == "backspace" }
                        if (bk != null) {
                            val expanded = RectF(bk.rect).apply { inset(-26f * density, -26f * density) }
                            if (!expanded.contains(event.getX(idx), event.getY(idx))) {
                                stopBackspaceHold()
                            }
                        }
                    }
                }
                if (spacePointerId != MotionEvent.INVALID_POINTER_ID && !spaceSwiped) {
                    val idx = event.findPointerIndex(spacePointerId)
                    if (idx >= 0) {
                        val dx = event.getX(idx) - spaceDownX
                        if (abs(dx) > 42f * density) {
                            spaceSwiped = true
                            if (prefs.hapticEnabled) triggerGentleHaptic(12, 48)
                            onSpaceSwipeSwitchLang(dx > 0f)
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                if (pid == backspacePointerId) {
                    stopBackspaceHold()
                }
                if (pid == spacePointerId) {
                    if (!spaceSwiped) {
                        onKeyAction("space")
                    }
                    spacePointerId = MotionEvent.INVALID_POINTER_ID
                    spaceSwiped = false
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                stopBackspaceHold()
                if (spacePointerId != MotionEvent.INVALID_POINTER_ID) {
                    if (!spaceSwiped) {
                        onKeyAction("space")
                    }
                    spacePointerId = MotionEvent.INVALID_POINTER_ID
                    spaceSwiped = false
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                stopBackspaceHold()
                spacePointerId = MotionEvent.INVALID_POINTER_ID
                spaceSwiped = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    @Suppress("DEPRECATION")
    private fun triggerGentleHaptic(durationMs: Long, amplitude: Int) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
        } catch (_: Throwable) {
        }
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
