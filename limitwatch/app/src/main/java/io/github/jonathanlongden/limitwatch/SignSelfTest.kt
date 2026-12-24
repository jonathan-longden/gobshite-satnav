package io.github.jonathanlongden.limitwatch

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log

/** Reads the test pictures in assets/selftest and logs what it finds, for the build's emulator check. */
object SignSelfTest {
    fun run(context: Context) {
        Thread {
            val reader = SignReader(context.applicationContext) {}
            val names = context.assets.list("selftest").orEmpty().sorted()
            for (n in names) {
                val bmp = context.assets.open("selftest/$n").use { BitmapFactory.decodeStream(it) }
                val found = runCatching { reader.read(bmp) }.getOrElse { Log.w(SignReader.TAG, "self-test failed on $n", it); emptyList() }
                Log.i("LW_SIGN_TEST", "$n -> ${found.joinToString { "${it.first} (ring ${"%.2f".format(it.second)})" }.ifEmpty { "none" }}")
            }
            reader.stop()
            Log.i("LW_SIGN_TEST", "done")
        }.start()
    }
}
