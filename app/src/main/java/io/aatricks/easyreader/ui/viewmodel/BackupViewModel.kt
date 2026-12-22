package io.aatricks.easyreader.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.aatricks.easyreader.R
import io.aatricks.easyreader.data.backup.LibraryBackupManager
import io.aatricks.easyreader.data.backup.SettingsBackupManager
import io.aatricks.easyreader.work.LibraryUpdateWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val settingsBackupManager: SettingsBackupManager,
    private val libraryBackupManager: LibraryBackupManager
) : ViewModel() {

    sealed interface OpStatus {
        data object Idle : OpStatus
        data object InProgress : OpStatus
        data class Success(val message: String) : OpStatus
        data class Error(val message: String) : OpStatus
    }

    private val _status = MutableStateFlow<OpStatus>(OpStatus.Idle)
    val status: StateFlow<OpStatus> = _status.asStateFlow()

    fun exportSettings(uri: Uri) {
        runOp {
            settingsBackupManager.exportTo(uri)
                .fold(
                    onSuccess = { OpStatus.Success(appContext.getString(R.string.backup_settings_exported)) },
                    onFailure = { OpStatus.Error(it.userMessage(R.string.backup_settings_export_failed)) }
                )
        }
    }

    fun importSettings(uri: Uri) {
        runOp {
            settingsBackupManager.importFrom(uri)
                .fold(
                    onSuccess = { OpStatus.Success(appContext.getString(R.string.backup_settings_restored)) },
                    onFailure = { OpStatus.Error(it.userMessage(R.string.backup_settings_import_failed)) }
                )
        }
    }

    fun exportLibrary(uri: Uri) {
        runOp {
            libraryBackupManager.exportTo(uri)
                .fold(
                    onSuccess = { count -> OpStatus.Success(quantity(R.plurals.backup_library_exported, count)) },
                    onFailure = { OpStatus.Error(it.userMessage(R.string.backup_library_export_failed)) }
                )
        }
    }

    fun importLibrary(uri: Uri) {
        runOp {
            libraryBackupManager.importFrom(uri)
                .fold(
                    onSuccess = { summary ->
                        // Imported items keep the totalChapters/hasUpdates copied from the
                        // backup, and their old lastRead/dateAdded would normally exclude them
                        // from the periodic update check. Kick off a one-off forced refresh so
                        // freshly restored finished series surface their NEW pills.
                        if (summary.imported > 0) {
                            LibraryUpdateWorker.runOnce(appContext)
                        }
                        val parts = buildList {
                            add(appContext.getString(R.string.backup_imported, summary.imported))
                            if (summary.duplicates > 0) {
                                add(quantity(R.plurals.backup_duplicates, summary.duplicates))
                            }
                            if (summary.invalid > 0) add(appContext.getString(R.string.backup_invalid, summary.invalid))
                        }
                        OpStatus.Success(parts.joinToString(" · "))
                    },
                    onFailure = { OpStatus.Error(it.userMessage(R.string.backup_library_import_failed)) }
                )
        }
    }

    fun ackStatus() {
        _status.value = OpStatus.Idle
    }

    private fun runOp(block: suspend () -> OpStatus) {
        _status.value = OpStatus.InProgress
        viewModelScope.launch {
            _status.value = runCatching { block() }.getOrElse {
                OpStatus.Error(it.userMessage(R.string.backup_failed))
            }
        }
    }

    private fun Throwable.userMessage(@StringRes fallback: Int): String =
        message?.takeIf { it.isNotBlank() } ?: appContext.getString(fallback)

    private fun quantity(@PluralsRes id: Int, count: Int): String =
        appContext.resources.getQuantityString(id, count, count)
}
