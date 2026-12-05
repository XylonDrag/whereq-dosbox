package com.whereq.dosbox

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale

/**
 * First-run import of the player's own Dune II 1.07 data files.
 *
 * The APK ships only the mod (the patched `DUNE2.EXE`, `PROFILE.INI` and the
 * fixed `SCENA001.INI`, pre-seeded as the "Dune 2 Sandworm" bundle). The
 * commercial Dune II data files are never in the repo or the APK — the player
 * supplies them once from their own copy of the game, and they are copied
 * into the same bundle folder, so the game sees exe + ini + PAKs together at
 * `C:\GAMES\<folder>\`.
 *
 * The mod files are never overwritten by an import: a user-supplied
 * `DUNE2.EXE` is skipped (warned about, and backed up as `DUNE2.ORG` for
 * reference) and a user-supplied `PROFILE.INI` / `SCENA001.INI` is skipped
 * the same way — the mod's copies win.
 */
object DuneImport {

    private const val TAG = "whereq-dosbox"

    /** The display name of the pre-seeded mod bundle. */
    const val DUNE_DISPLAY_NAME = "Dune 2 Sandworm"

    /** The pre-seeded mod bundle, shipped in assets/. */
    const val BUNDLE_ASSET = "dune2_mod.zip"

    /** SharedPreferences key: the import has completed at least once. */
    const val KEY_DUNE_IMPORT_DONE = "dune_import_done"

    /**
     * The Dune II data files the game needs. From the exe's own string table
     * / Dune Dynasty `FILELIST.TXT` (feasibility doc §1), plus the files the
     * phone test and the DOSBox boot test proved the game refuses to run
     * without:
     * - `SETUP.EXE` + `DUNE.CFG` (1.0.0.1 phone test): without `DUNE.CFG`,
     *   `DUNE2.EXE` prints "The setup program must be run first." and exits.
     * - `SOUND.PAK` (DOSBox boot test, 2026-12-05): with the cfg present
     *   but no `SOUND.PAK`, the game prints "IO error with SOUND.PAK (2)"
     *   and exits.
     * - `SCENARIO.PAK` (same test): with `SOUND.PAK` added but no
     *   `SCENARIO.PAK`, it prints "IO error with SCENARIO.PAK (2)" and
     *   exits. With all fourteen files the game boots to the Virgin logo.
     * All ten PAKs: `INTROVOC.PAK` is the intro voices, and the game still
     * wants the file present.
     *
     * Deliberately NOT required: `HOUSE.INI` and `REGION*.INI` — the game
     * runs fine without them (Phase 0 desktop test), and Jesse's own
     * install has neither, so requiring them made the checklist
     * uncompletable and Play could never boot the game (1.0.0.1).
     */
    val REQUIRED_FILES = listOf(
        "DUNE.PAK", "ATRE.PAK", "HARK.PAK", "ORDOS.PAK", "MERC.PAK",
        "MENTAT.PAK", "ENGLISH.PAK", "FINALE.PAK", "INTRO.PAK",
        "INTROVOC.PAK",
        "SOUND.PAK", "SCENARIO.PAK",
        "SETUP.EXE", "DUNE.CFG",
    )

    /**
     * Optional data files: missing them does not block play. `HOUSE.INI`
     * (house colours) is only read when present; `VOC.PAK` (unit voices),
     * `HERC.PAK` and `XTRE.PAK` are part of a full install and are copied
     * when the player's folder has them, but the game boots without them
     * (DOSBox boot test, 2026-12-05).
     */
    val OPTIONAL_FILES = listOf("HOUSE.INI", "VOC.PAK", "HERC.PAK", "XTRE.PAK")

    /** The shipped fallback `DUNE.CFG`, used when the player's folder has none. */
    const val DEFAULT_CFG_ASSET = "dune2_default.cfg"

