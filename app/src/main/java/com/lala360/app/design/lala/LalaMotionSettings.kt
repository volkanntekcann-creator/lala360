package com.lala360.app.design.lala

/**
 * Presentation controls for Lala motion.
 *
 * [paused] and [reduceMotion] both render the stable, motion-free mark. The caller owns
 * persistence and should map the Android accessibility reduced-motion preference here.
 */
data class LalaMotionSettings(
    val enabled: Boolean = true,
    val paused: Boolean = false,
    val reduceMotion: Boolean = false
) {
    val shouldAnimate: Boolean
        get() = enabled && !paused && !reduceMotion
}
