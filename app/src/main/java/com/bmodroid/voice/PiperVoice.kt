package com.bmodroid.voice

import android.content.Context
import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * BMO's Piper voice, via sherpa-onnx. A single worker thread owns the [OfflineTts] engine and one
 * long-lived [AudioTrack] that stays warm for the whole conversation.
 *
 * The design follows the platform's own guidance for reliable, low-latency TTS + lip-sync:
 *  - **Keep the pipeline warm with a silence trickle.** The Android NDK audio-latency guide names
 *    the cold-start "warmup latency" and prescribes enqueuing silence to spin the pipeline up, then
 *    switching to real audio. So the worker feeds small silence buffers whenever there's nothing to
 *    say — including while the mic is open — so a short line right after the mic is never swallowed,
 *    and the track never sits idle in PLAYING (which underruns, gets disabled, and glitches the next
 *    line). The buffered silence is *flushed* the instant a real line is ready, so it adds no delay.
 *  - **Sync off the real playback head via [AudioTrack.getTimestamp].** That is the platform's
 *    intended AV-sync primitive and already accounts for output latency; a wall-clock estimate is
 *    only the documented warm-up fallback. A one-shot position marker re-anchors that fallback to the
 *    true moment audio begins leaving the speaker.
 *
 * Volume rides the media stream (usage ASSISTANT), so the volume rocker quiets BMO like it does
 * Google. Audio focus is requested transiently so music ducks rather than stops; losing focus (a
 * call, another assistant) stops speech. It stays quiet in a call or when the ringer is silent —
 * but still speaks on vibrate (a lot of phones live on vibrate; the bubble always shows the answer
 * regardless).
 */
class PiperVoice(context: Context) : BmoVoice {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val markerHandler = Handler(Looper.getMainLooper())

    private val queueLock = Any()
    private val queue = SpeechQueue()

    @Volatile private var tts: OfflineTts? = null
    @Volatile private var loading = false
    @Volatile private var released = false
    @Volatile private var abortGen = false        // drop the current synth/write on stop()
    @Volatile private var flushRequested = false  // stop() asks the worker to flush + re-baseline

    // Utterance identity.
    private var seqCounter = 0                     // monotonic id handed out per speak() (queueLock)
    private val pendingSeqs = ArrayDeque<Int>()    // ids enqueued but not yet written (queueLock)

    private var worker: Thread? = null
    private var workerRunning = false // guarded by queueLock; true from worker start until it exits
    @Volatile private var track: AudioTrack? = null
    @Volatile private var sampleRate = 22_050
    private var focusRequest: AudioFocusRequest? = null

