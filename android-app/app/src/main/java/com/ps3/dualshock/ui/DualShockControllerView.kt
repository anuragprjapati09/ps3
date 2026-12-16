package com.ps3.dualshock.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.ps3.dualshock.model.ControllerState
import com.ps3.dualshock.model.Ps3Button
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Hardware-accelerated multi-touch PlayStation DualShock 3 controller view.
 * Supports simultaneous thumbsticks, pressure-sensitive L2/R2 triggers (0..255),
 * 8-way D-Pad, face buttons, L1/R1/L3/R3, START/SELECT/PS, and live telemetry HUD.
 */
class DualShockControllerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onStateChanged(state: ControllerState)
        fun onHapticPulse()
    }

    var listener: Listener? = null
    var stickDeadzone: Float = 0.08f
    var invertRightY: Boolean = false
    var showTelemetryHud: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var gyroSteerX: Float = 0f
        set(value) {
            field = value.coerceIn(-1f, 1f)
            emitState(triggerHaptic = false)
            invalidate()
        }

    private enum class TouchTarget {
        LEFT_STICK,
        RIGHT_STICK,
        DPAD,
        L2_TRIGGER,
        R2_TRIGGER,
        BUTTON
    }

    private data class PointerAssignment(
        val target: TouchTarget,
        val button: Ps3Button? = null
    )

    private data class CircleZone(
        var cx: Float = 0f,
        var cy: Float = 0f,
        var radius: Float = 0f
    ) {
        fun contains(x: Float, y: Float, extraScale: Float = 1.15f): Boolean =
            hypot(x - cx, y - cy) <= radius * extraScale
    }

    private val activePointers = HashMap<Int, PointerAssignment>()
    private val buttonZones = LinkedHashMap<Ps3Button, CircleZone>()
    private val rectZones = LinkedHashMap<Ps3Button, RectF>()

    private val dpadCenter = CircleZone()
    private val leftStickZone = CircleZone()
    private val rightStickZone = CircleZone()
    private val l2Rect = RectF()
    private val r2Rect = RectF()
    private val hudRect = RectF()

    private var leftStickRawX = 0f
    private var leftStickRawY = 0f
    private var rightStickRawX = 0f
    private var rightStickRawY = 0f
    private var leftStickActive = false
    private var rightStickActive = false

    private var l2Value = 0
    private var r2Value = 0
    private val pressedButtons = HashSet<Ps3Button>()
    private var currentState = ControllerState()

    // Paints
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#131926")
        style = Paint.Style.FILL
    }
    private val shellBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#243047")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val padBasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1B2333")
        style = Paint.Style.FILL
    }
    private val padStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val activeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val symbolPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    private val stickKnobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val triggerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val hudBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B80F172A")
        style = Paint.Style.FILL
    }
    private val hudTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }

    private val tempPath = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeLayout(w.toFloat(), h.toFloat())
    }

    private fun computeLayout(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val unit = min(w / 16f, h / 9f)

        bgPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            Color.parseColor("#090C12"),
            Color.parseColor("#0F1522"),
            Shader.TileMode.CLAMP
        )

        buttonZones.clear()
        rectZones.clear()

        // Top Shoulders: L2 (analog trigger), L1 below it; R2 (analog trigger), R1 below it
        val shoulderW = unit * 2.35f
        val l2H = unit * 1.45f
        val l1H = unit * 0.85f
        val topMargin = unit * 0.28f
        val sideMargin = unit * 0.45f

        l2Rect.set(sideMargin, topMargin, sideMargin + shoulderW, topMargin + l2H)
        rectZones[Ps3Button.L1] = RectF(
            sideMargin,
            l2Rect.bottom + unit * 0.16f,
            sideMargin + shoulderW,
            l2Rect.bottom + unit * 0.16f + l1H
        )

        r2Rect.set(w - sideMargin - shoulderW, topMargin, w - sideMargin, topMargin + l2H)
        rectZones[Ps3Button.R1] = RectF(
            w - sideMargin - shoulderW,
            r2Rect.bottom + unit * 0.16f,
            w - sideMargin,
            r2Rect.bottom + unit * 0.16f + l1H
        )

        // D-Pad (Left-Upper area)
        val dpadCx = w * 0.17f
        val dpadCy = h * 0.50f
        dpadCenter.cx = dpadCx
        dpadCenter.cy = dpadCy
        dpadCenter.radius = unit * 1.85f

        // Face Buttons Diamond (Right-Upper area)
        val faceCx = w * 0.83f
        val faceCy = h * 0.50f
        val faceSpread = unit * 1.25f
        val faceBtnR = unit * 0.72f
        buttonZones[Ps3Button.TRIANGLE] = CircleZone(faceCx, faceCy - faceSpread, faceBtnR)
        buttonZones[Ps3Button.CIRCLE] = CircleZone(faceCx + faceSpread, faceCy, faceBtnR)
        buttonZones[Ps3Button.CROSS] = CircleZone(faceCx, faceCy + faceSpread, faceBtnR)
        buttonZones[Ps3Button.SQUARE] = CircleZone(faceCx - faceSpread, faceCy, faceBtnR)

        // Analog Sticks (Symmetrical DualShock 3 bottom-inner positions)
        val stickR = unit * 1.48f
        leftStickZone.cx = w * 0.35f
        leftStickZone.cy = h * 0.69f
        leftStickZone.radius = stickR

        rightStickZone.cx = w * 0.65f
        rightStickZone.cy = h * 0.69f
        rightStickZone.radius = stickR

        // L3 and R3 tactile stick-press buttons just above outer side of sticks
        val l3r3R = unit * 0.44f
        buttonZones[Ps3Button.L3] = CircleZone(leftStickZone.cx - stickR * 0.88f, leftStickZone.cy - stickR * 0.92f, l3r3R)
        buttonZones[Ps3Button.R3] = CircleZone(rightStickZone.cx + stickR * 0.88f, rightStickZone.cy - stickR * 0.92f, l3r3R)

        // Center Console: SELECT, PS, START
        val centerY = h * 0.34f
        val sysW = unit * 1.25f
        val sysH = unit * 0.54f
        val psR = unit * 0.58f
        buttonZones[Ps3Button.PS] = CircleZone(w * 0.5f, centerY, psR)
        rectZones[Ps3Button.SELECT] = RectF(
            w * 0.5f - psR - unit * 0.35f - sysW,
            centerY - sysH * 0.5f,
            w * 0.5f - psR - unit * 0.35f,
            centerY + sysH * 0.5f
        )
        rectZones[Ps3Button.START] = RectF(
            w * 0.5f + psR + unit * 0.35f,
            centerY - sysH * 0.5f,
            w * 0.5f + psR + unit * 0.35f + sysW,
            centerY + sysH * 0.5f
        )

        // Telemetry HUD box at top center
        val hudW = unit * 5.6f
        val hudH = unit * 1.65f
        hudRect.set(w * 0.5f - hudW * 0.5f, topMargin, w * 0.5f + hudW * 0.5f, topMargin + hudH)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val unit = min(w / 16f, h / 9f)

        // Background
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Subtle DualShock grip silhouette
        drawControllerShell(canvas, w, h, unit)

        // Analog Triggers (L2 / R2) and Shoulder Bumpers (L1 / R1)
        drawTriggerPad(canvas, l2Rect, "L2", l2Value, unit)
        drawTriggerPad(canvas, r2Rect, "R2", r2Value, unit)
        rectZones[Ps3Button.L1]?.let { drawRectButton(canvas, it, "L1", pressedButtons.contains(Ps3Button.L1), unit) }
        rectZones[Ps3Button.R1]?.let { drawRectButton(canvas, it, "R1", pressedButtons.contains(Ps3Button.R1), unit) }

        // D-Pad
        drawDpad(canvas, unit)

        // Face Buttons (Triangle, Circle, Cross, Square)
        drawFaceButton(canvas, Ps3Button.TRIANGLE, Color.parseColor("#2EE6A6"), unit)
        drawFaceButton(canvas, Ps3Button.CIRCLE, Color.parseColor("#FF4D6D"), unit)
        drawFaceButton(canvas, Ps3Button.CROSS, Color.parseColor("#4DA6FF"), unit)
        drawFaceButton(canvas, Ps3Button.SQUARE, Color.parseColor("#E066FF"), unit)

        // Analog Sticks & L3/R3
        drawAnalogStick(canvas, leftStickZone, currentState.leftStickX, currentState.leftStickY, "L", leftStickActive, unit)
        drawAnalogStick(canvas, rightStickZone, currentState.rightStickX, currentState.rightStickY, "R", rightStickActive, unit)
        buttonZones[Ps3Button.L3]?.let { drawSmallCircleButton(canvas, it, "L3", pressedButtons.contains(Ps3Button.L3), unit) }
        buttonZones[Ps3Button.R3]?.let { drawSmallCircleButton(canvas, it, "R3", pressedButtons.contains(Ps3Button.R3), unit) }

        // SELECT, PS, START
        rectZones[Ps3Button.SELECT]?.let { drawRectButton(canvas, it, "SELECT", pressedButtons.contains(Ps3Button.SELECT), unit * 0.8f) }
        rectZones[Ps3Button.START]?.let { drawRectButton(canvas, it, "START", pressedButtons.contains(Ps3Button.START), unit * 0.8f) }
        buttonZones[Ps3Button.PS]?.let { drawPsButton(canvas, it, pressedButtons.contains(Ps3Button.PS), unit) }

        // Live Programming Telemetry HUD
        if (showTelemetryHud) {
            drawTelemetryHud(canvas, unit)
        }
    }

    private fun drawControllerShell(canvas: Canvas, w: Float, h: Float, unit: Float) {
        val pad = unit * 0.25f
        val rect = RectF(pad, unit * 2.7f, w - pad, h - pad)
        canvas.drawRoundRect(rect, unit * 1.4f, unit * 1.4f, shellPaint)
        canvas.drawRoundRect(rect, unit * 1.4f, unit * 1.4f, shellBorderPaint)
    }

    private fun drawTriggerPad(canvas: Canvas, rect: RectF, label: String, value: Int, unit: Float) {
        val corner = unit * 0.26f
        canvas.drawRoundRect(rect, corner, corner, padBasePaint)

        if (value > 0) {
            val fraction = value / 255f
            val fillHeight = rect.height() * fraction
            val fillRect = RectF(rect.left + 3f, rect.bottom - fillHeight + 3f, rect.right - 3f, rect.bottom - 3f)
            triggerFillPaint.shader = LinearGradient(
                0f, fillRect.top, 0f, fillRect.bottom,
                Color.parseColor("#22D3EE"),
                Color.parseColor("#2563EB"),
                Shader.TileMode.CLAMP
            )
            canvas.save()
            tempPath.reset()
            tempPath.addRoundRect(rect, corner, corner, Path.Direction.CW)
            canvas.clipPath(tempPath)
            canvas.drawRect(fillRect, triggerFillPaint)
            canvas.restore()
            triggerFillPaint.shader = null
        }

        padStrokePaint.color = if (value > 0) Color.parseColor("#38BDF8") else Color.parseColor("#334155")
        canvas.drawRoundRect(rect, corner, corner, padStrokePaint)
        padStrokePaint.color = Color.parseColor("#334155")

        labelPaint.textSize = unit * 0.42f
        canvas.drawText(label, rect.centerX(), rect.centerY() - unit * 0.06f, labelPaint)

        subLabelPaint.textSize = unit * 0.30f
        subLabelPaint.color = if (value > 0) Color.WHITE else Color.parseColor("#94A3B8")
        canvas.drawText(value.toString().padStart(3, '0'), rect.centerX(), rect.centerY() + unit * 0.36f, subLabelPaint)
    }

    private fun drawRectButton(canvas: Canvas, rect: RectF, text: String, pressed: Boolean, unit: Float) {
        val corner = rect.height() * 0.42f
        if (pressed) {
            activeFillPaint.color = Color.parseColor("#2563EB")
            canvas.drawRoundRect(rect, corner, corner, activeFillPaint)
        } else {
            canvas.drawRoundRect(rect, corner, corner, padBasePaint)
        }
        padStrokePaint.color = if (pressed) Color.parseColor("#60A5FA") else Color.parseColor("#334155")
        canvas.drawRoundRect(rect, corner, corner, padStrokePaint)
        padStrokePaint.color = Color.parseColor("#334155")

        labelPaint.textSize = unit * 0.36f
        val baseline = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(text, rect.centerX(), baseline, labelPaint)
    }

    private fun drawDpad(canvas: Canvas, unit: Float) {
        val cx = dpadCenter.cx
        val cy = dpadCenter.cy
        val r = dpadCenter.radius

        // Outer subtle ring
        canvas.drawCircle(cx, cy, r, padBasePaint)
        canvas.drawCircle(cx, cy, r, padStrokePaint)

        val armLen = r * 0.78f
        val armHalf = r * 0.28f

        drawDpadArm(canvas, cx - armHalf, cy - armLen, cx + armHalf, cy - armHalf * 0.55f, pressedButtons.contains(Ps3Button.DPAD_UP), "▲", unit)
        drawDpadArm(canvas, cx - armHalf, cy + armHalf * 0.55f, cx + armHalf, cy + armLen, pressedButtons.contains(Ps3Button.DPAD_DOWN), "▼", unit)
        drawDpadArm(canvas, cx - armLen, cy - armHalf, cx - armHalf * 0.55f, cy + armHalf, pressedButtons.contains(Ps3Button.DPAD_LEFT), "◀", unit)
        drawDpadArm(canvas, cx + armHalf * 0.55f, cy - armHalf, cx + armLen, cy + armHalf, pressedButtons.contains(Ps3Button.DPAD_RIGHT), "▶", unit)
    }

    private fun drawDpadArm(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        pressed: Boolean,
        arrow: String,
        unit: Float
    ) {
        val rect = RectF(left, top, right, bottom)
        val corner = unit * 0.18f
        activeFillPaint.color = if (pressed) Color.parseColor("#3B82F6") else Color.parseColor("#263147")
        canvas.drawRoundRect(rect, corner, corner, activeFillPaint)
        padStrokePaint.color = if (pressed) Color.parseColor("#93C5FD") else Color.parseColor("#475569")
        canvas.drawRoundRect(rect, corner, corner, padStrokePaint)
        padStrokePaint.color = Color.parseColor("#334155")

        labelPaint.textSize = unit * 0.34f
        val baseline = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(arrow, rect.centerX(), baseline, labelPaint)
    }

    private fun drawFaceButton(canvas: Canvas, button: Ps3Button, accentColor: Int, unit: Float) {
        val zone = buttonZones[button] ?: return
        val pressed = pressedButtons.contains(button)

        if (pressed) {
            activeFillPaint.color = Color.argb(90, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            canvas.drawCircle(zone.cx, zone.cy, zone.radius * 1.18f, activeFillPaint)
            activeFillPaint.color = Color.parseColor("#253047")
            canvas.drawCircle(zone.cx, zone.cy, zone.radius, activeFillPaint)
        } else {
            canvas.drawCircle(zone.cx, zone.cy, zone.radius, padBasePaint)
        }

        padStrokePaint.color = if (pressed) accentColor else Color.parseColor("#475569")
        padStrokePaint.strokeWidth = if (pressed) 4f else 2.5f
        canvas.drawCircle(zone.cx, zone.cy, zone.radius, padStrokePaint)
        padStrokePaint.strokeWidth = 2.5f
        padStrokePaint.color = Color.parseColor("#334155")

        // Crisp PlayStation geometric symbols
        symbolPaint.color = accentColor
        symbolPaint.strokeWidth = unit * 0.09f
        val sr = zone.radius * 0.42f
        when (button) {
            Ps3Button.TRIANGLE -> {
                tempPath.reset()
                tempPath.moveTo(zone.cx, zone.cy - sr)
                tempPath.lineTo(zone.cx + sr * 0.92f, zone.cy + sr * 0.75f)
                tempPath.lineTo(zone.cx - sr * 0.92f, zone.cy + sr * 0.75f)
                tempPath.close()
                canvas.drawPath(tempPath, symbolPaint)
            }
            Ps3Button.CIRCLE -> {
                canvas.drawCircle(zone.cx, zone.cy, sr * 0.88f, symbolPaint)
            }
            Ps3Button.CROSS -> {
                val d = sr * 0.78f
                canvas.drawLine(zone.cx - d, zone.cy - d, zone.cx + d, zone.cy + d, symbolPaint)
                canvas.drawLine(zone.cx + d, zone.cy - d, zone.cx - d, zone.cy + d, symbolPaint)
            }
            Ps3Button.SQUARE -> {
                val d = sr * 0.78f
                canvas.drawRect(zone.cx - d, zone.cy - d, zone.cx + d, zone.cy + d, symbolPaint)
            }
            else -> Unit
        }
    }

    private fun drawAnalogStick(
        canvas: Canvas,
        zone: CircleZone,
        normX: Float,
        normY: Float,
        tag: String,
        active: Boolean,
        unit: Float
    ) {
        // Outer well
        canvas.drawCircle(zone.cx, zone.cy, zone.radius, padBasePaint)
        padStrokePaint.color = if (active) Color.parseColor("#22D3EE") else Color.parseColor("#334155")
        canvas.drawCircle(zone.cx, zone.cy, zone.radius, padStrokePaint)
        padStrokePaint.color = Color.parseColor("#334155")

        // Subtle crosshair
        padStrokePaint.strokeWidth = 1.2f
        canvas.drawLine(zone.cx - zone.radius * 0.75f, zone.cy, zone.cx + zone.radius * 0.75f, zone.cy, padStrokePaint)
        canvas.drawLine(zone.cx, zone.cy - zone.radius * 0.75f, zone.cx, zone.cy + zone.radius * 0.75f, padStrokePaint)
        padStrokePaint.strokeWidth = 2.5f

        val maxTravel = zone.radius * 0.56f
        val knobX = zone.cx + normX * maxTravel
        val knobY = zone.cy + normY * maxTravel
        val knobR = zone.radius * 0.46f

        stickKnobPaint.shader = RadialGradient(
            knobX - knobR * 0.25f, knobY - knobR * 0.25f, knobR * 1.3f,
            Color.parseColor("#475569"),
            Color.parseColor("#1E293B"),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(knobX, knobY, knobR, stickKnobPaint)
        stickKnobPaint.shader = null

        padStrokePaint.color = if (active) Color.parseColor("#38BDF8") else Color.parseColor("#64748B")
        canvas.drawCircle(knobX, knobY, knobR, padStrokePaint)
        padStrokePaint.color = Color.parseColor("#334155")

        subLabelPaint.textSize = unit * 0.34f
        subLabelPaint.color = if (active) Color.parseColor("#22D3EE") else Color.parseColor("#94A3B8")
        val baseline = knobY - (subLabelPaint.descent() + subLabelPaint.ascent()) / 2f
        canvas.drawText(tag, knobX, baseline, subLabelPaint)
    }

    private fun drawSmallCircleButton(
        canvas: Canvas,
        zone: CircleZone,
        text: String,
        pressed: Boolean,
        unit: Float
    ) {
        activeFillPaint.color = if (pressed) Color.parseColor("#2563EB") else Color.parseColor("#1E293B")
        canvas.drawCircle(zone.cx, zone.cy, zone.radius, activeFillPaint)
        padStrokePaint.color = if (pressed) Color.parseColor("#60A5FA") else Color.parseColor("#475569")
        canvas.drawCircle(zone.cx, zone.cy, zone.radius, padStrokePaint)
        padStrokePaint.color = Color.parseColor("#334155")

        labelPaint.textSize = unit * 0.29f
        val baseline = zone.cy - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(text, zone.cx, baseline, labelPaint)
    }

    private fun drawPsButton(canvas: Canvas, zone: CircleZone, pressed: Boolean, unit: Float) {
        activeFillPaint.color = if (pressed) Color.parseColor("#1D4ED8") else Color.parseColor("#172033")
        canvas.drawCircle(zone.cx, zone.cy, zone.radius, activeFillPaint)

        padStrokePaint.color = if (pressed) Color.parseColor("#38BDF8") else Color.parseColor("#3B82F6")
        padStrokePaint.strokeWidth = 3.2f
        canvas.drawCircle(zone.cx, zone.cy, zone.radius, padStrokePaint)
        padStrokePaint.strokeWidth = 2.5f
        padStrokePaint.color = Color.parseColor("#334155")

        labelPaint.textSize = unit * 0.38f
        val baseline = zone.cy - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText("PS", zone.cx, baseline, labelPaint)
    }

    private fun drawTelemetryHud(canvas: Canvas, unit: Float) {
        val corner = unit * 0.2f
        canvas.drawRoundRect(hudRect, corner, corner, hudBgPaint)
        padStrokePaint.color = Color.parseColor("#1E3A5F")
        canvas.drawRoundRect(hudRect, corner, corner, padStrokePaint)
        padStrokePaint.color = Color.parseColor("#334155")

        val padX = hudRect.left + unit * 0.22f
        hudTextPaint.textSize = unit * 0.25f

        val activeList = currentState.activeButtonNames()
        val btnStr = if (activeList.isEmpty()) "BTN: IDLE" else "BTN: ${activeList.joinToString("+")}"
        val truncatedBtn = if (btnStr.length > 32) btnStr.take(31) + "…" else btnStr

        hudTextPaint.color = Color.parseColor("#E2E8F0")
        canvas.drawText(truncatedBtn, padX, hudRect.top + unit * 0.44f, hudTextPaint)

        hudTextPaint.color = Color.parseColor("#38BDF8")
        val stickLine = String.format(
            java.util.Locale.US,
            "LX:%+.2f LY:%+.2f  RX:%+.2f RY:%+.2f",
            currentState.leftStickX,
            currentState.leftStickY,
            currentState.rightStickX,
            currentState.rightStickY
        )
        canvas.drawText(stickLine, padX, hudRect.top + unit * 0.90f, hudTextPaint)

        hudTextPaint.color = Color.parseColor("#2EE6A6")
        val trigLine = String.format(java.util.Locale.US, "TRIG L2:%03d/255   R2:%03d/255", currentState.l2Trigger, currentState.r2Trigger)
        canvas.drawText(trigLine, padX, hudRect.top + unit * 1.36f, hudTextPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val index = event.actionIndex
        val pointerId = event.getPointerId(index)

        when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val x = event.getX(index)
                val y = event.getY(index)
                val assigned = assignPointer(x, y)
                if (assigned != null) {
                    activePointers[pointerId] = assigned
                    updateFromPointer(assigned, x, y)
                    emitState(triggerHaptic = assigned.target == TouchTarget.BUTTON || assigned.target == TouchTarget.DPAD)
                    invalidate()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                var changed = false
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val assigned = activePointers[pid] ?: continue
                    updateFromPointer(assigned, event.getX(i), event.getY(i))
                    changed = true
                }
                if (changed) {
                    emitState(triggerHaptic = false)
                    invalidate()
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val removed = activePointers.remove(pointerId)
                if (removed != null) {
                    releasePointer(removed)
                    emitState(triggerHaptic = false)
                    invalidate()
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                activePointers.clear()
                resetAllInputs()
                emitState(triggerHaptic = false)
                invalidate()
            }
        }
        return true
    }

    private fun assignPointer(x: Float, y: Float): PointerAssignment? {
        // Check L3 / R3 small buttons before stick bases so they don't get swallowed
        buttonZones[Ps3Button.L3]?.let { if (it.contains(x, y, 1.25f)) return PointerAssignment(TouchTarget.BUTTON, Ps3Button.L3) }
        buttonZones[Ps3Button.R3]?.let { if (it.contains(x, y, 1.25f)) return PointerAssignment(TouchTarget.BUTTON, Ps3Button.R3) }

        if (leftStickZone.contains(x, y, 1.18f)) return PointerAssignment(TouchTarget.LEFT_STICK)
        if (rightStickZone.contains(x, y, 1.18f)) return PointerAssignment(TouchTarget.RIGHT_STICK)

        if (l2Rect.contains(x, y)) return PointerAssignment(TouchTarget.L2_TRIGGER)
        if (r2Rect.contains(x, y)) return PointerAssignment(TouchTarget.R2_TRIGGER)

        for ((btn, rect) in rectZones) {
            if (rect.contains(x, y)) return PointerAssignment(TouchTarget.BUTTON, btn)
        }
        for ((btn, zone) in buttonZones) {
            if (zone.contains(x, y, 1.18f)) return PointerAssignment(TouchTarget.BUTTON, btn)
        }
        if (dpadCenter.contains(x, y, 1.15f)) return PointerAssignment(TouchTarget.DPAD)

        return null
    }

    private fun updateFromPointer(assignment: PointerAssignment, x: Float, y: Float) {
        when (assignment.target) {
            TouchTarget.LEFT_STICK -> {
                leftStickActive = true
                val maxTravel = leftStickZone.radius * 0.56f
                val dx = (x - leftStickZone.cx) / maxTravel
                val dy = (y - leftStickZone.cy) / maxTravel
                val mag = hypot(dx, dy)
                if (mag > 1f) {
                    leftStickRawX = dx / mag
                    leftStickRawY = dy / mag
                } else {
                    leftStickRawX = dx
                    leftStickRawY = dy
                }
            }

            TouchTarget.RIGHT_STICK -> {
                rightStickActive = true
                val maxTravel = rightStickZone.radius * 0.56f
                val dx = (x - rightStickZone.cx) / maxTravel
                val dy = (y - rightStickZone.cy) / maxTravel
                val mag = hypot(dx, dy)
                if (mag > 1f) {
                    rightStickRawX = dx / mag
                    rightStickRawY = dy / mag
                } else {
                    rightStickRawX = dx
                    rightStickRawY = dy
                }
            }

            TouchTarget.L2_TRIGGER -> {
                l2Value = computeTriggerPressure(l2Rect, y)
            }

            TouchTarget.R2_TRIGGER -> {
                r2Value = computeTriggerPressure(r2Rect, y)
            }

            TouchTarget.DPAD -> {
                updateDpadButtons(x, y)
            }

            TouchTarget.BUTTON -> {
                assignment.button?.let { pressedButtons.add(it) }
            }
        }
    }

    private fun releasePointer(assignment: PointerAssignment) {
        when (assignment.target) {
            TouchTarget.LEFT_STICK -> {
                leftStickActive = false
                leftStickRawX = 0f
                leftStickRawY = 0f
            }
            TouchTarget.RIGHT_STICK -> {
                rightStickActive = false
                rightStickRawX = 0f
                rightStickRawY = 0f
            }
            TouchTarget.L2_TRIGGER -> l2Value = 0
            TouchTarget.R2_TRIGGER -> r2Value = 0
            TouchTarget.DPAD -> clearDpadButtons()
            TouchTarget.BUTTON -> assignment.button?.let { pressedButtons.remove(it) }
        }
    }

    private fun resetAllInputs() {
        leftStickActive = false
        rightStickActive = false
        leftStickRawX = 0f
        leftStickRawY = 0f
        rightStickRawX = 0f
        rightStickRawY = 0f
        l2Value = 0
        r2Value = 0
        pressedButtons.clear()
    }

    private fun computeTriggerPressure(rect: RectF, y: Float): Int {
        // Top of pad = light press (40), sliding down increases smoothly to 255
        val normalized = ((y - rect.top) / rect.height()).coerceIn(0f, 1f)
        val scaled = 40f + normalized * 215f
        return scaled.roundToInt().coerceIn(0, 255)
    }

    private fun updateDpadButtons(x: Float, y: Float) {
        clearDpadButtons()
        val dx = x - dpadCenter.cx
        val dy = y - dpadCenter.cy
        if (hypot(dx, dy) < dpadCenter.radius * 0.15f) return

        val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        // Convert angle to 8 sectors (-180..180, 0 is Right, -90 is Up, 90 is Down)
        if (angleDeg in -157.5..-22.5) pressedButtons.add(Ps3Button.DPAD_UP)
        if (angleDeg in 22.5..157.5) pressedButtons.add(Ps3Button.DPAD_DOWN)
        if (angleDeg > 112.5 || angleDeg < -112.5) pressedButtons.add(Ps3Button.DPAD_LEFT)
        if (angleDeg in -67.5..67.5) pressedButtons.add(Ps3Button.DPAD_RIGHT)
    }

    private fun clearDpadButtons() {
        pressedButtons.remove(Ps3Button.DPAD_UP)
        pressedButtons.remove(Ps3Button.DPAD_DOWN)
        pressedButtons.remove(Ps3Button.DPAD_LEFT)
        pressedButtons.remove(Ps3Button.DPAD_RIGHT)
    }

    private fun emitState(triggerHaptic: Boolean) {
        val combinedLeftX = if (leftStickActive) leftStickRawX else gyroSteerX
        val (lx, ly) = ControllerState.applyRadialDeadzone(combinedLeftX, leftStickRawY, stickDeadzone)
        val rawRy = if (invertRightY) -rightStickRawY else rightStickRawY
        val (rx, ry) = ControllerState.applyRadialDeadzone(rightStickRawX, rawRy, stickDeadzone)

        var mask = 0
        for (btn in pressedButtons) {
            mask = mask or btn.mask
        }
        if (l2Value > 30) mask = mask or Ps3Button.L2.mask
        if (r2Value > 30) mask = mask or Ps3Button.R2.mask

        val next = ControllerState(
            buttonsMask = mask,
            leftStickX = lx,
            leftStickY = ly,
            rightStickX = rx,
            rightStickY = ry,
            l2Trigger = l2Value,
            r2Trigger = r2Value
        )

        if (next != currentState) {
            if (triggerHaptic && next.buttonsMask != currentState.buttonsMask) {
                listener?.onHapticPulse()
            }
            currentState = next
            listener?.onStateChanged(next)
        }
    }
}