    /**
     * Jesse's own Dune II files, shipped in the APK as the base layer of the
     * pre-seeded bundle (1.0.0.4). His install, flattened to the game-folder
     * root, with the `m/` subdir kept: all ten PAKs + `SOUND.PAK` +
     * `SCENARIO.PAK` + `SETUP.EXE` + his saves and `OPTIONS.CFG`.
     *
     * The `DUNE.CFG` inside is NOT his original byte-for-byte: his config
     * selects the Roland Sound Canvas for music (byte 1 = 0xa8, decoded from
     * SETUP.EXE 2026-12-05), and DOSBox on Android has no MIDI synth, so the
     * music is silent while the digitized speech still plays — Jesse's exact
     * report. The shipped copy carries the Sound Blaster config instead
     * (music Sound Blaster, sound effects Sound Blaster, digitized samples
     * Sound Blaster, extended memory yes — the bytes SETUP.EXE itself
     * writes for those choices, proven 2026-12-05 by driving SETUP.EXE in
     * DOSBox). Note the bytes are identical to the 1.0.0.4 "AdLib" config:
     * Dune II encodes AdLib and Sound Blaster music identically (both are
     * the OPL FM driver — byte 1 = 0xa2 either way), so the 1.0.0.4 default
     * already WAS the Sound Blaster config; what 1.0.0.5 adds is making it
     * reach an existing folder (see [applySoundBlasterConfig]).
     * His original config (`b6 a8 a3 a3 a1 a6 a4 a5 00 bd`) is preserved in
     * the repo history and in the workspace; a player-supplied `DUNE.CFG`
     * from a folder import still wins over this one.
     */
    const val DEFAULTS_ASSET = "dune2_defaults.zip"

    /**
     * The 10 bytes SETUP.EXE itself writes for music Sound Blaster /
     * sound effects Sound Blaster / digitized samples Sound Blaster /
     * extended memory yes / mouse yes — proven 2026-12-05 by driving
     * SETUP.EXE in DOSBox and reading the `DUNE.CFG` it saved
     * (`b6 a2 a3 a0 a1 a6 a4 a5 00 b4`, md5 `d6d987fa…`). Byte 1 is the
     * music device: 0xa2 is the OPL driver, which AdLib and Sound Blaster
     * share (that is why the 1.0.0.4 AdLib default and this config are
     * byte-identical); 0xa8 is the Sound Canvas, 0xa9 the MT-32, 0xa3 no
     * music. Byte 2 is the sound-effects device (0xa3 = Sound Blaster,
     * 0xa0 = none) and byte 3 the digitized-samples device (0xa0 = Sound
     * Blaster, 0xa1 = none); byte 9 is a checksum over the rest.
     */
    val SOUND_BLASTER_CFG_BYTES = byteArrayOf(
        0xb6.toByte(), 0xa2.toByte(), 0xa3.toByte(), 0xa0.toByte(),
        0xa1.toByte(), 0xa6.toByte(), 0xa4.toByte(), 0xa5.toByte(),
        0x00.toByte(), 0xb4.toByte(),
    )

    /** md5 of [SOUND_BLASTER_CFG_BYTES] (see [md5Hex]). */
    const val SOUND_BLASTER_CFG_MD5 = "d6d987fa8c691b6509d6deb36242ca18"

    /**
     * md5 of Jesse's own original `DUNE.CFG` (music Sound Canvas,
     * `b6 a8 a3 a3 a1 a6 a4 a5 00 bd`): the config his folder has carried
     * since the 1.0.0.2 import, because the pre-seed only ever ran on a
     * fresh folder.
     */
    const val JESSE_SOUND_CANVAS_CFG_MD5 = "12356c1178fc986a92a04a81fe07a932"

    /**
     * The configs the app itself shipped, by md5: Jesse's original Sound
     * Canvas config is the only one that is not already the Sound Blaster
     * config (the 1.0.0.4 default IS the Sound Blaster bytes, so it is
     * covered by [CfgOutcome.ALREADY], not by this set).
     */
    val KNOWN_SHIPPED_CFG_MD5S = setOf(JESSE_SOUND_CANVAS_CFG_MD5)

    /** What [applySoundBlasterConfig] did to the folder's `DUNE.CFG`. */
    enum class CfgOutcome {
        /** A shipped default was replaced with the Sound Blaster config. */
        APPLIED,
        /** The folder already has the Sound Blaster config. */
        ALREADY,
        /** The player chose this config himself — left alone. */
        CUSTOM,
        /** The folder has no `DUNE.CFG` (see [ensureDefaultCfg]). */
        MISSING,
        /** The file could not be read or written. */
        FAILED,
    }

    /** @return the lower-case hex md5 of [bytes]. */
    fun md5Hex(bytes: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("MD5")
        val hash = digest.digest(bytes)
        val out = StringBuilder(hash.size * 2)
        for (b in hash) out.append(String.format(Locale.US, "%02x", b))
        return out.toString()
    }

