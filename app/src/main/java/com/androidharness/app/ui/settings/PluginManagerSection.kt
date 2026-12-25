package com.androidharness.app.ui.settings

import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.androidharness.app.AppContainer
import com.androidharness.app.R
import com.androidharness.app.plugins.*
import com.androidharness.app.workspace.WorkspaceFs
import kotlinx.coroutines.*
import com.androidharness.app.ui.common.Button
import com.androidharness.app.ui.common.FilledTonalButton
import androidx.compose.ui.res.pluralStringResource
import com.androidharness.app.ui.common.IconButton
import com.androidharness.app.ui.common.OutlinedButton
import com.androidharness.app.ui.common.TextButton

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PluginManagerSection(container: AppContainer, managerOverride: PluginManager? = null, workspaceOverride: WorkspaceFs? = null,
    catalogSearch: (suspend (String) -> List<CatalogSection>)? = null) {
    val manager = managerOverride ?: container.pluginManager
    val current by container.workspace.current.collectAsStateWithLifecycle(initialValue = null)
    val project by container.workspace.currentProject.collectAsStateWithLifecycle(initialValue = null)
    val fs = workspaceOverride ?: current
    val scope = rememberCoroutineScope()
    val revision by manager.revision.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(tab) { listState.scrollToItem(0) }
    var input by rememberSaveable { mutableStateOf("") }
    var scopeFilter by rememberSaveable { mutableStateOf("all") }
    var kindFilter by rememberSaveable { mutableStateOf("all") }
    var sortFilter by rememberSaveable { mutableStateOf(CatalogSort.RELEVANCE.name) }
    var statusFilter by rememberSaveable { mutableStateOf(CatalogStatus.ALL.name) }
    var sourceFilter by rememberSaveable { mutableStateOf("") }
    var categoryFilter by rememberSaveable { mutableStateOf("") }
    var setupFilter by rememberSaveable { mutableStateOf(CatalogSetup.ANY.name) }
    var installedQuery by rememberSaveable { mutableStateOf("") }
    val filter = CatalogFilter(kindFilter, sourceFilter.takeIf(String::isNotBlank)?.let(CatalogSource::valueOf), categoryFilter,
        CatalogStatus.valueOf(statusFilter), CatalogSetup.valueOf(setupFilter), CatalogSort.valueOf(sortFilter))
    fun applyFilter(next: CatalogFilter) {
        kindFilter = next.kind; sortFilter = next.sort.name; statusFilter = next.status.name
        sourceFilter = next.source?.name.orEmpty(); categoryFilter = next.category; setupFilter = next.setup.name
    }
    var installed by remember { mutableStateOf<List<InstalledPlugin>>(emptyList()) }
    var sections by remember { mutableStateOf<List<CatalogSection>?>(null) }
    var expanded by remember { mutableStateOf(setOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var marketInput by rememberSaveable { mutableStateOf("") }
    var marketList by remember { mutableStateOf(manager.marketplaces.list()) }
    var loading by remember { mutableStateOf(true) }
    var searching by remember { mutableStateOf(false) }
    var registryBroken by remember { mutableStateOf(false) }
    var resetRegistry by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var preparingOrigin by remember { mutableStateOf<PluginOrigin?>(null) }
    var preparingInput by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<PluginProgress?>(null) }
    var operation by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var prepared by remember { mutableStateOf<PreparedPlugin?>(null) }
    var choices by remember { mutableStateOf<List<PluginListing>?>(null) }
    var installer by remember { mutableStateOf<PluginRequest.RunInstaller?>(null) }
    var reviewWorkspace by remember { mutableStateOf<WorkspaceFs?>(null) }
    var reviewLabel by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<InstalledPlugin?>(null) }
    var details by remember { mutableStateOf<Pair<InstalledPlugin, PluginContents>?>(null) }
    /** The tool being installed from Details, and how far it got. */
    var toolProgress by remember { mutableStateOf<Pair<String, PluginProgress>?>(null) }
    var problems by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var editing by remember { mutableStateOf<Pair<InstalledPlugin, List<PluginSetting>>?>(null) }
    var settingCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val failed = stringResource(R.string.pm_failed)

    LaunchedEffect(manager, revision) {
        loading = true
        try { installed = withContext(Dispatchers.IO) { manager.store.list() }; registryBroken = false }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message; registryBroken = true }
        finally { loading = false }
    }
    // Plugins that failed to load in this project, with the reason, so a broken plugin is visible instead of silently missing.
    LaunchedEffect(manager, revision, fs) {
        val workspace = fs ?: return@LaunchedEffect
        problems = withContext(Dispatchers.IO) {
            if (managerOverride != null) runCatching { manager.managed(workspace).problems }.getOrDefault(emptyMap())
            else runCatching { container.configuration.load(workspace).pluginProblems }.getOrElse { runCatching { manager.managed(workspace).problems }.getOrDefault(emptyMap()) }
        }
    }
    LaunchedEffect(installed) {
        settingCounts = withContext(Dispatchers.IO) { installed.associate { it.id to runCatching { manager.settings(it).size }.getOrDefault(0) } }
    }
    var pages by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var exhausted by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loadingMore by remember { mutableStateOf<String?>(null) }
    var searchRun by remember { mutableIntStateOf(0) }
    fun search() {
        if (searching) return
        searching = true
        pages = emptyMap(); exhausted = emptySet()
        val run = ++searchRun
        scope.launch {
            try { sections = catalogSearch?.invoke(query) ?: manager.search(query) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message; sections = emptyList() }
            finally { searching = false }
            // Stars for listings that only link to GitHub arrive after the catalog, so Discover never waits on them.
            val found = sections
            if (catalogSearch == null && !found.isNullOrEmpty()) {
                val ranked = runCatching { manager.withRepoStats(found) }.getOrNull()
                if (ranked != null && run == searchRun && sections === found) sections = ranked
            }
        }
    }
    val entries = remember(sections, installed) { PluginCatalog.entries(sections.orEmpty(), installed) }
    val unfiltered = remember(entries, filter) { PluginCatalog.apply(entries, filter.copy(status = CatalogStatus.ALL, sort = CatalogSort.RELEVANCE)) }
    val statusCounts = remember(unfiltered) { mapOf(
        CatalogStatus.INSTALLED to unfiltered.distinctBy { PluginCatalog.identity(it.listing.origin) }.count { it.isInstalled },
        CatalogStatus.UPDATES to unfiltered.distinctBy { PluginCatalog.identity(it.listing.origin) }.count { it.update != null }) }
    val filtered = remember(entries, filter) { PluginCatalog.apply(entries, filter) }
    val categories = remember(entries) { PluginCatalog.categories(entries) }
    val updates = remember(entries) { entries.mapNotNull { e -> e.update?.let { it.id to e.listing } }.toMap() }
    LaunchedEffect(tab) { if (tab == 1 && sections == null) search() }
    // Installed plugins from a catalog are checked for updates as soon as the manager opens.
    LaunchedEffect(installed.isNotEmpty()) {
        if (sections == null && installed.any { it.origin.kind in setOf("npm", "github", "mcp") }) search()
    }
    /** Runs one plugin operation with shared progress, cancellation and the three outcomes a bundle can have. */
    fun launch(replacing: InstalledPlugin? = null, origin: PluginOrigin? = null, fromInput: Boolean = false, block: suspend () -> Unit) {
        if (busy) return
        val captured = fs
        reviewWorkspace = captured
        reviewLabel = replacing?.scopeLabel ?: project?.name ?: captured?.displayPath.orEmpty()
        busy = true; error = null; notice = null
        preparingOrigin = origin; preparingInput = fromInput
        operation = scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: MarketplaceChoices) { choices = e.listings }
            catch (e: InstallerNeeded) { installer = PluginRequest.RunInstaller(e.command, "", e.message.orEmpty()) }
            catch (e: Exception) { error = e.message ?: failed }
            finally { busy = false; progress = null; operation = null; preparingOrigin = null; preparingInput = false }
        }
    }
    fun prepare(origin: PluginOrigin, replacing: InstalledPlugin? = null) = launch(replacing, origin) {
        prepared = manager.prepare(origin, replacing) { progress = it }
    }
    fun submit(text: String) = launch(fromInput = true) {
        progress = PluginProgress("Resolving source")
        when (val request = manager.request(text)) {
            is PluginRequest.Install -> prepared = manager.prepare(request.origin) { progress = it }
            is PluginRequest.RunInstaller -> installer = request
            is PluginRequest.MarketplaceAdded -> {
                marketList = manager.marketplaces.list()
                notice = container.appContext.getString(R.string.pm_marketplace_added, request.source.repo, request.listings.size)
                choices = request.listings
                sections = null
            }
        }
    }
    fun retain(uri: Uri) { runCatching { container.appContext.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
    val archivePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { retain(it); prepare(PluginOrigin("archive", it.toString())) }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let { retain(it); prepare(PluginOrigin("folder", it.toString())) }
    }
    DisposableEffect(prepared) {
        val captured = prepared
        onDispose { if (captured != null) container.editorScope.launch(Dispatchers.IO) { runCatching { manager.discard(captured) } } }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp, containerColor = MaterialTheme.colorScheme.surface) {
            listOf(Triple(R.string.pm_installed, Icons.Rounded.Inventory2, installed.size), Triple(R.string.pm_discover, Icons.Rounded.Explore, 0),
                Triple(R.string.pm_add, Icons.Rounded.AddCircleOutline, 0)).forEachIndexed { index, (title, icon, count) ->
                Tab(selected = tab == index, onClick = { tab = index }, text = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(icon, null, Modifier.size(20.dp))
                        Text(stringResource(title))
                        if (index == 0 && count > 0) Badge(containerColor = if (updates.isNotEmpty()) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.secondaryContainer, contentColor = if (updates.isNotEmpty()) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSecondaryContainer) { Text(count.toString()) }
                    }
                })
            }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (tab != 1) item {
                Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Extension, null, Modifier.size(28.dp))
                        Text(stringResource(R.string.pm_intro), style = MaterialTheme.typography.headlineSmall)
                        Text(stringResource(R.string.pm_intro_hint), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            if ((loading && tab == 0) || (busy && prepared == null && !preparingInput && (tab != 1 || preparingOrigin == null))) item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val status = progress?.packages
                    if (status != null && status.packages.isNotEmpty())
                        LinearProgressIndicator(progress = { status.completed.size.toFloat() / status.packages.size }, modifier = Modifier.fillMaxWidth())
                    else LinearProgressIndicator(Modifier.fillMaxWidth())
                    progress?.let { p ->
                        val label = when (p.stage) {
                            "Downloading" -> R.string.pm_downloading
                            "Checking bundle" -> R.string.pm_checking
                            "Reading archive", "Reading folder" -> R.string.pm_reading
                            "Installing runtime" -> R.string.pm_installing_runtime
                            "Running installer" -> R.string.pm_running_installer
                            else -> R.string.pm_resolving
                        }
                        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
                        if (p.detail.isNotBlank()) Text(p.detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        status?.currentPackage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (p.bytes > 0) Text("${p.bytes / 1024} KiB${p.total?.let { " / ${it / 1024} KiB" }.orEmpty()}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (operation != null) TextButton(onClick = { operation?.cancel() }) { Text(stringResource(android.R.string.cancel)) }
                }
            }
            error?.let { message -> item { PluginMessage(message, true) } }
            if (registryBroken) item { OutlinedButton(onClick = { resetRegistry = true }, enabled = !busy) { Text(stringResource(R.string.pm_reset)) } }
            notice?.let { message -> item { PluginMessage(message, false) } }
            when (tab) {
                0 -> {
                    if (installed.size > 3) item { ExpressiveSearchField(installedQuery, { installedQuery = it.take(160) }, stringResource(R.string.pm_search_installed)) }
                    if (updates.isNotEmpty()) item {
                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Rounded.NewReleases, null)
                                Text(pluralStringResource(R.plurals.pm_updates_found, updates.size, updates.size), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                TextButton(onClick = { scopeFilter = "updates" }) { Text(stringResource(R.string.pm_show_updates)) }
                            }
                        }
                    }
                    item {
                        val options = listOf("all" to R.string.pm_all, "project" to R.string.config_project, "global" to R.string.config_global) +
                            if (updates.isNotEmpty() || scopeFilter == "updates") listOf("updates" to R.string.pm_status_updates) else emptyList()
                        ConnectedChoice(options.map { (key, label) -> Triple(key, stringResource(label), if (key == "updates") updates.size else null) },
                            scopeFilter, { scopeFilter = it })
                    }
                    val projectScope = fs?.let(manager::workspaceScope)
                    val words = installedQuery.trim().split(Regex("\\s+")).filter(String::isNotBlank)
                    val visible = installed.filter { scopeFilter == "all" || if (scopeFilter == "global") it.scope == "global" else it.scope == projectScope }
                        .filter { scopeFilter != "updates" || it.id in updates }
                        .filter { record -> words.all { record.name.contains(it, true) || record.description.contains(it, true) } }
                    if (!loading && visible.isEmpty()) item {
                        PluginPanel {
                            Text(stringResource(R.string.pm_empty), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.pm_empty_hint), style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { tab = 1 }) { Text(stringResource(R.string.pm_discover)) }
                        }
                    }
                    items(visible, key = { it.id }) { record ->
                        PluginPanel {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                KindBadge(when { record.format.contains("MCP", true) -> "mcp"; record.format.contains("skill", true) -> "skill"; else -> "plugin" }, size = 44)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(record.name, style = MaterialTheme.typography.titleMediumEmphasized)
                                    Text(listOfNotNull(record.version, record.format.takeIf(String::isNotBlank),
                                        if (record.scope == "global") stringResource(R.string.config_global) else record.scopeLabel).joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                val label = stringResource(R.string.pm_enable_named, record.name)
                                Switch(checked = record.enabled, onCheckedChange = { enabled -> scope.launch {
                                    busy = true; error = null; notice = null
                                    try { withContext(Dispatchers.IO) { manager.store.setEnabled(record.id, enabled) } }
                                    catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { error = e.message }
                                    finally { busy = false }
                                } }, enabled = !busy, modifier = Modifier.semantics { contentDescription = label })
                            }
                            updates[record.id]?.let { listing ->
                                StatPill(Icons.Rounded.NewReleases, stringResource(R.string.pm_update_available) +
                                    listing.version.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                                    container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            record.tools.filterNot { it.ready }.takeIf { it.isNotEmpty() }?.let { waiting ->
                                Text(stringResource(R.string.pm_tools_not_ready, waiting.joinToString { it.name }), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error)
                            }
                            problems[record.name]?.let { reason ->
                                Text(stringResource(R.string.pm_problem, reason), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                                    maxLines = 6, overflow = TextOverflow.Ellipsis)
                            }
                            if (record.scope == "global" && projectScope != null && record.enabled) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.pm_in_project), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = record.enabledIn(projectScope), onCheckedChange = { on -> scope.launch {
                                        busy = true; error = null
                                        try { withContext(Dispatchers.IO) { manager.store.setEnabledFor(record.id, projectScope, if (on == record.enabled) null else on) } }
                                        catch (e: CancellationException) { throw e }
                                        catch (e: Exception) { error = e.message }
                                        finally { busy = false }
                                    } }, enabled = !busy)
                                }
                            }
                            if (record.origin.kind in setOf("npm", "github", "git")) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.pm_auto_update), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = record.autoUpdate, onCheckedChange = { on -> scope.launch {
                                        try { withContext(Dispatchers.IO) { manager.store.setAutoUpdate(record.id, on) } }
                                        catch (e: CancellationException) { throw e }
                                        catch (e: Exception) { error = e.message }
                                    } }, enabled = !busy)
                                }
                            }
                            if (record.description.isNotBlank()) Text(if (record.origin.kind == "builtin") starterDescription(record.name) else record.description,
                                style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            Text(pluginOriginLabel(record.origin), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { scope.launch {
                                    try { details = record to withContext(Dispatchers.IO) { manager.store.contents(record) } }
                                    catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { error = e.message }
                                } }, enabled = !busy) { Text(stringResource(R.string.pm_details)) }
                                if ((settingCounts[record.id] ?: 0) > 0) TextButton(onClick = { scope.launch {
                                    try { editing = record to withContext(Dispatchers.IO) { manager.settings(record) } }
                                    catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { error = e.message }
                                } }, enabled = !busy) { Text(stringResource(R.string.pm_settings)) }
                                if (record.origin.kind !in setOf("archive", "folder")) {
                                    if (record.id in updates) FilledTonalButton(onClick = { prepare(record.origin, record) }, enabled = !busy) {
                                        Icon(Icons.Rounded.Upgrade, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.pm_update))
                                    } else TextButton(onClick = { prepare(record.origin, record) }, enabled = !busy) { Text(stringResource(R.string.pm_update)) }
                                }
                                IconButton(onClick = { deleting = record }, enabled = !busy) {
                                    Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.pm_uninstall_named, record.name))
                                }
                            }
                        }
                    }
                    item { Text(stringResource(R.string.pm_next_run), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                1 -> {
                    item(key = "discover-controls") {
                        DiscoverControls(query, { query = it }, ::search, searching, filter, ::applyFilter, categories,
                            statusCounts.takeIf { sections != null }, filtered.size.takeIf { !searching && sections != null })
                    }
                    if (searching || sections == null) item { PluginDiscoverLoading() }
                    else {
                        if (filtered.isEmpty() && entries.isNotEmpty()) item { DiscoverEmpty { applyFilter(CatalogFilter()) } }
                        val card: @Composable (CatalogEntry) -> Unit = { entry ->
                            CatalogListingCard(entry, !busy, preparingOrigin == entry.listing.origin, progress,
                                onCancel = { operation?.cancel() }, onInstall = { prepare(entry.listing.origin) },
                                onUpdate = { record -> prepare(entry.listing.origin, record) })
                        }
                        if (filter.sort != CatalogSort.RELEVANCE) {
                            items(filtered, key = { "flat-" + it.key }) { card(it) }
                        } else sections.orEmpty().forEach { section ->
                            val shown = filtered.filter { it.section == section.title }
                            if (shown.isEmpty() && (section.error == null || filter.active > 0)) return@forEach
                            val open = section.title in expanded
                            item(key = "section-${section.title}") {
                                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(section.title, style = MaterialTheme.typography.titleLargeEmphasized)
                                        if (shown.isNotEmpty()) Text(pluralStringResource(R.plurals.pm_results, shown.size, shown.size),
                                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (shown.size > 6) TextButton(onClick = { expanded = if (open) expanded - section.title else expanded + section.title }) {
                                        Text(if (open) stringResource(R.string.pm_show_less) else stringResource(R.string.pm_show_all, shown.size))
                                    }
                                }
                            }
                            section.error?.let { item(key = "error-${section.title}") { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) } }
                            items(if (open) shown else shown.take(6), key = { it.key }) { card(it) }
                            if (catalogSearch == null && section.title in manager.pagedSections && section.title !in exhausted && section.error == null &&
                                (open || shown.size <= 6)) item(key = "more-${section.title}") {
                                OutlinedButton(onClick = {
                                    val title = section.title
                                    val next = (pages[title] ?: 0) + 1
                                    val run = searchRun
                                    loadingMore = title
                                    scope.launch {
                                        try {
                                            val found = manager.more(title, query, next)
                                            if (run != searchRun) return@launch
                                            val current = sections.orEmpty()
                                            val known = current.firstOrNull { it.title == title }?.listings.orEmpty().map { PluginCatalog.identity(it.origin) }.toSet()
                                            val fresh = found.filter { PluginCatalog.identity(it.origin) !in known }
                                            if (fresh.isEmpty()) exhausted = exhausted + title
                                            sections = current.map { if (it.title == title) it.copy(listings = it.listings + fresh) else it }
                                            pages = pages + (title to next)
                                            expanded = expanded + title
                                        } catch (e: CancellationException) { throw e }
                                        catch (e: Exception) { error = e.message }
                                        finally { loadingMore = null }
                                    }
                                }, enabled = loadingMore == null, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.pm_load_more))
                                }
                            }
                        }
                        item {
                            PluginPanel {
                                Text(stringResource(R.string.pm_marketplaces), style = MaterialTheme.typography.titleMedium)
                                Text(stringResource(R.string.pm_marketplaces_hint), style = MaterialTheme.typography.bodyMedium)
                                marketList.forEach { market ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(market.name.ifBlank { market.repo }, style = MaterialTheme.typography.bodyMedium)
                                            Text(market.repo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        IconButton(onClick = { manager.removeMarketplace(market.repo); marketList = manager.marketplaces.list(); sections = null; search() }, enabled = !busy) {
                                            Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.pm_remove_marketplace, market.repo))
                                        }
                                    }
                                }
                                OutlinedTextField(marketInput, { marketInput = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true, enabled = !busy,
                                    label = { Text(stringResource(R.string.pm_marketplace_field)) })
                                OutlinedButton(onClick = {
                                    try { manager.addMarketplace(marketInput); marketInput = ""; marketList = manager.marketplaces.list(); sections = null; search() }
                                    catch (e: Exception) { error = e.message }
                                }, enabled = !busy && marketInput.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pm_add_marketplace)) }
                            }
                        }
                    }
                }
                2 -> {
                    item {
                        PluginPanel {
                            Text(stringResource(R.string.pm_add_title), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.pm_paste_hint), style = MaterialTheme.typography.bodyMedium)
                            OutlinedTextField(input, { input = it.take(4000) }, Modifier.fillMaxWidth(), enabled = !busy, minLines = 2, maxLines = 6,
                                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                label = { Text(stringResource(R.string.pm_paste_label)) }, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                            PluginInstallButton(enabled = !busy && input.isNotBlank(), preparing = preparingInput, progress = progress,
                                onClick = { submit(input) })
                            if (preparingInput) TextButton(onClick = { operation?.cancel() }) { Text(stringResource(android.R.string.cancel)) }
                            Text(stringResource(R.string.pm_examples), style = MaterialTheme.typography.titleSmall)
                            listOf("npx -y @modelcontextprotocol/server-memory", "npx skills add anthropics/skills --skill pdf",
                                "/plugin marketplace add anthropics/claude-plugins-official", "/plugin install superpowers@superpowers-marketplace",
                                "https://github.com/nextlevelbuilder/ui-ux-pro-max-skill", "npm i @scope/package@1.2.0",
                                "claude mcp add --transport http context7 https://mcp.context7.com/mcp", "uvx mcp-server-fetch").forEach { example ->
                                Text(example, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        PluginPanel {
                            Text(stringResource(R.string.pm_local), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.pm_local_hint), style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = { archivePicker.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.pm_choose_archive))
                            }
                            OutlinedButton(onClick = { folderPicker.launch(null) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pm_choose_folder)) }
                        }
                    }
                }
            }
        }
    }
    prepared?.let { candidate ->
        PluginInstallDialog(candidate, reviewWorkspace, reviewLabel, manager, installed.firstOrNull { it.id == candidate.replacing }, busy, progress,
            onCancel = { operation?.cancel() },
            onDismiss = { if (!busy) prepared = null }, onInstall = { destination, label ->
                if (busy) return@PluginInstallDialog
                busy = true; error = null; progress = PluginProgress("Installing plugin")
                operation = scope.launch {
                    try {
                        val (record, runtimeProblem) = manager.install(candidate, destination, label) { progress = it }
                        prepared = null; tab = 0; input = ""
                        val app = container.appContext
                        val failed = record.tools.filterNot { it.ready }.joinToString { it.name }
                        val ready = record.tools.filter { it.ready }.joinToString { it.name }
                        notice = app.getString(R.string.pm_installed_notice, candidate.contents.name) +
                            runtimeProblem?.let { "\n\n" + app.getString(R.string.pm_runtime_problem, it) }.orEmpty() +
                            ready.takeIf(String::isNotEmpty)?.let { "\n\n" + app.getString(R.string.pm_tools_ready_notice, it) }.orEmpty() +
                            failed.takeIf(String::isNotEmpty)?.let { "\n\n" + app.getString(R.string.pm_tools_failed_notice, it) }.orEmpty()
                    } catch (e: CancellationException) { prepared = null; throw e }
                    catch (e: Exception) { error = e.message; prepared = null }
                    finally { busy = false; progress = null; operation = null }
                }
            })
    }
    choices?.let { listings -> AlertDialog(onDismissRequest = { choices = null }, title = { Text(stringResource(R.string.pm_choose_plugin)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.pm_choose_plugin_hint, listings.size), style = MaterialTheme.typography.bodyMedium)
            listings.forEach { listing ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(listing.name, style = MaterialTheme.typography.titleSmall)
                    if (listing.description.isNotBlank()) Text(listing.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { choices = null; prepare(listing.origin) }) { Text(stringResource(R.string.settings_action_install)) }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { choices = null }) { Text(stringResource(R.string.pm_close)) } }) }
    installer?.let { request ->
        var command by remember(request) { mutableStateOf(request.command) }
        AlertDialog(onDismissRequest = { installer = null }, title = { Text(stringResource(R.string.pm_installer_title)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(request.reason, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(command, { command = it.take(2000) }, Modifier.fillMaxWidth(), minLines = 2,
                    label = { Text(stringResource(R.string.pm_installer_command)) }, textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                Text(stringResource(R.string.pm_installer_hint), style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(onClick = { installer = null; prepare(PluginOrigin("installer", command.trim(), name = request.packageName.substringAfterLast('/'))) },
            enabled = command.isNotBlank()) { Text(stringResource(R.string.pm_installer_run)) } },
            dismissButton = { TextButton(onClick = { installer = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    if (resetRegistry) AlertDialog(onDismissRequest = { resetRegistry = false }, title = { Text(stringResource(R.string.pm_reset)) },
        text = { Text(stringResource(R.string.pm_reset_hint)) }, confirmButton = { TextButton(onClick = { scope.launch {
            try { withContext(Dispatchers.IO) { manager.store.resetBrokenRegistry() }; error = null; resetRegistry = false }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message; resetRegistry = false }
        } }) { Text(stringResource(R.string.pm_reset)) } }, dismissButton = { TextButton(onClick = { resetRegistry = false }) { Text(stringResource(android.R.string.cancel)) } })
    editing?.let { (record, settings) ->
        PluginSettingsDialog(record.name, settings, values = remember(record.id) { runCatching { container.configuration.variables() }.getOrDefault(emptyMap()) },
            secrets = remember(record.id) { runCatching { container.configuration.secretNames().toSet() }.getOrDefault(emptySet()) },
            busy = busy, onDismiss = { editing = null }) { changed ->
            scope.launch {
                busy = true; error = null
                try {
                    changed.forEach { (setting, value) ->
                        if (value.isEmpty()) container.configuration.removeVariable(setting.key, setting.sensitive)
                        else container.configuration.putVariable(setting.key, value, setting.sensitive)
                    }
                    editing = null
                    notice = container.appContext.getString(R.string.pm_settings_saved)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message }
                finally { busy = false }
            }
        }
    }
    deleting?.let { record -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text(stringResource(R.string.pm_uninstall_named, record.name)) },
        text = { Text(stringResource(R.string.pm_uninstall_hint)) }, confirmButton = { TextButton(onClick = { scope.launch {
            busy = true; error = null; notice = null
            try { withContext(Dispatchers.IO) { manager.uninstall(record) }; deleting = null }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message; deleting = null }
            finally { busy = false }
        } }, enabled = !busy) { Text(stringResource(R.string.pm_uninstall)) } }, dismissButton = { TextButton(onClick = { deleting = null }, enabled = !busy) { Text(stringResource(android.R.string.cancel)) } }) }
    details?.let { (record, contents) -> AlertDialog(onDismissRequest = { if (toolProgress == null) details = null }, title = { Text(record.name) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(record.version, style = MaterialTheme.typography.labelLarge)
            Text(pluginOriginLabel(record.origin), style = MaterialTheme.typography.bodyMedium)
            Text(record.revision, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            PluginContentsView(contents)
            if (contents.tools.isNotEmpty()) PluginToolsStatus(contents.tools, record.tools, toolProgress, enabled = !busy) { tool ->
                busy = true; error = null; toolProgress = tool.name to PluginProgress()
                operation = scope.launch {
                    try {
                        val updated = manager.installTools(record, tool.name) { toolProgress = tool.name to it }
                        details = updated to contents
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message }
                    finally { busy = false; toolProgress = null; operation = null }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = { details = null }, enabled = toolProgress == null) { Text(stringResource(R.string.pm_close)) } }) }
}

@Composable
private fun PluginPanel(content: @Composable ColumnScope.() -> Unit) = Surface(Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
    tonalElevation = 1.dp, shadowElevation = 3.dp) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun PluginMessage(message: String, error: Boolean) {
    Surface(shape = RoundedCornerShape(20.dp), color = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer) {
        Text(message, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun kindLabel(kind: String): String = stringResource(when (kind) {
    "skill" -> R.string.pm_kind_skill; "mcp" -> R.string.pm_kind_mcp; else -> R.string.pm_kind_plugin
})

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PluginInstallButton(enabled: Boolean, preparing: Boolean, progress: PluginProgress?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Button(onClick = onClick, enabled = enabled && !preparing, modifier = modifier.fillMaxWidth().heightIn(min = 54.dp).animateContentSize(),
        colors = ButtonDefaults.buttonColors(disabledContainerColor = if (preparing) scheme.primaryContainer else scheme.onSurface.copy(alpha = .12f),
            disabledContentColor = if (preparing) scheme.onPrimaryContainer else scheme.onSurface.copy(alpha = .38f))) {
        if (preparing) LoadingIndicator(Modifier.size(26.dp), color = scheme.onPrimaryContainer)
        else Icon(Icons.Rounded.Download, null, Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(if (preparing) pluginProgressLabel(progress) else stringResource(R.string.settings_action_install),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PluginDiscoverLoading() = Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp),
    color = MaterialTheme.colorScheme.secondaryContainer, tonalElevation = 3.dp) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LoadingIndicator(Modifier.size(80.dp))
        Text(stringResource(R.string.pm_discover_loading), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Text(stringResource(R.string.pm_discover_loading_hint), style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun pluginProgressLabel(progress: PluginProgress?): String = stringResource(when (progress?.stage) {
    "Downloading" -> R.string.pm_downloading
    "Checking bundle" -> R.string.pm_checking
    "Reading archive", "Reading folder" -> R.string.pm_reading
    "Installing runtime" -> R.string.pm_installing_runtime
    "Running installer" -> R.string.pm_running_installer
    "Installing plugin" -> R.string.pm_installing
    else -> R.string.pm_resolving
})

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PluginInstallingContent(name: String, progress: PluginProgress?) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, shadowElevation = 6.dp) {
            LoadingIndicator(Modifier.padding(20.dp).size(72.dp))
        }
        Text(name, style = MaterialTheme.typography.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(pluginProgressLabel(progress), style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val packages = progress?.packages
        when {
            packages != null && packages.packages.isNotEmpty() -> LinearProgressIndicator(
                progress = { packages.completed.size.toFloat() / packages.packages.size }, modifier = Modifier.fillMaxWidth())
            progress?.total?.let { it > 0 } == true -> LinearProgressIndicator(
                progress = { (progress.bytes.toFloat() / requireNotNull(progress.total)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            else -> LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        val detail = packages?.currentPackage ?: progress?.detail.orEmpty()
        if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun pluginOriginLabel(origin: PluginOrigin): String = when (origin.kind) {
    "npm" -> "npm · ${origin.target}@${origin.ref.ifBlank { "latest" }}"
    "github" -> "GitHub · ${origin.target}${origin.ref.takeIf(String::isNotBlank)?.let { " · $it" }.orEmpty()}${origin.subdirectory.takeIf(String::isNotBlank)?.let { " / $it" }.orEmpty()}" +
        origin.marketplace.takeIf { it.isNotBlank() && it != origin.target }?.let { " · $it" }.orEmpty()
    "url" -> origin.target
    "mcp" -> stringResource(R.string.pm_mcp_config)
    "installer" -> origin.target
    "builtin" -> stringResource(R.string.pm_built_in)
    "archive" -> stringResource(R.string.pm_local_archive)
    else -> stringResource(R.string.pm_local_folder)
}

/** Each tool's state on an installed plugin, with its last result and a button to install it (again). */
@Composable
private fun PluginToolsStatus(tools: List<PluginTool>, statuses: List<PluginToolStatus>, progress: Pair<String, PluginProgress>?, enabled: Boolean,
    onInstall: (PluginTool) -> Unit) {
    tools.forEach { tool ->
        val status = statuses.firstOrNull { it.name == tool.name }
        val state = status?.state ?: PluginToolStatus.MISSING
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tool.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(when (state) {
                        PluginToolStatus.READY -> R.string.pm_tool_ready
                        PluginToolStatus.FAILED -> R.string.pm_tool_failed
                        PluginToolStatus.OUTDATED -> R.string.pm_tool_outdated
                        else -> R.string.pm_tool_missing
                    }), style = MaterialTheme.typography.labelLarge,
                        color = if (state == PluginToolStatus.READY) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                val running = progress?.takeIf { it.first == tool.name }?.second
                if (running != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.pm_tool_installing, tool.name), style = MaterialTheme.typography.bodySmall)
                    if (running.detail.isNotBlank()) Text(running.detail, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    status?.message?.takeIf(String::isNotBlank)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = if (state == PluginToolStatus.READY) null else FontFamily.Monospace,
                            maxLines = 12, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { onInstall(tool) }, enabled = enabled && progress == null) {
                        Text(stringResource(if (state == PluginToolStatus.MISSING) R.string.pm_tool_install else R.string.pm_tool_reinstall))
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginContentsView(contents: PluginContents) {
    Text(contents.format, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    listOf(R.string.config_instructions to contents.instructions, R.string.config_skills to contents.skills,
        R.string.pm_agents to contents.agents, R.string.config_servers to contents.servers, R.string.pm_hooks to contents.hooks,
        R.string.pm_command_hooks to contents.commandHooks, R.string.pm_runtimes to contents.runtimes).forEach { (label, values) ->
        if (values.isNotEmpty()) {
            Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
            values.take(60).forEach { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            if (values.size > 60) Text("+${values.size - 60}", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (contents.runtimes.isNotEmpty()) Text(stringResource(R.string.pm_runtime_hint), style = MaterialTheme.typography.bodySmall)
    if (contents.tools.isNotEmpty()) {
        Text(stringResource(R.string.pm_tools), style = MaterialTheme.typography.titleSmall)
        contents.tools.forEach { tool ->
            Text("${tool.name} (${tool.runtimeLabel}): ${tool.commands.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
            Text(PluginTools.preview(tool), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(R.string.pm_tools_hint), style = MaterialTheme.typography.bodySmall)
    }
    if (contents.warnings.isNotEmpty()) {
        Text(stringResource(R.string.pm_notes), style = MaterialTheme.typography.titleSmall)
        contents.warnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun PluginInstallDialog(candidate: PreparedPlugin, workspace: WorkspaceFs?, workspaceLabel: String, manager: PluginManager,
    previous: InstalledPlugin?, busy: Boolean, progress: PluginProgress?, onCancel: () -> Unit,
    onDismiss: () -> Unit, onInstall: (String, String) -> Unit) {
    // Global is the default: most plugins are wanted in every Code workspace.
    var global by rememberSaveable(candidate.token) { mutableStateOf(previous?.let { it.scope == "global" } ?: true) }
    var manifest by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(candidate.token) {
        try { manifest = withContext(Dispatchers.IO) { candidate.root.resolve("plugin.json").readText() } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { manifest = null }
    }
    var reviewManifest by remember { mutableStateOf(false) }
    val scopeLocked = candidate.replacing != null || busy
    AlertDialog(onDismissRequest = { if (!busy) { if (reviewManifest) reviewManifest = false else onDismiss() } },
        shape = RoundedCornerShape(32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(if (busy) R.string.pm_installing else if (reviewManifest) R.string.pm_manifest else R.string.pm_install_title)) }, text = {
        if (busy) PluginInstallingContent(candidate.contents.name, progress)
        else if (reviewManifest) {
            com.androidharness.app.ui.common.SecureDialogEffect()
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(manifest.orEmpty(), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        } else Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(Icons.Rounded.Extension, null, Modifier.padding(12.dp).size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(candidate.contents.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (candidate.contents.version.isNotBlank()) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(candidate.contents.version, Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
            if (candidate.contents.description.isNotBlank()) Text(candidate.contents.description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.pm_scope), style = MaterialTheme.typography.titleSmall)
                PluginScopeOption(Icons.Rounded.Public, stringResource(R.string.pm_global_scope), stringResource(R.string.pm_global_scope_hint),
                    selected = global, enabled = !scopeLocked, onClick = { global = true })
                PluginScopeOption(Icons.Rounded.FolderOpen, workspaceLabel.ifBlank { stringResource(R.string.config_project) },
                    stringResource(if (workspace == null) R.string.pm_no_workspace_scope_hint else R.string.pm_workspace_scope_hint),
                    selected = !global, enabled = workspace != null && !scopeLocked, onClick = { global = false })
                if (candidate.replacing != null) Text(stringResource(R.string.pm_scope_locked_hint), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.pm_included), style = MaterialTheme.typography.titleSmall)
                    PluginContentsView(candidate.contents)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.pm_source), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(pluginOriginLabel(candidate.origin), style = MaterialTheme.typography.bodySmall)
                if (candidate.revision.isNotBlank()) Text(candidate.revision, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(stringResource(R.string.pm_review_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { reviewManifest = true }, enabled = manifest != null && !busy) { Text(stringResource(R.string.pm_manifest)) }
        }
    }, confirmButton = {
        if (!busy && reviewManifest) TextButton(onClick = { reviewManifest = false }) { Text(stringResource(R.string.pm_close)) }
        else if (!busy) Button(onClick = {
        val destination = previous?.scope ?: if (global) "global" else manager.workspaceScope(requireNotNull(workspace))
        onInstall(destination, previous?.scopeLabel ?: if (global) "Global" else workspaceLabel)
    }, enabled = !busy && (candidate.replacing == null || previous != null) && (global || workspace != null || previous != null)) { Text(stringResource(if (candidate.replacing == null) R.string.pm_install else R.string.pm_apply_update)) } },
        dismissButton = { if (!reviewManifest || busy) TextButton(onClick = if (busy) onCancel else onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}

@Composable
private fun PluginScopeOption(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, hint: String,
    selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) colors.secondaryContainer else colors.surfaceContainer,
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, colors.primary) else null,
        modifier = Modifier.fillMaxWidth().selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
            Icon(icon, null, Modifier.size(24.dp), tint = if (enabled || selected) tint else tint.copy(alpha = 0.38f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val alpha = if (enabled || selected) 1f else 0.38f
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = (if (selected) colors.onSecondaryContainer else colors.onSurface).copy(alpha = alpha))
                Text(hint, style = MaterialTheme.typography.bodySmall,
                    color = (if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant).copy(alpha = alpha))
            }
            RadioButton(selected = selected, onClick = null, enabled = enabled)
        }
    }
}

@Composable
internal fun starterDescription(name: String): String = stringResource(
    if (name == "review-workflow") R.string.pm_review_description else R.string.pm_test_description)

@Composable
private fun PluginSettingsDialog(name: String, settings: List<PluginSetting>, values: Map<String, String>, secrets: Set<String>, busy: Boolean,
    onDismiss: () -> Unit, onSave: (List<Pair<PluginSetting, String>>) -> Unit) {
    // Only fields the user touched are saved, so a stored secret is never overwritten with an empty value by accident.
    val edits = remember { mutableStateMapOf<String, String>() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.pm_settings_title, name)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.pm_settings_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            settings.forEach { setting ->
                val stored = if (setting.sensitive) null else values[setting.key]
                val hasSecret = setting.sensitive && setting.key in secrets
                OutlinedTextField(
                    value = edits[setting.key] ?: stored.orEmpty(),
                    onValueChange = { edits[setting.key] = it },
                    label = { Text(setting.title + if (setting.required) " *" else "") },
                    placeholder = { Text(if (hasSecret) stringResource(R.string.pm_setting_saved) else setting.default.orEmpty()) },
                    supportingText = { Text(listOfNotNull(setting.description.takeIf(String::isNotBlank), setting.key.takeIf { it != setting.title })
                        .joinToString(" · ")) },
                    singleLine = true,
                    visualTransformation = if (setting.sensitive) androidx.compose.ui.text.input.PasswordVisualTransformation()
                        else androidx.compose.ui.text.input.VisualTransformation.None,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }, confirmButton = {
        TextButton(onClick = { onSave(settings.mapNotNull { setting -> edits[setting.key]?.let { setting to it.trim() } }) }, enabled = !busy) {
            Text(stringResource(R.string.config_save))
        }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(android.R.string.cancel)) } })
}
