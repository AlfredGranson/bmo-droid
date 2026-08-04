package com.bmodroid.assist

import android.content.Context
import android.util.Log
import com.bmodroid.frontscreen.FaceMode
import com.bmodroid.frontscreen.SettingsStore
import com.bmodroid.gemini.ChatTurn
import com.bmodroid.gemini.GeminiClient
import com.bmodroid.gemini.GeminiSource
import com.bmodroid.voice.BmoVoice
import com.bmodroid.voice.PiperVoice
import com.bmodroid.voice.SpeechChunker
import com.bmodroid.voice.VoicePlayback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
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

    /** Random openers for a **fresh** conversation. */
    private val GREETING_PHRASES = listOf(
        "Hello! It's me, BMO!",
        "Well, hello there!",
        "It's BMO time!",
        "Do you need something?",
    )

    /** Random openers when **continuing** a conversation via the power button (not the reply arrow). */
    private val CONTINUE_PHRASES = listOf("Go on", "I'm listening", "Yes?", "Go ahead")

    /** Random acknowledgements BMO gives as he starts thinking. */
    private val THINKING_PHRASES = listOf("Okay.", "Let me see.", "Hmmm...")

    /** Canned answer used when the mock-Gemini switch is on, so testing spends no API tokens. */
    private const val MOCK_RESPONSE = "Gemini Mock Response."

    /** Fake latency for the mock, so the thinking pause looks like a real Gemini round-trip. */
    private const val MOCK_DELAY_MILLIS = 3_000L

    /** A conversation stays alive (history kept, greeting skipped) for this long after a question. */
    private const val CONVERSATION_TTL_MILLIS = 5 * 60 * 1000L

    /** Silent-greeting duration (voice off): how long the speaking face shows before listening. */
    private const val GREETING_MILLIS = 1_500L

    /** Cap on waiting for the spoken greeting, so a slow/failed model load can't stall the mic. */
    private const val GREETING_TIMEOUT_MILLIS = 8_000L

    /** A beat after the greeting audio ends before opening the mic, so its tail doesn't leak in. */
    private const val GREETING_TAIL_MILLIS = 250L

    /** Hold the cover screen on for this long after the last conversation activity. */
    private const val KEEP_AWAKE_MILLIS = 20_000L

    /** A failed popup clears itself after this, as a safety net if the close tap is missed. */
    private const val ERROR_DISMISS_MILLIS = 8_000L

    /**
     * How often the reveal samples the voice's real playback head to notice an utterance starting or
     * ending. Text is shown a **whole utterance at a time** (not per character), so a sample only
     * ever triggers a redraw on those transitions — the mouth flapping is the face animator's job,
     * not this loop's. Keeps the cover overlay's main thread nearly idle while BMO talks.
     */
    private const val REVEAL_TICK_MILLIS = 50L

    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    private var initialized = false
    private lateinit var settings: SettingsStore
    private lateinit var recogniser: BmoSpeechRecogniser
    private lateinit var gemini: GeminiSource
    private var voice: BmoVoice? = null

    private var state: ConversationState = ConversationState.Idle

    /** Wall-clock of the last moment a conversation was active — drives [screenShouldStayAwake]. */
    @Volatile private var lastBusyAtMillis = 0L

    // The live back-and-forth sent to Gemini for context. Only the newest answer is ever shown in
    // the bubble — the history is just for the LLM. Lives until 5 minutes after the last question.
    private val conversation = Conversation(CONVERSATION_TTL_MILLIS)

    private var timer: BubbleTimer? = null
    private var streamJob: Job? = null
    private var revealJob: Job? = null
    private var timerJob: Job? = null
    private var greetingJob: Job? = null
    private var ackJob: Job? = null

    private fun ensureInit(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        settings = SettingsStore(app)
        recogniser = BmoSpeechRecogniser(app)
        // The mock switch is read per-call so it takes effect the moment it's toggled — no restart.
        val realGemini = GeminiClient(apiKeyProvider = { settings.load().geminiApiKey })
        gemini = object : GeminiSource {
            override fun ask(turns: List<ChatTurn>): Flow<String> =
                if (settings.load().geminiMockEnabled) {
                    flow { delay(MOCK_DELAY_MILLIS); emit(MOCK_RESPONSE) } // fake Gemini's latency
                } else {
                    realGemini.ask(turns)
                }
        }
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
        if (speak) voice?.warmUp() // start the silence trickle now so the pipeline is hot through the mic
        state = ConversationMachine.reduce(state, ConversationEvent.Triggered)

        // BMO greets you (speaking face + the phrase): a hello for a fresh conversation, a "go on"
        // when continuing one. When the voice is on he says it aloud and only opens the mic once he
        // has finished — otherwise the recogniser would hear him. Keeping the recogniser's setup out
        // of the greeting also keeps the animation smooth. (The reply arrow skips all of this.)
        val phrase = if (conversationActive()) CONTINUE_PHRASES.random() else GREETING_PHRASES.random()
        AssistState.set(FaceMode.Ambient, null) // idle/attentive; he doesn't "talk" until his voice starts
        Log.i(TAG, "greeting: $phrase")
        // Speak it and keep the utterance id. The words and the mouth are then driven off the voice's
        // real playback timing (see [revealPhrase]) so all three land together.
        val greetingSeq = if (speak) voice?.speak(phrase) ?: -1 else -1
        greetingJob = scope.launch {
            if (greetingSeq >= 0) {
                revealPhrase(phrase, greetingSeq)
                delay(GREETING_TAIL_MILLIS) // let the last audio drain before opening the mic
            } else {
                AssistState.set(FaceMode.Speaking, promptBubble(phrase))
                delay(GREETING_MILLIS)
            }
            beginListening(prompt = phrase)
        }
    }

    /** A conversation is live until 5 minutes after the last question was asked. */
    private fun conversationActive(): Boolean = conversation.isActive(System.currentTimeMillis())

    /**
     * Whether the cover screen should be held on right now: true while a conversation is in any
     * active phase, and for [KEEP_AWAKE_MILLIS] after the last activity. Polled by the front-screen
     * service, which sets FLAG_KEEP_SCREEN_ON on the overlay accordingly. Each poll while busy
     * refreshes the grace window, so a long listening pause never lets the screen time out.
     */
    fun screenShouldStayAwake(): Boolean {
        if (state !is ConversationState.Idle) {
            lastBusyAtMillis = System.currentTimeMillis()
            return true
        }
        return System.currentTimeMillis() - lastBusyAtMillis < KEEP_AWAKE_MILLIS
    }

    /** One spoken line and the [BmoVoice.speak] id that lets us match it to the playback head. */
    private data class Utterance(val text: String, val seq: Int)

    /** True once utterance [seq]'s audio is actually sounding (past any silence lead-in) or passed. */
    private fun hasStarted(pb: VoicePlayback, seq: Int): Boolean =
        pb.seq > seq || (pb.seq == seq && pb.elapsedMillis > 0)

    /** True once utterance [seq]'s audio has finished playing. */
    private fun hasFinished(pb: VoicePlayback, seq: Int): Boolean =
        pb.seq > seq || (pb.seq == seq && pb.durationMillis > 0 && pb.elapsedMillis >= pb.durationMillis)

    /** True while some utterance is actively coming out of the speaker (for the flapping face). */
    private fun isSounding(pb: VoicePlayback): Boolean =
        pb.seq >= 0 && pb.elapsedMillis in 1 until pb.durationMillis

    /**
     * Show a single spoken phrase (greeting or thinking ack) **as a whole** the instant its audio
     * starts, and hold the speaking face until it finishes — timed off the real playback head, but
     * with no per-frame text work (the mouth flaps via the face animator). Stops early if [active]
     * turns false (e.g. the answer took over the bubble).
     */
    private suspend fun revealPhrase(
        phrase: String,
        seq: Int,
        restFace: FaceMode = FaceMode.Ambient,
        active: () -> Boolean = { true },
    ) {
        var shown = false
        val deadline = System.currentTimeMillis() + GREETING_TIMEOUT_MILLIS
        while (active() && System.currentTimeMillis() < deadline) {
            val pb = voice?.playback ?: break
            if (!shown && hasStarted(pb, seq)) {
                shown = true
                AssistState.set(FaceMode.Speaking, promptBubble(phrase)) // whole line, at audio onset
            }
            // Done once it has played out, OR playback has moved off this utterance — including the
            // track being torn down (pb.seq == -1) once the audio finished. Without the `pb.seq != seq`
            // case the loop would spin to the deadline after the track is released.
            if (shown && (pb.seq != seq || hasFinished(pb, seq))) break
            delay(REVEAL_TICK_MILLIS)
        }
        if (active()) AssistState.set(restFace, promptBubble(phrase))
    }

    private fun beginListening(prompt: String?) {
        if (state !is ConversationState.Listening) return // re-triggered or cancelled meanwhile
        AssistState.set(FaceMode.Listening, prompt?.let { promptBubble(it) })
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
        // Acknowledge out loud that BMO is thinking. The warm voice track (kept alive through the mic)
        // means the short ack sounds right away — no post-mic delay needed. Its word + flap ride the
        // real playback head (revealPhrase); the ack owns the bubble only until the answer takes over.
        val thinking = THINKING_PHRASES.random()
        AssistState.set(FaceMode.Thinking, null) // spinner shows until his voice actually starts
        val ackSeq = speakIfEnabled(thinking)
        // He'll actually talk iff the ack got queued — voice on and not muted/in a call. Drives whether
        // the ack and the answer sync to his audio or just reveal at a reading pace.
        val voiceAudible = ackSeq >= 0
        Log.i(TAG, "thinking: $thinking (${conversation.size} turns of history)")
        ackJob = scope.launch {
            if (voiceAudible) {
                // Rest on the spinner until his voice starts, flap through the ack, then settle back.
                revealPhrase(thinking, ackSeq, restFace = FaceMode.Thinking, active = { state is ConversationState.Thinking })
            }
            if (state is ConversationState.Thinking) AssistState.set(FaceMode.Thinking, promptBubble(thinking))
        }

        // When the voice is on, the bubble's countdown must wait for BMO to finish talking, not
        // just for the text to arrive — so the timer awaits speech too.
        val speakAloud = speakAloud()
        val timer = BubbleTimer(awaitSpeech = speakAloud).also { this.timer = it }

        // Stream Gemini, split it into sentences, and speak each one — keeping its utterance id so
        // the bubble can reveal exactly the words the voice has reached. The cleaned spoken sentences
        // are what we display, so text and audio are the same characters.
        val spoken = mutableListOf<Utterance>()
        val chunker = SpeechChunker()
        var streamDone = false
        var failed = false

        streamJob = scope.launch {
            try {
                gemini.ask(turns).collect { chunk ->
                    for (sentence in chunker.feed(chunk)) spoken.add(Utterance(sentence, speakIfEnabled(sentence)))
                }
                for (sentence in chunker.flush()) spoken.add(Utterance(sentence, speakIfEnabled(sentence)))
            } catch (t: Throwable) {
                failed = true
                fail(t.message ?: "Something went wrong talking to Gemini.")
                return@launch
            }
            streamDone = true
        }

        revealJob = scope.launch {
            // Reveal the answer a whole sentence at a time — each sentence appears the moment its
            // audio starts — and let the face animator flap. So the bubble re-lays-out only a couple
            // of times per answer instead of every frame, which is what was lagging the overlay.
            var shownSentences = 0
            var lastText = ""
            var lastFace: FaceMode? = null
            while (true) {
                if (failed) return@launch
                val pb = voice?.playback ?: VoicePlayback.NONE
                // How many leading sentences to show: all of them with the voice off or once he's
                // done; otherwise up to and including the one currently sounding.
                val reveal = when {
                    !voiceAudible || (streamDone && voice?.isSpeaking != true) -> spoken.size
                    else -> spoken.indexOfFirst { it.seq == pb.seq }.let { i ->
                        when {
                            i >= 0 -> i + 1
                            pb.seq >= 0 && spoken.isNotEmpty() && spoken.all { it.seq in 0 until pb.seq } -> spoken.size
                            else -> shownSentences
                        }
                    }
                }
                val text = spoken.take(reveal).joinToString("") { it.text }
                val talking = if (voiceAudible) isSounding(pb) else reveal < spoken.size
                val face = if (talking) FaceMode.Speaking else FaceMode.Ambient
                if (text != lastText || (text.isNotEmpty() && face != lastFace)) {
                    if (text != lastText) {
                        state = ConversationMachine.reduce(state, ConversationEvent.Token(text.substring(lastText.length)))
                        lastText = text
                        shownSentences = reveal
                    }
                    lastFace = face
                    if (text.isNotEmpty()) AssistState.set(face, streamingBubble(timer))
                }
                // Finished once the stream is complete, all sentences shown, and he has stopped.
                val talkingDone = !voiceAudible || voice?.isSpeaking != true
                if (streamDone && shownSentences >= spoken.size && talkingDone) break
                delay(REVEAL_TICK_MILLIS)
            }
            if (failed) return@launch
            if (spoken.all { it.text.isBlank() }) {
                fail("BMO heard you, but Gemini said nothing.")
                return@launch
            }
            state = ConversationMachine.reduce(state, ConversationEvent.StreamComplete)
            conversation.commit(question, answerText()) // remember the exchange now it succeeded
            Log.i(TAG, "answer complete: ${answerText()}")
            startCountdown(timer, speakAloud)
        }
    }

    /**
     * Speak a sentence only if the voice is (still) enabled — the switch may flip mid-answer.
     * Returns the utterance id from [BmoVoice.speak], or -1 when nothing was spoken.
     */
    private fun speakIfEnabled(sentence: String): Int =
        if (settings.load().effectiveVoice) voice?.speak(sentence) ?: -1 else -1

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
        if (speakAloud()) voice?.warmUp() // keep the pipeline hot through the follow-up's mic
        state = ConversationMachine.reduce(state, ConversationEvent.Triggered)
        Log.i(TAG, "reply — listening for a follow-up…")
        beginListening(prompt = null) // reply skips the greeting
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

    private fun promptBubble(text: String) = BubbleState(
        text = text,
        streaming = false,
        paused = false,
        remainingMillis = 0L,
        totalMillis = 0L, // a prompt/ack bubble has no countdown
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
        ackJob?.cancel()
        ackJob = null
        streamJob?.cancel()
        streamJob = null
        revealJob?.cancel()
        revealJob = null
        timerJob?.cancel()
        timerJob = null
        timer = null
    }
}
