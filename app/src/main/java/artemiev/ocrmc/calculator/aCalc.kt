package artemiev.ocrmc.calculator

import android.app.Activity
import android.content.Intent
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.appcompat.app.AppCompatActivity

import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View

import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView

import android.widget.Toast
import android.widget.ToggleButton

import java.util.ArrayList

import artemiev.ocrmc.R
import artemiev.ocrmc.matrix.BaseMatrix
import artemiev.ocrmc.matrix.MatrixOperator
import artemiev.ocrmc.matrix.RealMatrix
import artemiev.ocrmc.ocr.OCRActivity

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
    private lateinit var sRows: Spinner
    private lateinit var sCols: Spinner
    private lateinit var tMatrixDisplay: EditText

    private lateinit var dMatrixBuffer: DrawerLayout
    private lateinit var llDrawerLayout: LinearLayout
    private lateinit var bAddToBuffer: Button
    private lateinit var bClearBuffer: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_a_calc)

        dMatrixBuffer = findViewById(R.id.dMatrixBuffer)
        llDrawerLayout = findViewById(R.id.llDrawerLayout)

        bAddToBuffer = findViewById(R.id.bAddToBuffer)
        bAddToBuffer.setOnClickListener(this)

        bClearBuffer = findViewById(R.id.bClearBuffer)
        bClearBuffer.setOnClickListener(this)

        MatrixBuffer = ArrayList<BaseMatrix>()
        MatrixIndices = ArrayList<Int>()

        bInputA = findViewById(R.id.bInputA)
        bInputA.setOnClickListener(this)

        bInputB = findViewById(R.id.bInputB)
        bInputB.setOnClickListener(this)

        bResult = findViewById(R.id.bResult)
        bResult.setOnClickListener(this)

        bToggleAction = findViewById(R.id.bToggleAction)
        bToggleAction.setOnClickListener(this)

        tMatrixTitle = findViewById(R.id.tMatrixTitle)

        sRows = findViewById(R.id.sRows)
        sCols = findViewById(R.id.sCols)

        tMatrixDisplay = findViewById(R.id.tMatrixDisplay)
        tMatrixDisplay.setRawInputType(InputType.TYPE_CLASS_DATETIME)

        sOPChoice = findViewById(R.id.sOPChoice)
        sOPChoice.setOnItemSelectedListener(this)

        tMatrixDisplay.setOnEditorActionListener(object : TextView.OnEditorActionListener {
            override fun onEditorAction(v: TextView, actionId: Int, event: KeyEvent): Boolean {

                when (actionId) {
                    EditorInfo.IME_FLAG_NO_ENTER_ACTION -> {
                        tMatrixDisplay.append("\n")
                        Toast.makeText(applicationContext, "nea", Toast.LENGTH_SHORT).show()
                        return true
                    }

                    else -> return false
                }
            }
        })
    }

    private var A: BaseMatrix? = null
    private var B: BaseMatrix? = null
    private var C: BaseMatrix? = null
    private lateinit var MatrixBuffer: ArrayList<BaseMatrix>
    private lateinit var MatrixIndices: ArrayList<Int>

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
                    A = BaseMatrix.newMatrix(tMatrixDisplay)
                }

                eMatrixState.sInputB -> {
                    B = BaseMatrix.newMatrix(tMatrixDisplay)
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
                sRows.isEnabled = true
                sCols.isEnabled = true

                if (A != null)
                    tMatrixDisplay.setText(A!!.asString())
                else
                    tMatrixDisplay.setText("")
            }

            eMatrixState.sInputB -> {
                tMatrixTitle.text = "Input matrix B"
                bInputA.isChecked = false
                bResult.isChecked = false
                sRows.isEnabled = true
                sCols.isEnabled = true

                if (B != null)
                    tMatrixDisplay.setText(B!!.asString())
                else
                    tMatrixDisplay.setText("")
            }

            eMatrixState.sResult -> {
                Calculate()
                tMatrixTitle.text = "Resulting matrix:"
                bInputA.isChecked = false
                bInputB.isChecked = false
                bResult.isChecked = true

                if (C != null)
                    tMatrixDisplay.setText(C!!.asString())
                else
                    tMatrixDisplay.setText("")
            }
        }
        State = s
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
                try {
                    MatrixBuffer.add(BaseMatrix.newMatrix(tMatrixDisplay))
                } catch (e: Exception) {
                    Toast.makeText(applicationContext, e.message, Toast.LENGTH_SHORT).show()
                    return
                }

                val btn = Button(this)

                val ID = View.generateViewId()
                btn.id = ID

                MatrixIndices.add(ID)

                btn.isLongClickable = true

                /*AlertDialog.Builder alert = new AlertDialog.Builder(this);

                final EditText edittext = new EditText(this);
                alert.setMessage("Enter matrix name");
                alert.setTitle("Matrix buffer");

                alert.setView(edittext);
                alert.setCancelable(false);
                alert.setNeutralButton("OK", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int whichButton) {
                        edittext.setText("Matrix "+ String.valueOf(ID));
                        MatrixName = edittext.getText().toString();
                    }
                });

                alert.show();*/

                /*if (MatrixName!="")
                    btn.setText(MatrixName);
                else*/
                btn.text = "Matrix " + ID.toString()
                /*btn.setLayoutParams(new Button.LayoutParams(LayoutParams.FILL_PARENT,
                        LayoutParams.WRAP_CONTENT));*/
                btn.setOnClickListener(this)
                llDrawerLayout.addView(btn)
            }

            R.id.bClearBuffer -> {
                MatrixBuffer.clear()
                while (!MatrixIndices.isEmpty()) {
                    llDrawerLayout.removeView(findViewById(MatrixIndices[0]))
                    MatrixIndices.removeAt(0)
                }

            }

            else -> {
                val Index = MatrixIndices.indexOf(ViewID)
                if (Index != -1) {
                    //MatrixIndices.remove(Index);
                    tMatrixDisplay.setText(MatrixBuffer[Index].asString())
                }
            }
        }

    }

    private fun Calculate() {
        if (A == null && B != null)
            A = RealMatrix(B!!.Rows, B!!.Cols)
        when (sOPChoice.selectedItem as String) {
            "Sum" -> {
                if (A == null && B != null)
                    A = RealMatrix(B!!.Rows, B!!.Cols)

                if (B == null && A != null)
                    B = RealMatrix(A!!.Rows, A!!.Cols)

                if (A != null && B != null) {
                    if (bToggleAction.isChecked)
                        C = MatrixOperator.sum(A!!, MatrixOperator.invert(B!!))
                    else
                        C = MatrixOperator.sum(A!!, B!!)
                } else
                    C = RealMatrix(0, 0)
            }

            "Mul" -> {
                if (A == null && B != null)
                    A = RealMatrix(B!!.Cols, B!!.Rows)
                if (B == null && A != null)
                    B = RealMatrix(A!!.Cols, A!!.Rows)

                if (A != null && B != null) {
                    C = MatrixOperator.multiply(A!!, B!!)
                } else
                    C = RealMatrix(0, 0)
            }

            //case "Pow": {for (int i=0; i<R= MatrixOperator.times(A,B);} break;
            "Transp" -> {
                if (A == null)
                    A = RealMatrix(1, 1)
                if (A != null)
                    C = MatrixOperator.transpose(A!!)
                else
                    C = RealMatrix(0, 0)
            }
            "Det" -> {
                C = RealMatrix(1, 1)
                if (A != null)
                    (C as RealMatrix).M[0][0] = MatrixOperator.det(A as RealMatrix)
                else
                    (C as RealMatrix).M[0][0] = 0.0
            }
            "REF" -> {}
        }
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
                    tMatrixDisplay.setText(text)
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
