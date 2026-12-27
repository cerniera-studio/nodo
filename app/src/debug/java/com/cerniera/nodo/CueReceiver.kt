package com.cerniera.nodo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * For the emulator's walk: a moment as it would come. Only the adb shell can send it (the manifest
 * beside this one asks for DUMP), and Google Play's version is built without it.
 * `am broadcast -a com.cerniera.nodo.CUE -p com.cerniera.nodo --es place home`, or `--es app <package>`.
 */
class CueReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        Thread {
            try {
                // Proroga: a home by name, as if set there; "none" forgets it
                i.getStringExtra("home")?.let { h -> Cues.homeNetwork(c); c.getSharedPreferences("place", Context.MODE_PRIVATE).edit().apply { if (h == "none") remove("home_wifi") else putString("home_wifi", h) }.commit() }
                i.getStringExtra("app")?.let { Cues.fire(c, "app:$it") }
                if (i.getStringExtra("place") == Knot.HOME) Cues.fire(c, Knot.HOME)
                Store.outside()
            } finally { pending.finish() }
        }.start()
    }
}
