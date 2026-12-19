package io.github.tebben.kist.ui.engine

import android.content.Context
import android.net.Uri
import io.github.tebben.kist.core.data.MarkdownVaultExporter
import io.github.tebben.kist.core.data.SafExportFolder
import io.github.tebben.kist.core.model.EuropeanFormat
import io.github.tebben.kist.core.model.KistClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.format.DateTimeFormatter

/** The last plain export made on this phone (kept locally). */
data class LastPlainExportInfo(val atIso: String, val memoryCount: Int, val mediaCount: Int, val bytes: Long)

/**
 * Runs the plain Markdown + media export (ADR 0024) on the app scope, like [BackupController], so closing Local
 * Engine does not stop it. Reuses the backup dialogs for progress and the result: [state] only ever holds
 * [BackupUiState.Idle], [BackupUiState.Working], [BackupUiState.Done] or [BackupUiState.Failed].
 */
class PlainExportController(
    private val context: Context,
    private val exporter: MarkdownVaultExporter,
    private val scope: CoroutineScope
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    private val _lastExport = MutableStateFlow(readLast())
    val lastExport: StateFlow<LastPlainExportInfo?> = _lastExport.asStateFlow()

    private val isDev: Boolean get() = context.packageName.endsWith(".debug")

    fun dismiss() {
        if (_state.value is BackupUiState.Working) return
        _state.value = BackupUiState.Idle
    }

    /** The user picked a folder (`ACTION_OPEN_DOCUMENT_TREE`); Kist makes one new folder inside it. */
    fun onFolderPicked(treeUri: Uri?) {
        if (treeUri == null) return
        if (_state.value is BackupUiState.Working) return
        val title = "Exporting Markdown"
        _state.value = BackupUiState.Working(title, "READING VAULT", null)
        val now = KistClock.now()
        val folderName = (if (isDev) "Kist Dev export " else "Kist export ") + now.format(FOLDER_STAMP)
        scope.launch {
            try {
                // Granted for this export only; nothing keeps access to the user's folder afterwards.
                val target = SafExportFolder.fromTree(context.contentResolver, treeUri)
                var lastPercent = -1
                val result = exporter.export(
                    target = target,
                    folderName = folderName,
                    exportedAt = now.format(STAMP),
                    today = KistClock.today(),
                    appName = if (isDev) "Kist Dev" else "Kist"
                ) { done, total ->
                    val fraction = if (total == 0) 1f else done.toFloat() / total
                    val percent = (fraction * 100).toInt()
                    if (percent != lastPercent) {
                        lastPercent = percent
                        _state.value = BackupUiState.Working(title, "$done / $total MEMORIES", fraction)
                    }
                }
                val info = LastPlainExportInfo(now.format(ISO), result.memoryCount, result.mediaCount, result.bytes)
                saveLast(info)
                _state.value = BackupUiState.Done(
                    title = "Export saved",
                    message = buildString {
                        append("${result.memoryCount} memories and ${result.mediaCount} files, ")
                        append("${EuropeanFormat.formatBytes(result.bytes)}, in the folder \"$folderName\". ")
                        if (result.missingMediaCount > 0) {
                            append("${result.missingMediaCount} files were no longer on this phone; their notes say so. ")
                        }
                        append("It is not encrypted: anyone with the folder can read it.")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val reason = when (e) {
                    is IOException -> "Could not write to that folder (${e.message ?: "I/O error"})."
                    is SecurityException -> "Kist was not allowed to write to that folder."
                    else -> "Something went wrong (${e.javaClass.simpleName})."
                }
                _state.value = BackupUiState.Failed("Export failed", "$reason Nothing was left behind.")
            }
        }
    }

    private fun readLast(): LastPlainExportInfo? {
        val at = prefs.getString(KEY_AT, null) ?: return null
        return LastPlainExportInfo(at, prefs.getInt(KEY_COUNT, 0), prefs.getInt(KEY_MEDIA, 0), prefs.getLong(KEY_BYTES, 0L))
    }

    private fun saveLast(info: LastPlainExportInfo) {
        prefs.edit()
            .putString(KEY_AT, info.atIso)
            .putInt(KEY_COUNT, info.memoryCount)
            .putInt(KEY_MEDIA, info.mediaCount)
            .putLong(KEY_BYTES, info.bytes)
            .apply()
        _lastExport.value = info
    }

    companion object {
        private const val PREFS_NAME = "kist_plain_export"
        private const val KEY_AT = "last_at"
        private const val KEY_COUNT = "last_memories"
        private const val KEY_MEDIA = "last_files"
        private const val KEY_BYTES = "last_bytes"
        private val FOLDER_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm")
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
    }
}
