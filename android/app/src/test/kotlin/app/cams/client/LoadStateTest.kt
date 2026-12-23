package app.cams.client

import app.cams.client.ui.Loaded
import app.cams.client.ui.afterRefresh
import org.junit.Assert.assertEquals
import org.junit.Test

/** A refresh on return to the foreground must update the screen, but never replace good data with an error. */
class LoadStateTest {
    @Test fun freshDataReplacesOldData() {
        assertEquals(Loaded.Ok(listOf("b")), afterRefresh(Loaded.Ok(listOf("a")), Loaded.Ok(listOf("b"))))
    }

    @Test fun failedRefreshKeepsOldData() {
        assertEquals(Loaded.Ok(listOf("a")), afterRefresh(Loaded.Ok(listOf("a")), Loaded.Error("timeout")))
    }

    @Test fun refreshAfterErrorShowsResult() {
        assertEquals(Loaded.Ok(1), afterRefresh(Loaded.Error("x"), Loaded.Ok(1)))
        assertEquals(Loaded.Error("y"), afterRefresh(Loaded.Error("x"), Loaded.Error("y")))
    }
}
