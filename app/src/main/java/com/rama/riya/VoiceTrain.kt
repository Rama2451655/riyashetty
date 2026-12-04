package com.rama.riya

import android.os.Handler
import android.os.Looper

/**
 * Shared state between RiyaService (which owns the microphone and does the voice matching)
 * and VoiceTrainActivity (the iOS-style "Set Up Voice Match" screen).
 */
object VoiceTrain {
    const val IDLE = "idle"
    const val WAIT = "wait"            // starting the ears
    const val LISTEN = "listen"        // waiting for the next phrase
    const val GOOD = "good"            // phrase accepted
    const val RETRY = "retry"          // phrase rejected, say it again
    const val DONE = "done"            // training finished
    const val TEST = "test"            // test mode, waiting for you to speak
    const val TEST_YES = "test_yes"    // test: this is your voice
    const val TEST_NO = "test_no"      // test: not your voice
    const val ERROR = "error"

    @Volatile var phase = IDLE
    @Volatile var step = 0             // phrases accepted so far
    @Volatile var total = 14            // phrases needed
    @Volatile var prompt = ""          // phrase to say now
    @Volatile var message = ""         // small line under the phrase
    @Volatile var tip = ""             // coaching line for the current phrase (soft voice, further away ...)
    @Volatile var heard = ""           // what the phone heard
    @Volatile var score = 0            // test result 0..100 (50 = the line between you and not you)
    @Volatile var pending: String? = null   // start (full) | quick | append | test, handed to the service after it restarts
    @Volatile var uiOpen = false       // the training screen is on screen: the service stays quiet and lets the screen talk
    @Volatile var listener: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    fun changed() { main.post { listener?.invoke() } }

    fun reset() {
        phase = IDLE; step = 0; total = 14; prompt = ""; message = ""; tip = ""; heard = ""; score = 0
    }
}
