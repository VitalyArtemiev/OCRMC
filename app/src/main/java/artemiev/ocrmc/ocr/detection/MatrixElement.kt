package artemiev.ocrmc.ocr.detection

/**
 * The element classes the YOLO26 matrix model detects, in the model's
 * class-id order (from the training data.yaml).
 */
enum class MatrixElement(val label: String) {
    MATRIX_PLAIN("matrix_plain"),
    MATRIX_PAREN("matrix_paren"),
    MATRIX_BRACKET("matrix_bracket"),
    MATRIX_BARS("matrix_bars"),
    MATRIX_DOUBLE_BARS("matrix_double_bars"),
    MISALIGNED_MATRIX("misaligned_matrix"),
    VSEP("vsep"),
    HSEP("hsep"),
    INT_MEMBER("int_member"),
    FRAC_MEMBER("frac_member"),
    FLOAT_MEMBER("float_member"),
    OTHER_MEMBER("other_member"),
    UNKNOWN("unknown");

    /** Matrix containers: all bracket styles plus the misaligned hint. */
    val isMatrix: Boolean
        get() = ordinal <= MISALIGNED_MATRIX.ordinal

    /** Cell member candidates. */
    val isMember: Boolean
        get() = ordinal >= INT_MEMBER.ordinal && ordinal <= OTHER_MEMBER.ordinal

    companion object {
        fun fromClassId(id: Int): MatrixElement = entries.getOrNull(id) ?: UNKNOWN
    }
}
