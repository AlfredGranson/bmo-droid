package com.bmodroid.wallpaper

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import com.bmodroid.frontscreen.FaceFrames

/**
 * The still idle-BMO image used as the inner (main) lock-screen wallpaper.
 *
 * The main screen uses a live wallpaper on the home page; its lock screen wants a still idle
 * face instead (the live wallpaper does not draw on the lock screen). This needs only the
 * normal SET_WALLPAPER permission.
 *
 * The cover (front) display is not handled here. Its lock screen honours a wallpaper set
 * through Motorola's own cover settings; its home/launcher background is painted by Motorola's
 * `SecondaryDisplayLauncher` itself (a squashed mirror of the main wallpaper) and is not
 * reachable through the standard wallpaper API.
 */
object LockWallpaper {

    private const val TAG = "BmoLock"

    fun apply(context: Context, frames: FaceFrames) {
        runCatching {
            val wm = WallpaperManager.getInstance(context)
            val metrics = context.resources.displayMetrics
            val w = metrics.widthPixels.coerceAtLeast(1)
            val h = metrics.heightPixels.coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            BmoScene.draw(Canvas(bitmap), frames, frames.idle)
            wm.setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
            bitmap.recycle()
        }.onFailure { Log.e(TAG, "failed to set lock wallpaper", it) }
    }

    fun clear(context: Context) {
        runCatching { WallpaperManager.getInstance(context).clear(WallpaperManager.FLAG_LOCK) }
    }
}
