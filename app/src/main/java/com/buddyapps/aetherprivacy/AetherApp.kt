package com.buddyapps.aetherprivacy

import android.app.Application
import android.os.Build
import java.io.File

/**
 * Last line of defence: if the app dies on a device we could not test on, the trace is written
 * to the app's files directory so it can be pulled or shared instead of guessed at.
 */
class AetherApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val file = File(getExternalFilesDir(null) ?: filesDir, "last-crash.txt")
                file.writeText(
                    buildString {
                        appendLine("ÆTHER PRIVACY crash")
                        appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
                        appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                        appendLine("thread: ${thread.name}")
                        appendLine()
                        appendLine(error.stackTraceToString())
                    }
                )
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
