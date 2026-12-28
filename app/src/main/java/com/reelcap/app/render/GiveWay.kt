package com.reelcap.app.render

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Lets work in the background give way to what the person waits for: it is stopped for that, and starts over after it. */
class GiveWay {
    private val busy = MutableStateFlow(0)
    val isFree: Boolean get() = busy.value == 0

    /** Runs [work] with everything in [run] out of the way. */
    suspend fun <T> first(work: suspend () -> T): T {
        busy.update { it + 1 }
        try {
            return work()
        } finally {
            busy.update { it - 1 }
        }
    }

    /** Runs [work] while nothing goes [first], from the start again each time something did. */
    suspend fun run(work: suspend () -> Unit) {
        while (true) {
            busy.first { it == 0 }
            val finished = coroutineScope {
                val job = async { work(); true }
                val watch = launch { busy.first { it > 0 }; job.cancel() }
                try {
                    job.await()
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive() // cancelled from outside, not by [watch]
                    false
                } finally {
                    watch.cancel()
                }
            }
            if (finished) return
        }
    }
}