    /**
     * Brings an EXISTING bundle folder's `DUNE.CFG` up to the Sound Blaster
     * config (1.0.0.5).
     *
     * The 1.0.0.4 default only ever landed on a fresh folder: the pre-seed
     * runs when the game folder is absent, and [ensureDefaultCfg] only
     * writes when the file is absent. Jesse's folder already existed (from
     * the 1.0.0.2 import), so his Sound Canvas config survived every
     * upgrade and the music stayed silent — and he explicitly asked for
     * Sound Blaster. This replaces the config when it is one of the known
     * shipped defaults ([KNOWN_SHIPPED_CFG_MD5S]); a config the player
     * chose himself (for example by running SETUP.EXE and picking
     * something else) is left alone, and a folder-pick import still
     * overrides it afterwards. A missing config is reported, not written
     * — [ensureDefaultCfg] owns that case.
     *
     * No `android.util.Log` call here: this runs on the JVM unit tests,
     * where the Log stub throws (see [installDefaults]).
     *
     * @return what happened to the folder's `DUNE.CFG`.
     */
    fun applySoundBlasterConfig(folder: File): CfgOutcome {
        val target = File(folder, "DUNE.CFG")
        if (!target.exists()) return CfgOutcome.MISSING
        return try {
            val md5 = md5Hex(target.readBytes())
            when {
                md5 == SOUND_BLASTER_CFG_MD5 -> CfgOutcome.ALREADY
                md5 in KNOWN_SHIPPED_CFG_MD5S -> {
                    target.writeBytes(SOUND_BLASTER_CFG_BYTES)
                    CfgOutcome.APPLIED
                }
                else -> CfgOutcome.CUSTOM
            }
        } catch (e: Exception) {
            CfgOutcome.FAILED
        }
    }

    /** What one defaults-deploy run installed / skipped. */
    class DefaultsOutcome(
        /** Files copied from the defaults zip (names as in the zip). */
        @JvmField val installed: List<String>,
        /** Files skipped because the folder already has them — the mod's
         * copy wins on collision (compared case-insensitively: DOSBox's
         * drive is case-insensitive, so the mod's `PROFILE.INI` beats the
         * defaults' `profile.ini`). */
        @JvmField val skipped: List<String>,
    )

