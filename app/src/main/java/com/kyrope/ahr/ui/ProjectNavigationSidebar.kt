package com.kyrope.ahr.ui

import com.kyrope.ahr.ui.theme.*
import com.kyrope.ahr.ui.theme.HarnessGlassSurface as Surface
import com.kyrope.ahr.ui.common.ExpressiveDropdownMenu as DropdownMenu
import com.kyrope.ahr.ui.common.ExpressiveDropdownMenuItem as DropdownMenuItem

import com.kyrope.ahr.R
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.ripple
import com.kyrope.ahr.ui.common.ExpressiveIconButton
import com.kyrope.ahr.ui.common.expressivePressFeedback
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.MenuOpen
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.agent.RunManager
import com.kyrope.ahr.data.MessageHit
import com.kyrope.ahr.data.db.ProjectEntity
import com.kyrope.ahr.data.db.SessionEntity
import com.kyrope.ahr.ui.common.SwipeDismissibleSnackbarHost
import com.kyrope.ahr.ui.theme.LocalStatusColors
import com.kyrope.ahr.ui.common.formatRelativeTime
import com.kyrope.ahr.ui.theme.expressiveEffectsSpec
import com.kyrope.ahr.ui.theme.expressiveSpatialSpec
import com.kyrope.ahr.data.db.SavedAnswerRow
import com.kyrope.ahr.ui.common.Button
import com.kyrope.ahr.ui.common.Checkbox
import com.kyrope.ahr.ui.common.TextButton
import com.kyrope.ahr.ui.theme.HarnessControlShape
import com.kyrope.ahr.ui.theme.HarnessRoundedShape

internal enum class SidebarChatAction { SELECT, RENAME, PIN, ARCHIVE, DETAILS, DELETE }
internal enum class SidebarActivity { WORKING, NEEDS_YOU }

internal fun sidebarActivity(running: Boolean, pendingPlan: String?, live: RunManager.LiveRunState? = null): SidebarActivity? = when {
    !pendingPlan.isNullOrBlank() || live?.pendingApproval != null || live?.pendingQuestion != null ||
        live?.pendingEnvironment != null || !live?.pendingPlan.isNullOrBlank() -> SidebarActivity.NEEDS_YOU
    running || live?.running == true -> SidebarActivity.WORKING
    else -> null
}

/** Pinned, recent, and archived chats are one flat conversation list. */
internal data class SidebarChats(
    val pinned: List<SessionEntity>,
    val other: List<SessionEntity>,
    val archived: List<SessionEntity>,
) {
    companion object {
        fun of(sessions: List<SessionEntity>, pinned: Set<String>, archived: Set<String>): SidebarChats {
            val active = sessions.filterNot { it.id in archived }
            return SidebarChats(
                pinned = active.filter { it.id in pinned },
                other = active.filterNot { it.id in pinned },
                archived = sessions.filter { it.id in archived },
            )
        }
    }
}

