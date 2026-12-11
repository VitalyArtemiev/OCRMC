package artemiev.ocrmc.calculator

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import android.widget.ToggleButton
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import artemiev.ocrmc.R
import artemiev.ocrmc.ocr.OCRActivity
import fraction.Fraction
import matrix.Matrix
import matrix.MatrixMode
import matrix.toMatrix
import java.math.BigDecimal
import java.math.BigInteger

class aCalc : AppCompatActivity(), View.OnClickListener, AdapterView.OnItemSelectedListener {

    companion object {
        private const val TAG = "Calc Activity"
        private const val RC_OCR_CAPTURE = 9003
        private val DECIMAL_TOKEN = Regex("-?\\d+\\.\\d+")
    }

    private lateinit var bInputA: ToggleButton
    private lateinit var bInputB: ToggleButton
    private lateinit var bToggleAction: ToggleButton
    private lateinit var bResult: ToggleButton
    private lateinit var tMatrixTitle: TextView
    private lateinit var sOPChoice: Spinner
    private lateinit var npRowsA: WheelPicker
    private lateinit var npColsA: WheelPicker
    private lateinit var npRowsB: WheelPicker
    private lateinit var npColsB: WheelPicker
    private lateinit var npRowsR: WheelPicker
    private lateinit var npColsR: WheelPicker
    private lateinit var matrixGrid: MatrixGridView

    private lateinit var dMatrixBuffer: DrawerLayout
    private lateinit var llMatrixList: LinearLayout
    private lateinit var bAddToBuffer: Button
    private lateinit var bClearBuffer: Button
    private lateinit var bViewToggle: ToggleButton
    private lateinit var bFractionToggle: ToggleButton

    private var A: Matrix? = null
    private var B: Matrix? = null
    private var C: Matrix? = null

    // Stored matrices and the ids of their drawer buttons, index-aligned.
    private val matrixBuffer = mutableListOf<Matrix>()
    private val matrixButtonIds = mutableListOf<Int>()
    private val renameButtonIds = mutableListOf<Int>()
    private val bufferRows = mutableListOf<View>()

    // Each matrix's own dimensions. The wheels under the A and B buttons are
    // the editors for these values; comparing against them separates user
    // edits from programmatic echoes (setValue fires the same listener).
    private var aRows = 3
    private var aCols = 3
    private var bRows = 3
    private var bCols = 3

    /** Which of B's wheels are dictated by A for the current operation. */
    private enum class DimensionLock { NONE, ROWS, BOTH }

    private enum class DisplayState { InputA, InputB, Result }

