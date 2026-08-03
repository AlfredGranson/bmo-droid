package com.bmodroid.frontscreen

/**
 * Decides which screen BMO's face is on, so he only appears on one at a time.
 *
 * The main-screen wallpaper marks a timestamp whenever it is actively showing the face on
 * the inner home screen (visible, unlocked, on the home page). The front-screen overlay
 * reads it: while that mark is fresh, BMO is being looked at on the main, so the front
 * stays a blank teal face-background; once it goes stale (an app opened, a secondary page,
 * the screen locked) BMO animates on the front instead.
 *
 * Both live in the same process, so a shared in-memory flag is enough.
 */
object FaceArbiter {

    /** How recently the main must have shown the face for it to count as "on the main". */
    private const val FRESH_MILLIS = 1_200L

    @Volatile
    private var lastInnerHomeFaceMillis = 0L

    /** Called by the inner-display wallpaper while it is showing the animated face on home. */
    fun markFaceOnMain(nowMillis: Long) {
        lastInnerHomeFaceMillis = nowMillis
    }

    /** True while BMO is being shown on the main home screen. */
    fun isFaceOnMain(nowMillis: Long): Boolean =
        nowMillis - lastInnerHomeFaceMillis < FRESH_MILLIS
}
