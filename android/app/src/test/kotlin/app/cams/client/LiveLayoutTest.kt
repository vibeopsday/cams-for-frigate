package app.cams.client

import app.cams.client.domain.LiveBlock
import app.cams.client.domain.LiveLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveLayoutTest {
    private val wide = 16f / 9f
    private val tall = 9f / 16f

    @Test
    fun `all landscape cameras go two per row`() {
        val blocks = LiveLayout.blocks(List(5) { wide })
        assertEquals(
            listOf(LiveBlock.Row(listOf(0, 1)), LiveBlock.Row(listOf(2, 3)), LiveBlock.Row(listOf(4))),
            blocks,
        )
    }

    @Test
    fun `a 9 to 16 camera stands beside a stack of three landscape cameras`() {
        assertEquals(3, LiveLayout.stackSize(tall))
        val blocks = LiveLayout.blocks(List(5) { wide } + tall)
        assertEquals(
            listOf(LiveBlock.WithTall(listOf(0, 1, 2), 5), LiveBlock.Row(listOf(3, 4))),
            blocks,
        )
    }

    @Test
    fun `the portrait camera may be anywhere in the list`() {
        val blocks = LiveLayout.blocks(listOf(wide, tall, wide, wide, wide))
        assertEquals(
            listOf(LiveBlock.WithTall(listOf(0, 2, 3), 1), LiveBlock.Row(listOf(4))),
            blocks,
        )
    }

    @Test
    fun `a portrait camera without enough landscape cameras gets its own row`() {
        val blocks = LiveLayout.blocks(listOf(wide, wide, tall))
        assertEquals(listOf(LiveBlock.Row(listOf(2)), LiveBlock.Row(listOf(0, 1))), blocks)
    }

    @Test
    fun `a less tall camera needs a shorter stack`() {
        assertEquals(2, LiveLayout.stackSize(3f / 4f))
    }

    @Test
    fun `no cameras give no blocks`() {
        assertEquals(emptyList<LiveBlock>(), LiveLayout.blocks(emptyList()))
    }

    @Test
    fun `the shape of a picture is its width over its height`() {
        assertEquals(tall, LiveLayout.shapeOf(135, 240)!!, 0.001f)
        assertEquals(wide, LiveLayout.shapeOf(1920, 1080)!!, 0.001f)
        assertNull(LiveLayout.shapeOf(0, 240))
        assertNull(LiveLayout.shapeOf(135, 0))
    }

    @Test
    fun `the snapshot shape wins over the video shape, and an unknown camera is landscape`() {
        assertEquals(tall, LiveLayout.cameraShape(snapshot = tall, video = wide), 0f)
        assertEquals(tall, LiveLayout.cameraShape(snapshot = null, video = tall), 0f)
        assertEquals(wide, LiveLayout.cameraShape(snapshot = null, video = null), 0f)
    }

    @Test
    fun `the reading order goes through a stack before its tall camera, then the rows`() {
        val blocks = LiveLayout.blocks(List(5) { wide } + tall)
        assertEquals(listOf(0, 1, 2, 5, 3, 4), LiveLayout.readingOrder(blocks))
    }

    // The Live grid shows each camera in the column the user put it in (Settings or "Arrange your cameras").
    @Test
    fun `a right column camera without a left partner stays on the right`() {
        val blocks = LiveLayout.blocksFromOverride(left = listOf(0, 1), right = listOf(2, 3, 4), aspects = List(5) { wide })
        assertEquals(LiveBlock.Row(listOf(4), rightOnly = true), blocks.last())
    }

    @Test
    fun `left column cameras left over stay on the left, one per row`() {
        val blocks = LiveLayout.blocksFromOverride(left = listOf(0, 1, 2), right = listOf(3), aspects = List(4) { wide })
        assertEquals(listOf(LiveBlock.Row(listOf(0, 3)), LiveBlock.Row(listOf(1)), LiveBlock.Row(listOf(2))), blocks)
    }
}
