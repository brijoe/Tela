package app.tela.feature.apps

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.ripple
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.tela.AppContainer
import app.tela.R
import app.tela.core.model.TvApp
import app.tela.core.adb.TvBinding
import app.tela.ui.PageHeader
import app.tela.ui.HeaderAction
import app.tela.ui.SearchField
import app.tela.ui.TelaIcons
import app.tela.ui.rememberAppHapticFeedback
import app.tela.ui.theme.Accent
import app.tela.ui.theme.Danger
import app.tela.ui.theme.Line
import app.tela.ui.theme.Surface
import app.tela.ui.theme.TextMuted
import app.tela.ui.theme.TextPrimary
import app.tela.ui.telaViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppFilter { ALL, USER, SYSTEM, FAVORITES }

data class AppsUi(
    val loading: Boolean = false,
    val apps: List<TvApp> = emptyList(),
    val query: String = "",
    val filter: AppFilter = AppFilter.USER,
    val message: String? = null,
    val selected: TvApp? = null,
    val confirmUninstall: TvApp? = null,
    val confirmClear: TvApp? = null,
    val error: String? = null,
    val favorites: Set<String> = emptySet(),
    val favoriteApps: List<TvApp> = emptyList(),
    val deviceName: String = "",
    val deviceId: String? = null,
    val catalogSize: Int = 0,
    val catalogRead: Boolean = false,
    val launchingPackage: String? = null,
    val launchingLabel: String? = null,
    val launchRequestId: Long? = null,
)

