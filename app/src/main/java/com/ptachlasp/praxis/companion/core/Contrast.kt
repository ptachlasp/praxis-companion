package com.ptachlasp.praxis.companion.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Readable text in a project's colour (0.2.0), as in Praxis (the plugin's ui/contrast.ts): the colour
 * is moved towards the text colour only as far as it must go. Colours are ARGB ints. Pure.
 */
object Contrast {
    /** The usual accessibility minimum for small text. */
    const val READABLE = 4.5

    private fun parts(c: Int) = intArrayOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)

    /** `share` of `a` (0 to 1) mixed into `b`, both opaque. */
    fun mix(a: Int, b: Int, share: Double): Int {
        val x = parts(a)
        val y = parts(b)
        val m = IntArray(3) { (x[it] * share + y[it] * (1 - share)).roundToInt() }
        return (0xFF shl 24) or (m[0] shl 16) or (m[1] shl 8) or m[2]
    }

    private fun luminance(c: Int): Double {
        val (r, g, b) = parts(c).map { v ->
            val s = v / 255.0
            if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    fun ratio(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /** The colour itself if it can be read on `background`, else the nearest step towards `text` that can. */
    fun ink(colour: Int, background: Int, text: Int): Int {
        for (step in 0..20) {
            val c = mix(text, colour, step / 20.0)
            if (ratio(c, background) >= READABLE) return c
        }
        return text
    }
}
