package com.reelcap.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.thread

/**
 * Reading videos is done by a service of the phone that all apps share. When that is stuck, a question to it is never
 * answered, and can't be taken back either: the import then stood at 0% for good. So it is asked from a thread of its own.
 */
object PhoneMedia {
    const val STUCK = "Your phone's video reader has stopped answering. Restart your phone, then try again."

    /** The answer to [question], or null when there was none within [ms]. What it throws is thrown here. */
    suspend fun <T : Any> ask(ms: Long, question: () -> T): T? {
        val answer = CompletableDeferred<Result<T>>()
        thread(isDaemon = true, name = "edio-media") { answer.complete(runCatching(question)) }
        return withTimeoutOrNull(ms) { answer.await() }?.getOrThrow()
    }
}
