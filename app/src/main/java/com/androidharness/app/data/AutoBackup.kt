package com.androidharness.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.androidharness.app.AppContainer
import com.androidharness.app.AppNotifications
import com.androidharness.app.BackgroundExecutionDisabled
import com.androidharness.app.HarnessApp
import com.androidharness.app.MainActivity
import com.androidharness.app.R
import com.androidharness.app.automation.AutomationManager.Companion.nextDaily
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class AutoBackupState(
    val enabled: Boolean = false,
    /** Tree uri of the folder the user picked. */
    val folder: String? = null,
    /** Minutes after midnight. */
    val time: Int = 2 * 60,
    val keep: Int = 7,
    /** Stays in the past while a due backup has not been attempted yet. */
    val nextRunAt: Long? = null,
    val lastSuccessAt: Long? = null,
    /** One of the ERROR_ values, or the message of an unexpected error. */
    val lastError: String? = null,
    /** Documents this feature wrote to [folder], oldest first. Nothing else is ever deleted. */
    val files: List<String> = emptyList(),
    /** A document being written. Still set at the next start only if the app was killed midway. */
    val partial: String? = null,
) {
    fun isDue(now: Long): Boolean = enabled && folder != null && nextRunAt != null && nextRunAt <= now

    /** A due backup stays due; otherwise follows the chosen time, also after a time zone or clock change. */
    fun rescheduled(now: ZonedDateTime): AutoBackupState = when {
        !enabled -> copy(nextRunAt = null)
        isDue(now.toInstant().toEpochMilli()) -> this
        else -> copy(nextRunAt = nextDaily(time / 60, time % 60, now))
    }

    companion object {
        const val ERROR_FOLDER = "folder"
        const val ERROR_TIMEOUT = "timeout"
        val KEEP_CHOICES = listOf(3, 7, 14, 30)
    }
}

/** Daily chat backups to a folder the user picked. Device specific, so it is not part of [AppSettings] or any backup. */
class AutoBackup(private val c: AppContainer) {
    private val context = c.appContext
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val work by lazy { WorkManager.getInstance(context) }
    private val running = Mutex()
    private val mutable = MutableStateFlow(
        prefs.getString(KEY, null)?.let { saved -> runCatching { json.decodeFromString<AutoBackupState>(saved) }.getOrNull() } ?: AutoBackupState())
    val state = mutable.asStateFlow()
    private val mutableWorking = MutableStateFlow(false)
    val working = mutableWorking.asStateFlow()

    internal fun update(change: (AutoBackupState) -> AutoBackupState) = synchronized(this) {
        mutable.update(change)
        prefs.edit { putString(KEY, json.encodeToString(AutoBackupState.serializer(), mutable.value)) }
    }

    /** False for the app's own storage, which Android deletes together with the app. */
    fun accepts(folder: Uri): Boolean = folder.authority != "${context.packageName}.workspace.documents"

    /** Remembers the picked folder and turns daily backups on. */
    fun enable(folder: Uri) {
        context.contentResolver.takePersistableUriPermission(folder,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        update {
            val same = it.folder == folder.toString()
            it.copy(enabled = true, folder = folder.toString(), lastError = null,
                files = if (same) it.files else emptyList(), partial = if (same) it.partial else null)
        }
        reschedule()
    }

    fun setEnabled(enabled: Boolean) {
        update { it.copy(enabled = enabled, nextRunAt = null, lastError = null) }
        reschedule()
    }

    fun setTime(minutes: Int) {
        require(minutes in 0..1439)
        update { it.copy(time = minutes, nextRunAt = null) }
        reschedule()
    }

    fun setKeep(count: Int) {
        require(count > 0)
        update { it.copy(keep = count) }
    }

    fun backUpNow() {
        if (!state.value.enabled) return
        update { it.copy(nextRunAt = System.currentTimeMillis()) }
        startDue(manual = true)
    }

    /** Keeps the daily job in step with the chosen time and starts a backup that is still waiting. */
    fun startWaiting() {
        val before = state.value
        if (!before.enabled) return
        if (before.isDue(System.currentTimeMillis())) startDue(manual = false)
        else if (before.rescheduled(ZonedDateTime.now()) != before) reschedule()
    }

    private fun startDue(manual: Boolean) {
        work.enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<AutoBackupWorker>().setInputData(workDataOf(AutoBackupWorker.KEY_MANUAL to manual)).build())
    }

    private fun reschedule() {
        update { it.rescheduled(ZonedDateTime.now()) }
        val next = state.value.nextRunAt
        if (next == null) {
            work.cancelUniqueWork(WORK_DAILY)
            work.cancelUniqueWork(WORK_NOW)
        } else {
            work.enqueueUniquePeriodicWork(WORK_DAILY, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<AutoBackupWorker>(24, TimeUnit.HOURS).setNextScheduleTimeOverride(next).build())
        }
    }

