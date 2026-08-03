package com.bmodroid.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RequirementsTest {

    private fun req(
        id: RequirementId,
        status: RequirementStatus,
        fix: FixKind? = null,
    ) = Requirement(id, id.name, "why", status, fix)

    @Test
    fun `ready only when nothing is missing`() {
        val allGranted = listOf(
            req(RequirementId.Accessibility, RequirementStatus.Granted),
            req(RequirementId.Microphone, RequirementStatus.Granted),
        )
        assertTrue(Requirements.isReady(allGranted))

        val oneMissing = allGranted + req(RequirementId.ApiKey, RequirementStatus.Missing, FixKind.FocusApiKey)
        assertFalse(Requirements.isReady(oneMissing))
    }

    @Test
    fun `unavailable rows do not block readiness`() {
        val reqs = listOf(
            req(RequirementId.Accessibility, RequirementStatus.Granted),
            req(RequirementId.WriteSecureSettings, RequirementStatus.Unavailable),
        )
        assertTrue(Requirements.isReady(reqs))
    }

    @Test
    fun `ordering puts fixable rows first and informational rows last`() {
        val reqs = listOf(
            req(RequirementId.WriteSecureSettings, RequirementStatus.Unavailable),
            req(RequirementId.Accessibility, RequirementStatus.Granted),
            req(RequirementId.ApiKey, RequirementStatus.Missing, FixKind.FocusApiKey),
        )
        val order = Requirements.ordered(reqs).map { it.status }
        assertEquals(
            listOf(RequirementStatus.Missing, RequirementStatus.Granted, RequirementStatus.Unavailable),
            order,
        )
    }

    @Test
    fun `an unavailable row may not carry a tappable fix`() {
        assertThrows(IllegalArgumentException::class.java) {
            Requirement(
                RequirementId.WriteSecureSettings, "x", "y",
                RequirementStatus.Unavailable, FixKind.CopyAdbGrant,
            )
        }
    }
}
