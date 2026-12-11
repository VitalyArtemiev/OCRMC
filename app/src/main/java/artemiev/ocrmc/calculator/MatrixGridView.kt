package artemiev.ocrmc.calculator

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.DigitsKeyListener
import android.text.style.ReplacementSpan
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.Toast
import androidx.core.content.ContextCompat
import artemiev.ocrmc.R
import kotlin.math.floor
import kotlin.math.min

/**
 * Displays a matrix as a grid of individually editable cells framed by square
 * brackets, or as a free-form multiline text area ([setTextMode]).
 *
 * The widget is always in exactly one [Mode]: DECIMAL cells hold plain
 * numbers, FRACTION cells hold "a/b" values rendered in stacked over/under
 * style and edited through an in-app keypad (digits, "/", sign, backspace) -
 * the system IME has no "/" on its numeric layout and cannot be remapped, so
 * it is suppressed in fraction mode. A structural input filter blocks
 * out-of-mode input from any remaining source (paste, hardware keyboard).
 */
class MatrixGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

    /** The single representation every cell is displayed and edited in. */
    enum class Mode { DECIMAL, FRACTION }

    /** Converts a cell value into the text shown in its slot. */
    fun interface ValueFormatter {
        fun format(value: Any?): CharSequence
    }

    var valueFormatter: ValueFormatter = ValueFormatter { value ->
        when {
            value == null -> zeroText()
            value is Double && value == floor(value) && !value.isInfinite() ->
                value.toLong().toString()
            else -> value.toString()
        }
    }

    private val bracketStroke = dp(3f)
    private val bracketArm = dp(12f)
    private val cellSpacing = dp(3f)
    private val maxCellHeight = dp(52f)
    private val minCellWidth = dp(24f)

    private val normalTextColor = TypedValue().let { tv ->
        if (context.theme.resolveAttribute(android.R.attr.textColorPrimary, tv, true)) {
            if (tv.resourceId != 0) ContextCompat.getColor(context, tv.resourceId) else tv.data
        } else Color.DKGRAY
    }
    private val pendingTextColor = ContextCompat.getColor(context, R.color.colorAccent)

    // Cells (row * PENDING_STRIDE + col) shown as orange zeroes until edited.
    private val pendingCells = mutableSetOf<Int>()

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = bracketStroke
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.colorPrimary)
    }

    private var rows = 0
    private var cols = 0
    private var cells: Array<Array<EditText>> = emptyArray()

    // Grid frame computed in onLayout, used to draw the brackets.
    private var gridLeft = 0f
    private var gridTop = 0f
    private var gridRight = 0f
    private var gridBottom = 0f

    /** Free-form text mode: one multiline editor instead of the cell grid. */
    var textMode = false
        private set

    var displayMode = Mode.DECIMAL
        set(value) {
            field = value
            hideKeypad()
            for (row in cells)
                for (cell in row) {
                    applyInputRules(cell)
                    renderCell(cell)
                }
        }

    private fun zeroText(): String =
        if (displayMode == Mode.FRACTION) "0/1" else "0"

    private val textEntry = EditText(context).apply {
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        setPadding(dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt())
        background = null
        textSize = 16f
        setHorizontallyScrolling(false)
        isVerticalScrollBarEnabled = true
        hint = "1 2\n3 4"
        visibility = View.GONE
    }

    init {
        setWillNotDraw(false)
        addView(textEntry)
    }

    fun dimensions(): Pair<Int, Int> = rows to cols

    /**
     * Resizes the grid, keeping the contents of cells that exist in both the
     * old and the new shape; new cells start out as the mode's zero.
     */
    fun setDimensions(rows: Int, cols: Int) {
        if (rows <= 0 || cols <= 0)
            return
        if (rows == this.rows && cols == this.cols)
            return

        val old = cells
        val oldRows = this.rows
        val oldCols = this.cols

        this.rows = rows
        this.cols = cols

        removeAllViews()
        addView(textEntry)
        cells = Array(rows) { r ->
            Array(cols) { c ->
                createCell().also { cell ->
                    cell.tag = r * PENDING_STRIDE + c
                    if (r < oldRows && c < oldCols)
                        setCellText(cell, old[r][c].text ?: "")
                    else
                        setCellText(cell, zeroText())
                    cell.visibility = if (textMode) View.GONE else View.VISIBLE
                    addView(cell)
                }
            }
        }

        requestLayout()
        invalidate()
    }

    private fun createCell(): EditText = EditText(context).apply {
        gravity = Gravity.CENTER
        isSingleLine = true
        includeFontPadding = false
        textSize = 16f
        setPadding(0, dp(2f).toInt(), 0, dp(2f).toInt())
        background = GradientDrawable().apply {
            cornerRadius = dp(6f)
            setColor(Color.WHITE)
            setStroke(dp(1f).toInt().coerceAtLeast(1), Color.argb(70, 0, 0, 0))
        }
        applyInputRules(this)
        setOnFocusChangeListener { v, hasFocus ->
            val cell = v as EditText
            if (hasFocus) {
                focusedCell = cell
                freshEntry = true
                // Focusing a pending cell counts as the user taking over.
                (cell.tag as? Int)?.let { pendingCells.remove(it) }
                renderCell(cell)
                if (displayMode == Mode.FRACTION)
                    showKeypad()
            } else {
                if (focusedCell === cell) {
                    normalizeCell(cell)
                    focusedCell = null
                    hideKeypad()
                }
                renderCell(cell)
            }
        }
    }

    /** Character set, structural filter and IME behavior for the current mode. */
    private fun applyInputRules(cell: EditText) {
        val fraction = displayMode == Mode.FRACTION
        cell.keyListener = DigitsKeyListener.getInstance(if (fraction) "0123456789/-" else "0123456789.-")
        cell.filters = arrayOf(inputFilter)
        // The numeric IME has no "/", so fraction cells use the in-app keypad.
        cell.showSoftInputOnFocus = !fraction
    }

    private val inputFilter = InputFilter { source, start, end, dest, _, _ ->
        val pattern =
            if (displayMode == Mode.FRACTION) FRACTION_INPUT else DECIMAL_INPUT
        val candidate = dest.toString() + source.subSequence(start, end)
        if (pattern.matches(candidate))
            null
        else {
            if (source.isNotEmpty())
                toastModeHint()
            ""
        }
    }

    private var lastHintTime = 0L

    private fun toastModeHint() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHintTime < 2000)
            return
        lastHintTime = now
        val message =
            if (displayMode == Mode.FRACTION)
                "Fraction mode is ON: enter values as a/b"
            else
                "Decimal mode: switch to a/b to enter fractions"
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    /** Tidies a cell after editing: incomplete fractions get their missing parts. */
    private fun normalizeCell(cell: EditText) {
        val t = cell.text?.toString() ?: ""
        val normalized =
            when {
                t.isEmpty() || t == "-" -> zeroText()
                displayMode == Mode.FRACTION && !t.contains('/') -> "$t/1"
                displayMode == Mode.FRACTION && t.endsWith('/') -> t + "1"
                else -> t
            }
        setCellText(cell, normalized)
    }

    /** Sets a cell's text and applies the stacked fraction rendering if it fits. */
    private fun setCellText(cell: EditText, value: CharSequence) {
        setCellTextUnfiltered(cell, value)
        renderCell(cell)
    }

    /**
     * Programmatic content bypasses the input filters - those exist to police
     * user typing, not values arriving from calculations or mode switches.
     */
    private fun setCellTextUnfiltered(cell: EditText, value: CharSequence) {
        val filters = cell.filters
        cell.filters = emptyArray()
        cell.setText(value)
        cell.filters = filters
        // setText parks the caret at the start; keep it after the last digit.
        cell.setSelection(value.length)
    }

    private fun renderCell(cell: EditText) {
        cell.setTextColor(
            if (cell.tag as? Int in pendingCells) pendingTextColor else normalTextColor
        )
        val text = cell.text?.toString() ?: ""
        val fraction = FRACTION.matchEntire(text)

        if (fraction != null && !cell.isFocused && displayMode == Mode.FRACTION) {
            setCellTextUnfiltered(
                cell,
                SpannableStringBuilder(text).apply {
                    setSpan(
                        FractionSpan(fraction.groupValues[1], fraction.groupValues[2]),
                        0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            )
        } else {
            // Editing or out of mode: plain "a/b" text, no stacked span.
            val spanned = cell.text
            if (spanned != null &&
                spanned.getSpans(0, spanned.length, FractionSpan::class.java).isNotEmpty()
            ) {
                setCellTextUnfiltered(cell, text)
            }
        }
    }

    // --- in-app keypad for fraction mode ------------------------------------

    private var keypad: PopupWindow? = null
    private var focusedCell: EditText? = null
    private var freshEntry = false

    private fun showKeypad() {
        val popup = keypad ?: buildKeypad().also { keypad = it }
        if (!popup.isShowing)
            popup.showAtLocation(
                this, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
                0, dp(12f).toInt()
            )
    }

    private fun hideKeypad() {
        keypad?.takeIf { it.isShowing }?.dismiss()
    }

    private fun buildKeypad(): PopupWindow {
        val density = resources.displayMetrics.density
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            val pad = (8 * density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val keys = listOf(
            listOf("7", "8", "9", "⌫"),
            listOf("4", "5", "6", "/"),
            listOf("1", "2", "3", "±")
        )
        for (rowKeys in keys) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (key in rowKeys) {
                row.addView(Button(context).apply {
                    text = key
                    textSize = 20f
                    layoutParams = LinearLayout.LayoutParams(
                        0, (56 * density).toInt(), 1f
                    ).apply {
                        val margin = (4 * density).toInt()
                        setMargins(margin, margin, margin, margin)
                    }
                    setOnClickListener { onKeypadKey(key) }
                })
            }
            root.addView(row)
        }

        // Full-width zero, thumb-friendly at the bottom.
        root.addView(Button(context).apply {
            text = "0"
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (56 * density).toInt()
            ).apply {
                val margin = (4 * density).toInt()
                setMargins(margin, margin, margin, margin)
            }
            setOnClickListener { onKeypadKey("0") }
        })

        return PopupWindow(
            root, (280 * density).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, false
        ).apply {
            isOutsideTouchable = false
            elevation = 8 * density
        }
    }

    private fun onKeypadKey(key: String) {
        val cell = focusedCell ?: return

        // Like a calculator: the first key starts a new value, backspace
        // keeps editing the existing one.
        val base = if (freshEntry && key != "⌫") "" else cell.text?.toString() ?: ""
        freshEntry = false

        when (key) {
            "⌫" -> setCellText(cell, base.dropLast(1))
            "±" -> setCellText(cell, if (base.startsWith("-")) base.drop(1) else "-$base")
            else -> {
                val candidate = base + key
                if (FRACTION_INPUT.matches(candidate))
                    setCellText(cell, candidate)
            }
        }
    }

    // --- content API ---------------------------------------------------------

    /** Cell contents as raw text, row by row. */
    fun textValues(): Array<Array<String>> =
        Array(rows) { r -> Array(cols) { c -> cells[r][c].text?.toString() ?: "" } }

    /** The free-form editor's content (only meaningful in text mode). */
    fun rawText(): String = textEntry.text?.toString() ?: ""

    /**
     * Switches between the cell grid and a free-form text area, carrying the
     * content across in both directions.
     */
    fun setTextMode(enabled: Boolean) {
        if (enabled == textMode)
            return

        hideKeypad()

        if (enabled) {
            textEntry.setText(cellsToRawText())
            textEntry.visibility = View.VISIBLE
            for (row in cells) for (cell in row) cell.visibility = View.GONE
        } else {
            loadFromText(rawText())
            textEntry.visibility = View.GONE
            for (row in cells) for (cell in row) cell.visibility = View.VISIBLE
        }

        textMode = enabled
        requestLayout()
        invalidate()
    }

    private fun cellsToRawText(): String =
        textValues().joinToString("\n") { it.joinToString(" ") }

    /** Shows [values] (nulls become the mode's zero), resizing the grid to fit. */
    fun setValues(values: Array<Array<Any?>>) {
        pendingCells.clear()
        setDimensions(values.size, values.maxOfOrNull { it.size } ?: 0)
        for (r in 0 until rows)
            for (c in 0 until cols)
                setCellText(cells[r][c], valueFormatter.format(values.getOrNull(r)?.getOrNull(c)))
        if (textMode)
            textEntry.setText(cellsToRawText())
    }

    /**
     * Parses text with one matrix row per line and cells separated by spaces
     * or tabs, resizing the grid to match.
     */
    fun loadFromText(text: String) {
        pendingCells.clear()
        val parsed = text.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { it.split(' ', '\t').filter { it.isNotEmpty() } }

        if (parsed.isEmpty()) {
            clear()
            return
        }

        setDimensions(parsed.size, parsed.maxOfOrNull { it.size } ?: 0)
        for (r in 0 until rows)
            for (c in 0 until cols)
                setCellText(cells[r][c], parsed.getOrNull(r)?.getOrNull(c) ?: zeroText())
        if (textMode)
            textEntry.setText(text)
    }

    /**
     * Marks cells as pending (other_member detections): they render as orange
     * zeroes until the user focuses them, then turn into normal input.
     */
    fun setPendingCells(positions: Collection<Pair<Int, Int>>) {
        pendingCells.clear()
        pendingCells.addAll(positions.map { (r, c) -> r * PENDING_STRIDE + c })
        for (r in 0 until rows)
            for (c in 0 until cols)
                renderCell(cells[r][c])
    }

    /** Fills every cell with the mode's zero without changing the grid size. */
    fun clear() {
        pendingCells.clear()
        for (r in 0 until rows)
            for (c in 0 until cols)
                setCellText(cells[r][c], zeroText())
        if (textMode)
            textEntry.setText(cellsToRawText())
    }

    // --- layout & drawing ---------------------------------------------------

    private fun contentLeft(): Float =
        paddingLeft + bracketStroke + bracketArm + cellSpacing

    private fun cellWidth(width: Int): Int =
        ((width - paddingLeft - paddingRight - 2 * (bracketStroke + bracketArm + cellSpacing)
                - (cols - 1) * cellSpacing) / cols).toInt().coerceAtLeast(minCellWidth.toInt())

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)

        if (textMode) {
            val w = (width - 2 * contentLeft()).toInt()
            val h = height - paddingTop - paddingBottom
            textEntry.measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            )
            return
        }

        if (rows == 0 || cols == 0)
            return

        val cellW = cellWidth(width)
        val availH = height - paddingTop - paddingBottom - (rows - 1) * cellSpacing
        val cellH = minOf(maxCellHeight, availH / rows).toInt()

        for (r in 0 until rows)
            for (c in 0 until cols)
                cells[r][c].measure(
                    MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY)
                )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (textMode) {
            val left = contentLeft().toInt()
            val top = paddingTop
            val right = left + textEntry.measuredWidth
            val bottom = top + textEntry.measuredHeight
            textEntry.layout(left, top, right, bottom)

            gridLeft = left - bracketArm
            gridTop = top.toFloat()
            gridRight = right + bracketArm
            gridBottom = bottom.toFloat()
            return
        }

        if (rows == 0 || cols == 0)
            return

        val cellW = cells[0][0].measuredWidth
        val cellH = cells[0][0].measuredHeight

        // Fit the digits (and stacked fractions) to the cell size.
        val fitPx = (cellH * 0.46f).coerceIn(dp(10f), dp(26f))
        if (cells[0][0].textSize != fitPx) {
            for (row in cells)
                for (cell in row)
                    cell.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitPx)
        }

        val gridW = cols * cellW + (cols - 1) * cellSpacing
        val gridH = rows * cellH + (rows - 1) * cellSpacing

        val left = paddingLeft + (width - paddingLeft - paddingRight - gridW) / 2f
        val top = paddingTop + (height - paddingTop - paddingBottom - gridH) / 2f

        for (row in 0 until rows)
            for (col in 0 until cols) {
                val x = left + col * (cellW + cellSpacing)
                val y = top + row * (cellH + cellSpacing)
                cells[row][col].layout(
                    x.toInt(), y.toInt(),
                    (x + cellW).toInt(), (y + cellH).toInt()
                )
            }

        gridLeft = left - bracketArm
        gridTop = top
        gridRight = left + gridW + bracketArm
        gridBottom = top + gridH
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)

        if (!textMode && (rows == 0 || cols == 0))
            return

        val half = bracketStroke / 2f
        // left bracket
        canvas.drawLine(gridLeft + half, gridTop, gridLeft + half, gridBottom, bracketPaint)
        canvas.drawLine(gridLeft + half, gridTop + half, gridLeft + bracketArm, gridTop + half, bracketPaint)
        canvas.drawLine(gridLeft + half, gridBottom - half, gridLeft + bracketArm, gridBottom - half, bracketPaint)
        // right bracket
        canvas.drawLine(gridRight - half, gridTop, gridRight - half, gridBottom, bracketPaint)
        canvas.drawLine(gridRight - half, gridTop + half, gridRight - bracketArm, gridTop + half, bracketPaint)
        canvas.drawLine(gridRight - half, gridBottom - half, gridRight - bracketArm, gridBottom - half, bracketPaint)
    }

    /**
     * Renders "a/b" text as a stacked fraction: numerator over a bar over the
     * denominator, in a smaller type size.
     */
    private class FractionSpan(
        private val numerator: String,
        private val denominator: String
    ) : ReplacementSpan() {

        private val ratio = 0.68f

        private fun smallPaint(paint: Paint): TextPaint =
            TextPaint(paint).apply { textSize = paint.textSize * ratio }

        private fun width(paint: Paint): Float {
            val p = smallPaint(paint)
            return maxOf(p.measureText(numerator), p.measureText(denominator))
        }

        override fun getSize(
            paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?
        ): Int {
            if (fm != null) {
                // Symmetric room above and below the baseline so the stacked
                // fraction stays optically centered in its cell.
                val room = (paint.textSize * 0.85f).toInt()
                fm.ascent = -room
                fm.descent = room
            }
            return (width(paint) + 6f).toInt()
        }

        override fun draw(
            canvas: Canvas, text: CharSequence, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, paint: Paint
        ) {
            val p = smallPaint(paint)
            val w = width(paint)
            val centerX = x + w / 2f
            val barY = y.toFloat()

            p.textAlign = Paint.Align.CENTER
            // Numerator rests just above the bar, denominator hangs below it.
            canvas.drawText(numerator, centerX, barY - p.descent() - 1f, p)
            canvas.drawText(denominator, centerX, barY - p.ascent() + 1f, p)

            val bar = Paint(paint).apply {
                strokeWidth = 1.5f
                textAlign = Paint.Align.LEFT
            }
            canvas.drawLine(x, barY, x + w, barY, bar)
        }
    }

    companion object {
        /** A complete "a/b" value, eligible for stacked rendering. */
        private val FRACTION = Regex("(-?\\d+)/(\\d+)")

        /** Structural input shapes per mode, used by the filter and keypad. */
        private val FRACTION_INPUT = Regex("-?\\d{0,9}(/\\d{0,9})?")
        private val DECIMAL_INPUT = Regex("-?\\d*\\.?\\d*")

        private const val PENDING_STRIDE = 1000
    }

    private fun dp(value: Float): Float =
        value * resources.displayMetrics.density
}
