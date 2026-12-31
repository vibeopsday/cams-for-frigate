package app.cams.client.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EventsStateTest {
    @Test
    fun `see all starts at the top with the newest alerts of all cameras`() {
        val state = EventsState()
        state.listState.requestScrollToItem(25, 40)
        state.cameras = setOf("garden")
        state.fromDay = LocalDate.of(2026, 12, 20)
        assertEquals(25, state.listState.firstVisibleItemIndex)

        state.showLatest()

        assertEquals(0, state.listState.firstVisibleItemIndex)
        assertEquals(0, state.listState.firstVisibleItemScrollOffset)
        assertTrue(state.cameras.isEmpty())
        assertNull(state.fromDay)
        assertTrue(state.catchUp)
    }
}
