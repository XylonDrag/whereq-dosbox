package com.whereq.dosbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The boot lines Play types into DOSBox, on the JVM.
 *
 * Play relaunches the app and the config's `[autoexec]` appends the bundle's
 * `RUN.BAT` path; `RUN.BAT` itself CDs into the game folder and runs the
 * entry point. The 1.0.0.1 phone test landed at a bare `C:\>` prompt instead
 * of the game, so these pin the two lines that have to be right: the path
 * the autoexec appends, and what `RUN.BAT` does with it.
 */
class GameLibraryTest {

    @Test
    fun autoexecLinePointsAtTheDuneRunBat() {
        // Exactly the path writeConfig() appends to [autoexec] on a pending
        // launch: C:\ + the games dir + the bundle folder + RUN.BAT.
        val bundle = GameBundle(
            "G1", "Dune 2 Sandworm", "DUNE2.EXE",
            "dune2_mod.zip", 0L, 0L, false
        )
        assertEquals("C:\\GAMES\\G1\\RUN.BAT", bundle.dosRunPath())
    }

    @Test
    fun duneRunBatBootsTheGame() {
        val dir = Files.createTempDirectory("dune-runbat-test").toFile()
        try {
            val text = GameLibrary(dir).runBatText("G1", "DUNE2.EXE", null)
            // Switches to the game folder first, so the exe finds its data.
            assertTrue(text.contains("CD \\GAMES\\G1\r\n"))
            // Then runs the game itself, as the last line.
            assertTrue(text.trimEnd().endsWith("DUNE2.EXE"))
            // And never the installer: SETUP.EXE is data to import, not the
            // entry point.
            assertFalse(text.contains("SETUP"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun runBatKeepsACustomLaunchScript() {
        val dir = Files.createTempDirectory("dune-runbat-test").toFile()
        try {
            val text = GameLibrary(dir).runBatText("G1", "DUNE2.EXE", "DUNE2.EXE")
            assertTrue(text.contains("CD \\GAMES\\G1\r\n"))
            assertTrue(text.trimEnd().endsWith("DUNE2.EXE"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
