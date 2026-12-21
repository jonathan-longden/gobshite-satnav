package com.gobshite.satnav

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Logs (tag MM-STALL) whenever the screen thread is frozen for over a second, with what
 * it was stuck doing. Costs almost nothing; used to track down lag.
 */
object StallWatchdog {
    @Volatile private var lastPong = SystemClock.uptimeMillis()
    private val main = Handler(Looper.getMainLooper())

    fun start() {
        Thread({
            var reported = false
            while (true) {
                main.post { lastPong = SystemClock.uptimeMillis() }
                Thread.sleep(250)
                val blocked = SystemClock.uptimeMillis() - lastPong
                if (blocked > 1000 && !reported) {
                    reported = true
                    val stack = Looper.getMainLooper().thread.stackTrace.take(25).joinToString("\n  at ")
                    Log.w("MM-STALL", "Screen frozen ${blocked}ms:\n  at $stack")
                } else if (blocked < 500) reported = false
            }
        }, "mm-watchdog").apply { isDaemon = true; priority = Thread.MAX_PRIORITY }.start()
    }
}
