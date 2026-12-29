package com.reelcap.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneMediaTest {
    @Test fun `an answer comes back`() = assertEquals(7, runBlocking { PhoneMedia.ask(5_000) { 7 } })

    @Test fun `no answer is not waited for`() {
        val started = System.nanoTime()
        assertNull(runBlocking { PhoneMedia.ask(50) { Thread.sleep(20_000); 7 } })
        assertTrue((System.nanoTime() - started) / 1_000_000 < 10_000)
    }

    @Test fun `what goes wrong is still told`() {
        assertThrows(IllegalStateException::class.java) { runBlocking { PhoneMedia.ask<Int>(5_000) { error("no") } } }
    }
}
