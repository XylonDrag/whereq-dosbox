package com.whereq.dosbox

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The Sound Blaster config for existing folders (1.0.0.5), on the JVM.
 *
 * The bytes are the ones SETUP.EXE itself writes for music Sound Blaster /
 * sound effects Sound Blaster / digitized samples Sound Blaster / extended
 * memory yes / mouse yes — proven 2026-12-05 by driving SETUP.EXE in
 * DOSBox and reading the `DUNE.CFG` it saved. They are byte-identical to
 * the 1.0.0.4 "AdLib" default (Dune II encodes AdLib and Sound Blaster
 * music identically — both are the OPL driver), so the 1.0.0.5 change is
 * not the bytes but the reach: an existing folder's shipped default is
 * now replaced on Play, where 1.0.0.4 only ever wrote a fresh folder.
 */
class DuneSoundConfigTest {

    /** Jesse's own original config (music Sound Canvas). */
    private val jesseCfg = byteArrayOf(
        0xb6.toByte(), 0xa8.toByte(), 0xa3.toByte(), 0xa3.toByte(),
        0xa1.toByte(), 0xa6.toByte(), 0xa4.toByte(), 0xa5.toByte(),
        0x00.toByte(), 0xbd.toByte(),
    )

    /** A config no shipped build ever wrote (a player's own choice). */
    private val customCfg = byteArrayOf(
        0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0a,
    )

    private fun folderWithCfg(bytes: ByteArray?): File {
        val dir = Files.createTempDirectory("dune-sound-cfg-test").toFile()
        if (bytes != null) File(dir, "DUNE.CFG").writeBytes(bytes)
        return dir
    }

    @Test
    fun soundBlasterBytesAreTheSetupExeBytes() {
        // The exact 10 bytes SETUP.EXE saved for all-Sound-Blaster.
        val hex = DuneImport.SOUND_BLASTER_CFG_BYTES.joinToString("") {
            String.format("%02x", it)
        }
        assertEquals("b6a2a3a0a1a6a4a500b4", hex)
        assertEquals(
            "d6d987fa8c691b6509d6deb36242ca18",
            DuneImport.md5Hex(DuneImport.SOUND_BLASTER_CFG_BYTES),
        )
        assertEquals(
            DuneImport.SOUND_BLASTER_CFG_MD5,
            DuneImport.md5Hex(DuneImport.SOUND_BLASTER_CFG_BYTES),
        )
    }

    @Test
    fun jessesSoundCanvasConfigIsKnown() {
        assertEquals(
            "12356c1178fc986a92a04a81fe07a932",
            DuneImport.md5Hex(jesseCfg),
        )
        assertEquals(
            DuneImport.JESSE_SOUND_CANVAS_CFG_MD5,
            DuneImport.md5Hex(jesseCfg),
        )
        assertEquals(
            setOf(DuneImport.JESSE_SOUND_CANVAS_CFG_MD5),
            DuneImport.KNOWN_SHIPPED_CFG_MD5S,
        )
    }

    @Test
    fun jessesConfigIsReplacedWithSoundBlaster() {
        val dir = folderWithCfg(jesseCfg)
        try {
            assertEquals(
                DuneImport.CfgOutcome.APPLIED,
                DuneImport.applySoundBlasterConfig(dir),
            )
            assertArrayEquals(
                DuneImport.SOUND_BLASTER_CFG_BYTES,
                File(dir, "DUNE.CFG").readBytes(),
            )
            // Second run: already there, no rewrite.
            assertEquals(
                DuneImport.CfgOutcome.ALREADY,
                DuneImport.applySoundBlasterConfig(dir),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun soundBlasterConfigIsLeftAlone() {
        val dir = folderWithCfg(DuneImport.SOUND_BLASTER_CFG_BYTES)
        try {
            assertEquals(
                DuneImport.CfgOutcome.ALREADY,
                DuneImport.applySoundBlasterConfig(dir),
            )
            assertArrayEquals(
                DuneImport.SOUND_BLASTER_CFG_BYTES,
                File(dir, "DUNE.CFG").readBytes(),
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun customConfigIsLeftAlone() {
        val dir = folderWithCfg(customCfg)
        try {
            assertEquals(
                DuneImport.CfgOutcome.CUSTOM,
                DuneImport.applySoundBlasterConfig(dir),
            )
            assertArrayEquals(customCfg, File(dir, "DUNE.CFG").readBytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingConfigReportsMissing() {
        val dir = folderWithCfg(null)
        try {
            assertEquals(
                DuneImport.CfgOutcome.MISSING,
                DuneImport.applySoundBlasterConfig(dir),
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}
