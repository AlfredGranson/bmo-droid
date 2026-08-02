package com.bmodroid.frontscreen

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Random
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File

/**
 * Renders the clock on the cover display and stops touches reaching the launcher behind
 * it.
 *
 * The cover panel (display 1) is hidden from apps by `DisplayManager` until the app is
 * granted Motorola CLI access; once it is, a real window can be placed there. This hosts
 * a `TYPE_ACCESSIBILITY_OVERLAY` window — which an accessibility service may add without
 * SYSTEM_ALERT_WINDOW — that is opaque and touchable, so it both draws the clock and
 * swallows every touch itself. No touch-exploration is involved, so the inner-display
 * keyboard is unaffected.
 *
 * Powering the panel on is a separate concern handled by [com.bmodroid.shell.WakeServer],
 * which needs shell privilege this process lacks.
 */
class FrontScreenAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var coverWindowManager: WindowManager? = null
    private var coverView: View? = null
    private var faceImage: ImageView? = null
    private var lastPlan: FrontScreenPlan? = null

    private val settings by lazy { SettingsStore(this) }

    private val faceRandom = Random()
    private var faceLoopRunning = false
    private var restFrame: Bitmap? = null
    private var animations: Map<String, List<Bitmap>> = emptyMap()

    private val tick = object : Runnable {
        override fun run() {
            evaluate()
            handler.postDelayed(this, POLL_MILLIS)
        }
    }

    private val removeWindow = Runnable { removeCoverWindow() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        loadFaces()
        coverWindowManager = coverDisplayWindowManager()
        if (coverWindowManager == null) {
            Log.e(TAG, "no access to display $COVER_DISPLAY_ID — is CLI access granted?")
        }
        handler.post(tick)
    }

    /** Decode every face frame once, up front, so the animation loop never decodes on the fly. */
    private fun loadFaces() {
        restFrame = loadBitmap(FacePlaylist.REST_ASSET)
        animations = FacePlaylist.ANIMATION_STATES.associateWith { state ->
            val dir = "faces/$state"
            (runCatching { assets.list(dir) }.getOrNull() ?: emptyArray())
                .sorted()
                .mapNotNull { loadBitmap("$dir/$it") }
        }
    }

    private fun loadBitmap(assetPath: String): Bitmap? = runCatching {
        assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
    }.getOrElse {
        Log.e(TAG, "failed to load face asset $assetPath", it)
        null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(removeWindow)
        removeCoverWindow()
        lastPlan = null
        return super.onUnbind(intent)
    }

    /** The window manager bound to the cover display, or null if we cannot reach it. */
    private fun coverDisplayWindowManager(): WindowManager? {
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplay(COVER_DISPLAY_ID) ?: return null
        return createDisplayContext(display)
            .getSystemService(WindowManager::class.java)
    }

    private fun evaluate() {
        // Recover if access was granted after we started (e.g. the shell server set it).
        if (coverWindowManager == null) {
            coverWindowManager = coverDisplayWindowManager() ?: return
            Log.i(TAG, "acquired cover display window manager")
        }

        val plan = FrontScreenController.plan(
            enabled = frontScreenEnabled(),
            innerDisplay = innerDisplayState(),
        )
        if (plan == lastPlan) return
        lastPlan = plan

        // Power intent always leads, so a power-down happens before we remove the window.
        writeWakeRequest(plan.wakeRequest)

        handler.removeCallbacks(removeWindow)
        if (plan.showOverlay) {
            addCoverWindow()
        } else if (plan.powersPanelDown) {
            // Keep the face covering the launcher until the panel is actually dark, then
            // remove it. Uncovering first would flash a live, touchable screen.
            handler.postDelayed(removeWindow, SLEEP_HIDE_DELAY_MS)
        } else {
            removeCoverWindow()
        }

        Log.i(TAG, "overlay=${plan.showOverlay} power=${plan.wakeRequest.serialize()}")
    }

    private fun addCoverWindow() {
        if (coverView != null) return
        val wm = coverWindowManager ?: return

        val view = buildFaceView()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Not focusable so we never steal IME focus from the inner display; still
            // touchable, so touches that land here are consumed rather than passed on.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.OPAQUE,
        ).apply { gravity = Gravity.TOP or Gravity.START }

        runCatching { wm.addView(view, params) }
            .onSuccess {
                coverView = view
                Log.i(TAG, "cover window added")
                startFaceLoop()
            }
            .onFailure { Log.e(TAG, "failed to add cover window", it) }
    }

    private fun removeCoverWindow() {
        stopFaceLoop()
        val view = coverView ?: return
        coverView = null
        faceImage = null
        runCatching { coverWindowManager?.removeView(view) }
            .onFailure { Log.e(TAG, "failed to remove cover window", it) }
    }

    private fun buildFaceView(): View {
        val context: Context = this
        val image = ImageView(context).apply {
            setImageBitmap(restFrame)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        faceImage = image

        // The face art carries its own background colour; matching the container to a
        // corner pixel lets it sit centred without letterbox bars, whatever the face's
        // aspect ratio versus the panel.
        val background = restFrame?.getPixel(0, 0) ?: Color.BLACK

        return FrameLayout(context).apply {
            setBackgroundColor(background)
            isClickable = true // consume every touch so nothing reaches the launcher
            addView(
                image,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER,
                ),
            )
        }
    }

    // --- Face animation loop -------------------------------------------------------
    //
    // Each cycle either rests on the standard face or plays one random state's frames,
    // per FacePlaylist. Cancellation is by the faceLoopRunning flag: every scheduled
    // step bails if it has been cleared.

    private fun startFaceLoop() {
        if (faceLoopRunning) return
        faceLoopRunning = true
        nextFaceCycle()
    }

    private fun stopFaceLoop() {
        faceLoopRunning = false
    }

    private fun nextFaceCycle() {
        if (!faceLoopRunning) return
        when (val step = FacePlaylist.next(faceRandom)) {
            FaceStep.Rest -> {
                showFace(restFrame)
                handler.postDelayed({ nextFaceCycle() }, REST_MILLIS)
            }
            is FaceStep.Animate -> playAnimation(step.state)
        }
    }

    private fun playAnimation(state: String) {
        val frames = animations[state]?.takeIf { it.isNotEmpty() }
        if (frames == null) {
            // Nothing to show for this state; move on rather than stall.
            handler.postDelayed({ nextFaceCycle() }, 0)
            return
        }

        val startedAt = android.os.SystemClock.uptimeMillis()
        fun frameAt(index: Int) {
            if (!faceLoopRunning) return
            showFace(frames[index % frames.size])
            if (android.os.SystemClock.uptimeMillis() - startedAt >= ANIMATION_MILLIS) {
                nextFaceCycle()
            } else {
                handler.postDelayed({ frameAt(index + 1) }, FRAME_MILLIS)
            }
        }
        frameAt(0)
    }

    private fun showFace(bitmap: Bitmap?) {
        bitmap ?: return
        faceImage?.setImageBitmap(bitmap)
    }

    private fun innerDisplayState(): InnerDisplayState {
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return InnerDisplayState.UNKNOWN
        return InnerDisplayStates.fromDisplayState(display.state)
    }

    /**
     * The persisted switch, gated on this boot. After a reboot the boot id no longer
     * matches until the app has been opened and re-armed it, so the feature stays off
     * until the persisted setting is deliberately applied for the current boot.
     */
    private fun frontScreenEnabled(): Boolean {
        val bootId = BootId.current()
        val armed = bootId.isNotEmpty() && settings.armedBootId == bootId
        return armed && settings.load().frontScreenEnabled
    }

    private fun writeWakeRequest(request: WakeRequest) {
        runCatching {
            File(getExternalFilesDir(null), FrontScreenState.WAKE_FILE_NAME)
                .writeText(WakeSignal.serialize(BootId.current(), request))
        }.onFailure { Log.e(TAG, "failed to write wake request", it) }
    }

    private companion object {
        const val TAG = "BmoA11y"

        /** Display 1 per `dumpsys display`; reachable once CLI access is granted. */
        const val COVER_DISPLAY_ID = 1
        const val POLL_MILLIS = 1_000L

        /** How long to hold the rest face before the next cycle decision. */
        const val REST_MILLIS = 3_000L

        /** Per-frame delay while a state animation plays, and how long each animation runs. */
        const val FRAME_MILLIS = 320L
        const val ANIMATION_MILLIS = 2_000L

        /**
         * How long to keep the clock up after requesting a power-down, giving the shell
         * server time to darken the panel before the window is removed. Must comfortably
         * exceed the server's poll interval.
         */
        const val SLEEP_HIDE_DELAY_MS = 1_500L
    }
}
