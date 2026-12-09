package artemiev.ocrmc.calculator

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import androidx.core.content.ContextCompat
import artemiev.ocrmc.R
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A drag "wheel" number picker: values scroll under a fixed center highlight.
 *
 * Unlike NumberPicker, programmatic [setValue] animates smoothly, and a wheel
 * can follow another one frame-by-frame via [follower] - when the master is
 * dragged or animated, the follower mirrors its exact scroll position every
 * frame, so interdependent wheels visibly spin in perfect sync.
 */
class WheelPicker @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var minValue = 0
        set(value) {
            field = value
            scroll = scroll.coerceIn(0f, (maxValue - value).toFloat())
            invalidate()
        }

    var maxValue = 10
        set(value) {
            field = value
            scroll = scroll.coerceIn(0f, (value - minValue).toFloat())
            invalidate()
        }

    var value = 0
        private set

    /** Value changed; fromUser is true for drags/taps, false for code or linked motion. */
    var onValueChanged: ((value: Int, fromUser: Boolean) -> Unit)? = null

    /** Wheels mirroring this one's absolute position every frame. */
    private val followers = mutableListOf<WheelPicker>()

    fun addFollower(wheel: WheelPicker) {
        if (!followers.contains(wheel))
            followers.add(wheel)
    }

    fun clearFollowers() {
        followers.clear()
    }

    /** Draw at reduced alpha when disabled (locked input wheels). */
    var dimWhenDisabled = true

    private val itemHeight = dp(26f)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private var lastTouchY = 0f
    private var dragging = false
    private var settlingFromUser = false

    // Scroll position in items from minValue; fractional while moving.
    private var scroll = 0f

    private val textColor = themeColor(android.R.attr.textColorPrimary, Color.DKGRAY)
    private val backgroundColor = themeColor(android.R.attr.colorBackground, Color.WHITE)

    /** Color of the center selection band; inputs use the theme primary. */
    var bandColor = ContextCompat.getColor(context, R.color.colorPrimary)
        set(value) {
            field = value
            invalidate()
        }

    /** Color of the value labels; inputs use the theme text color. */
    var valueColor = textColor
        set(value) {
            field = value
            invalidate()
        }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        alpha = 36
    }
    private val fadePaint = Paint()

    init {
        isClickable = true
        isFocusable = true
    }

    /** Sets the value; animated glides the wheel, otherwise it jumps. */
    fun setValue(v: Int, animated: Boolean = true) {
        val clamped = v.coerceIn(minValue, maxValue)
        if (!animated) {
            scroller.abortAnimation()
            scroll = (clamped - minValue).toFloat()
            if (value != clamped) {
                value = clamped
                onValueChanged?.invoke(value, false)
            }
            invalidate()
            return
        }
        settleTo(clamped - minValue, fromUser = false)
    }

    private fun settleTo(item: Int, fromUser: Boolean) {
        settlingFromUser = fromUser
        val target = item.coerceIn(0, maxValue - minValue) * 1000
        val current = (scroll * 1000f).toInt()
        scroller.startScroll(0, current, 0, target - current, 300)
        postInvalidateOnAnimation()
    }

    /** Linked motion: mirror the master's absolute (fractional) position. */
    private fun follow(absolute: Float) {
        scroll = (absolute - minValue).coerceIn(0f, (maxValue - minValue).toFloat())
        val newValue = (minValue + scroll.roundToInt()).coerceIn(minValue, maxValue)
        if (newValue != value) {
            value = newValue
            onValueChanged?.invoke(value, false)
        }
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled)
            return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scroller.abortAnimation()
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                lastTouchY = event.y
                dragging = false
            }

            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                if (!dragging && abs(event.y - lastTouchY) > touchSlop)
                    dragging = true
                if (dragging) {
                    scrollByItems(-(event.y - lastTouchY) / itemHeight)
                    lastTouchY = event.y
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.addMovement(event)
                if (dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                    velocityTracker?.computeCurrentVelocity(1000)
                    val projected = scroll - (velocityTracker?.yVelocity ?: 0f) / itemHeight / 5f
                    settleTo(projected.roundToInt(), fromUser = true)
                } else if (!dragging) {
                    // A tap above/below the center steps one value.
                    val step = if (event.y < height / 2f) value - 1 else value + 1
                    settleTo(step - minValue, fromUser = true)
                    performClick()
                }
                velocityTracker?.recycle()
                velocityTracker = null
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun scrollByItems(delta: Float) {
        val range = (maxValue - minValue).toFloat()
        val target = scroll + delta
        scroll = when {
            target < 0f -> target / 3f                        // rubber-band past the ends
            target > range -> range + (target - range) / 3f
            else -> target
        }
        updateValue(fromUser = true, notifyFollower = true)
        invalidate()
    }

    private fun updateValue(fromUser: Boolean, notifyFollower: Boolean) {
        val newValue = (minValue + scroll.roundToInt()).coerceIn(minValue, maxValue)
        if (newValue != value) {
            value = newValue
            onValueChanged?.invoke(value, fromUser)
        }
        if (notifyFollower)
            for (wheel in followers)
                wheel.follow(minValue + scroll)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scroll = scroller.currY / 1000f
            updateValue(fromUser = settlingFromUser, notifyFollower = true)
            postInvalidateOnAnimation()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fadePaint.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(backgroundColor, Color.TRANSPARENT, Color.TRANSPARENT, backgroundColor),
            floatArrayOf(0f, 0.22f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        val centerY = height / 2f
        val halfItems = centerY / itemHeight

        bandPaint.color = bandColor
        canvas.drawRoundRect(
            paddingLeft.toFloat(), centerY - itemHeight / 2f,
            (width - paddingRight).toFloat(), centerY + itemHeight / 2f,
            dp(6f), dp(6f), bandPaint
        )

        val centerValue = minValue + scroll
        val first = ceil(centerValue - halfItems - 0.5f).toInt()
        val last = floor(centerValue + halfItems + 0.5f).toInt()

        textPaint.color = valueColor
        for (v in first..last) {
            if (v < minValue || v > maxValue)
                continue
            val distance = v - centerValue
            val emphasis = (1f - abs(distance) / 2.2f).coerceIn(0f, 1f)
            textPaint.textSize = dp(15f) + dp(8f) * emphasis
            val dim = if (isEnabled || !dimWhenDisabled) 1f else 0.45f
            textPaint.alpha = ((55 + 200 * emphasis) * dim).toInt()
            val y = centerY + distance * itemHeight
            val baseline = y - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(v.toString(), width / 2f, baseline, textPaint)
        }

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fadePaint)
    }

    private fun themeColor(attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(attr, tv, true))
            return fallback
        return if (tv.resourceId != 0) ContextCompat.getColor(context, tv.resourceId) else tv.data
    }

    private fun dp(value: Float): Float =
        value * resources.displayMetrics.density
}
