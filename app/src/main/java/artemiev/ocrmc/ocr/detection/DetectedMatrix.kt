package artemiev.ocrmc.ocr.detection

import android.graphics.Rect
import artemiev.ocrmc.ocr.engine.OcrBlock
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One matrix cell reconstructed from element detections. */
data class DetectedCell(
    val element: MatrixElement,
    /** "3" or "1/2" - the calculator's notation; "0" for pending cells. */
    val value: String,
    /** True for cells the model/OCR could not read: orange zeroes until edited. */
    val pending: Boolean = false
)

/** A matrix rebuilt from element detections, ready for the calculator grid. */
data class DetectedMatrix(val cells: List<List<DetectedCell>>) {

    /** Rows on lines, cells separated by spaces - the calculator's text format. */
    fun toMatrixText(): String =
        cells.joinToString("\n") { row ->
            row.joinToString(" ") { if (it.pending) "0" else it.value }
        }

    /** (row, col) pairs of cells awaiting user input. */
    fun pendingCells(): List<Pair<Int, Int>> =
        cells.flatMapIndexed { r, row ->
            row.mapIndexedNotNull { c, cell -> if (cell.pending) r to c else null }
        }
}

/** A reconstructed matrix plus the image-space box of its container. */
data class MatrixReconstruction(
    val matrix: DetectedMatrix,
    val container: Rect
)

object MatrixReconstructor {

    private val NUMBER = Regex("-?\\d+(?:\\.\\d+)?")

    /**
     * Groups element detections into a matrix, reading member values from
     * OCR text overlapping each member box. vsep/hsep detections are ignored
     * (cosmetic). Returns the best matrix found, or null.
     */
    fun reconstruct(detections: List<Detection>, ocr: List<OcrBlock>): MatrixReconstruction? {
        val containers = detections.filter { it.element.isMatrix }
        val members = detections.filter { it.element.isMember }
        if (containers.isEmpty() || members.isEmpty())
            return null

        // Pick the container covering the most members; prefer properly
        // aligned detections, then the larger box, then the higher score.
        fun coverage(c: Detection) =
            members.count { mostlyInside(it.boundingBox, c.boundingBox) }

        val container = containers.sortedWith(
            compareByDescending<Detection> { coverage(it) }
                .thenBy { it.element == MatrixElement.MISALIGNED_MATRIX }
                .thenByDescending { it.boundingBox.width().toLong() * it.boundingBox.height() }
                .thenByDescending { it.score }
        ).first()

        val inside = members.filter { mostlyInside(it.boundingBox, container.boundingBox) }
        if (inside.isEmpty())
            return null

        // Cluster members into rows by vertical center.
        val medianHeight = inside.map { it.boundingBox.height() }.sorted()[inside.size / 2]
        val rows = ArrayList<MutableList<Detection>>()
        for (member in inside.sortedBy { it.boundingBox.centerY() }) {
            val row = rows.lastOrNull()
            if (row != null &&
                abs(row.first().boundingBox.centerY() - member.boundingBox.centerY()) < medianHeight * 0.6f
            )
                row.add(member)
            else
                rows.add(mutableListOf(member))
        }

        val numbers = assignNumbers(inside, ocr)
        val cells = rows.map { row ->
            row.sortedBy { it.boundingBox.centerX() }.map { member ->
                val (value, pending) = valueOf(member, numbers[member].orEmpty())
                DetectedCell(member.element, value, pending)
            }
        }
        if (cells.isEmpty())
            return null

        return MatrixReconstruction(DetectedMatrix(cells), container.boundingBox)
    }

    /**
     * Allocates OCR numbers to members. A single OCR block may span several
     * members (a whole row), so its numbers are handed out left to right;
     * fraction members may consume two (numerator and denominator).
     */
    private fun assignNumbers(
        members: List<Detection>, ocr: List<OcrBlock>
    ): Map<Detection, List<String>> {
        val assigned = HashMap<Detection, MutableList<String>>()

        for (block in ocr) {
            val numbers = NUMBER.findAll(block.text.replace(',', '.')).map { it.value }.toList()
            if (numbers.isEmpty())
                continue

            val overlapped = members
                .filter { overlaps(it.boundingBox, block.boundingBox) }
                .sortedBy { it.boundingBox.centerX() }
            if (overlapped.isEmpty())
                continue

            if (overlapped.size == 1) {
                assigned.getOrPut(overlapped[0]) { mutableListOf() }.addAll(numbers)
                continue
            }

            val queue = ArrayDeque(numbers)
            for (member in overlapped) {
                val wants = if (member.element == MatrixElement.FRAC_MEMBER) 2 else 1
                val got = assigned.getOrPut(member) { mutableListOf() }
                repeat(minOf(wants, queue.size)) { got.add(queue.removeFirst()) }
            }
        }
        return assigned
    }

    /** A member's value; pending=true when nothing usable was read. */
    private fun valueOf(member: Detection, numbers: List<String>): Pair<String, Boolean> =
        when (member.element) {
            MatrixElement.FRAC_MEMBER ->
                if (numbers.size >= 2) "${numbers[0]}/${numbers[1]}" to false
                else "0" to true
            MatrixElement.INT_MEMBER, MatrixElement.FLOAT_MEMBER ->
                (numbers.firstOrNull() ?: "0") to numbers.isEmpty()
            else -> "0" to true
        }

    private fun mostlyInside(inner: Rect, outer: Rect): Boolean =
        overlapArea(inner, outer) >= inner.width() * inner.height() * 0.5f

    private fun overlaps(a: Rect, b: Rect): Boolean = overlapArea(a, b) > 0

    private fun overlapArea(a: Rect, b: Rect): Int {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        return max(0, right - left) * max(0, bottom - top)
    }
}
