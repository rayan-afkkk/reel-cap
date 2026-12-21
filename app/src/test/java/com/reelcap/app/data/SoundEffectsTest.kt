package com.reelcap.app.data

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundEffectsTest {
    @Test fun everyEffectHasItsFile() {
        SoundEffects.all.forEach { e ->
            val f = File("src/main/assets/" + SoundEffects.asset(e.id))
            assertTrue("missing ${f.path}", f.length() > 500)
        }
    }
}
