package artemiev.ocrmc.ocr.detection

/** One matrix cell reconstructed from element detections. */
data class DetectedCell(
    val element: MatrixElement,
    /** "3" or "1/2" - the calculator's notation. */
    val value: String
)

/** A matrix rebuilt from element detections, ready for the calculator grid. */
data class DetectedMatrix(val cells: List<List<DetectedCell>>) {

    /** Rows on lines, cells separated by spaces - the calculator's text format. */
    fun toMatrixText(): String =
        cells.joinToString("\n") { row -> row.joinToString(" ") { it.value } }
}

object MatrixReconstructor {

    /**
     * Groups element detections into a matrix structure using their geometry.
     *
     * TODO: implement against the trained model's real detections - cluster
     * members into rows by vertical position and order them horizontally,
     * pair fraction members with their separator lines, and resolve each
     * cell's value. The result feeds aCalc through the same text extra the
     * ML Kit path uses today.
     */
    fun reconstruct(detections: List<Detection>): DetectedMatrix? = null
}