    private var displayState = DisplayState.InputA

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_a_calc)

        dMatrixBuffer = findViewById(R.id.dMatrixBuffer)
        llMatrixList = findViewById(R.id.llMatrixList)

        bAddToBuffer = findViewById(R.id.bAddToBuffer)
        bAddToBuffer.setOnClickListener(this)

        bClearBuffer = findViewById(R.id.bClearBuffer)
        bClearBuffer.setOnClickListener(this)

        bViewToggle = findViewById(R.id.bViewToggle)
        bViewToggle.setOnClickListener(this)

        bFractionToggle = findViewById(R.id.bFractionToggle)
        bFractionToggle.setOnClickListener(this)

        bInputA = findViewById(R.id.bInputA)
        bInputA.setOnClickListener(this)

        bInputB = findViewById(R.id.bInputB)
        bInputB.setOnClickListener(this)

        bResult = findViewById(R.id.bResult)
        bResult.setOnClickListener(this)

        bToggleAction = findViewById(R.id.bToggleAction)
        bToggleAction.setOnClickListener(this)

        tMatrixTitle = findViewById(R.id.tMatrixTitle)

        npRowsA = findViewById(R.id.npRowsA)
        npColsA = findViewById(R.id.npColsA)
        npRowsB = findViewById(R.id.npRowsB)
        npColsB = findViewById(R.id.npColsB)
        configureWheel(npRowsA)
        configureWheel(npColsA)
        configureWheel(npRowsB)
        configureWheel(npColsB)

        npRowsR = findViewById(R.id.npRowsR)
        npColsR = findViewById(R.id.npColsR)
        configureWheel(npRowsR)
        configureWheel(npColsR)
        npRowsR.isEnabled = false
        npColsR.isEnabled = false
        npRowsR.dimWhenDisabled = false
        npColsR.dimWhenDisabled = false
        // Outputs speak the accent color; inputs stay in the theme primary.
        // The digits use a darker shade so they stay readable on the band.
        val outputBand = ContextCompat.getColor(this, R.color.colorAccent)
        val outputText = ContextCompat.getColor(this, R.color.wheel_output_text)
        npRowsR.bandColor = outputBand
        npRowsR.valueColor = outputText
        npColsR.bandColor = outputBand
        npColsR.valueColor = outputText

        matrixGrid = findViewById(R.id.matrixGrid)

        sOPChoice = findViewById(R.id.sOPChoice)
        sOPChoice.setOnItemSelectedListener(this)

        npRowsA.onValueChanged = { _, fromUser -> if (fromUser) onADimensionsChanged() }
        npColsA.onValueChanged = { _, fromUser -> if (fromUser) onADimensionsChanged() }
        npRowsB.onValueChanged = { _, fromUser -> if (fromUser) onBDimensionsChanged() }
        npColsB.onValueChanged = { _, fromUser -> if (fromUser) onBDimensionsChanged() }

        matrixGrid.setDimensions(aRows, aCols)
        syncWheelLinks()
    }

    // --- dimension wheels ---------------------------------------------------

    private fun configureWheel(np: WheelPicker) {
        np.minValue = 1
        np.maxValue = 12
        np.setValue(3, animated = false)
    }

    private fun setWheel(np: WheelPicker, value: Int) {
        if (np.value != value)
            np.setValue(value)
    }

    private fun dimensionLock(): DimensionLock =
        when (currentOperation()) {
            "Sum" -> DimensionLock.BOTH
            "Mul" -> DimensionLock.ROWS
            else -> DimensionLock.NONE
        }

    /**
     * Rewires every wheel link for the current operation. Locked B wheels
     * are greyed out and mirror A's scroll position every frame, so they spin
     * in perfect sync while A is dragged; on lock changes they glide into
     * place. The result wheels preview the output dimensions the same way.
     */
    private fun syncWheelLinks() {
        npRowsA.clearFollowers()
        npColsA.clearFollowers()
        npRowsB.clearFollowers()
        npColsB.clearFollowers()

        when (dimensionLock()) {
            DimensionLock.BOTH -> {
                bRows = aRows
                bCols = aCols
                npRowsA.addFollower(npRowsB)
                npColsA.addFollower(npColsB)
                npRowsB.isEnabled = false
                npColsB.isEnabled = false
                setWheel(npRowsB, bRows)
                setWheel(npColsB, bCols)
            }
            DimensionLock.ROWS -> {
                bRows = aCols
                npColsA.addFollower(npRowsB)
                npRowsB.isEnabled = false
                npColsB.isEnabled = true
                setWheel(npRowsB, bRows)
            }
            DimensionLock.NONE -> {
                npRowsB.isEnabled = true
                npColsB.isEnabled = true
            }
        }

        // The result wheels mirror the input wheels that determine them.
        when (currentOperation()) {
            "Mul" -> {
                npRowsA.addFollower(npRowsR)
                npColsB.addFollower(npColsR)
                setWheel(npRowsR, npRowsA.value)
                setWheel(npColsR, npColsB.value)
            }
            "Transp" -> {
                npColsA.addFollower(npRowsR)
                npRowsA.addFollower(npColsR)
                setWheel(npRowsR, npColsA.value)
                setWheel(npColsR, npRowsA.value)
            }
            "Det" -> {
                setWheel(npRowsR, 1)
                setWheel(npColsR, 1)
            }
            else -> {
                npRowsA.addFollower(npRowsR)
                npColsA.addFollower(npColsR)
                setWheel(npRowsR, npRowsA.value)
                setWheel(npColsR, npColsA.value)
            }
        }

        if (displayState == DisplayState.InputB)
            matrixGrid.setDimensions(bRows, bCols)
    }

    /**
     * A's wheel turned: resize the grid if A or B is displayed and keep B's
     * locked values in step (the linked wheels already mirror A's motion
     * frame-by-frame, so no snap is needed here).
     */
    private fun onADimensionsChanged() {
        val rows = npRowsA.value
        val cols = npColsA.value
        if (rows == aRows && cols == aCols)
            return

        aRows = rows
        aCols = cols

        when (dimensionLock()) {
            DimensionLock.BOTH -> {
                bRows = aRows
                bCols = aCols
            }
            DimensionLock.ROWS -> bRows = aCols
            DimensionLock.NONE -> {}
        }

        if (displayState == DisplayState.InputA)
            matrixGrid.setDimensions(aRows, aCols)
        if (displayState == DisplayState.InputB)
            matrixGrid.setDimensions(bRows, bCols)
    }

    /** B's wheel turned (only possible when not locked): resize grid if B shows. */
    private fun onBDimensionsChanged() {
        val rows = npRowsB.value
        val cols = npColsB.value
        if (rows == bRows && cols == bCols)
            return

        bRows = rows
        bCols = cols

        if (displayState == DisplayState.InputB)
            matrixGrid.setDimensions(bRows, bCols)
    }

    /**
     * Points the active matrix's wheels at the given size (used after OCR or
     * buffer loads), clamped to the wheel range and respecting B's lock.
     */
    private fun setActiveWheels(rows: Int, cols: Int) {
        val r = rows.coerceIn(1, 12)
        val c = cols.coerceIn(1, 12)

        if (displayState == DisplayState.InputA) {
            aRows = r
            aCols = c
            setWheel(npRowsA, r)
            setWheel(npColsA, c)
            syncWheelLinks()
            matrixGrid.setDimensions(r, c)
        } else if (displayState == DisplayState.InputB) {
            bRows = r
            bCols = c
            setWheel(npRowsB, r)
            setWheel(npColsB, c)
            syncWheelLinks()
        }
    }

    // --- operation choice ---------------------------------------------------

    override fun onItemSelected(adapterView: AdapterView<*>?, view: View?, i: Int, l: Long) {
        val op = currentOperation()
        val binary = op == "Sum" || op == "Mul"

        bInputB.visibility = if (binary) View.VISIBLE else View.INVISIBLE
        bToggleAction.visibility = View.VISIBLE
        bToggleAction.isChecked = false
        bToggleAction.isEnabled = op == "Sum"

        if (op == "Sum") {
            bToggleAction.setTextOn("-")
            bToggleAction.setTextOff("+")
        } else {
            bToggleAction.setTextOff(
                when (op) {
                    "Mul" -> "*"
                    "Pow" -> "^"
                    "Transp" -> "T"
                    "Det" -> "det"
                    else -> "REF"
                }
            )
        }

        syncWheelLinks()
    }

    override fun onNothingSelected(adapterView: AdapterView<*>?) = Unit

    private fun currentOperation(): String =
        sOPChoice.selectedItem as String

    // --- display state ------------------------------------------------------

    /**
     * Parses the matrix the user was editing, then shows the target state.
     * The stored A/B therefore always matches the grid the user last saw.
     */
    private fun changeState(state: DisplayState) {
        try {
            when (displayState) {
                DisplayState.InputA -> A = gridMatrixText().toMatrix()
                DisplayState.InputB -> B = gridMatrixText().toMatrix()
                DisplayState.Result -> {}
            }
        } catch (e: Exception) {
            Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
        }

        when (state) {
            DisplayState.InputA -> {
                tMatrixTitle.text = "Input matrix A"
                bInputB.isChecked = false
                bResult.isChecked = false
                displayMatrix(A, aRows, aCols)
            }

            DisplayState.InputB -> {
                tMatrixTitle.text = "Input matrix B"
                bInputA.isChecked = false
                bResult.isChecked = false
                displayMatrix(B, bRows, bCols)
            }

            DisplayState.Result -> {
                calculate()
                tMatrixTitle.text = "Resulting matrix:"
                bInputA.isChecked = false
                bInputB.isChecked = false
                bResult.isChecked = true

                syncDisplayMode(C?.mode)
                val result = C
                if (result != null && result.rows > 0) {
                    matrixGrid.setValues(valuesOf(result))
                    setWheel(npRowsR, result.rows)
                    setWheel(npColsR, result.cols)
                } else {
                    matrixGrid.clear()
                }
            }
        }
        displayState = state
        syncWheelLinks()
    }

    /** Cell values of a matrix for display, Doubles and Fractions alike. */
    private fun valuesOf(m: Matrix): Array<Array<Any?>> =
        Array(m.rows) { i -> Array(m.cols) { j -> m[i, j] } }

    /**
     * Shows an input matrix at its wheel dimensions, keeping the content of
     * cells that exist in both the stored and the displayed shape.
     */
    private fun displayMatrix(m: Matrix?, rows: Int, cols: Int) {
        syncDisplayMode(m?.mode ?: A?.mode)
        if (m != null) {
            matrixGrid.setValues(valuesOf(m))
            matrixGrid.setDimensions(rows, cols)
        } else {
            matrixGrid.setDimensions(rows, cols)
            matrixGrid.clear()
        }
    }

    /** Keeps the fraction toggle and the grid's display/input mode in step. */
    private fun syncDisplayMode(mode: MatrixMode?) {
        val fraction = mode == MatrixMode.mFraction
        bFractionToggle.isChecked = fraction
        matrixGrid.displayMode =
            if (fraction) MatrixGridView.Mode.FRACTION else MatrixGridView.Mode.DECIMAL
    }

    /**
     * Grid contents in the matrix text format with empty cells as zeroes, so
     * parsing keeps the grid's full dimensions instead of inferring them from
     * whichever cells happen to be filled.
     */
    private fun gridMatrixText(): String =
        if (matrixGrid.textMode) {
            matrixGrid.rawText()
        } else {
            matrixGrid.textValues().joinToString("\n") { row ->
                row.joinToString(" ") { it.ifBlank { "0" } }
            }
        }

    // --- click handling -----------------------------------------------------

    override fun onClick(view: View) {
        when (view.id) {
            R.id.bInputA ->
                changeState(if (bInputA.isChecked) DisplayState.InputA else DisplayState.Result)

            R.id.bInputB ->
                changeState(if (bInputB.isChecked) DisplayState.InputB else DisplayState.Result)

            R.id.bResult -> changeState(DisplayState.Result)

            R.id.bViewToggle -> matrixGrid.setTextMode(bViewToggle.isChecked)

            R.id.bFractionToggle -> convertDisplayedMatrix(bFractionToggle.isChecked)

            R.id.bActivateOcr -> {
                val intent = Intent(this, OCRActivity::class.java)
                startActivityForResult(intent, RC_OCR_CAPTURE)
            }

            R.id.bOpenBuffer -> dMatrixBuffer.openDrawer(GravityCompat.END)

            R.id.bAddToBuffer -> addToBuffer()

            R.id.bClearBuffer -> {
                matrixBuffer.clear()
                for (row in bufferRows)
                    llMatrixList.removeView(row)
                bufferRows.clear()
                matrixButtonIds.clear()
                renameButtonIds.clear()
            }

            else -> {
                // Drawer buttons: load the matrix, or rename it via the pencil.
                val index = matrixButtonIds.indexOf(view.id)
                if (index != -1) {
                    val m = matrixBuffer[index]
                    syncDisplayMode(m.mode)
                    matrixGrid.setValues(valuesOf(m))
                    setActiveWheels(m.rows, m.cols)
                }

                val renameIndex = renameButtonIds.indexOf(view.id)
                if (renameIndex != -1)
                    renameMatrix(renameIndex)
            }
        }
    }

    /** Stores the current grid and adds its drawer row with a rename button. */
    private fun addToBuffer() {
        val m = try {
            gridMatrixText().toMatrix()
        } catch (e: Exception) {
            Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
            return
        }

        matrixBuffer.add(m)

        val buttonId = View.generateViewId()
        val renameButtonId = View.generateViewId()
        matrixButtonIds.add(buttonId)
        renameButtonIds.add(renameButtonId)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val button = Button(this).apply {
            id = buttonId
            tag = "Matrix ${matrixBuffer.size}"
            text = bufferButtonText(tag as String, m.rows, m.cols)
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
            setOnClickListener(this@aCalc)
        }

        val rename = ImageButton(this).apply {
            id = renameButtonId
            setImageResource(android.R.drawable.ic_menu_edit)
            val tv = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            setBackgroundResource(tv.resourceId)
            contentDescription = "Rename matrix"
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = (8 * resources.displayMetrics.density).toInt()
            }
            setOnClickListener(this@aCalc)
        }

        row.addView(button)
        row.addView(rename)
        bufferRows.add(row)
        llMatrixList.addView(row)
    }

    /** Drawer button label: the matrix name with its dimensions in a smaller line. */
    private fun bufferButtonText(name: String, rows: Int, cols: Int): CharSequence =
        SpannableStringBuilder().apply {
            append(name)
            append("\n")
            append("$rows × $cols", RelativeSizeSpan(0.75f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    /** Renames a stored matrix, keeping its dimension info on the button. */
    private fun renameMatrix(index: Int) {
        val button = findViewById<Button>(matrixButtonIds[index])
        val nameField = EditText(this).apply {
            setText(button.tag as String)
            setSelection(text.length)
        }

        AlertDialog.Builder(this)
            .setTitle("Rename matrix")
            .setView(nameField)
            .setPositiveButton("OK") { _, _ ->
                val name = nameField.text.toString().ifBlank { "Matrix ${index + 1}" }
                button.tag = name
                val m = matrixBuffer[index]
                button.text = bufferButtonText(name, m.rows, m.cols)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // --- fraction conversion ------------------------------------------------

    /**
     * Converts the displayed matrix between fraction and double
     * representation, updating the stored A/B/C to match. Any failure
     * (malformed cell, value too precise) reverts the toggle.
     */
    private fun convertDisplayedMatrix(toFraction: Boolean) {
        val converted = try {
            val parsed = gridMatrixText().toMatrix()
            when {
                toFraction -> toFractionMatrixExact(parsed)
                parsed.mode == MatrixMode.mDouble -> parsed
                else -> Matrix(parsed.rows, parsed.cols).also { d ->
                    for (i in 0 until parsed.rows)
                        for (j in 0 until parsed.cols)
                            d[i, j] = parsed[i, j].toDouble()
                }
            }
        } catch (e: Exception) {
            Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
            bFractionToggle.isChecked = !toFraction
            return
        }

        when (displayState) {
            DisplayState.InputA -> A = converted
            DisplayState.InputB -> B = converted
            DisplayState.Result -> C = converted
        }

        syncDisplayMode(converted.mode)
        matrixGrid.setValues(valuesOf(converted))
    }

    /** Exact double-to-fraction conversion; rejects values too precise for Ints. */
    private fun toFractionMatrixExact(m: Matrix): Matrix {
        if (m.mode == MatrixMode.mFraction)
            return m

        val result = Matrix(m.rows, m.cols, MatrixMode.mFraction)
        for (i in 0 until m.rows)
            for (j in 0 until m.cols) {
                val v = m[i, j] as Double
                val fraction = decimalToFractionText(v.toString())
                    ?: throw IllegalArgumentException("Value $v is too precise for a fraction")
                val (numerator, denominator) = fraction.split('/')
                result[i, j] = Fraction(numerator.toInt(), denominator.toInt())
            }
        return result
    }

    /**
     * OCR import post-processing: when the scanned matrix contains
     * fractions, float tokens are coerced to fractions (0.5 -> 1/2).
     * Returns the rewritten text, the (row, col) cells that failed and the
     * offending values.
     */
    private fun coerceOcrImport(text: String): Triple<String, List<Pair<Int, Int>>, String> {
        if (!text.contains('/'))
            return Triple(text, emptyList(), "")

        val failed = ArrayList<Pair<Int, Int>>()
        val reasons = ArrayList<String>()
        val rows = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

        val coerced = rows.mapIndexed { r, line ->
            line.split(' ', '\t').filter { it.isNotEmpty() }.mapIndexed { c, token ->
                if (!DECIMAL_TOKEN.matches(token))
                    return@mapIndexed token

                val fraction = decimalToFractionText(token)
                if (fraction != null) {
                    fraction
                } else {
                    failed.add(r to c)
                    reasons.add(token)
                    "0"
                }
            }.joinToString(" ")
        }.joinToString("\n")

        return Triple(coerced, failed, reasons.joinToString(", "))
    }

    /** Exact decimal to reduced "a/b" via the shortest representation. */
    private fun decimalToFractionText(value: String): String? =
        try {
            val decimal = BigDecimal(value).stripTrailingZeros()
            var numerator = decimal.unscaledValue()
            var scale = decimal.scale()
            if (scale < 0) {
                numerator = numerator.multiply(BigInteger.TEN.pow(-scale))
                scale = 0
            }
            var denominator = BigInteger.TEN.pow(scale)

            val gcd = numerator.gcd(denominator)
            numerator = numerator.divide(gcd)
            denominator = denominator.divide(gcd)

            val limit = BigInteger.valueOf(Int.MAX_VALUE.toLong())
            if (numerator.abs() > limit || denominator > limit) null
            else "${numerator.toInt()}/${denominator.toInt()}"
        } catch (e: Exception) {
            null
        }

    // --- calculation --------------------------------------------------------

    private fun calculate() {
        when (currentOperation()) {
            "Sum" -> {
                B?.let { if (A == null) A = Matrix(it.rows, it.cols) }
                A?.let { if (B == null) B = Matrix(it.rows, it.cols) }

                C = if (A != null && B != null) {
                    val (a, b) = sameMode(A!!, B!!)
                    if (bToggleAction.isChecked) a - b else a + b
                } else {
                    Matrix(0, 0)
                }
            }

            "Mul" -> {
                B?.let { if (A == null) A = Matrix(it.cols, it.rows) }
                A?.let { if (B == null) B = Matrix(it.cols, it.rows) }

                C = if (A != null && B != null) {
                    val (a, b) = sameMode(A!!, B!!)
                    a * b
                } else {
                    Matrix(0, 0)
                }
            }

            // "Pow" is not implemented yet.
            "Transp" -> C = (A ?: Matrix(1, 1)).transpose()

            "Det" -> {
                val result = Matrix(1, 1, A?.mode ?: MatrixMode.mDouble)
                result[0, 0] = A?.det() ?: result.initNumber()
                C = result
            }

            "REF" -> {}
        }
    }

    /** DFMlib requires both operands in the same mode; promote doubles to fractions. */
    private fun sameMode(a: Matrix, b: Matrix): Pair<Matrix, Matrix> =
        when {
            a.mode == b.mode -> a to b
            a.mode == MatrixMode.mDouble -> a.toFractionMatrix() to b
            else -> a to b.toFractionMatrix()
        }

    // --- activity plumbing --------------------------------------------------

    override fun onBackPressed() {
        if (dMatrixBuffer.isDrawerOpen(GravityCompat.END))
            dMatrixBuffer.closeDrawer(GravityCompat.END)
        else
            super.onBackPressed()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != RC_OCR_CAPTURE) {
            super.onActivityResult(requestCode, resultCode, data)
            return
        }
        if (resultCode != Activity.RESULT_OK || data == null) {
            Log.d(TAG, "No matrix captured")
            return
        }

        val text = data.getStringExtra(OCRActivity.TextBlockObject) ?: ""

        // Fraction-aware import: fractions enable fraction mode and floats
        // are coerced (0.5 -> 1/2); failures become orange zeroes.
        val (importText, failed, reasons) = coerceOcrImport(text)
        syncDisplayMode(if (text.contains('/')) MatrixMode.mFraction else MatrixMode.mDouble)
        matrixGrid.loadFromText(importText)
        val (gridRows, gridCols) = matrixGrid.dimensions()
        setActiveWheels(gridRows, gridCols)

        val pending = data.getIntArrayExtra(OCRActivity.PendingCells)
        matrixGrid.setPendingCells(
            (pending?.toList()?.chunked(2)?.map { it[0] to it[1] } ?: emptyList()) + failed
        )

        if (reasons.isNotEmpty())
            Toast.makeText(this, "Too precise for a fraction: $reasons", Toast.LENGTH_LONG).show()

        Log.d(TAG, "Imported matrix: $importText")
    }
}