internal class AppsViewModel(private val container: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(AppsUi(loading = true))
    val ui = _ui.asStateFlow()
    private var currentBinding: TvBinding? = null
    private var dialogBinding: TvBinding? = null
    private var catalogApps: List<TvApp> = emptyList()
    private var favorites: Set<String> = emptySet()
    private val launchGate = AppLaunchGate()
    private val apkController = ApkInstallController(container.appContext, container.session, container.tasks, viewModelScope) { binding ->
        viewModelScope.launch {
            if (container.session.matches(binding)) container.helpers.refreshApps()
        }
    }
    val apkInstall = apkController.state

    init {
        viewModelScope.launch {
            combine(container.session.state, container.helpers.catalog, container.devicePreferences.preferences) { state, catalog, preferences ->
                Triple(state, catalog, preferences)
            }.collect { (state, catalog, preferences) ->
                val binding = if (state is app.tela.core.model.ConnState.Connected) runCatching { container.session.binding() }.getOrNull() else null
                val changed = binding?.key != currentBinding?.key
                currentBinding = binding
                if (changed) {
                    launchGate.bind(binding?.key)
                    dialogBinding = null
                    catalogApps = emptyList()
                    apkController.targetChanged(binding?.key)
                    _ui.value = AppsUi(loading = binding != null)
                }
                favorites = binding?.device?.id?.let { preferences[it]?.favorites }.orEmpty()
                val matchingCatalog = binding != null && catalog.deviceId == binding.device.id
                catalogApps = when {
                    !matchingCatalog -> emptyList()
                    catalog.error != null && catalog.apps.isEmpty() && catalogApps.isNotEmpty() -> catalogApps
                    else -> catalog.apps
                }
                _ui.update {
                    it.copy(
                        deviceId = binding?.device?.id,
                        deviceName = binding?.device?.displayName.orEmpty(),
                        favorites = favorites,
                        favoriteApps = catalogApps.filter { app -> app.packageName in favorites },
                        apps = filterApps(it.filter),
                        catalogSize = catalogApps.size,
                        catalogRead = matchingCatalog && !catalog.loading && catalog.error == null,
                        loading = binding != null && (!matchingCatalog || catalog.loading),
                        error = catalog.error.takeIf { matchingCatalog },
                    )
                }
            }
        }
    }

    private fun filterApps(filter: AppFilter) = catalogApps.filter { app ->
        when (filter) {
            AppFilter.ALL -> true
            AppFilter.USER -> !app.system
            AppFilter.SYSTEM -> app.system
            AppFilter.FAVORITES -> app.packageName in favorites
        }
    }

    private fun capture(): TvBinding? = runCatching { container.session.binding() }.getOrNull()?.takeIf {
        it.key == currentBinding?.key
    }

    private fun targetFor(app: TvApp): TvBinding? {
        if (catalogApps.none { it === app }) return null
        val selectedTarget = dialogBinding
        if (selectedTarget != null) {
            return selectedTarget.takeIf { container.session.matches(it) && it.key == currentBinding?.key }
        }
        return capture()
    }

    private fun message(binding: TvBinding, text: String) {
        if (container.session.matches(binding)) _ui.update { it.copy(message = text) }
    }

    private fun failure(binding: TvBinding, error: Exception) {
        message(binding, container.appContext.getString(R.string.action_failed, error.message ?: error.javaClass.simpleName))
    }

    fun refresh() {
        val target = capture() ?: return
        viewModelScope.launch {
            try { if (container.session.matches(target)) container.helpers.refreshApps() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failure(target, error) }
        }
    }

    fun setQuery(value: String) = _ui.update { it.copy(query = value) }
    fun setFilter(filter: AppFilter) = _ui.update { it.copy(filter = filter, query = "", apps = filterApps(filter)) }

    fun select(app: TvApp?) {
        if (app != null && catalogApps.none { it === app }) return
        dialogBinding = if (app == null) null else capture()
        _ui.update { it.copy(selected = app.takeIf { dialogBinding != null }) }
    }

    fun askUninstall(app: TvApp?) {
        val target = app?.let(::targetFor)
        dialogBinding = target
        _ui.update { it.copy(confirmUninstall = app.takeIf { target != null }, selected = null) }
    }

    fun askClear(app: TvApp?) {
        val target = app?.let(::targetFor)
        dialogBinding = target
        _ui.update { it.copy(confirmClear = app.takeIf { target != null }, selected = null) }
    }

    fun launch(app: TvApp) {
        val activity = app.launchActivity ?: return select(app)
        val target = targetFor(app) ?: return
        val request = launchGate.begin(target.key, app.packageName)
        if (request == null) {
            if (container.session.matches(target) && _ui.value.launchingPackage != null) {
                message(target, container.appContext.getString(R.string.apps_usability_launch_busy))
            }
            return
        }
        select(null)
        _ui.update { it.copy(launchingPackage = app.packageName, launchingLabel = app.label, launchRequestId = request.id) }
        viewModelScope.launch {
            try {
                if (!container.session.matches(target)) return@launch
                container.repository.launch(app.packageName, activity, target)
                if (launchGate.owns(request) && container.session.matches(target)) {
                    message(target, container.appContext.getString(R.string.apps_usability_launch_requested, app.label))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (launchGate.owns(request) && container.session.matches(target)) failure(target, error)
            } finally {
                if (launchGate.finish(request)) _ui.update {
                    if (it.launchRequestId == request.id) it.copy(launchingPackage = null, launchingLabel = null, launchRequestId = null) else it
                }
            }
        }
    }

    fun forceStop(app: TvApp) {
        if (app.system) return
        val target = targetFor(app) ?: return
        select(null)
        viewModelScope.launch {
            try { container.repository.forceStop(app.packageName, target) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failure(target, error) }
        }
    }

    fun clearData(app: TvApp) {
        val target = dialogBinding?.takeIf { container.session.matches(it) && it.key == currentBinding?.key } ?: return
        if (app.system || _ui.value.confirmClear?.packageName != app.packageName) return
        askClear(null)
        viewModelScope.launch {
            try {
                container.repository.clearData(app.packageName, target)
                message(target, container.appContext.getString(R.string.apps_cleared))
                if (container.session.matches(target)) container.helpers.refreshApps()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failure(target, error) }
        }
    }

    fun uninstall(app: TvApp) {
        val target = dialogBinding?.takeIf { container.session.matches(it) && it.key == currentBinding?.key } ?: return
        if (app.system || _ui.value.confirmUninstall?.packageName != app.packageName) return
        askUninstall(null)
        viewModelScope.launch {
            try {
                check(container.repository.uninstall(app.packageName, target)) { container.appContext.getString(R.string.apps_uninstall_unconfirmed) }
                message(target, container.appContext.getString(R.string.apps_uninstalled))
                if (container.session.matches(target)) container.helpers.refreshApps()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failure(target, error) }
        }
    }

    fun toggleFavorite(app: TvApp) {
        val target = targetFor(app) ?: return
        select(null)
        viewModelScope.launch {
            try {
                if (!container.session.matches(target)) return@launch
                container.devicePreferences.toggleFavorite(target.device.id, app.packageName)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { failure(target, error) }
        }
    }

    fun beginInstallSelection(): Boolean = capture()?.let(apkController::beginSelection) ?: false
    fun cancelInstallSelection() = apkController.pickerCancelled()
    fun install(uri: Uri) = apkController.selected(uri)
    fun confirmInstall() = apkController.confirm()
    fun cancelInstall() = apkController.cancel()
    fun dismissInstall() = apkController.dismiss()

    override fun onCleared() {
        launchGate.clear()
        apkController.close()
    }

    fun consumeMessage(expected: String?) = _ui.update { if (it.message == expected) it.copy(message = null) else it }
}

@Composable
fun AppsScreen(container: AppContainer, onChooseDevice: () -> Unit = {}) {
    val connection by container.session.state.collectAsStateWithLifecycle()
    if (connection !is app.tela.core.model.ConnState.Connected) {
        AppsConnectionRequired(onChooseDevice)
        return
    }
    val vm = telaViewModel { AppsViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val apkInstall by vm.apkInstall.collectAsStateWithLifecycle()
    androidx.activity.compose.BackHandler(enabled = ui.selected != null) { vm.select(null) }
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.install(uri) else vm.cancelInstallSelection() }
    LaunchedEffect(ui.message, ui.deviceId) {
        val message = ui.message
        if (message != null) {
            kotlinx.coroutines.delay(2_600)
            vm.consumeMessage(message)
        }
    }

    val filtered = remember(ui.apps, ui.query) {
        val query = ui.query.trim()
        if (query.isEmpty()) ui.apps
        else ui.apps.filter { it.label.contains(query, true) || it.packageName.contains(query, true) }
    }
    val emptyState = appsEmptyState(
        visibleCount = filtered.size,
        catalogCount = ui.catalogSize,
        catalogRead = ui.catalogRead,
        loading = ui.loading,
        hasError = ui.error != null,
        query = ui.query,
        filter = ui.filter,
    )

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PageHeader(
                title = stringResource(R.string.apps_title),
                deviceName = ui.deviceName,
                onChooseDevice = onChooseDevice,
                actions = {
                    HeaderAction(
                        icon = TelaIcons.Refresh,
                        description = stringResource(R.string.action_refresh),
                        enabled = ui.deviceId != null && !ui.loading,
                        onClick = vm::refresh,
                    )
                    HeaderAction(
                        icon = TelaIcons.Plus,
                        description = stringResource(R.string.apps_pick_apk),
                        enabled = ui.deviceId != null && !apkInstall.busy,
                        emphasized = true,
                        onClick = {
                            if (vm.beginInstallSelection()) picker.launch(arrayOf("application/vnd.android.package-archive"))
                        },
                    )
                },
            )
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val grid = appsGridLayout((maxWidth.value - 36f).coerceAtLeast(1f), LocalDensity.current.fontScale)
                LazyVerticalGrid(
                    columns = GridCells.Fixed(grid.columns),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                ) {
                    item(key = "apps_controls", span = { GridItemSpan(maxLineSpan) }) {
                        AppsListHeader(ui, vm, grid.cellWidthDp, filtered.size)
                    }
                    if (emptyState == AppsEmptyState.CONTENT) {
                        items(filtered, key = { "app:${it.packageName}" }) { app ->
                            AppTile(app, launching = ui.launchingPackage == app.packageName, onClick = { vm.launch(app) }, onLongClick = { vm.select(app) })
                        }
                    } else item(key = "apps_empty", span = { GridItemSpan(maxLineSpan) }) {
                        if (emptyState == AppsEmptyState.LOADING) {
                            Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Accent)
                            }
                        } else AppsEmptyContent(
                            state = emptyState,
                            query = ui.query,
                            filter = ui.filter,
                            onClearQuery = { vm.setQuery("") },
                            onShowAll = { vm.setFilter(AppFilter.ALL) },
                            onRefresh = vm::refresh,
                            refreshEnabled = !ui.loading,
                        )
                    }
                }
            }
        }

        ui.selected?.let { app ->
            ActionSheet(
                app = app,
                onDismiss = { vm.select(null) },
                onOpen = { vm.launch(app) },
                onForceStop = { vm.forceStop(app) },
                onClearData = { vm.askClear(app) },
                onUninstall = { vm.askUninstall(app) },
                favorite = app.packageName in ui.favorites,
                onFavorite = { vm.toggleFavorite(app) },
            )
        }

        ui.confirmClear?.let { app ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { vm.askClear(null) },
                title = { Text(stringResource(R.string.apps_clear_title, app.label)) },
                text = { Text(stringResource(R.string.apps_target_confirmation, ui.deviceName) + "\n\n" + stringResource(R.string.apps_clear_body)) },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { vm.clearData(app) }) {
                        Text(stringResource(R.string.apps_clear_data), color = Danger)
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { vm.askClear(null) }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
                containerColor = Surface,
            )
        }

        ui.confirmUninstall?.let { app ->
            ConfirmUninstall(
                app = app,
                onDismiss = { vm.askUninstall(null) },
                onConfirm = { vm.uninstall(app) },
                targetName = ui.deviceName,
            )
        }

        ApkInstallUi(apkInstall, vm::confirmInstall, vm::cancelInstall, vm::dismissInstall)

        ui.message?.let { text ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xF2141B27))
                    .border(1.dp, Line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(text, color = Color(0xFFC6D2EC), fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun AppsListHeader(ui: AppsUi, vm: AppsViewModel, favoriteWidth: Float, visibleCount: Int) {
    Column(Modifier.fillMaxWidth()) {
        Spacer(Modifier.height(8.dp))
        if (ui.favoriteApps.isNotEmpty() && ui.query.isBlank() && ui.filter != AppFilter.FAVORITES) {
            Text(stringResource(R.string.apps_favorite_shortcuts), color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
            LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(ui.favoriteApps.size, key = { index -> ui.favoriteApps[index].packageName }) { index ->
                    val app = ui.favoriteApps[index]
                    Box(Modifier.width(favoriteWidth.dp)) {
                        AppTile(app, launching = ui.launchingPackage == app.packageName, onClick = { vm.launch(app) }, onLongClick = { vm.select(app) })
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        ui.error?.let { error ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(error, color = Danger, fontSize = 14.sp, maxLines = 4, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = vm::refresh, enabled = !ui.loading) {
                    Text(stringResource(R.string.action_retry))
                }
            }
        }
        ui.launchingLabel?.let { label ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                Text(stringResource(R.string.apps_usability_launching_app, label), color = TextMuted,
                    fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }
        SearchField(ui.query, vm::setQuery, stringResource(R.string.apps_search_hint))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(stringResource(R.string.apps_filter_favorites), ui.filter == AppFilter.FAVORITES) { vm.setFilter(AppFilter.FAVORITES) }
            FilterChip(stringResource(R.string.apps_filter_all), ui.filter == AppFilter.ALL) { vm.setFilter(AppFilter.ALL) }
            FilterChip(stringResource(R.string.apps_filter_user), ui.filter == AppFilter.USER) { vm.setFilter(AppFilter.USER) }
            FilterChip(stringResource(R.string.apps_filter_system), ui.filter == AppFilter.SYSTEM) { vm.setFilter(AppFilter.SYSTEM) }
        }
        Text(
            when {
                ui.loading -> stringResource(R.string.apps_loading)
                ui.catalogSize == 0 && (!ui.catalogRead || ui.error != null) -> stringResource(R.string.apps_usability_count_unknown)
                ui.query.isNotBlank() -> stringResource(R.string.apps_usability_match_count, visibleCount)
                else -> stringResource(R.string.apps_count, ui.apps.size)
            },
            color = TextMuted, fontSize = 12.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun AppsEmptyContent(
    state: AppsEmptyState,
    query: String,
    filter: AppFilter,
    onClearQuery: () -> Unit,
    onShowAll: () -> Unit,
    onRefresh: () -> Unit,
    refreshEnabled: Boolean,
) {
    val title = when (state) {
        AppsEmptyState.QUERY_NO_MATCH -> R.string.apps_usability_no_match
        AppsEmptyState.FAVORITES_EMPTY -> R.string.apps_usability_no_favorites
        AppsEmptyState.USER_EMPTY -> R.string.apps_usability_no_user_apps
        AppsEmptyState.SYSTEM_EMPTY -> R.string.apps_usability_no_system_apps
        AppsEmptyState.NOT_READ -> R.string.apps_usability_not_read
        AppsEmptyState.READ_FAILED -> R.string.apps_usability_read_failed
        AppsEmptyState.NO_APPS -> R.string.apps_usability_catalog_empty
        AppsEmptyState.CONTENT, AppsEmptyState.LOADING -> return
    }
    val body = when (state) {
        AppsEmptyState.QUERY_NO_MATCH -> R.string.apps_usability_search_advice
        AppsEmptyState.FAVORITES_EMPTY -> R.string.apps_usability_favorites_advice
        AppsEmptyState.USER_EMPTY, AppsEmptyState.SYSTEM_EMPTY -> R.string.apps_usability_filter_advice
        AppsEmptyState.READ_FAILED -> R.string.apps_usability_failed_advice
        else -> R.string.apps_usability_refresh_advice
    }
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp)) {
        Text(stringResource(title), color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Text(stringResource(body), color = TextMuted, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (query.isNotBlank() && state == AppsEmptyState.QUERY_NO_MATCH) {
                androidx.compose.material3.TextButton(onClick = onClearQuery) { Text(stringResource(R.string.apps_usability_clear_search)) }
            }
            if (state in setOf(AppsEmptyState.QUERY_NO_MATCH, AppsEmptyState.FAVORITES_EMPTY, AppsEmptyState.USER_EMPTY, AppsEmptyState.SYSTEM_EMPTY) && filter != AppFilter.ALL) {
                androidx.compose.material3.TextButton(onClick = onShowAll) { Text(stringResource(R.string.apps_usability_show_all)) }
            }
            if (state == AppsEmptyState.NOT_READ || state == AppsEmptyState.NO_APPS) {
                androidx.compose.material3.TextButton(onClick = onRefresh, enabled = refreshEnabled) { Text(stringResource(R.string.action_retry)) }
            }
        }
    }
}

@Composable
private fun AppsConnectionRequired(onConnect: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        PageHeader(title = stringResource(R.string.apps_title))
        Column(
            Modifier.fillMaxWidth().weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(TelaIcons.Apps, null, Modifier.size(48.dp), tint = Accent)
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.apps_connect_title), color = TextPrimary,
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.apps_connect_body), color = TextMuted, fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            app.tela.ui.TelaButton(
                text = stringResource(R.string.apps_connect_action),
                onClick = onConnect,
                icon = TelaIcons.Tv,
            )
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color(0x296C8CFF) else Color(0x0AFFFFFF))
            .border(1.dp, if (selected) Color(0x6B6C8CFF) else Color(0x0FFFFFFF), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) Color(0xFFBAC9FF) else Color(0xFF9AA6BC),
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(app: TvApp, launching: Boolean = false, onClick: () -> Unit, onLongClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = tween(durationMillis = 100),
        label = "appTilePress",
    )
    val feedback = rememberAppHapticFeedback()
    val launchingDescription = stringResource(R.string.apps_usability_launching)
    Column(
        Modifier
            .semantics { if (launching) stateDescription = launchingDescription }
            .scale(scale)
            .clip(RoundedCornerShape(14.dp))
            .background(if (pressed) Accent.copy(alpha = 0.16f) else Color.Transparent)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(color = Accent),
                role = Role.Button,
                // Handle both gestures here so the global preference controls every pulse.
                hapticFeedbackEnabled = false,
                onClick = {
                    feedback(false)
                    onClick()
                },
                onLongClick = {
                    feedback(true)
                    onLongClick()
                },
            )
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(66.dp)
                .clip(RoundedCornerShape(19.dp))
                .background(Color(app.colorSeed))
                .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(19.dp)),
            contentAlignment = Alignment.Center,
        ) {
            AppIcon(app, 66)
            if (launching) {
                Box(Modifier.fillMaxSize().background(Color(0x99070A0F)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Accent)
                }
            }
        }
        Text(
            app.label,
            color = Color(0xFF9AA6BC),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            minLines = 2,
            maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
        )
    }
}

@Composable
private fun AppIcon(app: TvApp, size: Int) {
    val bitmap by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, app.iconPath) {
        value = withContext(Dispatchers.IO) {
            app.iconPath?.let { runCatching { android.graphics.BitmapFactory.decodeFile(it) }.getOrNull() }
        }
    }
    val image = bitmap
    if (image != null) {
        androidx.compose.foundation.Image(
            image.asImageBitmap(), app.label, modifier = Modifier.size(size.dp),
        )
    } else {
        Text(app.initial, color = Color.White, fontSize = (size * 0.3f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ActionSheet(
    app: TvApp,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onForceStop: () -> Unit,
    onClearData: () -> Unit,
    onUninstall: () -> Unit,
    favorite: Boolean,
    onFavorite: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .clickable(onClick = onDismiss)
            .background(Color(0x99000000)),
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Surface)
                .clickable { }
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Color(app.colorSeed)),
                    contentAlignment = Alignment.Center,
                ) {
                    AppIcon(app, 44)
                }
                Column(Modifier.weight(1f)) {
                    Text(app.label, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(app.packageName, color = Color(0xFF6F7C92), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(16.dp))
            SheetAction(
                stringResource(if (favorite) R.string.apps_remove_favorite else R.string.apps_add_favorite),
                if (favorite) TelaIcons.Check else TelaIcons.Plus,
                onFavorite,
            )
            if (app.launchActivity != null) SheetAction(stringResource(R.string.action_open), TelaIcons.Play, onOpen)
            if (!app.system) {
                SheetAction(stringResource(R.string.apps_force_stop), TelaIcons.Stop, onForceStop)
                SheetAction(stringResource(R.string.apps_clear_data), TelaIcons.Refresh, onClearData)
                SheetAction(stringResource(R.string.action_uninstall), TelaIcons.Trash, onUninstall, danger = true)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun SheetAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = if (danger) Danger else Color(0xFFAEBBD2), modifier = Modifier.size(19.dp))
        Text(label, color = if (danger) Danger else Color(0xFFDBE3F3), fontSize = 14.sp)
    }
}

@Composable
private fun ConfirmUninstall(app: TvApp, onDismiss: () -> Unit, onConfirm: () -> Unit, targetName: String) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.apps_uninstall_title, app.label), color = TextPrimary, fontSize = 16.sp) },
        text = { Text(stringResource(R.string.apps_target_confirmation, targetName) + "\n\n" + stringResource(R.string.apps_uninstall_body), color = TextMuted, fontSize = 14.sp) },
        confirmButton = {
            Text(
                stringResource(R.string.action_uninstall),
                color = Danger,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onConfirm).padding(8.dp),
            )
        },
        dismissButton = {
            Text(
                stringResource(R.string.action_cancel),
                color = TextMuted,
                fontSize = 14.sp,
                modifier = Modifier.clickable(onClick = onDismiss).padding(8.dp),
            )
        },
        containerColor = Surface,
    )
}
