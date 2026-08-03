package com.bmodroid.frontscreen

/**
 * Which face loop BMO should be showing. Published on
 * [com.bmodroid.assist.AssistState] by the conversation controller; the face surfaces (cover
 * overlay / main wallpaper) consume it via [FaceModeFrames]. [Ambient] is BMO's normal idle
 * behaviour (the random rest/animate playlist).
 */
sealed interface FaceMode {
    data object Ambient : FaceMode
    data object Listening : FaceMode
    data object Thinking : FaceMode
    data object Speaking : FaceMode
    data object Error : FaceMode
}