    // Playback bookkeeping, all in frames counted since the track's play()/last flush — the same
    // origin as getTimestamp().framePosition, so the two are directly comparable.
    @Volatile private var totalFramesWritten = 0L // frames handed to the track (worker thread only)
    @Volatile private var trackPlayNanos = 0L     // System.nanoTime() at play()/re-baseline
    @Volatile private var anchorFrame = 0L        // last known (frame, time) the speaker was really at
    @Volatile private var anchorNanos = 0L
    // The utterance currently sounding.
    @Volatile private var uttSeq = -1
    @Volatile private var uttStartFrame = 0L
    @Volatile private var uttDurationFrames = 0L
    @Volatile private var speakingUntilFrame = 0L // frame at which the last real line ends
    private val timestamp = AudioTimestamp()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // Only a *permanent* loss (a real call, another assistant taking over) stops BMO. Transient
        // blips — a notification, or churn as the recogniser hands audio back — must not abort a
        // short ack mid-word.
        if (change == AudioManager.AUDIOFOCUS_LOSS) stop()
    }

    override val isSpeaking: Boolean
        get() {
            synchronized(queueLock) { if (queue.size > 0) return true } // real lines still queued
            val seq = uttSeq
            if (seq < 0) return false
            val out = track ?: return false
            return presentedFrame(out) < speakingUntilFrame // last line still coming out
        }

    /**
     * The utterance actually sounding, from the real playback head ([getTimestamp]) with a wall-clock
     * fallback during pipeline warm-up. Never stalls, and accounts for output latency so text and the
     * mouth track true sound rather than the moment we handed the buffer over.
     */
    override val playback: VoicePlayback
        get() {
            val seq = uttSeq
            if (seq < 0) return VoicePlayback.NONE
            val out = track ?: return VoicePlayback.NONE
            val rate = sampleRate.toLong()
            val elapsedFrames = (presentedFrame(out) - uttStartFrame).coerceIn(0L, uttDurationFrames)
            return VoicePlayback(seq, elapsedFrames * 1000L / rate, uttDurationFrames * 1000L / rate)
        }

    override fun prepare() {
        if (released || tts != null || loading) return
        loading = true
        Thread {
            try {
                val dataDir = ensureEspeakData()
                tts = OfflineTts(assetManager = appContext.assets, config = config(dataDir))
                Log.i(TAG, "voice model loaded")
            } catch (t: Throwable) {
                Log.e(TAG, "voice load failed", t)
            } finally {
                loading = false
            }
        }.also { it.isDaemon = true }.start()
    }

    override fun warmUp() {
        if (released || shouldStayQuiet()) return
        prepare()
        ensureWorker() // start the silence trickle so the pipeline is hot before the first line/mic
    }

    override fun speak(text: String): Int {
        if (released || shouldStayQuiet()) return -1
        prepare()
        val seq = synchronized(queueLock) {
            val s = seqCounter++
            queue.enqueue(text)
            pendingSeqs.addLast(s)
            s
        }
        ensureWorker()
        return seq
    }

    /** Start the warm worker if it isn't already running (it keeps the track alive between lines). */
    private fun ensureWorker() {
        synchronized(queueLock) {
            if (workerRunning || released) return
            workerRunning = true
            worker = Thread { workerLoop() }.also { it.isDaemon = true; it.start() }
        }
    }

    override fun stop() {
        abortGen = true
        uttSeq = -1
        synchronized(queueLock) {
            queue.clear()
            pendingSeqs.clear()
        }
        // Pause+flush unblocks a blocked write at once and drops everything buffered; the worker then
        // re-baselines and resumes the silence trickle (staying warm — no teardown, no re-warm cost).
        flushRequested = true
        runCatching { track?.pause(); track?.flush() }
    }

    override fun release() {
        released = true
        stop()
        worker?.interrupt()
        val t = synchronized(queueLock) { val x = track; track = null; x }
        runCatching { t?.stop(); t?.release() }
    }

    private fun workerLoop() {
        // If the model never loaded, drop the queue so isSpeaking doesn't stay stuck true (the reveal
        // and countdown both wait on it draining).
        val engine = awaitEngine() ?: run { synchronized(queueLock) { queue.clear(); workerRunning = false }; return }
        sampleRate = engine.sampleRate()
        val out = newTrack(sampleRate)
        synchronized(queueLock) { track = out }
        val silence = FloatArray(sampleRate * SILENCE_CHUNK_MS / 1000)
        var warmed = false // becomes true once the DAC is confirmed live; stays true for this track
        reBaseline()
        runCatching { out.play() }
        requestFocus()
        var lastRealMs = System.currentTimeMillis()
        try {
            while (!released) {
                if (flushRequested) { flushRequested = false; runCatching { out.play() }; reBaseline(); continue }

                val next = synchronized(queueLock) {
                    val s = queue.next() ?: return@synchronized null
                    s to (pendingSeqs.removeFirstOrNull() ?: -1)
                }
                if (next == null) {
                    // Nothing to say: exit if we've been idle long enough, else keep the pipeline warm
                    // with a silence chunk (a blocking write paces this loop to real time).
                    if (System.currentTimeMillis() - lastRealMs > WARM_KEEPALIVE_MS &&
                        !isRealAudioPlaying(out)
                    ) {
                        val exit = synchronized(queueLock) { if (queue.size == 0) { workerRunning = false; true } else false }
                        if (exit) break
                    }
                    writeFrames(out, silence, silence.size)
                    continue
                }

                val (sentence, seq) = next
                abortGen = false
                // Spin the DAC up on silence before the first real line of this track, so its onset
                // isn't swallowed (the platform's warmup-latency fix). Later lines ride the warm track.
                if (!warmed) warmed = warmUpUntilLive(out, silence)
                val samples = trimSilence(engine.generate(sentence, sid = 0, speed = 1.0f).samples)
                if (abortGen || released) continue
                // If the buffer is nothing but the idle trickle now (the previous line has fully drained),
                // flush it so this line starts immediately rather than behind the queued silence. Lines
                // that join a line still playing are appended instead, so an answer stays gap-free.
                if (!isRealAudioPlaying(out)) { runCatching { out.pause(); out.flush(); out.play() }; reBaseline() }
                uttStartFrame = totalFramesWritten
                uttDurationFrames = samples.size.toLong()
                speakingUntilFrame = uttStartFrame + samples.size
                uttSeq = seq
                // Fire onMarkerReached when the head reaches this line's first frame — the true onset.
                runCatching { out.setNotificationMarkerPosition(uttStartFrame.toInt()) }
                writeFrames(out, samples, samples.size)
                lastRealMs = System.currentTimeMillis()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "voice worker error", t)
        } finally {
            uttSeq = -1
            synchronized(queueLock) { workerRunning = false; if (track === out) track = null }
            runCatching { out.stop(); out.release() }
            abandonFocus()
        }
    }

    /** Write [count] frames (blocking, so it paces to real time), advancing the frame counter. */
    private fun writeFrames(out: AudioTrack, buffer: FloatArray, count: Int) {
        val n = out.write(buffer, 0, count, AudioTrack.WRITE_BLOCKING)
        if (n > 0) totalFramesWritten += n
    }

    /** Reset the frame bookkeeping to the track's post-flush origin (frame 0 = now). */
    private fun reBaseline() {
        totalFramesWritten = 0L
        trackPlayNanos = System.nanoTime()
        anchorFrame = 0L
        anchorNanos = 0L
        uttStartFrame = 0L
        uttDurationFrames = 0L
        speakingUntilFrame = 0L
    }

    /** True while real (non-silence) audio is still coming out of the speaker. */
    private fun isRealAudioPlaying(out: AudioTrack): Boolean =
        uttSeq >= 0 && presentedFrame(out) < speakingUntilFrame

    /**
     * Feed silence until the DAC is confirmed live (getTimestamp advancing) or a timeout, so the first
     * real line doesn't land in the warm-up dead zone. Returns true (warmed) either way.
     */
    private fun warmUpUntilLive(out: AudioTrack, silence: FloatArray): Boolean {
        val deadline = System.currentTimeMillis() + WARMUP_TIMEOUT_MS
        while (!released && !abortGen && System.currentTimeMillis() < deadline) {
            if (out.getTimestamp(timestamp) && timestamp.framePosition > MIN_LIVE_FRAMES) return true
            writeFrames(out, silence, silence.size)
        }
        return true
    }

    /**
     * The frame the speaker is really presenting now. Primary: [AudioTrack.getTimestamp] interpolated
     * to now (it accounts for output latency). Fallback during the several-second warm-up when the
     * timestamp reads 0: extrapolate from the last real anchor (set by the position marker or the last
     * valid timestamp), or from play() start. Never stalls.
     */
    private fun presentedFrame(out: AudioTrack): Long {
        val rate = sampleRate.toLong()
        if (out.getTimestamp(timestamp) && timestamp.framePosition > 0) {
            anchorFrame = timestamp.framePosition
            anchorNanos = timestamp.nanoTime
            return timestamp.framePosition + (System.nanoTime() - timestamp.nanoTime) * rate / 1_000_000_000L
        }
        val an = anchorNanos
        val base = if (an > 0) anchorFrame to an else 0L to trackPlayNanos
        return (base.first + (System.nanoTime() - base.second) * rate / 1_000_000_000L).coerceAtLeast(0L)
    }

    private fun awaitEngine(): OfflineTts? {
        var waited = 0
        while (tts == null && !released && waited < LOAD_TIMEOUT_MS) {
            Thread.sleep(50)
            waited += 50
        }
        return tts.takeUnless { released }
    }

    /** Build the conversation's warm [AudioTrack]. Buffer is sized to bridge a synth gap without an
     *  underrun (min is documented as too small under load), but no larger — deep buffers add latency. */
    private fun newTrack(sampleRate: Int): AudioTrack {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT,
        )
        val out = AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
            maxOf(minBuffer, sampleRate * BUFFER_MS / 1000 * 4), // bytes; 4 per float-mono frame
            AudioTrack.MODE_STREAM,
            AudioManager.AUDIO_SESSION_ID_GENERATE,
        )
        out.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(t: AudioTrack?) {
                // The head just reached the current line's first frame — re-anchor the fallback clock
                // to this true onset so it stays honest even if getTimestamp is being flaky.
                anchorFrame = uttStartFrame
                anchorNanos = System.nanoTime()
            }
            override fun onPeriodicNotification(t: AudioTrack?) = Unit
        }, markerHandler)
        return out
    }

    private fun requestFocus() {
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = request
        runCatching { audioManager.requestAudioFocus(request) }
    }

    private fun abandonFocus() {
        focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    /** Quiet in a call or when the ringer is silent; still speaks on vibrate. */
    private fun shouldStayQuiet(): Boolean {
        val inCall = audioManager.mode == AudioManager.MODE_IN_CALL ||
            audioManager.mode == AudioManager.MODE_IN_COMMUNICATION
        val silent = audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT
        return inCall || silent
    }

    private fun config(dataDir: File) = OfflineTtsConfig(
        model = OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(
                model = "voices/bmo.onnx",
                tokens = "voices/tokens.txt",
                dataDir = dataDir.absolutePath,
            ),
            numThreads = 2,
        ),
    )

    /** espeak needs a real filesystem path, so copy the bundled data out of the APK once. */
    private fun ensureEspeakData(): File {
        val dir = File(appContext.filesDir, "espeak-ng-data")
        if (!File(dir, "phontab").exists()) copyAsset(appContext.assets, "espeak-ng-data", dir)
        return dir
    }

    private fun copyAsset(assets: AssetManager, path: String, dest: File) {
        val children = runCatching { assets.list(path) }.getOrNull() ?: emptyArray()
        if (children.isEmpty()) {
            dest.parentFile?.mkdirs()
            assets.open(path).use { input -> dest.outputStream().use { input.copyTo(it) } }
        } else {
            dest.mkdirs()
            for (child in children) copyAsset(assets, "$path/$child", File(dest, child))
        }
    }

    /**
     * Drop near-silent lead-in/out (Piper pads a little), keeping a small margin so no phoneme onset
     * is clipped. Returns the audible span, so the playback clock reflects real sound.
     */
    private fun trimSilence(samples: FloatArray): FloatArray {
        var start = 0
        while (start < samples.size && kotlin.math.abs(samples[start]) < SILENCE_THRESHOLD) start++
        var end = samples.size
        while (end > start && kotlin.math.abs(samples[end - 1]) < SILENCE_THRESHOLD) end--
        if (start >= end) return samples // all quiet — leave it alone
        val s = (start - SILENCE_MARGIN_FRAMES).coerceAtLeast(0)
        val e = (end + SILENCE_MARGIN_FRAMES).coerceAtMost(samples.size)
        return if (s == 0 && e == samples.size) samples else samples.copyOfRange(s, e)
    }

    private companion object {
        const val TAG = "BmoVoice"
        const val LOAD_TIMEOUT_MS = 15_000
        const val SILENCE_THRESHOLD = 0.01f       // |sample| below this (of [-1,1]) counts as silence
        const val SILENCE_MARGIN_FRAMES = 220     // ~10ms at 22.05 kHz, so onsets aren't clipped
        const val SILENCE_CHUNK_MS = 40           // idle keep-warm write size
        const val BUFFER_MS = 600                 // track buffer: bridges a synth gap, bounds latency
        const val WARM_KEEPALIVE_MS = 10_000L     // release the warm track after this much silence
        const val WARMUP_TIMEOUT_MS = 1_500L      // cap on waiting for the DAC to come live
        const val MIN_LIVE_FRAMES = 512           // getTimestamp past this ⇒ DAC is really presenting
    }
}
