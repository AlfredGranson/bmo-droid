package com.bmodroid.frontscreen

/**
 * Location of the app→server wake-request file.
 *
 * The app UI and the accessibility service persist settings through [SettingsStore]
 * (same process, SharedPreferences). The shell-side server runs under a different uid and
 * cannot read those preferences, so the accessibility service publishes a boot-scoped
 * [WakeSignal] to this file for it to poll. The path is in the app's external files
 * directory: the app can write there and the shell uid can read it, whereas a socket or
 * binder channel would need SELinux rules `untrusted_app` does not get.
 */
object FrontScreenState {

    const val WAKE_FILE_NAME = "wake_request.state"

    /** Main-screen (wallpaper) on/off, written by the app and read by the server. */
    const val MAIN_FILE_NAME = "main_screen.state"

    /** Kept here so both sides derive the path from one place. */
    fun filePathFor(packageName: String, fileName: String): String =
        "/storage/emulated/0/Android/data/$packageName/files/$fileName"
}
