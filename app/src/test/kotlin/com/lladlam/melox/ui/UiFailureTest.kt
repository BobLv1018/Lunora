package com.lladlam.melox.ui

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class UiFailureTest {
    @Test fun leavingCompositionDoesNotOverwriteTheNextPage() {
        val cancelled = CancellationException("The coroutine scope left the composition")
        var message = "ok"
        Result.failure<Unit>(cancelled).onUiFailure { message = "failed" }
        Result.failure<Unit>(IOException(cancelled)).onUiFailure { message = "wrapped" }
        assertEquals("ok", message)
    }

    @Test fun timeoutsAndNetworkErrorsRemainVisible() = runBlocking {
        var reports = 0
        runCatching { withTimeout(10) { delay(1_000) } }.onUiFailure { reports++ }
        Result.failure<Unit>(IOException("offline")).onUiFailure { reports++ }
        assertEquals(2, reports)
    }
}
