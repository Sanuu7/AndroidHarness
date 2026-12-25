package com.androidharness.app.data

import android.app.NotificationManager
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Daily backups through the real worker, into a folder served by the app's own documents provider. */
@RunWith(AndroidJUnit4::class)
class AutoBackupDeviceTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container
    private val name = "auto-backup-test-${System.nanoTime()}"
    private val authority = "${c.appContext.packageName}.workspace.documents"
    private lateinit var saved: AutoBackupState
    private lateinit var folder: File
    private lateinit var tree: Uri
    private lateinit var chat: String

    @Before fun setUp(): Unit = runBlocking {
        c.settings.setRunInBackground(true)
        saved = c.autoBackup.state.value
        val cursor = c.appContext.contentResolver.query(DocumentsContract.buildRootsUri(authority),
            arrayOf(DocumentsContract.Root.COLUMN_DOCUMENT_ID), null, null, null)!!
        val root = cursor.use { it.moveToFirst(); it.getString(0) }
        folder = File(c.workspace.appPrivateRoot, name).apply { mkdirs() }
        tree = DocumentsContract.buildTreeDocumentUri(authority, "$root/$name")
        chat = c.sessions.createSession("app").also {
            c.sessions.addMessage(it, com.androidharness.app.core.ChatMessage(role = com.androidharness.app.core.Role.USER, text = "Keep me safe"))
        }
        c.autoBackup.update { AutoBackupState(enabled = true, folder = tree.toString(), keep = 3) }
    }

    @After fun tearDown(): Unit = runBlocking {
        c.autoBackup.setEnabled(false)
        c.autoBackup.update { saved }
        c.autoBackup.startWaiting()
        c.sessions.session(chat)?.let { c.sessions.deleteSession(it) }
        folder.deleteRecursively()
        c.appContext.getSystemService(NotificationManager::class.java).cancel(AutoBackup.NOTIFICATION_ID)
    }

    private suspend fun backUp(): AutoBackupState {
        c.autoBackup.backUpNow()
        return withTimeout(60000) {
            while (c.autoBackup.state.value.isDue(System.currentTimeMillis()) || c.autoBackup.working.value) delay(50)
            c.autoBackup.state.value
        }
    }

    @Test fun savesARestorableFileAndPlansTheNextDay(): Unit = runBlocking {
        val done = backUp()
        assertNull(done.lastError)
        assertNotNull(done.lastSuccessAt)
        assertNull(done.partial)
        assertTrue(done.nextRunAt!! > System.currentTimeMillis())
        assertEquals(1, folder.list()!!.size)
        val preview = c.chatBackup.prepareImport(Uri.parse(done.files.single()))
        assertTrue(preview.chats.any { it.info.id == chat })
    }

    @Test fun prunesOnlyItsOwnOldFiles(): Unit = runBlocking {
        val mine = File(folder, "androidharness-auto-2020-01-01-0200.harnessbackup").apply { writeText("not made by this feature") }
        val first = backUp().files.single()
        repeat(3) { delay(1100); backUp() }
        val state = c.autoBackup.state.value
        assertEquals(3, state.files.size)
        assertFalse(first in state.files)
        assertEquals("not made by this feature", mine.readText())
        assertEquals(4, folder.list()!!.size)
    }

    @Test fun aMissedBackupStartsWhenTheAppOpens(): Unit = runBlocking {
        c.autoBackup.update { it.copy(nextRunAt = System.currentTimeMillis() - 8 * 3_600_000) }
        c.autoBackup.startWaiting()
        withTimeout(60000) { while (c.autoBackup.state.value.lastSuccessAt == null) delay(50) }
        assertEquals(1, folder.list()!!.size)
    }

    @Test fun withBackgroundRunningOffADueBackupWaits(): Unit = runBlocking {
        try {
            c.settings.setRunInBackground(false)
            c.runtimePolicy.state.first { it.ready && !it.canRun }
            c.autoBackup.backUpNow()
            delay(3000)
            assertTrue(c.autoBackup.state.value.isDue(System.currentTimeMillis()))
            assertEquals(0, folder.list()!!.size)
        } finally { c.settings.setRunInBackground(true) }
        // Being allowed to run again starts it, the same as opening the app.
        withTimeout(60000) { while (c.autoBackup.state.value.lastSuccessAt == null) delay(50) }
        assertEquals(1, folder.list()!!.size)
    }

    @Test fun aRemovedFolderIsReportedAndKeepsTheOldRecord(): Unit = runBlocking {
        val notifications = c.appContext.getSystemService(NotificationManager::class.java)
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .grantRuntimePermission(c.appContext.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val before = backUp()
        assertTrue(notifications.activeNotifications.none { it.id == AutoBackup.NOTIFICATION_ID })
        folder.deleteRecursively()
        val failed = backUp()
        assertEquals(AutoBackupState.ERROR_FOLDER, failed.lastError)
        assertEquals(before.lastSuccessAt, failed.lastSuccessAt)
        assertEquals(before.files, failed.files)
        assertTrue(failed.nextRunAt!! > System.currentTimeMillis())
        withTimeout(10000) { while (notifications.activeNotifications.none { it.id == AutoBackup.NOTIFICATION_ID }) delay(50) }
    }

    @Test fun aHalfWrittenFileFromAKilledRunIsCleanedUp(): Unit = runBlocking {
        val half = DocumentsContract.createDocument(c.appContext.contentResolver,
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), "application/octet-stream", "half.harnessbackup")!!
        c.autoBackup.update { it.copy(partial = half.toString()) }
        backUp()
        assertFalse(File(folder, "half.harnessbackup").exists())
        assertEquals(1, folder.list()!!.size)
    }
}
