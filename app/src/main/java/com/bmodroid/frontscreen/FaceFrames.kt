package com.bmodroid.frontscreen

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color

/**
 * The decoded agent-face images, loaded once from assets.
 *
 * Shared by the cover-screen overlay and the main-screen wallpaper so both animate from
 * the same art and never decode on the fly.
 */
class FaceFrames private constructor(
    val rest: Bitmap?,
    private val animations: Map<String, List<Bitmap>>,
) {
    /** The face art's own background colour, taken from a corner pixel of the rest frame. */
    val backgroundColor: Int = rest?.getPixel(0, 0) ?: Color.BLACK

    /** The single idle frame, shown static (e.g. on the lock screen). Falls back to rest. */
    val idle: Bitmap? = animations["idle"]?.firstOrNull() ?: rest

    fun framesFor(state: String): List<Bitmap> = animations[state].orEmpty()

    companion object {
        fun load(assets: AssetManager): FaceFrames {
            val rest = decode(assets, FacePlaylist.REST_ASSET)
            val animations = FacePlaylist.ANIMATION_STATES.associateWith { state ->
                val dir = "faces/$state"
                (runCatching { assets.list(dir) }.getOrNull() ?: emptyArray())
                    .sorted()
                    .mapNotNull { decode(assets, "$dir/$it") }
            }
            return FaceFrames(rest, animations)
        }

        private fun decode(assets: AssetManager, path: String): Bitmap? =
            runCatching { assets.open(path).use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }
}
