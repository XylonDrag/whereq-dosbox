package com.whereq.dosbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The Dune II import checklist, on the JVM.
 *
 * The 1.0.0.1 phone test is the regression behind these: Jesse's own folder
 * has no `HOUSE.INI` and no `REGION*.INI`, so the old checklist could never
 * be complete and Play could never boot the game — and `SETUP.EXE` was not
 * even a wanted file, so `DUNE2.EXE` refused to run ("The setup program
 * must be run first."). The DOSBox boot test (2026-12-05) added two more
 * gates the same way: without `SOUND.PAK` the game exits with
 * "IO error with SOUND.PAK (2)", and without `SCENARIO.PAK` with
 * "IO error with SCENARIO.PAK (2)" — with all fourteen files it boots to
 * the Virgin logo. The device-side test that imports a real folder
 * lives in the launcher flow; these pin the decision itself.
 */
class DuneImportTest {

    /** The full set the game needs in the bundle folder (1.0.0.2). */
    private val required = DuneImport.REQUIRED_FILES

    private fun folderWith(vararg names: String): File {
        val dir = Files.createTempDirectory("dune-import-test").toFile()
        for (name in names) {
            File(dir, name).writeText("x")
        }
        return dir
    }

    @Test
    fun jessesFolderShapeIsComplete() {
        // Jesse's install: all ten PAKs + SOUND.PAK + SCENARIO.PAK +
        // SETUP.EXE + DUNE.CFG, but no HOUSE.INI and no REGION*.INI —
        // the game runs fine without them (Phase 0 desktop test), so they
        // must not block Play.
        val dir = folderWith(*required.toTypedArray(), "SCENA001.INI")
        try {
            val result = DuneImport.check(dir)
            assertTrue(result.isComplete)
            assertTrue(result.missing.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingSetupExeBlocksPlay() {
        val dir = folderWith(*(required - "SETUP.EXE").toTypedArray())
        try {
            val result = DuneImport.check(dir)
            assertFalse(result.isComplete)
            assertTrue(result.missing.contains("SETUP.EXE"))
            assertEquals("SETUP.EXE", DuneImport.missingText(result))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingDuneCfgBlocksPlay() {
        val dir = folderWith(*(required - "DUNE.CFG").toTypedArray())
        try {
            val result = DuneImport.check(dir)
            assertFalse(result.isComplete)
            assertTrue(result.missing.contains("DUNE.CFG"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingSoundPakBlocksPlay() {
        // DOSBox boot test: "IO error with SOUND.PAK (2) — exiting".
        val dir = folderWith(*(required - "SOUND.PAK").toTypedArray())
        try {
            val result = DuneImport.check(dir)
            assertFalse(result.isComplete)
            assertTrue(result.missing.contains("SOUND.PAK"))
            assertEquals("SOUND.PAK", DuneImport.missingText(result))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingScenarioPakBlocksPlay() {
        // DOSBox boot test: "IO error with SCENARIO.PAK (2) — exiting".
        val dir = folderWith(*(required - "SCENARIO.PAK").toTypedArray())
        try {
            val result = DuneImport.check(dir)
            assertFalse(result.isComplete)
            assertTrue(result.missing.contains("SCENARIO.PAK"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingIntroVocBlocksPlay() {
        val dir = folderWith(*(required - "INTROVOC.PAK").toTypedArray())
        try {
            assertFalse(DuneImport.check(dir).isComplete)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun houseIniIsOptional() {
        val dir = folderWith(*required.toTypedArray())
        try {
            assertTrue(DuneImport.check(dir).isComplete)
            assertTrue(DuneImport.check(dir).optionalMissing.contains("HOUSE.INI"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun wantedNameAcceptsSetupAndCfg() {
        assertEquals("SETUP.EXE", DuneImport.wantedName("setup.exe"))
        assertEquals("SETUP.EXE", DuneImport.wantedName("SETUP.EXE"))
        assertEquals("DUNE.CFG", DuneImport.wantedName("Dune.Cfg"))
        assertEquals("DUNE.CFG", DuneImport.wantedName("DUNE.CFG"))
    }

    @Test
    fun wantedNameAcceptsSoundAndScenarioPaks() {
        assertEquals("SOUND.PAK", DuneImport.wantedName("sound.pak"))
        assertEquals("SCENARIO.PAK", DuneImport.wantedName("scenario.pak"))
        assertEquals("VOC.PAK", DuneImport.wantedName("voc.pak"))
        assertEquals("HERC.PAK", DuneImport.wantedName("herc.pak"))
        assertEquals("XTRE.PAK", DuneImport.wantedName("xtre.pak"))
    }

    @Test
    fun extraPaksAreOptional() {
        // VOC / HERC / XTRE copy when present but never block Play.
        val dir = folderWith(*required.toTypedArray())
        try {
            val result = DuneImport.check(dir)
            assertTrue(result.isComplete)
            assertTrue(result.optionalMissing.contains("VOC.PAK"))
            assertTrue(result.optionalMissing.contains("HERC.PAK"))
            assertTrue(result.optionalMissing.contains("XTRE.PAK"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun wantedNameRejectsUnrelatedFiles() {
        assertNull(DuneImport.wantedName("notes.txt"))
        assertNull(DuneImport.wantedName("DUNE2.ICO"))
        assertNull(DuneImport.wantedName(null))
    }
}
