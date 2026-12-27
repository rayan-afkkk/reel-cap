package com.reelcap.app.notify

/** What the person is looking at, so a notification doesn't tell them what is already on the screen. */
object OnScreen {
    /** The project whose "Making your reel" screen is open. */
    @Volatile var making: String? = null
}
