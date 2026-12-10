package uk.schofield.carscreen

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Car Screen in its own window so it can sit beside Google Maps in split screen.
 * (The main Car Screen is the tablet's home screen, and Android won't split the home screen.)
 */
class SplitActivity : MainActivity() {

    override val isSplitHost = true
    private var waiting: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        waiting = intent?.getStringExtra(EXTRA_DESTINATION)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_DESTINATION)?.let { waiting = it }
    }

    override fun onResume() {
        super.onResume()
        val dest = waiting ?: return
        waiting = null
        // Give this window a moment to appear, then open Google Maps beside it.
        Handler(Looper.getMainLooper()).postDelayed({ launchMapsBeside(dest) }, 400)
    }

    companion object { const val EXTRA_DESTINATION = "destination" }
}
