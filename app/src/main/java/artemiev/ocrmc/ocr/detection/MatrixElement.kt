package artemiev.ocrmc.ocr.detection

/**
 * The element classes the YOLO26 matrix model is being trained to detect.
 *
 * The ordinal order doubles as the model's class-id mapping, so it must
 * mirror the training class list exactly - adjust when the final training
 * metadata is available. Several matrix classes can be appended here.
 */
enum class MatrixElement(val label: String) {
    MATRIX("matrix"),
    SEPARATOR_LINE("separator line"),
    INTEGER_MEMBER("integer member"),
    FRACTION_MEMBER("fraction member"),
    UNKNOWN("unknown");

    companion object {
        fun fromClassId(id: Int): MatrixElement = entries.getOrNull(id) ?: UNKNOWN
    }
}
