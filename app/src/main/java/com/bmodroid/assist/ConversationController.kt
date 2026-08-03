package com.bmodroid.assist

import android.content.Context
import android.util.Log
import com.bmodroid.frontscreen.FaceMode
import com.bmodroid.frontscreen.SettingsStore
import com.bmodroid.gemini.GeminiClient
import com.bmodroid.gemini.GeminiSource
import com.bmodroid.voice.BmoVoice
import com.bmodroid.voice.PiperVoice
import com.bmodroid.voice.SpeechChunker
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

    /** A conversation stays alive (history kept, greeting skipped) for this long after a question. */
    private const val CONVERSATION_TTL_MILLIS = 5 * 60 * 1000L

    /** Silent-greeting duration (voice off): how long the speaking face shows before listening. */
    private const val GREETING_MILLIS = 1_500L

    /** Cap on waiting for the spoken greeting, so a slow/failed model load can't stall the mic. */
    private const val GREETING_TIMEOUT_MILLIS = 8_000L

    /** A beat after the greeting audio ends before opening the mic, so its tail doesn't leak in. */
    private const val GREETING_TAIL_MILLIS = 250L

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
    private var voice: BmoVoice? = null

    private var state: ConversationState = ConversationState.Idle

    // The live back-and-forth sent to Gemini for context. Only the newest answer is ever shown in
    // the bubble — the history is just for the LLM. Lives until 5 minutes after the last question.
    private val conversation = Conversation(CONVERSATION_TTL_MILLIS)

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
        voice = PiperVoice(app)
        initialized = true
    }

    private fun speakAloud(): Boolean = settings.load().effectiveVoice

    /** Entry point from the voice session (main thread). */
    fun trigger(context: Context) {
        ensureInit(context)
        if (!settings.load().effectiveAssist) {
            Log.i(TAG, "trigger ignored: assistant switch off")
            return
        }

        cancelInFlight()
        val speak = speakAloud()
        if (speak) voice?.prepare()
        state = ConversationMachine.reduce(state, ConversationEvent.Triggered)

        if (conversationActive()) {
            // Already mid-conversation — skip the greeting and just listen for the next question.
            Log.i(TAG, "continuing conversation…")
            beginListening(showPrompt = false)
            return
        }

        // Fresh conversation: BMO greets you (speaking face + the prompt). When the voice is on he
        // says it aloud and only opens the mic once he has finished — otherwise the recogniser would
        // hear him. Keeping the recogniser's setup out of the greeting also keeps the animation smooth.
        AssistState.set(FaceMode.Speaking, greetingBubble())
        Log.i(TAG, "greeting…")
        if (speak) voice?.speak(LISTENING_PROMPT)
        greetingJob = scope.launch {
            if (speak) awaitGreetingSpoken() else delay(GREETING_MILLIS)
            beginListening(showPrompt = true)
        }
    }

    /** A conversation is live until 5 minutes after the last question was asked. */
    private fun conversationActive(): Boolean = conversation.isActive(System.currentTimeMillis())

    /** Wait for BMO to finish speaking the greeting (capped, in case the model never loads). */
    private suspend fun awaitGreetingSpoken() {
        val deadline = System.currentTimeMillis() + GREETING_TIMEOUT_MILLIS
        while (state is ConversationState.Listening &&
            voice?.isSpeaking == true &&
            System.currentTimeMillis() < deadline
        ) {
            delay(TICK_MILLIS)
        }
        delay(GREETING_TAIL_MILLIS) // let the last audio drain before opening the mic
    }

    private fun beginListening(showPrompt: Boolean) {
        if (state !is ConversationState.Listening) return // re-triggered or cancelled meanwhile
        AssistState.set(FaceMode.Listening, if (showPrompt) greetingBubble() else null)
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

    /** Warm the voice model ahead of use (e.g. when the assistant is enabled) to cut cold-start. */
    fun prewarm(context: Context) {
        ensureInit(context)
        if (settings.load().effectiveVoice) voice?.prepare()
    }

    private fun onHeardFinal(question: String) {
        Log.i(TAG, "heard: $question")
        // Expires the old conversation if stale, resets the window, and returns history + question.
        val turns = conversation.startQuestion(question, System.currentTimeMillis())

        state = ConversationMachine.reduce(state, ConversationEvent.HeardFinal(question))
        AssistState.set(FaceMode.Thinking, null)
        Log.i(TAG, "thinking… (${conversation.size} turns of history)")

        // When the voice is on, the bubble's countdown must wait for BMO to finish talking, not
        // just for the text to arrive — so the timer awaits speech too.
        val speakAloud = speakAloud()
        val timer = BubbleTimer(awaitSpeech = speakAloud).also { this.timer = it }

        // Gemini often returns a short answer in one or two SSE frames, so pull it into a buffer as
        // fast as it arrives — then reveal it like a typewriter (bubble) and chunk it into sentences
        // (voice) so BMO starts talking before the whole reply has landed. Both coroutines run on
        // the same main dispatcher, so the shared flags need no locking.
        val target = StringBuilder()
        val chunker = SpeechChunker()
        var streamDone = false
        var failed = false

        streamJob = scope.launch {
            try {
                gemini.ask(turns).collect { chunk ->
                    target.append(chunk)
                    for (sentence in chunker.feed(chunk)) speakIfEnabled(sentence)
                }
                for (sentence in chunker.flush()) speakIfEnabled(sentence)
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
            conversation.commit(question, answerText()) // remember the exchange now it succeeded
            Log.i(TAG, "answer complete: ${answerText()}")
            startCountdown(timer, speakAloud)
        }
    }

    /** Speak a sentence only if the voice is (still) enabled — the switch may flip mid-answer. */
    private fun speakIfEnabled(sentence: String) {
        if (settings.load().effectiveVoice) voice?.speak(sentence)
    }

    private fun startCountdown(timer: BubbleTimer, speakAloud: Boolean) {
        timerJob = scope.launch {
            timer.streamCompleted(System.currentTimeMillis())
            var speechSignalled = !speakAloud
            while (isActive) {
                val now = System.currentTimeMillis()
                // Keep flickering the speaking face until the audio actually drains; only then does
                // the countdown begin. With the voice off, this collapses to "ambient + drain".
                val stillTalking = speakAloud && voice?.isSpeaking == true
                if (!stillTalking && !speechSignalled) {
                    timer.speechCompleted(now)
                    speechSignalled = true
                }
                AssistState.set(
                    if (stillTalking) FaceMode.Speaking else FaceMode.Ambient,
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

    /**
     * The bubble's reply mic — dismiss the current answer and immediately listen for a follow-up,
     * continuing the conversation (no greeting). Called from the bubble touch handlers.
     */
    fun reply() {
        if (!initialized || !settings.load().effectiveAssist) return
        cancelInFlight()
        if (speakAloud()) voice?.prepare()
        state = ConversationMachine.reduce(state, ConversationEvent.Triggered)
        Log.i(TAG, "reply — listening for a follow-up…")
        beginListening(showPrompt = false)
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
        voice?.stop() // errors are shown, never spoken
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
        conversation.clear() // turning the assistant off ends the conversation
        state = ConversationState.Idle
        AssistState.reset()
    }

    /** The voice switch turned off mid-answer: go silent now, but leave the bubble and text alone. */
    fun silenceVoice() {
        voice?.stop()
    }

    private fun cancelInFlight() {
        if (initialized) {
            recogniser.cancel()
            voice?.stop()
        }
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
