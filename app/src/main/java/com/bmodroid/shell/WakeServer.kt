package com.bmodroid.shell

import android.os.SystemClock
import android.content.ComponentName
import com.bmodroid.frontscreen.BootId
import com.bmodroid.frontscreen.FrontScreenState
import com.bmodroid.frontscreen.LoopAction
import com.bmodroid.frontscreen.PowerOutcome
import com.bmodroid.frontscreen.ShellCoverDisplayPower
import com.bmodroid.frontscreen.ShellWallpaper
import com.bmodroid.frontscreen.WakeLoop
import com.bmodroid.frontscreen.WakeSignal
import java.io.File

/**
 * Drives the cover display's power. Runs as shell, not as the app.
 *
 * Started by hand, because only adb can create a process with shell identity:
 *
 * ```
 * adb shell CLASSPATH=$(pm path com.bmodroid | cut -d: -f2) \
 *   app_process / com.bmodroid.shell.WakeServer
 * ```
 *
 * It owns no policy of its own — it polls the request file the accessibility service
 * writes and defers to [WakeLoop], so the timing rules stay unit tested rather than
 * living in a loop that can only be observed on a phone.
 */
object WakeServer {

    private const val DEFAULT_PACKAGE = "com.bmodroid"
    private const val WALLPAPER_SERVICE_CLASS = "com.bmodroid.wallpaper.BmoWallpaperService"

    /** Re-wake well inside the shortest plausible display timeout. */
    private const val DEFAULT_REFRESH_MILLIS = 20_000L

    /**
     * Kept short so a switch-off darkens the panel promptly — the overlay stays up
     * covering the launcher for [FrontScreenAccessibilityService.SLEEP_HIDE_DELAY_MS],
     * which must stay comfortably above this.
     */
    private const val POLL_MILLIS = 500L

    @JvmStatic
    fun main(args: Array<String>) {
        val packageName = args.getOrNull(0) ?: DEFAULT_PACKAGE
        val refreshMillis = args.getOrNull(1)?.toLongOrNull() ?: DEFAULT_REFRESH_MILLIS

        // The wake request, not the raw switch: the accessibility service has already
        // folded in whether the phone is actually open.
        val requestFile = File(
            FrontScreenState.filePathFor(packageName, FrontScreenState.WAKE_FILE_NAME),
        )
        val mainScreenFile = File(
            FrontScreenState.filePathFor(packageName, FrontScreenState.MAIN_FILE_NAME),
        )
        val wallpaperComponent = ComponentName(packageName, WALLPAPER_SERVICE_CLASS)

        log("started; watching ${requestFile.path} (refresh ${refreshMillis}ms)")

        grantCoverDisplayAccess(packageName)

        val loop = WakeLoop(refreshMillis)
        var lastMainEnabled: Boolean? = null

        while (true) {
            try {
                // Boot-scoped: a request left over from a previous boot reads as off, so
                // the panel stays dark after a reboot until the app re-arms this boot.
                val request = WakeSignal.parse(readOrNull(requestFile), BootId.current())
                val now = SystemClock.uptimeMillis()
                val step = loop.step(request, now)

                if (step.requestChanged) log("request = ${request.serialize()}")

                when (step.action) {
                    LoopAction.WAKE -> report("wake", ShellCoverDisplayPower.wake(now)) {
                        loop.recordWakeSucceeded(now)
                    }

                    LoopAction.SLEEP -> report("sleep", ShellCoverDisplayPower.sleep(now)) {}

                    LoopAction.IDLE -> Unit
                }

                lastMainEnabled = applyMainScreen(mainScreenFile, wallpaperComponent, lastMainEnabled)
            } catch (t: Throwable) {
                // A transient failure must not kill a server the user restarts by hand.
                log("loop error: ${t.message}")
            }

            Thread.sleep(POLL_MILLIS)
        }
    }

    /**
     * Switches the live wallpaper to match the main-screen setting when it changes.
     *
     * Does nothing until the app has published the file: we must not clear the user's
     * wallpaper just because the accessibility service has not written it yet.
     */
    private fun applyMainScreen(
        file: File,
        component: ComponentName,
        lastEnabled: Boolean?,
    ): Boolean? {
        val raw = readOrNull(file) ?: return lastEnabled
        val enabled = raw.trim() == "on"
        if (enabled == lastEnabled) return lastEnabled

        val ok = if (enabled) ShellWallpaper.setComponent(component) else ShellWallpaper.clear()
        log("main screen wallpaper ${if (enabled) "set" else "cleared"}: $ok")
        return enabled
    }

    private inline fun report(what: String, outcome: PowerOutcome, onSuccess: () -> Unit) {
        when (outcome) {
            // Only a success is recorded, so a failure retries on the next poll.
            PowerOutcome.Success -> onSuccess()
            PowerOutcome.ServiceUnavailable ->
                log("$what: power service unavailable - is this running as shell?")
            is PowerOutcome.Failed -> log("$what failed: ${outcome.reason}")
        }
    }

    /**
     * Lets the app reach the cover display. Until then `DisplayManager` hides display 1
     * from the app, so the accessibility service cannot place its window there. The app
     * cannot grant this itself — it needs shell — so the server does it.
     *
     * Scoped to this one package: `set-pkg-allowed-oncli <pkg> true` puts it on
     * Motorola's per-app cover-screen allowlist, which is enough for `DisplayManager` to
     * expose display 1 to it. (The broader `set-allow-all-oncli` also works but opts every
     * app in, which we do not want.)
     */
    private fun grantCoverDisplayAccess(packageName: String) {
        runCatching {
            val process = ProcessBuilder(
                "cmd", "climanager", "set-pkg-allowed-oncli", packageName, "true",
            ).redirectErrorStream(true).start()
            process.waitFor()
            log("cover display access grant exited ${process.exitValue()}")
        }.onFailure { log("failed to grant cover display access: ${it.message}") }
    }

    private fun readOrNull(file: File): String? = try {
        if (file.isFile) file.readText() else null
    } catch (t: Throwable) {
        null
    }

    private fun log(message: String) = println("[bmo-droid] $message")
}
