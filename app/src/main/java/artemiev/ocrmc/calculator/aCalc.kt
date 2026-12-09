package artemiev.ocrmc.calculator

import android.app.Activity
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.appcompat.app.AppCompatActivity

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

import java.util.ArrayList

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
    private lateinit var MatrixBuffer: ArrayList<Matrix>
    private lateinit var MatrixIndices: ArrayList<Int>
    private lateinit var RenameIndices: ArrayList<Int>
    private lateinit var BufferRows: ArrayList<View>

    // Each matrix's own dimensions. The wheels under the A and B buttons are
    // the editors for these values; comparing against them separates user
    // edits from programmatic echoes (setValue fires the same listener).
    private var aRows = 3
    private var aCols = 3
    private var bRows = 3
    private var bCols = 3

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

        MatrixBuffer = ArrayList<Matrix>()
        MatrixIndices = ArrayList<Int>()
        RenameIndices = ArrayList<Int>()
        BufferRows = ArrayList<View>()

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
        applyLockToB()
    }

    private fun configureWheel(np: WheelPicker) {
        np.minValue = 1
        np.maxValue = 12
        np.setValue(3, animated = false)
    }

    private fun setWheel(np: WheelPicker, value: Int) {
        if (np.value != value)
            np.setValue(value)
    }

    /** Which of B's wheels are dictated by A for the current operation. */
    private enum class DimensionLock { NONE, ROWS, BOTH }

    private fun dimensionLock(): DimensionLock =
        when (sOPChoice.selectedItem as String) {
            "Sum" -> DimensionLock.BOTH
            "Mul" -> DimensionLock.ROWS
            else -> DimensionLock.NONE
        }

    /**
     * Enforces B's constraints. Locked wheels are greyed out and follow A:
     * linked wheels mirror A's scroll position every frame, so they spin in
     * perfect sync while A is dragged; on lock changes they glide into place.
     */
    private fun applyLockToB() {
        // Rewire all wheel links from scratch for the current operation.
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

        // The result wheels preview the output dimensions: they mirror the
        // input wheels that determine them for the current operation.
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

        if (State == eMatrixState.sInputB)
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

        if (State == eMatrixState.sInputA)
            matrixGrid.setDimensions(aRows, aCols)
        if (State == eMatrixState.sInputB)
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

        if (State == eMatrixState.sInputB)
            matrixGrid.setDimensions(bRows, bCols)
    }

    /**
     * Points the active matrix's wheels at the given size (used after OCR or
     * buffer loads), clamped to the wheel range and respecting B's lock.
     */
    private fun setActiveWheels(rows: Int, cols: Int) {
        val r = rows.coerceIn(1, 12)
        val c = cols.coerceIn(1, 12)

        if (State == eMatrixState.sInputA) {
            aRows = r
            aCols = c
            setWheel(npRowsA, r)
            setWheel(npColsA, c)
            applyLockToB()
            matrixGrid.setDimensions(r, c)
        } else if (State == eMatrixState.sInputB) {
            bRows = r
            bCols = c
            setWheel(npRowsB, r)
            setWheel(npColsB, c)
            applyLockToB()
        }
    }

    override fun onItemSelected(adapterView: AdapterView<*>?, view: View?, i: Int, l: Long) {
        //Toast.makeText(getApplicationContext(), (String) sOPChoice.getSelectedItem(), Toast.LENGTH_SHORT).show();
        when (sOPChoice.selectedItem as String) {
            "Sum" -> {
                bInputB.visibility = View.VISIBLE
                bToggleAction.visibility = View.VISIBLE
                bToggleAction.setTextOff("+")
                bToggleAction.setTextOn("-")
                bToggleAction.isChecked = false
                bToggleAction.isEnabled = true
            }

            "Mul" -> {
                bInputB.visibility = View.VISIBLE
                bToggleAction.visibility = View.VISIBLE
                bToggleAction.setTextOff("*")
                bToggleAction.isChecked = false
                bToggleAction.isEnabled = false
            }

            "Pow" -> {
                bInputB.visibility = View.INVISIBLE
                bToggleAction.visibility = View.VISIBLE
                bToggleAction.setTextOff("^")
                bToggleAction.isChecked = false
                bToggleAction.isEnabled = false
            }

            "Transp" -> {
                bInputB.visibility = View.INVISIBLE
                bToggleAction.visibility = View.VISIBLE
                bToggleAction.setTextOff("T")
                bToggleAction.isChecked = false
                bToggleAction.isEnabled = false
            }

            "Det" -> {
                bInputB.visibility = View.INVISIBLE
                bToggleAction.visibility = View.VISIBLE
                bToggleAction.setTextOff("det")
                bToggleAction.isChecked = false
                bToggleAction.isEnabled = false
            }

            "REF" -> {
                bInputB.visibility = View.INVISIBLE
                bToggleAction.visibility = View.VISIBLE
                bToggleAction.setTextOff("REF")
                bToggleAction.isChecked = false
                bToggleAction.isEnabled = false
            }

        }

        applyLockToB()
    }

    override fun onNothingSelected(adapterView: AdapterView<*>?) {

    }

    private enum class eMatrixState {
        sInputA,
        sInputB,
        sResult
    }

    private var State = eMatrixState.sInputA

    private fun ChangeState(s: eMatrixState) {
        try {
            when (State) {
                eMatrixState.sInputA -> {
                    A = gridMatrixText().toMatrix()
                }

                eMatrixState.sInputB -> {
                    B = gridMatrixText().toMatrix()
                }

                eMatrixState.sResult -> {

                }
            }
        } catch (e: Exception) {
            Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
        }

        when (s) {
            eMatrixState.sInputA -> {
                tMatrixTitle.text = "Input matrix A"
                bInputB.isChecked = false
                bResult.isChecked = false

                displayMatrix(A, aRows, aCols)
            }

            eMatrixState.sInputB -> {
                tMatrixTitle.text = "Input matrix B"
                bInputA.isChecked = false
                bResult.isChecked = false

                displayMatrix(B, bRows, bCols)
            }

            eMatrixState.sResult -> {
                Calculate()
                tMatrixTitle.text = "Resulting matrix:"
                bInputA.isChecked = false
                bInputB.isChecked = false
                bResult.isChecked = true

                syncDisplayMode(C?.mode)
                if (C != null && C!!.rows > 0) {
                    matrixGrid.setValues(valuesOf(C!!))
                    setWheel(npRowsR, C!!.rows)
                    setWheel(npColsR, C!!.cols)
                } else
                    matrixGrid.clear()
            }
        }
        State = s
        applyLockToB()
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

    override fun onClick(view: View) {
        val ViewID = view.id
        when (ViewID) {
            R.id.bInputA -> {
                if (bInputA.isChecked) {
                    ChangeState(eMatrixState.sInputA)
                } else {
                    //Calculate();
                    ChangeState(eMatrixState.sResult)
                }
            }

            R.id.bInputB -> {
                if (bInputB.isChecked) {
                    ChangeState(eMatrixState.sInputB)
                } else {
                    //Calculate();
                    ChangeState(eMatrixState.sResult)
                }
            }
            //case R.id.bToggleAction: {};
            R.id.bResult -> {
                //Calculate();
                ChangeState(eMatrixState.sResult)
            }

            R.id.bViewToggle -> {
                matrixGrid.setTextMode(bViewToggle.isChecked)
            }

            R.id.bFractionToggle -> {
                convertDisplayedMatrix(bFractionToggle.isChecked)
            }

            R.id.bActivateOcr -> {
                // launch Ocr capture activity.
                val intent = Intent(this, OCRActivity::class.java)
                intent.putExtra(OCRActivity.AutoFocus, true)
                intent.putExtra(OCRActivity.UseFlash, true)

                startActivityForResult(intent, RC_OCR_CAPTURE)
            }

            R.id.bOpenBuffer -> {
                dMatrixBuffer.openDrawer(GravityCompat.END)
            }

            R.id.bAddToBuffer -> {
                val m = try {
                    gridMatrixText().toMatrix()
                } catch (e: Exception) {
                    Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
                    return
                }

                MatrixBuffer.add(m)

                val ID = View.generateViewId()
                val renameID = View.generateViewId()
                MatrixIndices.add(ID)
                RenameIndices.add(renameID)

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }

                val btn = Button(this).apply {
                    id = ID
                    tag = "Matrix ${MatrixBuffer.size}"
                    text = bufferButtonText(tag as String, m.rows, m.cols)
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                    )
                    setOnClickListener(this@aCalc)
                }

                val rename = ImageButton(this).apply {
                    id = renameID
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

                row.addView(btn)
                row.addView(rename)
                BufferRows.add(row)
                llMatrixList.addView(row)
            }

            R.id.bClearBuffer -> {
                MatrixBuffer.clear()
                for (row in BufferRows)
                    llMatrixList.removeView(row)
                BufferRows.clear()
                MatrixIndices.clear()
                RenameIndices.clear()
            }

            else -> {
                val Index = MatrixIndices.indexOf(ViewID)
                if (Index != -1) {
                    //MatrixIndices.remove(Index);
                    val m = MatrixBuffer[Index]
                    syncDisplayMode(m.mode)
                    matrixGrid.setValues(valuesOf(m))
                    setActiveWheels(m.rows, m.cols)
                }

                val renameIndex = RenameIndices.indexOf(ViewID)
                if (renameIndex != -1)
                    renameMatrix(renameIndex)
            }
        }

    }

    /** Buffer button label: the matrix name with its dimensions in a smaller line. */
    private fun bufferButtonText(name: String, rows: Int, cols: Int): CharSequence =
        SpannableStringBuilder().apply {
            append(name)
            append("\n")
            append("$rows × $cols", RelativeSizeSpan(0.75f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

    /** Renames a stored matrix, keeping its dimension info on the button. */
    private fun renameMatrix(index: Int) {
        val btn = findViewById<Button>(MatrixIndices[index])
        val input = EditText(this).apply {
            setText(btn.tag as String)
            setSelection(text.length)
        }

        AlertDialog.Builder(this)
            .setTitle("Rename matrix")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val name = input.text.toString().ifBlank { "Matrix ${index + 1}" }
                btn.tag = name
                val m = MatrixBuffer[index]
                btn.text = bufferButtonText(name, m.rows, m.cols)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /**
     * Converts the displayed matrix between fraction and double
     * representation, updating the stored A/B/C to match.
     */
    private fun convertDisplayedMatrix(toFraction: Boolean) {
        val m = try {
            gridMatrixText().toMatrix()
        } catch (e: Exception) {
            Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
            bFractionToggle.isChecked = !toFraction
            return
        }

        val converted =
            if (toFraction) {
                try {
                    toFractionMatrixExact(m)
                } catch (e: Exception) {
                    Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
                    bFractionToggle.isChecked = !toFraction
                    return
                }
            } else if (m.mode == MatrixMode.mDouble) {
                m
            } else {
                Matrix(m.rows, m.cols).also { d ->
                    for (i in 0 until m.rows)
                        for (j in 0 until m.cols)
                            d[i, j] = m[i, j].toDouble()
                }
            }

        when (State) {
            eMatrixState.sInputA -> A = converted
            eMatrixState.sInputB -> B = converted
            eMatrixState.sResult -> C = converted
        }

        syncDisplayMode(converted.mode)
        matrixGrid.setValues(valuesOf(converted))
    }

    /**
     * Exact double-to-fraction conversion via the shortest decimal
     * representation, avoiding lossy multiply-until-integer loops.
     */
    private fun toFractionMatrixExact(m: Matrix): Matrix {
        if (m.mode == MatrixMode.mFraction)
            return m

        val result = Matrix(m.rows, m.cols, MatrixMode.mFraction)
        for (i in 0 until m.rows)
            for (j in 0 until m.cols) {
                val v = m[i, j] as Double
                val decimal = BigDecimal(v.toString()).stripTrailingZeros()
                var numerator = decimal.unscaledValue()
                var scale = decimal.scale()
                if (scale < 0) {
                    numerator = numerator.multiply(BigInteger.TEN.pow(-scale))
                    scale = 0
                }
                val denominator = BigInteger.TEN.pow(scale)
                val limit = BigInteger.valueOf(Int.MAX_VALUE.toLong())
                require(numerator.abs() <= limit && denominator <= limit) {
                    "Value $v is too precise for a fraction"
                }
                result[i, j] = Fraction(numerator.toInt(), denominator.toInt())
            }
        return result
    }

    private fun Calculate() {
        when (currentOperation()) {
            "Sum" -> {
                if (A == null && B != null)
                    A = Matrix(B!!.rows, B!!.cols)

                if (B == null && A != null)
                    B = Matrix(A!!.rows, A!!.cols)

                if (A != null && B != null) {
                    val (a, b) = sameMode(A!!, B!!)
                    C = if (bToggleAction.isChecked) a - b else a + b
                } else
                    C = Matrix(0, 0)
            }

            "Mul" -> {
                if (A == null && B != null)
                    A = Matrix(B!!.cols, B!!.rows)
                if (B == null && A != null)
                    B = Matrix(A!!.cols, A!!.rows)

                if (A != null && B != null) {
                    val (a, b) = sameMode(A!!, B!!)
                    C = a * b
                } else
                    C = Matrix(0, 0)
            }

            //case "Pow": {for (int i=0; i<R= MatrixOperator.times(A,B);} break;
            "Transp" -> {
                val a = A ?: Matrix(1, 1)
                C = a.transpose()
            }
            "Det" -> {
                val result = Matrix(1, 1, A?.mode ?: MatrixMode.mDouble)
                result[0, 0] = A?.det() ?: result.initNumber()
                C = result
            }
            "REF" -> {}
        }
    }

    private fun currentOperation(): String =
        sOPChoice.selectedItem as String

    /** DFMlib requires both operands in the same mode; promote doubles to fractions. */
    private fun sameMode(a: Matrix, b: Matrix): Pair<Matrix, Matrix> =
        when {
            a.mode == b.mode -> a to b
            a.mode == MatrixMode.mDouble -> a.toFractionMatrix() to b
            else -> a to b.toFractionMatrix()
        }

    override fun onBackPressed() {
        if (this.dMatrixBuffer.isDrawerOpen(GravityCompat.END)) {
            this.dMatrixBuffer.closeDrawer(GravityCompat.END)
        } else {
            super.onBackPressed()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == RC_OCR_CAPTURE) {
            if (resultCode == Activity.RESULT_OK) {
                if (data != null) {
                    val text = data.getStringExtra(OCRActivity.TextBlockObject)
                    /*statusMessage.setText(R.string.ocr_success);
                    textValue.setText(text);*/
                    syncDisplayMode(
                        if (text?.contains('/') == true) MatrixMode.mFraction
                        else MatrixMode.mDouble
                    )
                    matrixGrid.loadFromText(text ?: "")
                    val (gridRows, gridCols) = matrixGrid.dimensions()
                    setActiveWheels(gridRows, gridCols)
                    Log.d(TAG, "Text read: " + text)
                } else {
                    //statusMessage.setText(R.string.ocr_failure);
                    Log.d(TAG, "No Text captured, intent data is null")
                }
            } else {
                /*statusMessage.setText(String.format(getString(R.string.ocr_error),
                        CommonStatusCodes.getStatusCodeString(resultCode)));*/
            }
        } else {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }
}
