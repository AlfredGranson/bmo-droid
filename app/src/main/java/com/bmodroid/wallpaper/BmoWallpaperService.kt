package com.bmodroid.wallpaper

import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.bmodroid.assist.AssistState
import com.bmodroid.assist.BubbleHit
import com.bmodroid.assist.BubbleHitTest
import com.bmodroid.assist.BubbleRects
import com.bmodroid.assist.BubbleRenderer
import com.bmodroid.assist.BubbleState
import com.bmodroid.assist.ConversationController
import com.bmodroid.assist.RecordingDot
import com.bmodroid.assist.ThinkingSpinner
import com.bmodroid.frontscreen.FaceAnimator
import com.bmodroid.frontscreen.FaceMode
import com.bmodroid.frontscreen.FaceArbiter
import com.bmodroid.frontscreen.FaceFrames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The main-screen live wallpaper: BMO.
 *
 * On the home page it draws the animated face on the top half and BMO's controls on the bottom.
 * When the assistant is active it follows [AssistState]: the face switches
 * loops (listening/thinking/speaking) via [FaceAnimator.setMode], and the speech bubble is drawn
 * over BMO's face panel via the shared [BubbleRenderer].
 */
class BmoWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = BmoEngine()

    private inner class BmoEngine : Engine() {

        private val handler = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
        private var frames: FaceFrames? = null
        private var animator: FaceAnimator? = null
        private var currentFace: Bitmap? = null

        /** 0 on the home page, rising towards 1 as the user swipes to other pages. */
        private var pageOffset = 0f
        private var visible = false

        /** The inner (main) display is tall; the cover display is near-square. */
        private var isInnerDisplay = false
        private var surfaceWidth = 0
        private var surfaceHeight = 0

        // Reader scroll for a long answer (best-effort here — the launcher only forwards touches
        // over empty home areas). Auto-follows the newest line while streaming.
        private var scrollUp = 0f
        private var lastTouchY = 0f
        private var scrolling = false

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            val faces = FaceFrames.load(assets)
            frames = faces
            currentFace = faces.rest
            animator = FaceAnimator(faces, handler) { bitmap ->
                currentFace = bitmap
                draw()
            }
            // Follow the conversation: switch face loops, and redraw as the bubble updates.
            scope.launch {
                AssistState.faceMode.collectLatest { mode ->
                    animator?.setMode(mode)
                    draw()
                }
            }
            scope.launch {
                AssistState.bubble.collectLatest { draw() }
            }
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) animator?.start() else animator?.stop()
            if (visible) draw()
        }

        override fun onOffsetsChanged(
            xOffset: Float,
            yOffset: Float,
            xOffsetStep: Float,
            yOffsetStep: Float,
            xPixelOffset: Int,
            yPixelOffset: Int,
        ) {
            pageOffset = xOffset
            draw()
        }

        override fun onSurfaceChanged(
            holder: SurfaceHolder,
            format: Int,
            width: Int,
            height: Int,
        ) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceWidth = width
            surfaceHeight = height
            isInnerDisplay = height > width * 1.4f
            draw()
        }

        override fun onTouchEvent(event: MotionEvent) {
            super.onTouchEvent(event)
            // Note: launchers forward touches to the wallpaper only over empty home areas, so the
            // bubble's buttons and scroll are best-effort here; auto-dismiss is the guaranteed path.
            val bubble = AssistState.bubble.value ?: return
            // The close `x` must always work (incl. error/greeting bubbles with no countdown).
            if (!isInnerDisplay || isLocked()) return
            val rects = bubbleRects(bubble)
            val density = resources.displayMetrics.density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchY = event.y
                    scrolling = !bubble.streaming &&
                        BubbleRenderer.maxScrollPx(rects, bubble.text, density) > 0f &&
                        rects.text.contains(event.x, event.y)
                }
                MotionEvent.ACTION_MOVE -> if (scrolling) {
                    val maxScroll = BubbleRenderer.maxScrollPx(rects, bubble.text, density)
                    scrollUp = (scrollUp + (event.y - lastTouchY)).coerceIn(0f, maxScroll)
                    lastTouchY = event.y
                    draw()
                }
                MotionEvent.ACTION_UP -> {
                    if (!scrolling) {
                        when (BubbleHitTest.hit(rects, event.x, event.y)) {
                            BubbleHit.Close -> ConversationController.closeBubble()
                            BubbleHit.Reply -> ConversationController.reply()
                            BubbleHit.Pause -> ConversationController.pauseTimer()
                            BubbleHit.None -> Unit
                        }
                    }
                    scrolling = false
                }
            }
        }

        override fun onDestroy() {
            animator?.stop()
            scope.cancel()
            handler.removeCallbacksAndMessages(null)
            super.onDestroy()
        }

        private fun draw() {
            val faces = frames ?: return
            val holder = surfaceHolder
            val canvas = runCatching { holder.lockCanvas() }.getOrNull() ?: return
            try {
                if (pageOffset <= HOME_PAGE_OFFSET_MAX) {
                    // On the lock screen, hold the idle face static (no animation).
                    val locked = isLocked()
                    BmoScene.draw(canvas, faces, if (locked) faces.idle else currentFace)

                    // While BMO is on the inner screen — the home screen OR the lock screen
                    // (both show his face) — claim him for the main so the front screen stays
                    // off (one BMO at a time).
                    if (isInnerDisplay && visible) {
                        FaceArbiter.markFaceOnMain(System.currentTimeMillis())
                    }

                    // Top-right of the face: a pulsing red dot while the mic is live, then a spinner
                    // while BMO is thinking.
                    if (!locked && isInnerDisplay) {
                        val w = surfaceWidth.toFloat()
                        val h = surfaceHeight.toFloat()
                        val now = System.currentTimeMillis()
                        val density = resources.displayMetrics.density
                        when (AssistState.faceMode.value) {
                            FaceMode.Listening -> RecordingDot.draw(canvas, w * 0.07f, h * 0.04f, w * 0.93f, h * 0.42f, now)
                            FaceMode.Thinking -> ThinkingSpinner.draw(canvas, w * 0.07f, h * 0.04f, w * 0.93f, h * 0.42f, density, now)
                            else -> Unit
                        }
                    }

                    // The speech bubble sits over BMO's face panel, on the inner home screen only.
                    if (!locked && isInnerDisplay) {
                        AssistState.bubble.value?.let { drawBubble(canvas, it) }
                    }
                } else {
                    // Other home pages: body teal only.
                    canvas.drawColor(BmoPalette.BODY_TEAL)
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }

        private fun drawBubble(canvas: Canvas, bubble: BubbleState) {
            val density = resources.displayMetrics.density
            val rects = bubbleRects(bubble)
            // Auto-follow the newest line while streaming; otherwise honour the reader's scroll.
            scrollUp = if (bubble.streaming) 0f
            else scrollUp.coerceIn(0f, BubbleRenderer.maxScrollPx(rects, bubble.text, density))
            BubbleRenderer.draw(canvas, rects, bubble, density, scrollUp)
        }

        /**
         * Lay the bubble out anchored just under BMO's mouth (top at h*0.30) so his eyes and mouth
         * stay visible above it, growing downward to fit the streamed text.
         */
        private fun bubbleRects(bubble: BubbleState): BubbleRects {
            val density = resources.displayMetrics.density
            val anchorTop = surfaceHeight * 0.30f
            return BubbleRenderer.rects(
                anchorLeft = surfaceWidth * 0.07f,
                anchorTop = anchorTop,
                width = surfaceWidth * 0.86f,
                minTouchPx = 40f * density,
                density = density,
                text = bubble.text,
                // Grow down to ~90% of the screen — just above the bottom toolbar.
                maxHeightPx = surfaceHeight * 0.90f - anchorTop,
            )
        }

        private fun isLocked(): Boolean =
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    }

    private companion object {
        /** Below this xOffset we are on the home page and draw the face and controls. */
        const val HOME_PAGE_OFFSET_MAX = 0.05f
    }
}