    /**
     * Installs Jesse's own Dune II files from [defaultsZip] into [folder].
     *
     * The mod bundle's files win on every collision: a file is only copied
     * when the folder does not already have it (case-insensitive, so
     * `profile.ini` never lands next to the mod's `PROFILE.INI`, and the
     * mod's `DUNE2.EXE` / `SCENA001.INI` / `INSTRUCTIONS.txt` are never
     * overwritten). Files already in the folder are reported as skipped,
     * not copied — so a re-deploy can never clobber a newer on-device save:
     * the saves (`_SAVE000–005.DAT`, `SAVEFAME.DAT`) land only on a fresh
     * folder, which is the only time the pre-seed runs.
     *
     * Entries are written verbatim (no DOS 8.3 renaming): Jesse's files are
     * already in their final DOS names, and the game opens them by those
     * names. Unsafe entries (absolute paths, `..`) are skipped.
     *
     * @return what was installed and what was skipped.
     */
    @Throws(IOException::class)
    fun installDefaults(defaultsZip: InputStream, folder: File): DefaultsOutcome {
        if (!folder.exists() && !folder.mkdirs()) {
            throw IOException("could not create " + folder.absolutePath)
        }
        // What the folder already has, as upper-case relative paths.
        val existing = HashSet<String>()
        folder.walkTopDown().forEach { file ->
            if (file.isFile) {
                existing.add(file.relativeTo(folder).path.uppercase(Locale.US))
            }
        }
        val installed = ArrayList<String>()
        val skipped = ArrayList<String>()
        var unpacked = 0L
        java.util.zip.ZipInputStream(defaultsZip).use { input ->
            var entry = input.nextEntry
            while (entry != null) {
                val name = entry.name
                if (!entry.isDirectory) {
                    val upper = name.uppercase(Locale.US)
                    if (upper in existing) {
                        skipped.add(name)
                    } else {
                        val out = resolveSafely(folder, name)
                        if (out == null) {
                            // No Log call here: android.util.Log is not
                            // mocked on the JVM unit tests, and the skip is
                            // already recorded in the returned list.
                            skipped.add(name)
                        } else {
                            val parent = out.parentFile
                            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                                throw IOException("could not create " + parent.absolutePath)
                            }
                            unpacked += copyStream(input, out)
                            if (unpacked > MAX_DEFAULTS_BYTES) {
                                throw IOException("the defaults archive unpacks to too much")
                            }
                            installed.add(name)
                            existing.add(upper)
                        }
                    }
                }
                input.closeEntry()
                entry = input.nextEntry
            }
        }
        return DefaultsOutcome(installed, skipped)
    }

    /** Opens the shipped defaults zip and installs it into [folder]. */
    fun installDefaults(context: Context, folder: File): DefaultsOutcome =
        context.assets.open(DEFAULTS_ASSET).use { input ->
            installDefaults(input, folder)
        }

    /** Refuse a defaults archive that unpacks to more than this (zip bomb). */
    private const val MAX_DEFAULTS_BYTES = 64L * 1024 * 1024

    /**
     * Maps an archive entry to a file inside the target folder, refusing
     * anything that would escape it. Mirrors `GameLibrary.resolveSafely`.
     */
    private fun resolveSafely(target: File, name: String): File? {
        val cleaned = name.replace('\\', '/')
        if (cleaned.startsWith("/") || cleaned.contains(":")) return null
        val parts = cleaned.split("/")
        val safe = StringBuilder()
        for (part in parts) {
            if (part.isEmpty() || part == ".") continue
            if (part == "..") return null
            if (safe.isNotEmpty()) safe.append('/')
            safe.append(part)
        }
        val out = File(target, safe.toString())
        val root = target.absolutePath
        if (!out.absolutePath.startsWith(root + File.separator)) return null
        return out
    }

    /** Copies one zip entry to [file]; @return the bytes written. */
    @Throws(IOException::class)
    private fun copyStream(input: InputStream, file: File): Long {
        var total = 0L
        FileOutputStream(file).use { out ->
            val buffer = ByteArray(16384)
            var n: Int
            while (input.read(buffer).also { n = it } > 0) {
                total += n
                out.write(buffer, 0, n)
            }
        }
        return total
    }


    /** The mod's own files — an import never overwrites these. */
    val MOD_FILES = listOf("DUNE2.EXE", "PROFILE.INI", "SCENA001.INI")

    /** How deep a picked folder is searched (same as [BundleFolder]). */
    private const val MAX_DEPTH = 3

    /** The hard minimum to even reach the menu. */
    const val MINIMUM_NOTE =
        "The game needs all 14 files above to boot — without DUNE.CFG it " +
            "refuses to run, and without SOUND.PAK / SCENARIO.PAK it exits " +
            "with an IO error."

    /** What the import found in the bundle folder. */
    class CheckResult(
        /** Required files still missing (upper-case names). */
        @JvmField val missing: List<String>,
        /** Optional files still missing (upper-case names). */
        @JvmField val optionalMissing: List<String>,
        /** Whether at least one REGION*.INI is present. */
        @JvmField val hasRegion: Boolean,
        /** Whether at least one SCEN*.INI is present. */
        @JvmField val hasScenario: Boolean,
    ) {
        /** True when the game can boot: everything required is present. */
        val isComplete: Boolean
            get() = missing.isEmpty()
    }

    /** What one import run copied. */
    class ImportOutcome(
        /** Data files copied into the bundle folder. */
        @JvmField val copied: List<String>,
        /** Warnings (skipped mod files, files that could not be copied). */
        @JvmField val warnings: List<String>,
    )

    /** @return the pre-seeded Dune bundle, or null when it is not installed yet. */
    fun findDuneBundle(library: GameLibrary): GameBundle? =
        library.list().firstOrNull { it.displayName == DUNE_DISPLAY_NAME }

    /** @return the bundle folder on disk for [bundle]. */
    fun bundleFolder(library: GameLibrary, bundle: GameBundle): File =
        File(library.gamesDir(), bundle.folder)

    /**
     * Checks which data files the bundle folder already has.
     *
     * The file names are compared upper-case: DOSBox runs on a case sensitive
     * file system here, and the installer stores everything upper-case.
     */
    fun check(folder: File): CheckResult {
        val present = folder.listFiles()
            ?.mapTo(HashSet()) { it.name.uppercase(Locale.US) }
            ?: HashSet()
        val missing = REQUIRED_FILES.filter { it !in present }
        val optionalMissing = OPTIONAL_FILES.filter { it !in present }
        val hasRegion = present.any { it.startsWith("REGION") && it.endsWith(".INI") }
        val hasScenario = present.any { it.startsWith("SCEN") && it.endsWith(".INI") }
        return CheckResult(missing, optionalMissing, hasRegion, hasScenario)
    }

    /**
     * Installs the shipped default `DUNE.CFG` when the bundle folder has none.
     *
     * `DUNE2.EXE` refuses to run without `DUNE.CFG` ("The setup program must
     * be run first."), and a player whose folder never had one run would be
     * stuck: the default is the Sound Blaster config (music Sound Blaster,
     * sound effects Sound Blaster, digitized samples Sound Blaster, extended
     * memory yes — the bytes SETUP.EXE itself writes for those choices, see
     * [SOUND_BLASTER_CFG_BYTES]), so the game boots with music and speech on
     * DOSBox. Jesse's own config selects the Roland Sound Canvas for music,
     * which DOSBox on Android cannot play (no MIDI synth) — that is why his
     * 1.0.0.3 build had speech but no music; an existing folder's config is
     * healed by [applySoundBlasterConfig] instead. A player-supplied
     * `DUNE.CFG` always wins: this only writes when the file is absent, and
     * a later import overwrites it with the player's own copy.
     *
     * @return true when the default was installed.
     */
    fun ensureDefaultCfg(context: Context, folder: File): Boolean {
        val target = File(folder, "DUNE.CFG")
        if (target.exists()) return false
        return try {
            if (!folder.exists() && !folder.mkdirs()) return false
            context.assets.open(DEFAULT_CFG_ASSET).use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out) }
            }
            Log.i(TAG, "installed the default DUNE.CFG")
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not install the default DUNE.CFG", e)
            false
        }
    }

    /** Human-readable list of what is still missing, for the dialog/toast. */
    fun missingText(result: CheckResult): String {
        return result.missing.joinToString(", ")
    }

    /**
     * Asks the user for their Dune II folder.
     *
     * `ACTION_OPEN_DOCUMENT_TREE` with persistable read permission, exactly
     * like [BundleFolder.pickFolder]: the app sees the chosen folder and
     * nothing else, and no storage permission is needed.
     */
    fun pickFolder(activity: Activity, requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
        try {
            activity.startActivityForResult(intent, requestCode)
        } catch (e: Exception) {
            Log.w(TAG, "no folder picker available", e)
        }
    }

    /**
     * Asks the user for individual Dune II data files, for files that are
     * scattered instead of sitting in one folder.
     */
    fun pickFiles(activity: Activity, requestCode: Int) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        intent.type = "*/*"
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            activity.startActivityForResult(intent, requestCode)
        } catch (e: Exception) {
            Log.w(TAG, "no file picker available", e)
        }
    }

    /**
     * Scans a picked folder for the Dune II data files.
     *
     * @return upper-case file name to document, for every wanted file found.
     */
    fun collectFromFolder(resolver: ContentResolver, treeUri: Uri): Map<String, Uri> {
        val found = LinkedHashMap<String, Uri>()
        try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            walk(resolver, treeUri, rootId, MAX_DEPTH, found)
        } catch (e: Exception) {
            Log.w(TAG, "could not read the folder", e)
        }
        return found
    }

    /** Reads one folder and its sub-folders (same shape as [BundleFolder]). */
    private fun walk(
        resolver: ContentResolver,
        treeUri: Uri,
        documentId: String,
        depth: Int,
        found: MutableMap<String, Uri>,
    ) {
        if (depth < 0) return
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        try {
            resolver.query(children, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2)
                    if (DocumentsContract.Document.MIME_TYPE_DIR == mime) {
                        walk(resolver, treeUri, id, depth - 1, found)
                        continue
                    }
                    val upper = name.uppercase(Locale.US)
                    if (!isWanted(upper)) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                    found.putIfAbsent(upper, uri)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "could not read a folder", e)
        }
    }

    /** Whether a file name is one of the data files (or a REGION/SCEN ini). */
    private fun isWanted(upper: String): Boolean {
        if (upper in REQUIRED_FILES || upper in OPTIONAL_FILES) return true
        if (upper in MOD_FILES) return true // reported as skipped, not copied
        if (upper.startsWith("REGION") && upper.endsWith(".INI")) return true
        if (upper.startsWith("SCEN") && upper.endsWith(".INI")) return true
        return false
    }

    /**
     * Copies the picked files into the bundle folder.
     *
     * Copy, don't move — the player's folder stays untouched. File names are
     * stored upper-case, as the installer does. The mod files are never
     * overwritten: a user-supplied `DUNE2.EXE` is backed up as `DUNE2.ORG`
     * for reference, and `PROFILE.INI` / `SCENA001.INI` are skipped with a
     * warning. The import is idempotent: re-running it re-copies and
     * re-validates.
     */
    @Throws(IOException::class)
    fun importFiles(
        resolver: ContentResolver,
        found: Map<String, Uri>,
        target: File,
    ): ImportOutcome {
        val copied = ArrayList<String>()
        val warnings = ArrayList<String>()
        if (!target.exists() && !target.mkdirs()) {
            throw IOException("could not create " + target.absolutePath)
        }
        for ((name, uri) in found) {
            when (name) {
                "DUNE2.EXE" -> {
                    // The mod's patched exe wins; keep the player's exe as a
                    // reference copy instead of overwriting it.
                    try {
                        resolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(File(target, "DUNE2.ORG")).use { out ->
                                input.copyTo(out)
                            }
                        }
                        warnings.add(
                            "Your own DUNE2.EXE was ignored — the mod's patched exe is used " +
                                "(yours is kept as DUNE2.ORG)."
                        )
                    } catch (e: Exception) {
                        warnings.add("Could not back up your DUNE2.EXE: " + e.message)
                    }
                }
                "PROFILE.INI", "SCENA001.INI" -> {
                    warnings.add("Your own $name was ignored — the mod's copy is used.")
                }
                else -> {
                    if (!isPlainName(name)) {
                        warnings.add("Skipped unsafe file name: $name")
                        continue
                    }
                    try {
                        resolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(File(target, name)).use { out ->
                                input.copyTo(out)
                            }
                        } ?: throw IOException("the file could not be opened")
                        copied.add(name)
                    } catch (e: Exception) {
                        warnings.add("Could not copy $name: " + e.message)
                    }
                }
            }
        }
        return ImportOutcome(copied, warnings)
    }

    /**
     * A picked file's display name, upper-cased, for the files-picker path.
     * Returns null when the name is not a Dune II data file.
     */
    fun wantedName(displayName: String?): String? {
        if (displayName == null) return null
        val upper = displayName.uppercase(Locale.US)
        return if (isWanted(upper)) upper else null
    }

    /** Only a plain file name (no separators) may land in the bundle folder. */
    private fun isPlainName(name: String): Boolean =
        name.isNotEmpty() && '/' !in name && '\\' !in name && name != "." && name != ".."

    /** Opens a stream for one picked document. */
    @Throws(IOException::class)
    fun open(resolver: ContentResolver, uri: Uri): InputStream =
        resolver.openInputStream(uri) ?: throw IOException("the file could not be opened")

    /**
     * Shows the import checklist: what is present, what is still missing, and
     * what to do next. [onPickAgain] re-opens the folder picker, [onPickFiles]
     * the files picker; [onDone] runs when the player dismisses the dialog
     * with a complete set.
     */
    fun showChecklist(
        context: Context,
        result: CheckResult,
        onPickAgain: () -> Unit,
        onPickFiles: () -> Unit,
        onDone: () -> Unit,
    ) {
        val text = StringBuilder()
        if (result.isComplete) {
            text.append("All Dune II data files are present — ready to play.")
        } else {
            text.append("Still missing: ").append(missingText(result)).append(".\n\n")
            text.append(MINIMUM_NOTE)
            text.append("\n\nPick your Dune II folder again to add the missing files.")
        }
        if (result.optionalMissing.isNotEmpty()) {
            text.append("\n\nOptional, not needed to play: ")
            text.append(result.optionalMissing.joinToString(", "))
            text.append(".")
        }
        val builder = AlertDialog.Builder(context)
            .setTitle("Dune II data files")
            .setMessage(text.toString())
            .setCancelable(false)
        if (result.isComplete) {
            builder.setPositiveButton("Play") { _, _ -> onDone() }
        } else {
            builder.setPositiveButton("Pick folder") { _, _ -> onPickAgain() }
            builder.setNeutralButton("Pick files") { _, _ -> onPickFiles() }
            builder.setNegativeButton("Later", null)
        }
        builder.show()
    }
}