/** Separate conversation and project views, shared by phone and desktop. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ProjectNavigationSidebar(
    projects: List<ProjectEntity>, sessions: List<SessionEntity>, selectedSession: String?,
    pinned: Set<String>, archived: Set<String>, query: String, onQueryChange: (String) -> Unit,
    messageHits: List<MessageHit>, fuzzy: Boolean, onFuzzyChange: () -> Unit,
    activity: @Composable (SessionEntity) -> SidebarActivity?,
    onNewChat: () -> Unit, onChat: (String) -> Unit, onMessage: (MessageHit) -> Unit,
    onChatActions: (SessionEntity) -> Unit, onAction: (SessionEntity, SidebarChatAction) -> Unit,
    onBuild: () -> Unit, onTerminal: () -> Unit, onAutomation: () -> Unit, onProviders: () -> Unit, onSettings: () -> Unit,
    workspaceLabel: String, workspaceSummary: String, onWorkspaces: () -> Unit,
    onCollapse: () -> Unit, currentRoute: String?,
    changesSummary: String? = null, onChanges: () -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    selectedChats: Set<String> = emptySet(),
    onSelectedChatsChange: (Set<String>) -> Unit = {},
    onSelectedChatsAction: (Set<String>, SidebarChatAction) -> Unit = { _, _ -> },
    selectionBusy: Boolean = false,
    savedAnswers: List<SavedAnswerRow> = emptyList(),
    onOpenSavedAnswer: (SavedAnswerRow) -> Unit = {},
    opened: Boolean = true,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val glass = LocalHarnessGlass.current.mode != HarnessGlassMode.OFF
    var showArchived by rememberSaveable { mutableStateOf(false) }
    var showSaved by rememberSaveable { mutableStateOf(false) }
    // The Saved button only exists while something is saved, so leave its list rather than strand an empty one.
    LaunchedEffect(savedAnswers.isEmpty()) { if (savedAnswers.isEmpty()) showSaved = false }
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    val density = LocalDensity.current
    var footerHeight by remember { mutableStateOf(0.dp) }
    val grouped = remember(sessions, pinned, archived) { SidebarChats.of(sessions, pinned, archived) }
    val matching = remember(sessions, projects, query) {
        val names = projects.associate { it.id to it.name }
        sessions.filter { it.title.contains(query.trim(), true) || names[it.projectId]?.contains(query.trim(), true) == true }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val selection = selectedChats intersect sessions.mapTo(mutableSetOf()) { it.id }
    val selecting = selection.isNotEmpty() || selectionBusy
    val selectableIds = when {
        query.isNotBlank() -> (matching.map { it.id } + messageHits.map { it.sessionId }).toSet() intersect sessions.mapTo(mutableSetOf()) { it.id }
        showSaved -> emptySet()
        showArchived -> grouped.archived.mapTo(mutableSetOf()) { it.id }
        else -> sessions.filter { it.id !in archived }.mapTo(mutableSetOf()) { it.id }
    }
    fun toggle(id: String) { if (!selectionBusy) onSelectedChatsChange(if (id in selection) selection - id else selection + id) }
    androidx.activity.compose.BackHandler(selecting && !selectionBusy) { onSelectedChatsChange(emptySet()) }
    @Composable fun Chat(chat: SessionEntity, indented: Boolean = false, showProject: Boolean = false) {
        SidebarChatRow(chat, chat.id == selectedSession, chat.id in pinned, chat.id in archived, activity(chat),
            projectName = if (showProject) projects.firstOrNull { it.id == chat.projectId }?.name else null,
            indented = indented, onClick = { keyboard?.hide(); if (selecting) toggle(chat.id) else onChat(chat.id) },
            onActions = { if (selecting) toggle(chat.id) else onChatActions(chat) },
            onAction = { if (it == SidebarChatAction.SELECT) onSelectedChatsChange(selection + chat.id) else onAction(chat, it) },
            selecting = selecting, checked = chat.id in selection)
        if (glass) HorizontalDivider(Modifier.padding(start = if (indented) 40.dp else 20.dp, end = 20.dp),
            color = scheme.onSurface.copy(alpha = .16f))
    }
    @Composable fun Footer() {
        val uiContext = androidx.compose.ui.platform.LocalContext.current
        Column(Modifier.fillMaxWidth().onSizeChanged { footerHeight = with(density) { it.height.toDp() } }
            .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            run {
                val turn by androidx.compose.animation.core.animateFloatAsState(if (toolsOpen) 180f else 0f,
                    androidx.compose.animation.core.spring(1f, 500f), label = "tools chevron")
                val panelShape = RoundedCornerShape(16.dp)
                Column(Modifier.fillMaxWidth().clip(panelShape).harnessGlass(scheme.surfaceContainer, panelShape)) {
                    Row(Modifier.fillMaxWidth().clickable { toolsOpen = !toolsOpen }
                        .semantics { stateDescription = if (toolsOpen) uiContext.getString(R.string.ui_expanded) else uiContext.getString(R.string.ui_collapsed) }
                        .heightIn(min = 52.dp).padding(start = 10.dp, end = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(32.dp).background(scheme.primaryContainer, RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Widgets, null, Modifier.size(17.dp), tint = scheme.onPrimaryContainer)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(uiContext.getString(R.string.ui_tools), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(changesSummary ?: workspaceSummary, style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
                            tint = scheme.onSurfaceVariant)
                    }
                    androidx.compose.animation.AnimatedVisibility(toolsOpen,
                        enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.spring(1f, 420f)) +
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
                        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.spring(1f, 700f)) +
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))) {
                        Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SidebarToolTile("Terminal", Icons.Outlined.Terminal, Modifier.weight(1f),
                                    selected = currentRoute?.startsWith("terminal") == true, onClick = onTerminal)
                                SidebarToolTile("Build & test", Icons.Outlined.Build, Modifier.weight(1f),
                                    selected = currentRoute?.startsWith("build-test") == true, onClick = onBuild)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SidebarToolTile(uiContext.getString(R.string.ui_scheduled_tasks), Icons.Outlined.Schedule, Modifier.weight(1f),
                                    selected = currentRoute == "automation", onClick = onAutomation)
                                changesSummary?.let { SidebarToolTile(it, Icons.Outlined.Difference, Modifier.weight(1f), onClick = onChanges) }
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SidebarFooterPill(uiContext.getString(R.string.settings_providers_title), Icons.Outlined.Hub,
                    currentRoute == "providers", Modifier.weight(1f), onClick = onProviders)
                SidebarFooterPill(uiContext.getString(R.string.settings_page_title), Icons.Outlined.Settings,
                    currentRoute == "settings", Modifier.weight(1f), onClick = onSettings)
            }
            // Community support sits directly below Providers and Settings.
            com.kyrope.ahr.ui.chat.components.CommunitySupportNotice()
        }
    }
    // The drawer's opening focus request should land here, not in chat search.
    val panelBackdrop = if (glass) com.kyant.backdrop.backdrops.rememberLayerBackdrop() else null
    Surface(color = scheme.surface,
        contentColor = scheme.onSurface,
        centerOpacityFloor = if (glass) .48f else 0f, exportedBackdrop = panelBackdrop,
        shape = if (glass) RoundedCornerShape(16.dp) else androidx.compose.ui.graphics.RectangleShape,
        modifier = Modifier.fillMaxSize()
            .focusable().semantics { contentDescription = uiContext.getString(R.string.ui_project_and_chat_sidebar) }) {
        CompositionLocalProvider(LocalHarnessGlassBackdrop provides (panelBackdrop ?: LocalHarnessGlassBackdrop.current)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val short = maxHeight < 440.dp
            val narrow = maxWidth < 280.dp
            val stackTabs = maxWidth < 180.dp * density.fontScale
            @Composable fun Header() {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
                Column {
                    if (selecting) ChatSelectionToolbar(if (selectionBusy) selectedChats.size else selection.size, selectableIds.isNotEmpty() && selection.containsAll(selectableIds),
                        selection.all { it in archived }, selectionBusy,
                        onClose = { onSelectedChatsChange(emptySet()) },
                        onSelectAll = { onSelectedChatsChange(if (selection.containsAll(selectableIds)) emptySet() else selection + selectableIds) },
                        onAction = { onSelectedChatsAction(selection, it) })
                    if (!selecting) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 18.dp, end = 8.dp, top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Tapping the brand replays its entrance.
                        var brandReplay by remember { mutableIntStateOf(0) }
                        Row(Modifier.weight(1f).clickable(remember { MutableInteractionSource() }, indication = null,
                            onClickLabel = uiContext.getString(R.string.ui_replay_intro)) { brandReplay++ },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            com.kyrope.ahr.ui.common.SidebarBrandLogo(opened, 30.dp, description = uiContext.getString(R.string.ui_androidharness_icon), replay = brandReplay)
                            com.kyrope.ahr.ui.common.SidebarBrandName("AHR", opened, MaterialTheme.typography.titleMedium, Modifier.weight(1f), replay = brandReplay)
                        }
                        ExpressiveIconButton(onClick = onCollapse) { Icon(Icons.AutoMirrored.Outlined.MenuOpen, uiContext.getString(R.string.ui_collapse_sidebar), Modifier.size(19.dp)) }
                    }
                    // One workspace per chat; this button manages the chat's workspace.
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
                        .heightIn(min = 52.dp)
                        .harnessGlass(scheme.surfaceContainerHigh, HarnessRoundedShape)
                        .clip(HarnessRoundedShape)
                        .clickable { onWorkspaces() }
                        .semantics { contentDescription = uiContext.getString(R.string.ui_workspaces_for_this_chat) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Outlined.FolderOpen, null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
                        Column(Modifier.weight(1f)) {
                            Text(workspaceLabel, style = MaterialTheme.typography.labelLarge,
                                color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(workspaceSummary, style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null,
                            Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                    }
                    // A fresh conversation, in the place the drawer has always offered it.
                    Button(onClick = onNewChat,
                        colors = if (glass) ButtonDefaults.buttonColors(containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            contentColor = scheme.onPrimaryContainer) else ButtonDefaults.buttonColors(containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer), shape = HarnessRoundedShape,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).heightIn(min = 56.dp)
                            .then(if (glass) Modifier.harnessGlass(scheme.primaryContainer, HarnessRoundedShape) else Modifier)) {
                        Icon(Icons.Outlined.EditNote, null, Modifier.size(21.dp)); Spacer(Modifier.width(10.dp))
                        Text(uiContext.getString(R.string.settings_telegram_new_chat), style = MaterialTheme.typography.titleSmall)
                    }
                    }
                    if (!selecting || !short) {
                    BasicTextField(query, onQueryChange, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                        cursorBrush = SolidColor(scheme.primary), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
                            .semantics { contentDescription = uiContext.getString(R.string.ui_search_chats_and_messages) },
                        decorationBox = { field ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).harnessGlass(scheme.surfaceContainerHigh, HarnessControlShape)
                                .padding(start = 16.dp, end = if (query.isBlank()) 12.dp else 0.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.weight(1f)) {
                                    if (query.isEmpty()) Text(if (narrow) uiContext.getString(R.string.ui_search_chats) else uiContext.getString(R.string.ui_search_chats_and_messages),
                                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1)
                                    field()
                                }
                                if (query.isNotEmpty()) ExpressiveIconButton(onClick = { onQueryChange("") }) {
                                    Icon(Icons.Outlined.Close, uiContext.getString(R.string.settings_search_clear), Modifier.size(17.dp))
                                }
                            }
                        })
                    SidebarCollectionButtons(
                        savedCount = savedAnswers.size, showSaved = showSaved, showArchived = showArchived,
                        onToggleSaved = { onQueryChange(""); showArchived = false; showSaved = !showSaved },
                        onToggleArchived = { onQueryChange(""); showSaved = false; showArchived = !showArchived },
                    )
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        ExpressiveIconButton(onClick = { onQueryChange(""); showArchived = !showArchived }) {
                            Icon(if (showArchived) Icons.AutoMirrored.Outlined.ArrowBack else Icons.Outlined.Archive,
                                if (showArchived) uiContext.getString(R.string.ui_back_to_active, "chats") else uiContext.getString(R.string.ui_show_archived, "chats"),
                                Modifier.size(19.dp), tint = if (showArchived) scheme.primary else scheme.onSurfaceVariant)
                        }
                    }
                    if (query.isNotBlank()) TextButton(onClick = onFuzzyChange,
                        modifier = Modifier.padding(horizontal = 14.dp).semantics { stateDescription = if (fuzzy) uiContext.getString(R.string.ui_contains_text) else uiContext.getString(R.string.ui_match_words) }) {
                        Icon(Icons.Outlined.Tune, null, Modifier.size(15.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (fuzzy) uiContext.getString(R.string.ui_contains_text) else uiContext.getString(R.string.ui_match_words), style = MaterialTheme.typography.labelSmall)
                    }
                    }
                }
            }
            Column(Modifier.fillMaxSize()) {
                if (!short || selecting) Header()
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 10.dp)) {
                    if (short && !selecting) item(key = "sidebar-header") { Header() }
                    if (query.isNotBlank()) {
                        if (matching.isNotEmpty()) {
                            item { SidebarSectionHeader(uiContext.getString(R.string.ui_chats), true, null) }
                            items(matching, key = { "search:${it.id}" }) { Chat(it, showProject = true) }
                        }
                        if (messageHits.isNotEmpty()) {
                            item { SidebarSectionHeader(uiContext.getString(R.string.ui_messages), true, null) }
                            items(messageHits, key = { "message:${it.messageId}" }) { hit ->
                                MessageHitRow(hit, query, fuzzy, selectionChecked = if (selecting) hit.sessionId in selection else null) {
                                    keyboard?.hide(); if (selecting) toggle(hit.sessionId) else onMessage(hit)
                                }
                            }
                        }
                        if (matching.isEmpty() && messageHits.isEmpty()) item {
                            Text(uiContext.getString(R.string.ui_no_chats_found_try_another_title_or), Modifier.padding(20.dp),
                                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    } else if (showSaved) {
                        item { SidebarSectionHeader(uiContext.getString(R.string.sidebar_saved_answers), true, null) }
                        items(savedAnswers, key = { "saved:${it.messageId}" }) { answer ->
                            SavedAnswerListRow(
                                answer, sessions.firstOrNull { it.id == answer.sessionId }?.title.orEmpty(),
                                Modifier.animateItem(fadeInSpec = expressiveEffectsSpec(), placementSpec = expressiveSpatialSpec(), fadeOutSpec = expressiveEffectsSpec()),
                            ) { keyboard?.hide(); onOpenSavedAnswer(answer) }
                        }
                    } else if (showArchived) {
                        item { SidebarSectionHeader(uiContext.getString(R.string.ui_archived_chats), true, null) }
                        items(grouped.archived, key = { "archive:${it.id}" }) { Chat(it, showProject = true) }
                        if (grouped.archived.isEmpty()) item {
                            Text(uiContext.getString(R.string.ui_no_archived_chats), Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    } else {
                        if (grouped.pinned.isNotEmpty()) {
                            item { SidebarSectionHeader(uiContext.getString(R.string.ui_pinned), true, null) }
                            items(grouped.pinned, key = { "pinned:${it.id}" }) { Chat(it, showProject = true) }
                        }
                        // Unified conversations: chats own their workspaces, so they list flat,
                        // with the user-made workspace name as a subtitle when one is connected.
                        val recent = sessions.filter { it.id !in pinned && it.id !in archived }
                        if (recent.isNotEmpty()) {
                            item { SidebarSectionHeader(uiContext.getString(R.string.ui_recent_chats), true, null) }
                            items(recent, key = { "chat:${it.id}" }) { Chat(it, showProject = true) }
                        } else if (grouped.pinned.isEmpty()) item {
                            Text(uiContext.getString(R.string.ui_your_conversations_will_appear_here), Modifier.padding(20.dp),
                                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                    if (short) item { Footer() }
                }
                if (!short) Footer()
            }
            SwipeDismissibleSnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = if (short) 8.dp else footerHeight + 8.dp))
        }
        }
    }
}

@Composable
private fun SidebarSectionHeader(label: String, expanded: Boolean, onClick: (() -> Unit)?) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    if (LocalHarnessGlass.current.mode != HarnessGlassMode.OFF) HorizontalDivider(
        Modifier.padding(horizontal = 18.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.onSurface.copy(alpha = .24f))
    val contents: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().heightIn(min = if (onClick == null) 40.dp else 44.dp).padding(start = 24.dp, end = 18.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (label == uiContext.getString(R.string.ui_pinned)) {
                Icon(Icons.Outlined.PushPin, null, Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
            }
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onClick != null) Icon(if (expanded) Icons.Outlined.KeyboardArrowDown else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (onClick == null) contents() else Surface(onClick = onClick, color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.semantics { contentDescription = uiContext.getString(R.string.ui_chats_extra87, (label).toString()); stateDescription = if (expanded) uiContext.getString(R.string.ui_expanded) else uiContext.getString(R.string.ui_collapsed) }) { contents() }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarChatRow(chat: SessionEntity, selected: Boolean, pinned: Boolean, archived: Boolean,
    activity: SidebarActivity?, projectName: String?, indented: Boolean, onClick: () -> Unit,
    onActions: () -> Unit, onAction: (SidebarChatAction) -> Unit, selecting: Boolean = false, checked: Boolean = false) {
    val press = remember { MutableInteractionSource() }
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val statusColors = LocalStatusColors.current
    var menu by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val hasDraft = remember(chat.conversationJson) {
        com.kyrope.ahr.data.ConversationConfig.decode(chat.conversationJson).draftText.isNotBlank()
    }
    val active = (selecting && checked) || (!selecting && selected)
    // Chat rows are the densest list in the app, so their selection is a plain
    // swap: per-row animated colour plus animated corner radius meant every row
    // ran two animatables and rebuilt its shape on each scroll or selection.
    val rowColor = if (active) scheme.secondaryContainer
        else if (focused) scheme.surfaceContainerHigh else scheme.surface
    val rowShape = HarnessControlShape
    Row(Modifier.fillMaxWidth().padding(start = if (indented) 30.dp else 10.dp, end = 10.dp, top = 2.dp, bottom = 2.dp)) {
        if (indented) Box(Modifier.width(1.dp).height(56.dp).background(scheme.outlineVariant))
        Row(Modifier.weight(1f).padding(start = if (indented) 5.dp else 0.dp)
            .background(rowColor, rowShape),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).expressivePressFeedback(press).clip(rowShape).secondaryClick(onActions).pointerHoverIcon(PointerIcon.Hand)
                .onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent { event ->
                    if (event.key == Key.Menu || event.key == Key.F10 && event.isShiftPressed) {
                        if (event.type == KeyEventType.KeyUp) onActions(); true
                    } else false
                }.combinedClickable(interactionSource = press, indication = ripple(color = scheme.primary), onClick = onClick, onLongClick = onActions, onLongClickLabel = uiContext.getString(R.string.ui_chat_actions))
                .semantics {
                    this.selected = if (selecting) checked else selected
                    if (selecting) { role = Role.Checkbox; toggleableState = if (checked) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off }
                    contentDescription = uiContext.getString(if (selecting) R.string.sidebar_select_chat else R.string.ui_open_1656, chat.title)
                }
                .heightIn(min = 56.dp).padding(start = 16.dp, end = 2.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selecting) Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp).size(24.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(chat.title, style = MaterialTheme.typography.bodyMedium, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) scheme.onSecondaryContainer else scheme.onSurface,
                            maxLines = if (LocalDensity.current.fontScale > 1.3f) 2 else 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        if (hasDraft) Icon(Icons.Outlined.Edit, uiContext.getString(R.string.ui_draft), Modifier.size(12.dp), tint = scheme.primary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val color = when (activity) { SidebarActivity.WORKING -> statusColors.success; SidebarActivity.NEEDS_YOU -> statusColors.warning; null -> scheme.onSurfaceVariant }
                        if (activity == SidebarActivity.WORKING) RunningStatusMark(color, size = 11.dp)
                        if (activity == SidebarActivity.NEEDS_YOU) Icon(Icons.AutoMirrored.Outlined.HelpOutline, null, Modifier.size(13.dp), tint = color)
                        Text(listOfNotNull(when (activity) { SidebarActivity.WORKING -> uiContext.getString(R.string.ui_working_1753); SidebarActivity.NEEDS_YOU -> uiContext.getString(R.string.ui_needs_you); null -> projectName },
                            if (archived) uiContext.getString(R.string.ui_archived) else null,
                            if (activity == null) formatRelativeTime(chat.updatedAt) else null).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (pinned) Icon(Icons.Outlined.PushPin, uiContext.getString(R.string.ui_pinned), Modifier.size(13.dp), tint = scheme.onSurfaceVariant)
            }
            if (!selecting) Box {
                ExpressiveIconButton(onClick = { menu = true }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand)) {
                    Icon(Icons.Outlined.MoreHoriz, uiContext.getString(R.string.settings_provider_actions_cd, (chat.title).toString()), Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                }
                DropdownMenu(menu, { menu = false }) {
                    listOf(Triple(SidebarChatAction.SELECT, uiContext.getString(R.string.sidebar_select), Icons.Outlined.Checklist),
                        Triple(SidebarChatAction.RENAME, uiContext.getString(R.string.ui_rename), Icons.Outlined.Edit),
                        Triple(SidebarChatAction.PIN, if (pinned) uiContext.getString(R.string.ui_unpin) else uiContext.getString(R.string.ui_pin), Icons.Outlined.PushPin),
                        Triple(SidebarChatAction.DETAILS, uiContext.getString(R.string.ui_chat_details), Icons.Outlined.Info),
                        Triple(SidebarChatAction.ARCHIVE, if (archived) uiContext.getString(R.string.ui_unarchive) else uiContext.getString(R.string.ui_archive), Icons.Outlined.Archive),
                        Triple(SidebarChatAction.DELETE, uiContext.getString(R.string.settings_action_delete), Icons.Outlined.DeleteOutline)).forEach { (action, label, icon) ->
                        DropdownMenuItem(text = { Text(label, color = if (action == SidebarChatAction.DELETE) scheme.error else scheme.onSurface) },
                            leadingIcon = { Icon(icon, null, tint = if (action == SidebarChatAction.DELETE) scheme.error else scheme.onSurfaceVariant) },
                            onClick = { menu = false; onAction(action) })
                    }
                }
            }
        }
    }
}
