package io.github.tebben.kist.core.engine.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.IsoFields

/** One photo or file a folder-backup version needs: its name in `media/` and its size there. */
data class BackupFileRef(val name: String, val size: Long) {
    companion object {
        fun encode(files: List<BackupFileRef>): ByteArray =
            files.joinToString("") { "${it.name}\t${it.size}\n" }.toByteArray(Charsets.UTF_8)

        /** Refuses any name that could land outside `media/`. */
        fun decode(bytes: ByteArray): List<BackupFileRef> = bytes.toString(Charsets.UTF_8).lineSequence()
            .filter { it.isNotEmpty() }
            .map { line ->
                val name = BackupArchive.mediaFileName(BackupArchive.MEDIA_PREFIX + line.substringBefore('\t'))
                val size = line.substringAfter('\t', "").toLongOrNull()
                if (name == null || size == null || size < 0) throw BackupException.Corrupt("bad file list")
                BackupFileRef(name, size)
            }
            .toList()
    }
}

/**
 * Names and keys of a folder backup (ADR 0031):
 *
 * ```
 * Kist backup/
 *   key.kistkey                                   the random folder key, sealed with the passphrase
 *   files/<32 hex>.kistfile                       one encrypted photo or file, written once
 *   kist-2026-12-22-031500-<bytes>.kistversion    database, settings and the list of files, one per run
 *                                                 (`-hand` before the dot when the user made it)
 * ```
 *
 * The version's own size is in its name, so one cut short by a crash or a full disk never counts as a backup.
 */
object FolderBackup {
    const val KEY_FILE = "key.kistkey"
    const val FILES_FOLDER = "files"
    const val VERSION_CONTEXT = "version"
    private const val FOLDER_KEY_BYTES = 32

    private val NAME_LABEL = "kist-folder v1 name".toByteArray(Charsets.US_ASCII)
    private val STORED_NAME = Regex("[0-9a-f]{32}\\.kistfile")
    private val VERSION_NAME = Regex("kist-([0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]{6})-([0-9]{1,18})(-hand)?\\.kistversion")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

    fun newFolderKey(random: SecureRandom = SecureRandom()): ByteArray = ByteArray(FOLDER_KEY_BYTES).also(random::nextBytes)

    /** [folderKey] sealed with [passphrase]: the only way back in from another phone. */
    fun sealKey(folderKey: ByteArray, passphrase: CharArray, iterations: Int = BackupCrypto.DEFAULT_ITERATIONS): ByteArray {
        val out = ByteArrayOutputStream()
        EncryptedBackupOutputStream.open(out, passphrase, iterations, chunkSize = 1024).use { it.write(folderKey) }
        return out.toByteArray()
    }

    fun openKey(sealed: ByteArray, passphrase: CharArray): ByteArray {
        val key = EncryptedBackupInputStream.open(ByteArrayInputStream(sealed), passphrase).use(InputStream::readBytes)
        if (key.size != FOLDER_KEY_BYTES) throw BackupException.Corrupt("bad key file")
        return key
    }

    /**
     * Where [file] is stored. Kist never changes a media file and never reuses a name, so name and size stand for the
     * content without reading it. Keyed, so the folder does not give away when photos were taken.
     */
    fun storedName(folderKey: ByteArray, file: BackupFileRef): String =
        BackupCrypto.hmacSha256(folderKey, NAME_LABEL + "${file.name}\t${file.size}".toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { "%02x".format(it.toInt() and 0xFF) } + ".kistfile"

    fun isStoredName(name: String): Boolean = STORED_NAME.matches(name)

    fun versionName(at: LocalDateTime, bytes: Long, byHand: Boolean = false): String =
        "kist-${at.format(STAMP)}-$bytes${if (byHand) "-hand" else ""}.kistversion"

    fun parseVersion(name: String): FolderBackupVersion? {
        val match = VERSION_NAME.matchEntire(name) ?: return null
        val at = try {
            LocalDateTime.parse(match.groupValues[1], STAMP)
        } catch (_: DateTimeParseException) {
            return null
        }
        return FolderBackupVersion(name, at, match.groupValues[2].toLong(), match.groupValues[3].isNotEmpty())
    }
}

/** A version in the folder, as far as its name tells. */
data class FolderBackupVersion(val name: String, val at: LocalDateTime, val bytes: Long, val byHand: Boolean = false)

/**
 * Which versions stay: all made by hand, until the user deletes them, and of the automatic ones every one of the
 * newest day, the last of 7 days, and the last of 4 weeks.
 */
object FolderBackupRetention {
    const val DAYS = 7
    const val WEEKS = 4

    /** Counts days and weeks that have a version, so a phone left in a drawer does not lose its old backups. */
    fun keep(versions: List<FolderBackupVersion>): Set<FolderBackupVersion> {
        val newestFirst = versions.filterNot { it.byHand }.sortedWith(compareByDescending<FolderBackupVersion> { it.at }.thenByDescending { it.name })
        val byDay = newestFirst.groupBy { it.at.toLocalDate() }.values
        val byWeek = newestFirst.groupBy { it.at.toLocalDate().isoWeek() }.values
        return buildSet {
            versions.filterTo(this) { it.byHand }
            byDay.firstOrNull()?.let(::addAll)
            byDay.take(DAYS).forEach { add(it.first()) }
            byWeek.take(WEEKS).forEach { add(it.first()) }
        }
    }

    private fun LocalDate.isoWeek(): Pair<Int, Int> =
        get(IsoFields.WEEK_BASED_YEAR) to get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
}
