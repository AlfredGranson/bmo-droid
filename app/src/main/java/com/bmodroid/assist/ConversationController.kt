package com.bmodroid.assist

import android.content.Context
import android.util.Log
import com.bmodroid.frontscreen.FaceMode
import com.bmodroid.frontscreen.SettingsStore
import com.bmodroid.gemini.GeminiClient
import com.bmodroid.gemini.GeminiSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Process singleton that runs one conversation: listen → transcribe → Gemini → speak, driving
 * [ConversationMachine] and publishing [FaceMode] / [BubbleState] to [AssistState].
 *
 * [trigger] cancels any in-flight recognition and open stream first, so a second power-press
 * cleanly replaces the first — only one conversation, only one bubble, ever. Everything runs on
 * the main thread ([SpeechRecognizer] requires it); the Gemini client does its own network I/O on
 * a background dispatcher.
 *
 * This slice makes the pipeline run and logs each stage; the visible bubble and face-mode
 * rendering consume [AssistState] in a later step.
 */
object ConversationController {

    private const val TAG = "BmoAssist"
    private const val TICK_MILLIS = 50L

    /** Shown the moment the mic goes live so it is obvious BMO is listening. */
    private const val LISTENING_PROMPT = "Hello, what can I help with?"

    /** How long BMO "talks" the greeting (speaking face) before settling into the listening face. */
    private const val GREETING_MILLIS = 1_500L

    /** A failed popup clears itself after this, as a safety net if the close tap is missed. */
    private const val ERROR_DISMISS_MILLIS = 8_000L

    /** Typewriter reveal pace for the answer — a couple of characters every tick (~65 chars/sec). */
    private const val REVEAL_TICK_MILLIS = 30L
    private const val REVEAL_CHARS_PER_TICK = 2

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    private var initialized = false
    private lateinit var settings: SettingsStore
    private lateinit var recogniser: BmoSpeechRecogniser
    private lateinit var gemini: GeminiSource

    private var state: ConversationState = ConversationState.Idle
    private var timer: BubbleTimer? = null
    private var streamJob: Job? = null
    private var revealJob: Job? = null
    private var timerJob: Job? = null
    private var greetingJob: Job? = null

    private fun ensureInit(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        settings = SettingsStore(app)
        recogniser = BmoSpeechRecogniser(app)
        gemini = GeminiClient(apiKeyProvider = { settings.load().geminiApiKey })
        initialized = true
    }

    /** Entry point from the voice session (main thread). */
    fun trigger(context: Context) {
        ensureInit(context)
        if (!settings.load().effectiveAssist) {
            Log.i(TAG, "trigger ignored: assistant switch off")
            return
        }

        cancelInFlight()
        state = ConversationMachine.reduce(state, ConversationEvent.Triggered)
        // Greet the user so it is clear the mic is live: BMO "talks" the prompt (speaking face),
        // then settles into the listening face while still showing it.
        AssistState.set(FaceMode.Speaking, greetingBubble())
        greetingJob = scope.launch {
            delay(GREETING_MILLIS)
            if (state is ConversationState.Listening) AssistState.set(FaceMode.Listening, greetingBubble())
        }
        Log.i(TAG, "listening…")

        recogniser.listen(
            onPartial = { Log.d(TAG, "partial: $it") },
            onFinal = ::onHeardFinal,
            onNothing = {
                Log.i(TAG, "heard nothing")
                state = ConversationMachine.reduce(state, ConversationEvent.HeardNothing)
                AssistState.reset()
            },
            onError = ::fail,
        )
    }

