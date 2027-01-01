package app.cams.client.domain

/**
 * A picture zoomed by [scale] inside its frame, its top left corner at [x], [y] of the frame.
 */
data class Zoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    /**
     * After a gesture: bigger by [by] around the point between the fingers ([atX], [atY]; the middle of the picture when
     * they are beside it) and moved by [panX], [panY]. The picture always covers its frame.
     */
    fun change(by: Float, atX: Float, atY: Float, panX: Float, panY: Float, width: Float, height: Float): Zoom {
        val next = (scale * by).coerceIn(1f, MAX)
        val grown = next / scale
        val aroundY = if (atY in 0f..height) atY else height / 2
        return Zoom(
            next,
            (atX - (atX - x) * grown + panX).coerceIn(width - width * next, 0f),
            (aroundY - (aroundY - y) * grown + panY).coerceIn(height - height * next, 0f),
        )
    }

    companion object {
        const val MAX = 6f
    }
}
