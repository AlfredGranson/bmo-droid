package com.bmodroid.assist

import com.bmodroid.frontscreen.FaceMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process shared state for the assistant: the current [FaceMode] and the current bubble.
 *
 * The voice session, the controller, the face surfaces and the UI all run in the same app
 * process, so this is a plain singleton holder — not the file-based IPC in `FrontScreenState`,
 * which only exists because `WakeServer` runs under the shell uid. Nothing here crosses a uid
 * boundary.
 */
object AssistState {

    private val _faceMode = MutableStateFlow<FaceMode>(FaceMode.Ambient)
    val faceMode: StateFlow<FaceMode> = _faceMode.asStateFlow()

    private val _bubble = MutableStateFlow<BubbleState?>(null)
    val bubble: StateFlow<BubbleState?> = _bubble.asStateFlow()

    fun set(mode: FaceMode, bubble: BubbleState?) {
        _faceMode.value = mode
        _bubble.value = bubble
    }

    fun setBubble(bubble: BubbleState?) {
        _bubble.value = bubble
    }

    /** Back to the idle face with no bubble. */
    fun reset() {
        _faceMode.value = FaceMode.Ambient
        _bubble.value = null
    }
}
