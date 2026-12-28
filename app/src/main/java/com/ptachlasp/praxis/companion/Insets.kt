package com.ptachlasp.praxis.companion

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Android 15 draws apps edge to edge: content must keep clear of the status bar, the navigation bar
 * and the keyboard itself (0.1.1).
 */
object Insets {
    fun pad(view: View, top: Boolean = true, keyboard: Boolean = false) {
        val l = view.paddingLeft
        val t = view.paddingTop
        val r = view.paddingRight
        val b = view.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = if (keyboard) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
            v.setPadding(l + bars.left, t + if (top) bars.top else 0, r + bars.right, b + maxOf(bars.bottom, ime))
            // With the keyboard taken care of here, the views inside (a WebView) mustn't make room again.
            if (keyboard) WindowInsetsCompat.CONSUMED else insets
        }
        ViewCompat.requestApplyInsets(view)
    }
}
