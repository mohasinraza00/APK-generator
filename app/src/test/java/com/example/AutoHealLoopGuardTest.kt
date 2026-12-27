package com.example

import com.example.ui.viewmodel.BuildStatusViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoHealLoopGuardTest {

    @Test
    fun allowsUpToFiveSequentialAutoHealAttempts() {
        assertEquals(5, BuildStatusViewModel.MAX_AUTO_HEAL_ATTEMPTS)
        for (used in 0 until 5) {
            assertTrue(
                "Expected attempt ${used + 1}/5 to be allowed",
                BuildStatusViewModel.shouldRunAutoHeal(
                    autoHealEnabled = true,
                    aiConfigured = true,
                    cancelledInSession = false,
                    alreadyHealedThisRun = false,
                    attemptsUsed = used,
                    maxAttempts = BuildStatusViewModel.MAX_AUTO_HEAL_ATTEMPTS,
                    logs = "FAILURE: Build failed with an exception."
                )
            )
        }
    }

    @Test
    fun blocksAutoHealAfterFiveAttemptsOrOnGuardTriggers() {
        // Reached max 5 attempts -> STOP (never infinite loop!)
        assertFalse(
            BuildStatusViewModel.shouldRunAutoHeal(
                autoHealEnabled = true,
                aiConfigured = true,
                cancelledInSession = false,
                alreadyHealedThisRun = false,
                attemptsUsed = 5,
                maxAttempts = BuildStatusViewModel.MAX_AUTO_HEAL_ATTEMPTS,
                logs = "FAILURE: Build failed with an exception."
            )
        )
        assertFalse(
            BuildStatusViewModel.shouldRunAutoHeal(
                autoHealEnabled = true,
                aiConfigured = true,
                cancelledInSession = false,
                alreadyHealedThisRun = false,
                attemptsUsed = 6,
                maxAttempts = BuildStatusViewModel.MAX_AUTO_HEAL_ATTEMPTS,
                logs = "FAILURE: Build failed with an exception."
            )
        )

        // Same GitHub run ID already processed (e.g. after app restart or reopening history)
        assertFalse(
            BuildStatusViewModel.shouldRunAutoHeal(
                autoHealEnabled = true,
                aiConfigured = true,
                cancelledInSession = false,
                alreadyHealedThisRun = true,
                attemptsUsed = 0,
                logs = "FAILURE: Build failed with an exception."
            )
        )

        // Cancelled by user in current session
        assertFalse(
            BuildStatusViewModel.shouldRunAutoHeal(
                autoHealEnabled = true,
                aiConfigured = true,
                cancelledInSession = true,
                alreadyHealedThisRun = false,
                attemptsUsed = 1,
                logs = "FAILURE: Build failed with an exception."
            )
        )

        // Disabled toggle, missing AI key, or missing logs
        assertFalse(
            BuildStatusViewModel.shouldRunAutoHeal(
                autoHealEnabled = false,
                aiConfigured = true,
                cancelledInSession = false,
                alreadyHealedThisRun = false,
                attemptsUsed = 0,
                logs = "FAILURE: Build failed with an exception."
            )
        )
        assertFalse(
            BuildStatusViewModel.shouldRunAutoHeal(
                autoHealEnabled = true,
                aiConfigured = false,
                cancelledInSession = false,
                alreadyHealedThisRun = false,
                attemptsUsed = 0,
                logs = "FAILURE: Build failed with an exception."
            )
        )
        assertFalse(
            BuildStatusViewModel.shouldRunAutoHeal(
                autoHealEnabled = true,
                aiConfigured = true,
                cancelledInSession = false,
                alreadyHealedThisRun = false,
                attemptsUsed = 0,
                logs = "Could not load build logs."
            )
        )
    }

    @Test
    fun fixSignatureNormalizesLineEndingsAndDistinguishesDifferentPatches() {
        val sigA = BuildStatusViewModel.computeFixSignature(
            "app/src/main/res/values/strings.xml",
            "<resources>\r\n<string name=\"a\">OK</string>\r\n</resources>"
        )
        val sigB = BuildStatusViewModel.computeFixSignature(
            "app/src/main/res/values/strings.xml",
            "<resources>\n<string name=\"a\">OK</string>\n</resources>\n"
        )
        val sigDifferent = BuildStatusViewModel.computeFixSignature(
            "app/src/main/res/values/strings.xml",
            "<resources>\n<string name=\"a\">Fixed</string>\n</resources>"
        )
        assertEquals(sigA, sigB)
        assertNotEquals(sigA, sigDifferent)
    }
}
