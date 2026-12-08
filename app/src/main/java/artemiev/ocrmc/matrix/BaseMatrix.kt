package artemiev.ocrmc.matrix

import android.widget.EditText

abstract class BaseMatrix {
    var Rows: Int = 0
    var Cols: Int = 0

    abstract fun swapRow(r1: Int, r2: Int)

    abstract fun copy(): BaseMatrix

    abstract fun asString(): String

    companion object {
        @Throws(Exception::class)
        fun newMatrix(t: EditText): BaseMatrix {
            return if (t.text.toString().contains("/")) {
                FractionMatrix(t)
            } else
                RealMatrix(t)
        }
    }
}
