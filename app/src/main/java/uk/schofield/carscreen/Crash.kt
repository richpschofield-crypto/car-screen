package uk.schofield.carscreen

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Notes down any crash so it can be shared from Settings, and so the next start can play safe
 * (the map is switched off for a few minutes after a crash, which stops a crash-restart loop).
 */
object Crash {
    private var installed = false
    private lateinit var file: File

    fun install(context: Context) {
        file = File(context.filesDir, "last_problem.txt")
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.UK).format(Date())
                file.writeText("Car Screen problem at $stamp (thread ${thread.name})\n\n$sw")
            } catch (_: Exception) {}
            previous?.uncaughtException(thread, e)
        }
    }

    /** A crash in the last 5 minutes: keep the map off until asked. */
    fun recent(): Boolean = ::file.isInitialized && file.exists() &&
        System.currentTimeMillis() - file.lastModified() < 5 * 60_000L && !mapRetried

    /** Set when "Try map again" is tapped. */
    var mapRetried by mutableStateOf(false)

    /** A crash in the last 10 minutes that hasn't been dealt with yet: open the safe start screen. */
    fun needsSafeStart(): Boolean = ::file.isInitialized && file.exists() && !safeStartDone &&
        System.currentTimeMillis() - file.lastModified() < 10 * 60_000L

    var safeStartDone = false

    fun report(): String? = if (::file.isInitialized && file.exists()) file.readText() else null

    fun clear() { if (::file.isInitialized) file.delete() }
}
