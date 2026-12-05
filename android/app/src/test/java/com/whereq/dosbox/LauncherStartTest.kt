package com.whereq.dosbox

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A cold start opens on the game launcher, on the JVM.
 *
 * The decision itself is what the activity gets wrong when it is inlined
 * into onCreate, so it is kept in [shouldShowLauncherOnStart] where it can
 * be checked without a device.
 */
class LauncherStartTest {

    @Test
    fun coldStartOpensOnTheLauncher() {
        assertTrue(shouldShowLauncherOnStart(pendingLaunch = null, showPromptOnBoot = false))
    }

    @Test
    fun pendingLaunchBootsStraightIntoTheGame() {
        assertFalse(shouldShowLauncherOnStart(pendingLaunch = "G1", showPromptOnBoot = false))
    }

    @Test
    fun exitToPromptStillLandsOnThePrompt() {
        assertFalse(shouldShowLauncherOnStart(pendingLaunch = null, showPromptOnBoot = true))
    }

    @Test
    fun pendingLaunchWinsOverExitToPrompt() {
        // A Play / Resume relaunch always boots the game; the prompt flag
        // only matters when nothing is queued.
        assertFalse(shouldShowLauncherOnStart(pendingLaunch = "G1", showPromptOnBoot = true))
    }
}
