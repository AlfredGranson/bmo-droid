package com.bmodroid.frontscreen

/**
 * Flags shared between the app process and the shell-side wake server.
 *
 * The two run under different uids, so they coordinate through files in the app's
 * external files directory: the app can write there and the shell uid can read it. A
 * socket or binder channel would need SELinux rules `untrusted_app` does not get; a
 * file needs nothing.
 *
 * Two separate files, because they mean different things:
 *  - [INTENT_FILE_NAME] is what the user asked for, written by the settings switch.
 *  - [WAKE_FILE_NAME] is whether the cover panel should be powered *right now*, written
 *    by the accessibility service once it has folded in the inner-display state.
 *
 * Keeping them apart is what stops the server from holding the cover display awake
 * while the phone is closed — where the system owns that panel and needs to be able to
 * let it sleep.
 */
object FrontScreenState {

    const val INTENT_FILE_NAME = "front_screen.state"
    const val WAKE_FILE_NAME = "wake_request.state"

    private const val ON = "on"
    private const val OFF = "off"

    fun serialize(enabled: Boolean): String = if (enabled) ON else OFF

    /** Anything unrecognised, empty or absent means off — never leave the panel lit by accident. */
    fun parse(raw: String?): Boolean = raw?.trim()?.equals(ON, ignoreCase = true) == true

    /** Where the server looks. Kept here so both sides derive it from one place. */
    fun filePathFor(packageName: String, fileName: String): String =
        "/storage/emulated/0/Android/data/$packageName/files/$fileName"
}
