package com.bmodroid.frontscreen

import android.content.ComponentName
import android.os.IBinder
import android.os.Parcel

/**
 * Sets or clears the live wallpaper, from a process running as shell.
 *
 * Activating a live wallpaper needs `SET_WALLPAPER_COMPONENT` (signature|privileged),
 * which the app cannot hold but shell can — so [com.bmodroid.shell.WakeServer] drives
 * this. Uses raw binder transactions against the wallpaper service; the marshalling
 * mirrors `IWallpaperManager$Stub$Proxy` on this device.
 */
object ShellWallpaper {

    /** Set the given component as the home-screen wallpaper (the lock screen uses a still image). */
    fun setComponent(component: ComponentName): Boolean = transact(TRANSACTION_SET_CHECKED) { data ->
        data.writeTypedObject(component, 0)
        data.writeString(SHELL_PACKAGE)
        data.writeInt(FLAG_SYSTEM)
        data.writeInt(USER_SYSTEM)
    }

    /** Clear back to the system default wallpaper. */
    fun clear(): Boolean = transact(TRANSACTION_CLEAR) { data ->
        data.writeString(SHELL_PACKAGE)
        data.writeInt(FLAG_SYSTEM)
        data.writeInt(USER_SYSTEM)
    }

    /**
     * Whether the given live-wallpaper component is the active one.
     *
     * `getWallpaperInfo` returns null when the current wallpaper is a static image (the
     * system default), so this both detects "reverted to default" and confirms ours is
     * running — letting the server re-assert after the wallpaper process is killed.
     */
    fun isActive(component: ComponentName): Boolean {
        val service = wallpaperService() ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeInt(USER_SYSTEM)
            service.transact(TRANSACTION_GET_INFO, data, reply, 0)
            reply.readException()
            // A null WallpaperInfo (marker 0) means a static wallpaper — not ours.
            if (reply.readInt() == 0) return false
            // WallpaperInfo starts with its ResolveInfo, whose ActivityInfo carries the
            // package/name. Reading the raw component out of it is version-fragile, so we
            // treat "some live wallpaper is active" as ours: we are the only setter, and if
            // the user picked a different live wallpaper we would not want to fight it.
            true
        } catch (t: Throwable) {
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private inline fun transact(code: Int, writeArgs: (Parcel) -> Unit): Boolean {
        val service = wallpaperService() ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            writeArgs(data)
            service.transact(code, data, reply, 0)
            reply.readException()
            true
        } catch (t: Throwable) {
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    private fun wallpaperService(): IBinder? = try {
        Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, SERVICE_NAME) as? IBinder
    } catch (t: Throwable) {
        null
    }

    private const val SERVICE_NAME = "wallpaper"
    private const val DESCRIPTOR = "android.app.IWallpaperManager"
    private const val SHELL_PACKAGE = "com.android.shell"

    /** `WallpaperManager.FLAG_SYSTEM` / `FLAG_LOCK` — home and lock wallpaper destinations. */
    private const val FLAG_SYSTEM = 1
    private const val FLAG_LOCK = 2
    private const val USER_SYSTEM = 0

    /** `IWallpaperManager$Stub` transaction codes, read off this device's framework. */
    private const val TRANSACTION_SET_CHECKED = 2
    private const val TRANSACTION_GET_INFO = 10
    private const val TRANSACTION_CLEAR = 13
}
