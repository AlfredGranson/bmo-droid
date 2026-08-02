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

    /** Set the given component as the system (home-screen) wallpaper. */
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

    /** `WallpaperManager.FLAG_SYSTEM` — the home-screen wallpaper. */
    private const val FLAG_SYSTEM = 1
    private const val USER_SYSTEM = 0

    /** `IWallpaperManager$Stub` transaction codes, read off this device's framework. */
    private const val TRANSACTION_SET_CHECKED = 2
    private const val TRANSACTION_CLEAR = 13
}
