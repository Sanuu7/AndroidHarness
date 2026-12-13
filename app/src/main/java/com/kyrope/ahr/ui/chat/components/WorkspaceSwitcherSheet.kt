package com.kyrope.ahr.ui.chat.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kyrope.ahr.AppContainer
import com.kyrope.ahr.R
import com.kyrope.ahr.data.db.ProjectEntity
import com.kyrope.ahr.ui.common.AddWorkspaceDialog
import com.kyrope.ahr.ui.common.Button
import com.kyrope.ahr.ui.common.ExpressiveIconBadge
import com.kyrope.ahr.ui.common.ExpressiveIconButton
import com.kyrope.ahr.ui.common.ExpressiveListRow
import com.kyrope.ahr.ui.common.ExpressivePill
import com.kyrope.ahr.ui.common.ExpressiveSectionLabel
import com.kyrope.ahr.ui.common.ExpressiveSheetHeader
import com.kyrope.ahr.ui.common.workspaceKindIcon
import com.kyrope.ahr.ui.settings.SettingsExpressiveTheme
import com.kyrope.ahr.ui.theme.HarnessGlassModalBottomSheet as ModalBottomSheet
import com.kyrope.ahr.ui.theme.expressiveEffectsSpec
import com.kyrope.ahr.ui.theme.expressiveSpatialSpec
import com.kyrope.ahr.workspace.ChatWorkspaceGrant
import com.kyrope.ahr.workspace.ChatWorkspaceSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The workspace control of a chat, the file manager and the sidebar.
 *
 * A chat can connect any number of workspaces directly. One is primary; all
 * selected folders remain available to the chat's tools without a separate
 * project object.
 */