    private fun onHeardFinal(text: String) {
        Log.i(TAG, "heard: $text")
        state = ConversationMachine.reduce(state, ConversationEvent.HeardFinal(text))
        AssistState.set(FaceMode.Thinking, null)
        Log.i(TAG, "thinking…")

        val timer = BubbleTimer().also { this.timer = it }
        // Gemini often returns a short answer in one or two SSE frames, so pull it into a buffer
        // as fast as it arrives, then reveal it like a typewriter — that makes the words visibly
        // stream in and keeps the talking animation flowing regardless of Gemini's chunking.
        // Both coroutines run on the same main dispatcher, so the shared flags need no locking.
        val target = StringBuilder()
        var streamDone = false
        var failed = false

        streamJob = scope.launch {
            try {
                gemini.ask(text).collect { chunk -> target.append(chunk) }
            } catch (t: Throwable) {
                failed = true
                fail(t.message ?: "Something went wrong talking to Gemini.")
                return@launch
            }
            streamDone = true
        }

        revealJob = scope.launch {
            var revealed = 0
            while (true) {
                if (failed) return@launch
                if (revealed < target.length) {
                    val next = minOf(target.length, revealed + REVEAL_CHARS_PER_TICK)
                    val delta = target.substring(revealed, next)
                    revealed = next
                    state = ConversationMachine.reduce(state, ConversationEvent.Token(delta))
                    AssistState.set(FaceMode.Speaking, streamingBubble(timer))
                }
                if (streamDone && revealed >= target.length) break
                delay(REVEAL_TICK_MILLIS)
            }
            if (failed) return@launch
            if (target.isEmpty()) {
                fail("BMO heard you, but Gemini said nothing.")
                return@launch
            }
            state = ConversationMachine.reduce(state, ConversationEvent.StreamComplete)
            Log.i(TAG, "answer complete: ${answerText()}")
            startCountdown(timer)
        }
    }

    private fun startCountdown(timer: BubbleTimer) {
        timerJob = scope.launch {
            timer.start(System.currentTimeMillis())
            while (isActive) {
                val now = System.currentTimeMillis()
                // The answer is complete: stop the speaking flicker (back to the idle loop) while
                // the bubble stays up and drains.
                AssistState.set(
                    FaceMode.Ambient,
                    BubbleState(
                        text = answerText(),
                        streaming = false,
                        paused = timer.paused,
                        remainingMillis = timer.remainingMillis(now),
                        totalMillis = timer.totalMillis,
                    ),
                )
                if (timer.isExpired(now)) {
                    state = ConversationMachine.reduce(state, ConversationEvent.TimerExpired)
                    AssistState.reset()
                    Log.i(TAG, "bubble timed out")
                    break
                }
                delay(TICK_MILLIS)
            }
        }
    }

    /** The bubble's `x` — close immediately and tear everything down. */
    fun closeBubble() {
        state = ConversationMachine.reduce(state, ConversationEvent.BubbleClosed)
        cancelInFlight()
        AssistState.reset()
    }

    /** The bubble's `||` — freeze the countdown; the bubble then persists until closed. */
    fun pauseTimer() {
        timer?.pause(System.currentTimeMillis())
    }

    private fun streamingBubble(timer: BubbleTimer) = BubbleState(
        text = answerText(),
        streaming = true,
        paused = false,
        remainingMillis = timer.totalMillis,
        totalMillis = timer.totalMillis,
    )

    private fun answerText(): String = (state as? ConversationState.Speaking)?.text.orEmpty()

    private fun fail(message: String) {
        state = ConversationMachine.reduce(state, ConversationEvent.StreamFailed(message))
        AssistState.set(
            FaceMode.Error,
            BubbleState(message, streaming = false, paused = true, remainingMillis = 0L, totalMillis = 0L),
        )
        Log.w(TAG, "failed: $message")
        // Safety net: a failed popup clears itself after a while, so it can never get stuck even
        // if the close tap does not land (wallpaper touches are unreliable).
        timerJob?.cancel()
        timerJob = scope.launch {
            delay(ERROR_DISMISS_MILLIS)
            if (state is ConversationState.Failed) {
                state = ConversationMachine.reduce(state, ConversationEvent.BubbleClosed)
                AssistState.reset()
            }
        }
    }

    private fun greetingBubble() = BubbleState(
        text = LISTENING_PROMPT,
        streaming = false,
        paused = false,
        remainingMillis = 0L,
        totalMillis = 0L, // no countdown while listening
    )

    /** Tear down any conversation in flight and return the face to idle — e.g. when the switch is off. */
    fun stop() {
        cancelInFlight()
        state = ConversationState.Idle
        AssistState.reset()
    }

    private fun cancelInFlight() {
        if (initialized) recogniser.cancel()
        greetingJob?.cancel()
        greetingJob = null
        streamJob?.cancel()
        streamJob = null
        revealJob?.cancel()
        revealJob = null
        timerJob?.cancel()
        timerJob = null
        timer = null
    }
}
