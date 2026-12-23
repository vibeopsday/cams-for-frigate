package app.cams.client.domain

import kotlin.math.roundToInt

/** One block of the Live grid. Numbers are positions in the camera list. */
sealed interface LiveBlock {
    /** A tall (portrait) camera on the right; [stack] are landscape cameras one above the other on the left. */
    data class WithTall(val stack: List<Int>, val tall: Int) : LiveBlock

    /** One or two cameras side by side; [rightOnly]: a single camera shown in the right column. */
    data class Row(val cameras: List<Int>, val rightOnly: Boolean = false) : LiveBlock
}

/**
 * Arranges the cameras of the Live screen from the shape (width / height) of each video, so a portrait camera is shown
 * in its own proportions instead of being cut to 16:9. Pure logic, no Android.
 */
object LiveLayout {
    /** Shape of a normal tile. */
    const val LANDSCAPE = 16f / 9f

    /** Gap between tiles compared with the width of a tile (12 dp on a 173 dp tile). */
    private const val GAP_RATIO = 0.07f
    private const val MAX_STACK = 4

    /** Width / height of a picture, or null when it has no size. */
    fun shapeOf(width: Int, height: Int): Float? = if (width > 0 && height > 0) width.toFloat() / height else null

    /** The shape of a camera: from its snapshot, else from its video, else landscape. */
    fun cameraShape(snapshot: Float?, video: Float?): Float = snapshot ?: video ?: LANDSCAPE

    /**
     * Each portrait camera takes the right side next to a stack of landscape cameras about as tall as it is. A portrait
     * camera with too few landscape cameras left to fill that stack gets a row of its own. The rest go two per row.
     */
    fun blocks(aspects: List<Float>): List<LiveBlock> {
        val tall = aspects.indices.filter { aspects[it] < 1f }.toMutableList()
        val wide = aspects.indices.filter { aspects[it] >= 1f }.toMutableList()
        val blocks = mutableListOf<LiveBlock>()
        while (tall.isNotEmpty()) {
            val t = tall.removeAt(0)
            val n = stackSize(aspects[t])
            if (wide.size < n) {
                blocks += LiveBlock.Row(listOf(t))
            } else {
                val stack = wide.take(n)
                repeat(n) { wide.removeAt(0) }
                blocks += LiveBlock.WithTall(stack, t)
            }
        }
        wide.chunked(2).forEach { blocks += LiveBlock.Row(it) }
        return blocks
    }

    /**
     * Like [blocks] but respects an explicit column assignment, so Live shows each camera in the column the user chose.
     * Portrait cameras in the right column still get a [LiveBlock.WithTall] paired with available left cameras;
     * landscape cameras in the right column are paired one-to-one with left cameras, and stay on the right when no
     * left camera is left; leftover left cameras stay on the left, one per row.
     */
    fun blocksFromOverride(left: List<Int>, right: List<Int>, aspects: List<Float>): List<LiveBlock> {
        val blocks = mutableListOf<LiveBlock>()
        val leftMut = left.toMutableList()
        for (r in right) {
            val aspect = aspects.getOrElse(r) { LANDSCAPE }
            if (aspect < 1f) {
                val n = stackSize(aspect)
                val stack = leftMut.take(minOf(n, leftMut.size))
                repeat(stack.size) { leftMut.removeAt(0) }
                blocks += if (stack.isEmpty()) LiveBlock.Row(listOf(r), rightOnly = true) else LiveBlock.WithTall(stack, r)
            } else {
                val l = leftMut.removeFirstOrNull()
                blocks += if (l == null) LiveBlock.Row(listOf(r), rightOnly = true) else LiveBlock.Row(listOf(l, r))
            }
        }
        leftMut.forEach { blocks += LiveBlock.Row(listOf(it)) }
        return blocks
    }

    /** Cameras in the order one reads the grid: each block top to bottom, a stack before its tall camera, a row left to right. */
    fun readingOrder(blocks: List<LiveBlock>): List<Int> = blocks.flatMap { block ->
        when (block) {
            is LiveBlock.WithTall -> block.stack + block.tall
            is LiveBlock.Row -> block.cameras
        }
    }

    /** How many landscape tiles (with the gaps between them) are as tall as one tile of a camera with this shape. */
    fun stackSize(tallAspect: Float): Int {
        val tallHeight = 1f / tallAspect
        val tileHeight = 1f / LANDSCAPE
        return ((tallHeight + GAP_RATIO) / (tileHeight + GAP_RATIO)).roundToInt().coerceIn(2, MAX_STACK)
    }
}
