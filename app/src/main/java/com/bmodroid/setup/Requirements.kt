package com.bmodroid.setup

/**
 * Whether a setup requirement is satisfied.
 *
 * - [Granted]     — in place, nothing to do.
 * - [Missing]     — not in place, but the app can help the user fix it (a tappable [Requirement.fix]).
 * - [Unavailable] — cannot be fixed from within the app (adb/shell only); shown for information,
 *                   never with a tappable fix.
 */
enum class RequirementStatus { Granted, Missing, Unavailable }

/** The kind of fix a row offers; the Android layer resolves it to a real action/intent. */
enum class FixKind {
    OpenAccessibilitySettings,
    RequestAssistantRole,
    RequestMicrophone,
    FocusApiKey,
    StartWakeServer,
    CopyAdbGrant,
}

/** One line in the setup panel — pure, so the list, ordering and rollup unit-test without a device. */
data class Requirement(
    val id: RequirementId,
    val label: String,
    val why: String,
    val status: RequirementStatus,
    val fix: FixKind?,
) {
    init {
        // adb/shell-only rows must never carry a tappable fix — a dead button is worse than none.
        require(!(status == RequirementStatus.Unavailable && fix != null)) {
            "Unavailable requirement $id must not carry a fix"
        }
    }
}

enum class RequirementId {
    Accessibility, Assistant, Microphone, ApiKey, WriteSecureSettings, WakeServer,
}

object Requirements {

    /**
     * Order rows so the ones the user can act on come first: [RequirementStatus.Missing], then
     * [RequirementStatus.Granted], then the informational [RequirementStatus.Unavailable] rows.
     */
    fun ordered(requirements: List<Requirement>): List<Requirement> =
        requirements.sortedBy {
            when (it.status) {
                RequirementStatus.Missing -> 0
                RequirementStatus.Granted -> 1
                RequirementStatus.Unavailable -> 2
            }
        }

    /**
     * BMO is ready when every requirement the app can influence is [RequirementStatus.Granted].
     * [RequirementStatus.Unavailable] rows do not block readiness (they are informational).
     */
    fun isReady(requirements: List<Requirement>): Boolean =
        requirements.none { it.status == RequirementStatus.Missing }
}
