package me.aqnya.nekosu.data

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import me.aqnya.nekosu.R
import java.io.File

private const val TAG = "NekoSU/LogExport"

enum class LogAction { Save, Share }

sealed interface LogExportState {
    data object Idle : LogExportState

    data object Collecting : LogExportState

    data object Saving : LogExportState

    data class ConfirmPartial(
        val file: File,
        val action: LogAction,
        val missing: Int,
    ) : LogExportState

    data class Notice(
        val title: String,
        val message: String,
    ) : LogExportState
}

object LogExportCoordinator {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var state by mutableStateOf<LogExportState>(LogExportState.Idle)
        internal set

    fun start(
        context: Context,
        action: LogAction,
    ) {
        if (state is LogExportState.Collecting || state is LogExportState.Saving) {
            Log.d(TAG, "start skipped state=$state")
            return
        }
        val app = LanguageSettings.localize(context.applicationContext)
        Log.d(TAG, "start action=$action")
        state = LogExportState.Collecting
        scope.launch {
            try {
                val result = Bugreport.build(app)
                Log.d(
                    TAG,
                    "build done rooted=${result.rooted} missing=${result.missing.size} bytes=${result.file.length()}",
                )
                if (result.rooted) {
                    deliver(app, action, result.file, noRoot = false)
                } else {
                    state = LogExportState.ConfirmPartial(result.file, action, result.missing.size)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "collect failed", e)
                state = LogExportState.Notice(app.getString(R.string.log_failed), errorText(app, e))
            }
        }
    }

    fun confirm(context: Context) {
        val pending = state as? LogExportState.ConfirmPartial ?: return
        Log.d(TAG, "confirm action=${pending.action} bytes=${pending.file.length()}")
        state = LogExportState.Saving
        deliver(LanguageSettings.localize(context.applicationContext), pending.action, pending.file, noRoot = true)
    }

    fun cancelPartial() {
        if (state !is LogExportState.ConfirmPartial) return
        Log.d(TAG, "cancel partial export")
        state = LogExportState.Idle
    }

    fun dismiss() {
        if (state is LogExportState.Notice) state = LogExportState.Idle
    }

    private fun deliver(
        app: Context,
        action: LogAction,
        file: File,
        noRoot: Boolean,
    ) {
        if (!file.isFile || file.length() == 0L) {
            Log.e(TAG, "report file missing path=${file.absolutePath}")
            state =
                LogExportState.Notice(
                    app.getString(R.string.log_failed),
                    app.getString(R.string.log_file_missing),
                )
            return
        }
        state = LogExportState.Saving
        when (action) {
            LogAction.Save -> {
                scope.launch {
                    val path =
                        try {
                            LogExport.save(app, file, file.name)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            Log.e(TAG, "save to downloads failed", e)
                            state =
                                LogExportState.Notice(
                                    app.getString(R.string.log_failed),
                                    app.getString(R.string.log_export_failed, e.message ?: e.javaClass.simpleName),
                                )
                            return@launch
                        }
                    Log.d(TAG, "saved path=$path bytes=${file.length()}")
                    file.delete()
                    state =
                        LogExportState.Notice(
                            app.getString(R.string.log_saved),
                            app.getString(
                                if (noRoot) R.string.log_saved_no_root else R.string.log_saved_message,
                                path,
                            ),
                        )
                }
            }

            LogAction.Share -> {
                try {
                    val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                    val send =
                        Intent(Intent.ACTION_SEND).apply {
                            type = "application/gzip"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    app.startActivity(
                        Intent.createChooser(send, app.getString(R.string.send_log)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        },
                    )
                    state = LogExportState.Idle
                } catch (e: Throwable) {
                    Log.e(TAG, "share failed", e)
                    state = LogExportState.Notice(app.getString(R.string.log_failed), errorText(app, e))
                }
            }
        }
    }

    private fun errorText(
        app: Context,
        e: Throwable,
    ): String =
        when (e) {
            is ShellTimeoutException -> e.message ?: app.getString(R.string.log_failed)
            is BugreportException -> e.message ?: app.getString(R.string.log_failed)
            else -> e.message ?: e.javaClass.simpleName
        }
}
