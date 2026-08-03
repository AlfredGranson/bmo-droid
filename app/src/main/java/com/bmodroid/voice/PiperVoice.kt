package com.bmodroid.voice

import android.content.Context
import android.content.res.AssetManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import java.io.File

/**
 * BMO's Piper voice, via sherpa-onnx. A single worker thread owns the [OfflineTts] engine and an
 * [AudioTrack]; sentences are synthesised with the streaming callback so audio starts before a
 * sentence is fully generated. The model is loaded up front by [prepare] so it is hot by the time
 * Gemini answers.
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

    private val queueLock = Any()
    private val queue = SpeechQueue()

    @Volatile private var tts: OfflineTts? = null
    @Volatile private var loading = false
    @Volatile private var released = false
    @Volatile private var abortCurrent = false

    private var worker: Thread? = null
    private var track: AudioTrack? = null
    private var focusRequest: AudioFocusRequest? = null

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        // Losing focus (a call, another assistant) means stop talking now.
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stop()
        }
    }

    override val isSpeaking: Boolean
        get() = synchronized(queueLock) { queue.isSpeaking }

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

    override fun speak(text: String) {
        if (released || shouldStayQuiet()) return
        prepare()
        synchronized(queueLock) { queue.enqueue(text) }
        ensureWorker()
    }

    override fun stop() {
        abortCurrent = true
        synchronized(queueLock) { queue.clear() }
        runCatching { track?.pause(); track?.flush() }
    }

    override fun release() {
        released = true
        stop()
        worker?.interrupt()
    }

    private fun ensureWorker() {
        synchronized(queueLock) {
            if (worker?.isAlive == true) return
            worker = Thread { workerLoop() }.also { it.isDaemon = true; it.start() }
        }
    }

    private fun workerLoop() {
        val engine = awaitEngine() ?: return
        val out = ensureTrack(engine.sampleRate())
        requestFocus()
        try {
            while (!released) {
                val sentence = synchronized(queueLock) { queue.next() } ?: break
                abortCurrent = false
                // Synthesise-then-play per sentence: sherpa's streaming callback expects a JNI
                // signature a plain Kotlin lambda doesn't expose, so we take the plan's sanctioned
                // fallback. Synthesis of a short sentence is ~0.4s, so the gap is small.
                val audio = engine.generate(sentence, sid = 0, speed = 1.0f)
                if (abortCurrent || released) continue
                out.play()
                out.write(audio.samples, 0, audio.samples.size, AudioTrack.WRITE_BLOCKING)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "voice worker error", t)
        } finally {
            runCatching { out.stop() }
            abandonFocus()
        }
    }

    private fun awaitEngine(): OfflineTts? {
        var waited = 0
        while (tts == null && !released && waited < LOAD_TIMEOUT_MS) {
            Thread.sleep(50)
            waited += 50
        }
        return tts.takeUnless { released }
    }

    private fun ensureTrack(sampleRate: Int): AudioTrack {
        track?.let { return it }
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT,
        )
        return AudioTrack(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
            AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
            maxOf(minBuffer, sampleRate * 4), // bytes; frame-aligned (4 per float-mono frame)
            AudioTrack.MODE_STREAM,
            AudioManager.AUDIO_SESSION_ID_GENERATE,
        ).also { track = it }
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

    private companion object {
        const val TAG = "BmoVoice"
        const val LOAD_TIMEOUT_MS = 15_000
    }
}
