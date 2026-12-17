package com.reelcap.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class UserErrorsTest {
    private val fallback = "Something went wrong."

    @Test fun fullPhoneIsFoundAnywhereInTheCauseChain() {
        assertTrue(UserErrors.isNoSpace(IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(UserErrors.isNoSpace(RuntimeException("wrapped", IOException("No space left on device"))))
        assertFalse(UserErrors.isNoSpace(IOException("Connection reset")))
    }

    @Test fun authoredMessagesAreShownAsIs() {
        val e = UserFacingException("That video is too short.")
        assertEquals("That video is too short.", UserErrors.message(e, fallback))
    }

    @Test fun rawSystemTextIsNeverShown() {
        assertEquals(fallback, UserErrors.message(IllegalStateException("codec 0x80001001 failed"), fallback))
        assertTrue(UserErrors.message(IOException("ENOSPC"), fallback).contains("storage"))
        assertTrue(UserErrors.message(RuntimeException(SecurityException("Permission Denial")), fallback).contains("Pick it again"))
        assertTrue(UserErrors.message(FileNotFoundException("/storage/x.mp4"), fallback).contains("moved or deleted"))
    }

    @Test fun aSelfCausedExceptionDoesNotLoop() {
        val e = object : Exception("loop") { override val cause: Throwable get() = this }
        assertEquals(fallback, UserErrors.message(e, fallback))
    }
}
