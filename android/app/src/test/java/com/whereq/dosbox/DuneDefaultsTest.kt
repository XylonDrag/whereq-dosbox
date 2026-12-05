package com.whereq.dosbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The first-launch auto-deploy of Jesse's own Dune II files (1.0.0.4):
 * the shipped `dune2_defaults.zip` lands as the base layer and the mod
 * bundle wins on every collision.
 *
 * The layering rule is the whole point — the mod's patched `DUNE2.EXE`,
 * `PROFILE.INI`, `SCENA001.INI` and `INSTRUCTIONS.txt` must never be
 * overwritten by Jesse's own (byte-identical, except `SCENA001.INI`,
 * which only the mod supplies), and his saves must land once on a fresh
 * folder and never clobber a newer on-device save. The device-side test
 * is the pre-seed itself; these pin the decision on the JVM.
 */
class DuneDefaultsTest {

    /** A zip with [name] to [content] entries, as bytes. */
    private fun zipBytes(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun folderWith(vararg names: Pair<String, String>): File {
        val dir = Files.createTempDirectory("dune-defaults-test").toFile()
        for ((name, content) in names) {
            val file = File(dir, name)
            file.parentFile?.mkdirs()
            file.writeText(content)
        }
        return dir
    }

    @Test
    fun modWinsOnEveryCollision() {
        // The mod bundle is already installed: its files carry sentinel
        // content, and the defaults zip carries different content for the
        // same names plus one genuinely new file.
        val dir = folderWith(
            "DUNE2.EXE" to "mod-exe",
            "PROFILE.INI" to "mod-profile",
            "SCENA001.INI" to "mod-scena1",
            "INSTRUCTIONS.txt" to "mod-instructions",
        )
        try {
            val zip = zipBytes(
                "DUNE2.EXE" to "defaults-exe",
                "PROFILE.INI" to "defaults-profile",
                "SCENA001.INI" to "defaults-scena1",
                "INSTRUCTIONS.txt" to "defaults-instructions",
                "DUNE.PAK" to "pak",
            )
            val outcome = DuneImport.installDefaults(ByteArrayInputStream(zip), dir)
            // The mod's copies are untouched.
            assertEquals("mod-exe", File(dir, "DUNE2.EXE").readText())
            assertEquals("mod-profile", File(dir, "PROFILE.INI").readText())
            assertEquals("mod-scena1", File(dir, "SCENA001.INI").readText())
            assertEquals("mod-instructions", File(dir, "INSTRUCTIONS.txt").readText())
            // The new file landed, and the collisions are reported.
            assertEquals("pak", File(dir, "DUNE.PAK").readText())
            assertEquals(listOf("DUNE.PAK"), outcome.installed)
            assertEquals(
                listOf("DUNE2.EXE", "PROFILE.INI", "SCENA001.INI", "INSTRUCTIONS.txt"),
                outcome.skipped,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun collisionIsCaseInsensitive() {
        // DOSBox's drive is case-insensitive: the mod's PROFILE.INI beats
        // the defaults' profile.ini, and no duplicate may land.
        val dir = folderWith("PROFILE.INI" to "mod-profile")
        try {
            val zip = zipBytes("profile.ini" to "defaults-profile")
            val outcome = DuneImport.installDefaults(ByteArrayInputStream(zip), dir)
            assertEquals("mod-profile", File(dir, "PROFILE.INI").readText())
            assertFalse(File(dir, "profile.ini").exists())
            assertTrue(outcome.installed.isEmpty())
            assertEquals(listOf("profile.ini"), outcome.skipped)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun savesDeployOnFreshFolderButNeverOverwrite() {
        // Fresh folder: the saves land.
        val fresh = folderWith()
        try {
            val zip = zipBytes("_SAVE000.DAT" to "save0", "SAVEFAME.DAT" to "fame")
            val outcome = DuneImport.installDefaults(ByteArrayInputStream(zip), fresh)
            assertEquals("save0", File(fresh, "_SAVE000.DAT").readText())
            assertEquals("fame", File(fresh, "SAVEFAME.DAT").readText())
            assertEquals(2, outcome.installed.size)
        } finally {
            fresh.deleteRecursively()
        }
        // A folder with a newer save: it is never clobbered.
        val existing = folderWith("_SAVE000.DAT" to "newer-save")
        try {
            val zip = zipBytes("_SAVE000.DAT" to "shipped-save")
            val outcome = DuneImport.installDefaults(ByteArrayInputStream(zip), existing)
            assertEquals("newer-save", File(existing, "_SAVE000.DAT").readText())
            assertTrue(outcome.installed.isEmpty())
            assertEquals(listOf("_SAVE000.DAT"), outcome.skipped)
        } finally {
            existing.deleteRecursively()
        }
    }

    @Test
    fun checklistIsGreenAfterFullDeploy() {
        // The mod files plus the defaults layer = a complete, bootable set.
        val dir = folderWith(
            "DUNE2.EXE" to "mod-exe",
            "PROFILE.INI" to "mod-profile",
            "SCENA001.INI" to "mod-scena1",
        )
        try {
            val zip = zipBytes(
                *DuneImport.REQUIRED_FILES.map { it to "x" }.toTypedArray(),
                "DUNE2.EXE" to "defaults-exe",
            )
            DuneImport.installDefaults(ByteArrayInputStream(zip), dir)
            val result = DuneImport.check(dir)
            assertTrue(result.isComplete)
            assertTrue(result.missing.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun subdirEntriesDeploy() {
        // The m/ subdir (SCENA004/005.INI) is preserved, not flattened away.
        val dir = folderWith()
        try {
            val zip = zipBytes("m/SCENA004.INI" to "scen4")
            val outcome = DuneImport.installDefaults(ByteArrayInputStream(zip), dir)
            assertEquals("scen4", File(dir, "m/SCENA004.INI").readText())
            assertEquals(listOf("m/SCENA004.INI"), outcome.installed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unsafeEntriesAreSkipped() {
        val dir = folderWith()
        try {
            val zip = zipBytes("../evil.txt" to "x", "/abs.txt" to "x", "OK.TXT" to "ok")
            val outcome = DuneImport.installDefaults(ByteArrayInputStream(zip), dir)
            assertEquals("ok", File(dir, "OK.TXT").readText())
            assertFalse(File(dir.parentFile, "evil.txt").exists())
            assertTrue(outcome.installed.contains("OK.TXT"))
            assertFalse(outcome.installed.contains("../evil.txt"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
