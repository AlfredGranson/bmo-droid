package com.bmodroid.frontscreen

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView
import com.bmodroid.assist.AssistState
import com.bmodroid.assist.ConversationController
import com.bmodroid.assist.CoverBubbleView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

/**
 * Renders the agent face on the cover display and stops touches reaching the launcher
 * behind it. Also publishes the main-screen setting for the shell server to act on.
 *
 * The cover panel (display 1) is hidden from apps by `DisplayManager` until the app is
 * granted Motorola CLI access; once it is, a real window can be placed there. This hosts
 * a `TYPE_ACCESSIBILITY_OVERLAY` window — which an accessibility service may add without
 * SYSTEM_ALERT_WINDOW — that is opaque and touchable, so it both draws the face and
 * swallows every touch itself. No touch-exploration is involved, so the inner-display
 * keyboard is unaffected.
 *
 * Powering the panel on, and switching the main-screen wallpaper, are shell-only jobs
 * handled by [com.bmodroid.shell.WakeServer].
 */
class FrontScreenAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val settings by lazy { SettingsStore(this) }

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    private var coverWindowManager: WindowManager? = null
    private var coverView: View? = null
    private var faceImage: ImageView? = null
    private var bubbleView: CoverBubbleView? = null
    private var animator: FaceAnimator? = null
    private var frames: FaceFrames? = null
    private var lastPlan: FrontScreenPlan? = null

    private var keepAwakeOn = false

    private val tick = object : Runnable {
        override fun run() {
            evaluate()
            applyKeepAwake()
            handler.postDelayed(this, POLL_MILLIS)
        }
    }

    /**
     * Hold the cover panel on (FLAG_KEEP_SCREEN_ON) while a conversation is live — and for a grace
     * period after — so it never times out mid-chat. The window flag keeps the display lit
     * continuously, unlike the 20s wake refresh which can let a short system timeout dip.
     */
    private fun applyKeepAwake() {
        val awake = ConversationController.screenShouldStayAwake()
        val view = coverView
        if (view == null) { keepAwakeOn = false; return }
        if (awake == keepAwakeOn) return
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        params.flags = if (awake) {
            params.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        }
        runCatching { coverWindowManager?.updateViewLayout(view, params) }
            .onSuccess { keepAwakeOn = awake }
    }

    private val removeWindow = Runnable { removeCoverWindow() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        frames = FaceFrames.load(assets)
        coverWindowManager = coverDisplayWindowManager()
        if (coverWindowManager == null) {
            Log.e(TAG, "no access to display $COVER_DISPLAY_ID — is CLI access granted?")
        }
        // Warm the voice model now (this service runs from boot), so the very first power-button
        // greeting has audio ready instead of stalling several seconds on a cold load.
        ConversationController.prewarm(this)
        // Follow the conversation on the cover face, when it is the active surface.
        scope.launch {
            AssistState.faceMode.collectLatest { animator?.setMode(it) }
        }
        scope.launch {
            AssistState.bubble.collectLatest { bubbleView?.refresh() }
        }
        handler.post(tick)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(removeWindow)
        removeCoverWindow()
        scope.cancel()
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
        // The main-screen wallpaper is published directly by the app (MainActivity); this
        // service only owns the cover display.
        evaluateFrontScreen()
    }

    private fun evaluateFrontScreen() {
        // Recover if access was granted after we started (e.g. the shell server set it).
        if (coverWindowManager == null) {
            coverWindowManager = coverDisplayWindowManager() ?: return
            Log.i(TAG, "acquired cover display window manager")
        }

        val plan = FrontScreenController.plan(
            enabled = settings.effective().effectiveFront,
            innerDisplay = innerDisplayState(),
            faceOnMain = isFaceOnMain(),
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
        val faces = frames ?: return

        val view = buildFaceView(faces)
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
                // The overlay animates, following the conversation face mode if one is active.
                // Only the live indicators (recording dot / thinking spinner) need the bubble
                // repainted every frame; the speech bubble itself repaints when its text/state
                // changes. Repainting it on every talking frame re-lays-out the text and lagged the
                // overlay, so it is skipped while speaking.
                animator = FaceAnimator(faces, handler) {
                    faceImage?.setImageBitmap(it)
                    when (AssistState.faceMode.value) {
                        FaceMode.Listening, FaceMode.Thinking -> bubbleView?.refresh()
                        else -> Unit
                    }
                }
                    .also {
                        it.setMode(AssistState.faceMode.value)
                        it.start()
                    }
            }
            .onFailure { Log.e(TAG, "failed to add cover window", it) }
    }

    private fun removeCoverWindow() {
        animator?.stop()
        animator = null
        val view = coverView ?: return
        coverView = null
        faceImage = null
        bubbleView = null
        runCatching { coverWindowManager?.removeView(view) }
            .onFailure { Log.e(TAG, "failed to remove cover window", it) }
    }

    private fun buildFaceView(faces: FaceFrames): View {
        val context: Context = this
        val image = ImageView(context).apply {
            setImageBitmap(faces.rest)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        faceImage = image

        val bubble = CoverBubbleView(context)
        bubbleView = bubble

        return FrameLayout(context).apply {
            // The face art carries its own background colour; matching the container to it
            // lets the face sit centred without letterbox bars.
            setBackgroundColor(faces.backgroundColor)
            isClickable = true // consume every touch so nothing reaches the launcher
            addView(
                image,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER,
                ),
            )
            // On top of the face so its buttons get touches before the container consumes them.
            addView(
                bubble,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
    }

    /**
     * Whether BMO is on the main screen right now (so the front should stay off).
     *
     * Two ways he shows there: the live wallpaper animating on the home screen (which marks
     * [FaceArbiter]); and the still lock wallpaper when the phone is locked with the main
     * screen enabled — the live wallpaper does not draw on the lock screen, so that case is
     * detected directly here.
     */
    private fun isFaceOnMain(): Boolean {
        val onHome = FaceArbiter.isFaceOnMain(System.currentTimeMillis())
        val locked = getSystemService(android.app.KeyguardManager::class.java)
            ?.isKeyguardLocked == true
        val onLock = locked && settings.effective().effectiveMain
        return onHome || onLock
    }

    private fun innerDisplayState(): InnerDisplayState {
        val display = getSystemService(DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: return InnerDisplayState.UNKNOWN
        return InnerDisplayStates.fromDisplayState(display.state)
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

        /**
         * How long to keep the face up after requesting a power-down, giving the shell
         * server time to darken the panel before the window is removed. Must comfortably
         * exceed the server's poll interval.
         */
        const val SLEEP_HIDE_DELAY_MS = 1_500L
    }
}