    /** Makes the due backup, if there is one. Returns the error when it failed. */
    internal suspend fun runDue(): String? = running.withLock {
        val start = state.value
        if (!start.isDue(System.currentTimeMillis())) {
            if (start.enabled) reschedule()
            return@withLock null
        }
        mutableWorking.value = true
        try {
            withContext(Dispatchers.IO) { backUp(Uri.parse(start.folder)) }
            finish(null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: FolderUnavailable) {
            finish(AutoBackupState.ERROR_FOLDER)
        } catch (e: Throwable) {
            finish(e.message ?: e.javaClass.simpleName)
        } finally {
            mutableWorking.value = false
        }
    }

    /** Records the outcome and moves on to the next day, so a failing backup cannot repeat all night. */
    internal fun finish(error: String?): String? {
        update {
            it.copy(nextRunAt = null, lastError = error,
                lastSuccessAt = if (error == null) System.currentTimeMillis() else it.lastSuccessAt)
        }
        reschedule()
        return error
    }

    private suspend fun backUp(folder: Uri) {
        val resolver = context.contentResolver
        state.value.partial?.let { left ->
            runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(left)) }
            update { it.copy(partial = null) }
        }
        val granted = !accepts(folder) || resolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }
        val directory = DocumentFile.fromTreeUri(context, folder)
        if (!granted || directory == null || !directory.isDirectory) throw FolderUnavailable()
        val target = DocumentsContract.createDocument(resolver, directory.uri, "application/octet-stream", fileName(LocalDateTime.now()))
            ?: throw FolderUnavailable()
        update { it.copy(partial = target.toString()) }
        try {
            c.chatBackup.exportTo(target)
        } catch (e: Throwable) {
            // exportTo already deleted the half-written file.
            update { it.copy(partial = null) }
            throw e
        }
        update {
            it.copy(partial = null, files = if (it.folder == folder.toString()) it.files + target.toString() else it.files)
        }
        prune()
    }

    private fun prune() {
        val extra = state.value.let { it.files.dropLast(it.keep) }
        val gone = extra.filter { file ->
            val uri = Uri.parse(file)
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false) ||
                DocumentFile.fromSingleUri(context, uri)?.exists() != true
        }.toSet()
        if (gone.isNotEmpty()) update { state -> state.copy(files = state.files.filterNot { it in gone }) }
    }

    fun errorText(error: String): String = when (error) {
        AutoBackupState.ERROR_FOLDER -> context.getString(R.string.auto_backup_error_folder)
        AutoBackupState.ERROR_TIMEOUT -> context.getString(R.string.auto_backup_error_timeout)
        else -> context.getString(R.string.auto_backup_error_other, error)
    }

    internal suspend fun notifyFailure(error: String) {
        // A cold start by WorkManager can get here before the notification setting is loaded.
        c.runtimePolicy.state.first { it.ready }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.auto_backup_title),
            NotificationManager.IMPORTANCE_DEFAULT))
        val text = errorText(error)
        val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        AppNotifications.post(context, NOTIFICATION_ID, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.auto_backup_failed_title))
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, NOTIFICATION_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build())
    }

    private class FolderUnavailable : Exception()

    companion object {
        private const val PREFS = "auto_backup"
        private const val KEY = "state"
        private const val WORK_DAILY = "auto-backup"
        private const val WORK_NOW = "auto-backup-now"
        private const val CHANNEL = "auto_backup"
        internal const val NOTIFICATION_ID = 0x4155_5442
        const val EXTRA_OPEN = "open_auto_backup"

        internal fun fileName(now: LocalDateTime): String = "androidharness-auto-" +
            now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.US)) + "." + ChatBackupArchive.EXTENSION

        /** Removing a workspace must not take away access to the same folder when backups go there. */
        internal fun usesFolder(context: Context, folder: Uri): Boolean {
            val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return false
            return runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<AutoBackupState>(saved) }.getOrNull()?.folder == folder.toString()
        }
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val c = (applicationContext as? HarnessApp)?.container ?: return Result.failure()
        val error = try {
            c.runtimePolicy.whileAllowed { c.autoBackup.runDue() }
        } catch (_: BackgroundExecutionDisabled) {
            // Still due, so opening the app starts it.
            return Result.success()
        } catch (e: CancellationException) {
            // Out of time: starting over would only run out of time again.
            if (stopReason == WorkInfo.STOP_REASON_TIMEOUT) withContext(NonCancellable) {
                c.autoBackup.finish(AutoBackupState.ERROR_TIMEOUT)
                c.autoBackup.notifyFailure(AutoBackupState.ERROR_TIMEOUT)
            }
            throw e
        }
        if (error != null && !(inputData.getBoolean(KEY_MANUAL, false) && c.runtimePolicy.state.value.visible)) {
            c.autoBackup.notifyFailure(error)
        }
        return Result.success()
    }

    companion object { const val KEY_MANUAL = "manual" }
}