@Composable
fun WorkspaceSwitcher(
    container: AppContainer,
    sessionId: String?,
    currentWorkspaceId: String?,
    onSelect: (String) -> Unit,
    onSelection: (ChatWorkspaceSelection) -> Unit,
    onDismiss: () -> Unit,
    onError: (String) -> Unit,
    onManageWorkspaces: (() -> Unit)? = null,
    /** False where there is no chat at all, such as a workspace page: only switching is offered. */
    chatContext: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val workspaces by container.workspace.userProjects.collectAsStateWithLifecycle(initialValue = emptyList())
    val savedSelection by remember(sessionId) { container.workspace.selectionForChat(sessionId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val ownedWorkspace by remember(sessionId) {
        kotlinx.coroutines.flow.flow { emit(sessionId?.let { runCatching { container.workspace.ownedWorkspaceFor(it) }.getOrNull() }) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val visibleWorkspaces = remember(workspaces, ownedWorkspace) {
        (workspaces + listOfNotNull(ownedWorkspace)).distinctBy { it.id }
    }
    var adding by remember { mutableStateOf(false) }
    fun fail(e: Exception) = onError(e.message ?: context.getString(R.string.ui_could_not_add_workspace))
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) onDismiss() else scope.launch {
            try { onSelect(container.workspace.addPickedFolder(uri, activate = sessionId == null).id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { fail(e) }
            onDismiss()
        }
    }

    WorkspaceSwitcherSheet(
        workspaces = visibleWorkspaces,
        currentWorkspaceId = currentWorkspaceId,
        savedSelection = savedSelection,
        chat = chatContext,
        describe = container.workspace::describe,
        onSelect = { id -> onSelect(id); onDismiss() },
        onSave = { selection -> onSelection(selection); onDismiss() },
        onAddFolder = { adding = true },
        onManage = onManageWorkspaces?.let { { onDismiss(); it() } },
        onDismiss = onDismiss,
        onDelete = { workspace ->
            scope.launch {
                try { container.workspace.deleteProject(workspace) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { fail(e) }
            }
        },
    )
    if (adding) AddWorkspaceDialog(container, onDismiss = { adding = false },
        onPickSaf = { adding = false; picker.launch(null) }, onSelected = { onSelect(it); onDismiss() }, activateWorkspace = sessionId == null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkspaceSwitcherSheet(
    workspaces: List<ProjectEntity>,
    currentWorkspaceId: String?,
    savedSelection: ChatWorkspaceSelection?,
    chat: Boolean,
    describe: (ProjectEntity) -> com.kyrope.ahr.workspace.WorkspaceDescription,
    onSelect: (String) -> Unit,
    onSave: (ChatWorkspaceSelection) -> Unit,
    onAddFolder: () -> Unit,
    onManage: (() -> Unit)?,
    onDismiss: () -> Unit,
    onDelete: (ProjectEntity) -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val initial = savedSelection ?: currentWorkspaceId?.let { ChatWorkspaceSelection.single(it) }
    var draft by remember(initial?.primaryId, initial?.grants, workspaces) {
        mutableStateOf(initial ?: ChatWorkspaceSelection("", emptyList()))
    }
    var error by remember { mutableStateOf<String?>(null) }

    fun toggle(id: String) {
        val grants = if (draft.grants.any { it.projectId == id }) draft.grants.filterNot { it.projectId == id }
            else draft.grants + ChatWorkspaceGrant(id, true)
        val primary = if (draft.primaryId in grants.map { it.projectId }) draft.primaryId else grants.firstOrNull()?.projectId.orEmpty()
        draft = draft.copy(primaryId = primary, grants = grants)
    }

    SettingsExpressiveTheme {
        ModalBottomSheet(shape = com.kyrope.ahr.ui.theme.HarnessBottomSheetShape, dragHandle = null, onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()) {
                ExpressiveSheetHeader(
                    title = context.getString(R.string.wp_switch_title),
                    subtitle = context.getString(R.string.wp_switch_chat_sub),
                    closeLabel = context.getString(R.string.settings_action_close), onClose = onDismiss,
                )
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
                    itemsIndexed(workspaces, key = { _, it -> it.id }) { index, workspace ->
                        val grant = draft.grants.firstOrNull { it.projectId == workspace.id }
                        val current = workspace.id == currentWorkspaceId
                        ExpressiveListRow(index, workspaces.size, workspace.name,
                            subtitle = describe(workspace).kindLabel + " · " + context.getString(
                                if (describe(workspace).shellCapable) R.string.wp_full_shell else R.string.wp_file_tools),
                            selected = grant != null,
                            onClick = { if (chat) toggle(workspace.id) else onSelect(workspace.id) },
                            modifier = Modifier.animateItem(fadeInSpec = expressiveEffectsSpec(), placementSpec = expressiveSpatialSpec(), fadeOutSpec = expressiveEffectsSpec()),
                            leading = { ExpressiveIconBadge(workspaceKindIcon(workspace.kind), selected = grant != null) },
                            trailing = {
                                if (chat && grant != null) {
                                    ExpressiveIconButton(onClick = {
                                        val primary = draft.primaryId
                                        draft = draft.copy(primaryId = if (primary == workspace.id) draft.grants.firstOrNull { it.projectId != workspace.id }?.projectId.orEmpty() else workspace.id)
                                    }) { Icon(Icons.Outlined.Star, context.getString(R.string.wp_editor_make_primary), Modifier.size(19.dp)) }
                                    if (draft.primaryId == workspace.id) ExpressivePill(context.getString(R.string.ui_primary), strong = true)
                                } else if (current) ExpressivePill(context.getString(R.string.wp_current), strong = true)
                                if (!chat && workspace.kind != "APP") ExpressiveIconButton(onClick = { onDelete(workspace) }) {
                                    Icon(Icons.Outlined.DeleteOutline, context.getString(R.string.wp_remove_workspace, workspace.name),
                                        Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                                }
                            })
                    }
                    item(key = "actions-gap") { ExpressiveSectionLabel(context.getString(R.string.wp_workspace_more)) }
                    item(key = "add") {
                        ExpressiveListRow(0, 1, context.getString(R.string.wp_add_folder), subtitle = context.getString(R.string.wp_add_sheet_sub),
                            onClick = onAddFolder, leading = { ExpressiveIconBadge(Icons.Outlined.CreateNewFolder) })
                    }
                    onManage?.let { manage ->
                        item(key = "manage") {
                            ExpressiveListRow(0, 1, context.getString(R.string.wp_manage_workspaces), subtitle = context.getString(R.string.wp_manage_workspaces_sub),
                                onClick = manage, leading = { ExpressiveIconBadge(Icons.Outlined.Tune) })
                        }
                    }
                }
                error?.let { Text(it, color = scheme.error, style = MaterialTheme.typography.bodySmall) }
                if (chat) {
                    Button(enabled = draft.grants.isNotEmpty() && draft.grants.any { it.projectId == draft.primaryId },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), onClick = {
                            runCatching { draft.validated() }.onSuccess { onSave(it) }
                                .onFailure { error = it.message }
                        }) { Text(context.getString(R.string.settings_action_save), style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
    }
}
