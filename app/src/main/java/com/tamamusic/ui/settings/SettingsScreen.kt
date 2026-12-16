package com.tamamusic.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.imageLoader
import com.tamamusic.R
import com.tamamusic.data.local.AudioCacheSize
import com.tamamusic.data.local.HiddenArtist
import com.tamamusic.data.local.LibraryData
import com.tamamusic.data.local.LyricsBackgroundBlur
import com.tamamusic.data.update.UpdateUiState
import com.tamamusic.data.update.installedVersion
import com.tamamusic.di.AppContainer
import com.tamamusic.ui.components.ConfirmDialog
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.pressScale
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaMotion
import com.tamamusic.ui.theme.TamaRadius
import androidx.compose.ui.text.font.FontWeight
import com.tamamusic.data.local.ImportMatcher
import com.tamamusic.data.local.ImportPreviewRow
import com.tamamusic.data.local.PlaylistTransferCodec
import com.tamamusic.data.local.TransferFormat
import com.tamamusic.domain.model.Track
import com.tamamusic.util.formatBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appContext = LocalContext.current.applicationContext
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            container.preferencesStore,
            container.libraryTransfer,
            container.listeningHistoryStore,
            container.listeningStatsStore,
            container.lyricsStore,
            container.trackCacheStore,
            container.searchCacheStore,
            container.detailCacheStore,
            container.homeCacheStore,
            container.audioCacheHolder,
            imageCacheSizeBytes = {
                withContext(Dispatchers.IO) {
                    runCatching { appContext.imageLoader.diskCache?.size ?: 0L }.getOrDefault(0L)
                }
            },
            clearImageCacheOp = {
                runCatching { appContext.imageLoader.memoryCache?.clear() }
                runCatching { appContext.imageLoader.diskCache?.clear() }
            },
            offlineStore = container.offlineStore,
        ),
    )
    val personalizationEnabled by viewModel.personalizationEnabled.collectAsStateWithLifecycle()
    val preferOriginals by viewModel.preferOriginals.collectAsStateWithLifecycle()
    val explorationLevel by viewModel.explorationLevel.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val lyricsPreferences by viewModel.lyricsPreferences.collectAsStateWithLifecycle()
    val audioCacheEnabled by viewModel.audioCacheEnabled.collectAsStateWithLifecycle()
    val audioCacheMaxBytes by viewModel.audioCacheMaxBytes.collectAsStateWithLifecycle()
    val lyricsPrefetchEnabled by viewModel.lyricsPrefetchEnabled.collectAsStateWithLifecycle()
    val cacheStats by viewModel.cacheStats.collectAsStateWithLifecycle()
    val transferStatus by viewModel.transferStatus.collectAsStateWithLifecycle()
    val transferBusy by viewModel.transferBusy.collectAsStateWithLifecycle()
    val library by container.libraryStore.libraryFlow.collectAsStateWithLifecycle(
        initialValue = LibraryData(),
    )
    val hiddenArtists by container.hiddenArtistsStore.hiddenFlow.collectAsStateWithLifecycle(
        initialValue = emptyList(),
    )
    val updateState by container.updateManager.state.collectAsStateWithLifecycle()
    val installedAppVersion = remember(appContext) { installedVersion(appContext) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, container.updateManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                container.updateManager.onResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var showClearHistoryConfirm by remember { mutableStateOf(false) }
    var cacheConfirmTarget by remember { mutableStateOf<String?>(null) }
    var showExportSheet by remember { mutableStateOf(false) }
    var exportSelection by remember { mutableStateOf<ExportSelection?>(null) }
    var importPreview by viewModel.importPreviewState
    var importMatching by viewModel.importMatchingState
    var importDone by viewModel.importDoneState
    var importTotal by viewModel.importTotalState
    var importMatchingTitle by viewModel.importMatchingTitleState
    var importMatchingArtist by viewModel.importMatchingArtistState
    var importDefaultName by viewModel.importDefaultNameState
    var importJob by viewModel.importJobState
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    // Deterministic default file names: playlist/favorites + ISO date.
    fun datedFileName(base: String, extension: String): String {
        val safeBase = PlaylistTransferCodec.safeFileName(base)
        val date = LocalDate.now().toString()
        return "$safeBase-$date.$extension"
    }

    var pendingCsvLibrary by viewModel.pendingCsvLibraryState
    val csvExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        val pending = pendingCsvLibrary
        pendingCsvLibrary = null
        if (uri != null && pending != null) {
            viewModel.exportCsvTo(uri, pending)
        }
    }

    // M3U is one file per source playlist: queue through the SAF picker.
    var m3uExportQueue by viewModel.m3uExportQueueState
    var m3uExportIndex by viewModel.m3uExportIndexState
    var pendingExport by viewModel.pendingExportState

    val launchNextM3uExport = remember {
        object : (Pair<String, List<Track>>) -> Unit {
            lateinit var launcher: androidx.activity.result.ActivityResultLauncher<String>

            override fun invoke(target: Pair<String, List<Track>>) {
                pendingExport = PendingExport(target.first, target.second)
                launcher.launch(datedFileName(target.first, "m3u8"))
            }
        }
    }
    val m3uExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri ->
        val pending = pendingExport
        pendingExport = null
        if (uri == null || pending == null) {
            m3uExportQueue = emptyList()
            m3uExportIndex = 0
            return@rememberLauncherForActivityResult
        }
        viewModel.exportM3uTo(uri, pending.name, pending.tracks)
        val nextIndex = m3uExportIndex + 1
        val next = m3uExportQueue.getOrNull(nextIndex)
        if (next != null) {
            m3uExportIndex = nextIndex
            launchNextM3uExport(next)
        } else {
            m3uExportQueue = emptyList()
            m3uExportIndex = 0
        }
    }.also { launchNextM3uExport.launcher = it }

    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val (rows, _) = viewModel.readImportRows(uri)
                if (rows.isEmpty()) {
                    viewModel.failTransfer(
                        appContext.getString(R.string.transfer_import_no_rows),
                    )
                    return@launch
                }
                val libraryTracks = library.favorites +
                    library.playlists.flatMap { it.tracks }
                val matcher = ImportMatcher(
                    container.musicRepository,
                    container.trackCacheStore,
                )
                viewModel.startImportMatching(
                    rows = rows,
                    libraryTracks = libraryTracks,
                    matcher = matcher,
                    emptyFileMessage = appContext.getString(R.string.transfer_import_empty_file),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                viewModel.failTransfer(
                    error.message?.takeIf { it.isNotBlank() }
                        ?: appContext.getString(R.string.transfer_import_empty_file),
                )
            }
        }
    }

    if (showExportSheet) {
        ExportSheet(
            library = library,
            onDismiss = { showExportSheet = false },
            onConfirm = { selection ->
                exportSelection = selection
                showExportSheet = false
                when (selection.format) {
                    TransferFormat.CSV -> {
                        val subset = buildExportLibrary(library, selection)
                        pendingCsvLibrary = subset
                        val base = exportBaseName(library, selection)
                        csvExportLauncher.launch(datedFileName(base, "csv"))
                    }
                    TransferFormat.M3U -> {
                        val targets = buildM3uTargets(library, selection)
                        m3uExportQueue = targets
                        m3uExportIndex = 0
                        targets.firstOrNull()?.let { launchNextM3uExport(it) }
                    }
                }
            },
        )
    }

    if (importMatching || importPreview.isNotEmpty()) {
        ImportPreviewSheet(
            library = library,
            defaultNewPlaylistName = importDefaultName,
            rows = importPreview,
            matching = importMatching,
            matchDone = importDone,
            matchTotal = importTotal,
            matchingTitle = importMatchingTitle,
            matchingArtist = importMatchingArtist,
            onCancelMatching = {
                importJob?.cancel()
                importMatching = false
            },
            onDismiss = {
                importJob?.cancel()
                importMatching = false
                importPreview = emptyList()
            },
            onConfirm = { tracks, destination ->
                importJob?.cancel()
                importJob = null
                importMatching = false
                importPreview = emptyList()
                viewModel.commitImport(tracks, destination)
            },
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.detail_back),
                    tint = Cream,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(R.string.settings_title).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        ) {
            item(key = "title") {
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    Text(
                        text = stringResource(R.string.settings_eyebrow).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Gold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.displayMedium,
                        color = Cream,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                }
            }

            item(key = "group-discovery") {
                SettingsGroupLabel(text = stringResource(R.string.settings_group_discovery))
            }

            item(key = "originality") {
                SettingsCard(active = preferOriginals) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_prefer_originals),
                                style = MaterialTheme.typography.titleMedium,
                                color = Cream,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = stringResource(R.string.settings_prefer_originals_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                            )
                        }
                        Spacer(modifier = Modifier.size(14.dp))
                        Switch(
                            checked = preferOriginals,
                            onCheckedChange = viewModel::setPreferOriginals,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = Gold,
                                checkedThumbColor = Ink,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                                uncheckedThumbColor = Muted,
                            ),
                        )
                    }
                }
            }

            item(key = "personalization") {
                SettingsCard(active = personalizationEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_personalization),
                                style = MaterialTheme.typography.titleMedium,
                                color = Cream,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = stringResource(R.string.settings_personalization_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                            )
                        }
                        Spacer(modifier = Modifier.size(14.dp))
                        Switch(
                            checked = personalizationEnabled,
                            onCheckedChange = viewModel::setPersonalizationEnabled,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = Gold,
                                checkedThumbColor = Ink,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                                uncheckedThumbColor = Muted,
                            ),
                        )
                    }
                }
            }

            item(key = "exploration") {
                SettingsCard {
                    Text(
                        text = stringResource(R.string.settings_exploration),
                        style = MaterialTheme.typography.titleMedium,
                        color = Cream,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = stringResource(R.string.settings_exploration_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.height(12.dp))
                    // Local drag state: the persisted flow lags behind the
                    // finger, and binding the thumb to it snaps mid-drag.
                    var draggingExploration by remember { mutableStateOf<Float?>(null) }
                    val sliderExploration = draggingExploration ?: explorationLevel
                    Slider(
                        value = sliderExploration,
                        onValueChange = { draggingExploration = it },
                        onValueChangeFinished = {
                            draggingExploration?.let(viewModel::setExplorationLevel)
                            draggingExploration = null
                        },
                        valueRange = 0f..1f,
                        enabled = personalizationEnabled,
                        colors = SliderDefaults.colors(
                            thumbColor = Gold,
                            activeTrackColor = Gold,
                            inactiveTrackColor = Color.White.copy(alpha = 0.14f),
                            activeTickColor = Color.Transparent,
                            inactiveTickColor = Color.Transparent,
                        ),
                    )
                    Text(
                        text = "${(sliderExploration * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = Gold,
                    )
                }
            }

            item(key = "group-lyrics") {
                SettingsGroupLabel(text = stringResource(R.string.settings_group_lyrics))
            }

            item(key = "lyrics-background") {
                SettingsCard {
                    Text(
                        text = stringResource(R.string.lyrics_background_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Cream,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = stringResource(R.string.lyrics_background_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        BlurLevelChip(
                            label = stringResource(R.string.lyrics_background_off),
                            selected = lyricsPreferences.backgroundBlur == LyricsBackgroundBlur.OFF,
                            onClick = { viewModel.setLyricsBackgroundBlur(LyricsBackgroundBlur.OFF) },
                        )
                        BlurLevelChip(
                            label = stringResource(R.string.lyrics_background_low),
                            selected = lyricsPreferences.backgroundBlur == LyricsBackgroundBlur.LOW,
                            onClick = { viewModel.setLyricsBackgroundBlur(LyricsBackgroundBlur.LOW) },
                        )
                        BlurLevelChip(
                            label = stringResource(R.string.lyrics_background_medium),
                            selected = lyricsPreferences.backgroundBlur == LyricsBackgroundBlur.MEDIUM,
                            onClick = { viewModel.setLyricsBackgroundBlur(LyricsBackgroundBlur.MEDIUM) },
                        )
                        BlurLevelChip(
                            label = stringResource(R.string.lyrics_background_high),
                            selected = lyricsPreferences.backgroundBlur == LyricsBackgroundBlur.HIGH,
                            onClick = { viewModel.setLyricsBackgroundBlur(LyricsBackgroundBlur.HIGH) },
                        )
                    }
                }
            }

            item(key = "lyrics-auto-scroll") {
                SettingsCard(active = lyricsPreferences.autoScrollEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.lyrics_auto_scroll_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = Cream,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = stringResource(R.string.lyrics_auto_scroll_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                            )
                        }
                        Spacer(Modifier.size(14.dp))
                        Switch(
                            checked = lyricsPreferences.autoScrollEnabled,
                            onCheckedChange = viewModel::setLyricsAutoScroll,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = Gold,
                                checkedThumbColor = Ink,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                                uncheckedThumbColor = Muted,
                            ),
                        )
                    }
                }
            }

            item(key = "lyrics-prefetch") {
                SettingsCard(active = lyricsPrefetchEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_lyrics_prefetch),
                                style = MaterialTheme.typography.titleMedium,
                                color = Cream,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = stringResource(R.string.settings_lyrics_prefetch_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                            )
                        }
                        Spacer(Modifier.size(14.dp))
                        Switch(
                            checked = lyricsPrefetchEnabled,
                            onCheckedChange = viewModel::setLyricsPrefetchEnabled,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = Gold,
                                checkedThumbColor = Ink,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                                uncheckedThumbColor = Muted,
                            ),
                        )
                    }
                }
            }

            item(key = "group-data") {
                SettingsGroupLabel(text = stringResource(R.string.settings_group_data))
            }

            item(key = "clear-recent-searches") {
                SettingsCard {
                    Text(
                        text = stringResource(R.string.settings_clear_recent_searches),
                        style = MaterialTheme.typography.titleMedium,
                        color = Cream,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = if (recentSearches.isEmpty()) {
                            stringResource(R.string.collection_empty)
                        } else {
                            recentSearches.joinToString(", ")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    if (recentSearches.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        RetryButton(
                            onClick = viewModel::clearRecentSearches,
                            label = stringResource(R.string.common_delete),
                        )
                    }
                }
            }

            item(key = "clear-history") {
                SettingsCard {
                    Text(
                        text = stringResource(R.string.settings_clear_history),
                        style = MaterialTheme.typography.titleMedium,
                        color = Cream,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = stringResource(R.string.settings_clear_history_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    RetryButton(
                        onClick = { showClearHistoryConfirm = true },
                        label = stringResource(R.string.common_delete),
                    )
                }
            }

            item(key = "group-transfer") {
                SettingsGroupLabel(text = stringResource(R.string.settings_group_transfer))
            }

            item(key = "transfer-library") {
                SettingsCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(Gold.copy(alpha = 0.12f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_transfer),
                                contentDescription = null,
                                tint = Gold,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_transfer_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = Cream,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = stringResource(R.string.settings_transfer_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    RetryButton(
                        enabled = !transferBusy,
                        onClick = { showExportSheet = true },
                        label = stringResource(R.string.settings_export_csv),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.settings_transfer_m3u_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted.copy(alpha = 0.8f),
                    )
                    Spacer(Modifier.height(12.dp))
                    RetryButton(
                        enabled = !transferBusy,
                        onClick = {
                            importLauncher.launch(
                                arrayOf("text/csv", "text/plain", "audio/x-mpegurl", "application/octet-stream"),
                            )
                        },
                        label = stringResource(R.string.settings_import_file),
                    )
                    when (val status = transferStatus) {
                        null -> Unit
                        is TransferStatus.Exported -> {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.settings_transfer_done_export, status.tracks),
                                style = MaterialTheme.typography.bodySmall,
                                color = Gold,
                            )
                        }
                        is TransferStatus.Imported -> {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(
                                    R.string.settings_transfer_done_import,
                                    status.summary.playlistsCreated,
                                    status.summary.tracksImported,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = Gold,
                            )
                            if (status.summary.skippedRows > 0) {
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = stringResource(
                                        R.string.settings_transfer_skipped,
                                        status.summary.skippedRows,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Muted,
                                )
                            }
                        }
                        is TransferStatus.Failed -> {
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.settings_transfer_failed, status.message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    if (transferBusy) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.settings_transfer_busy),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                }
            }

            item(key = "hidden-artists") {
                SettingsCard {
                    Text(
                        text = stringResource(R.string.transfer_hidden_artists),
                        style = MaterialTheme.typography.titleMedium,
                        color = Cream,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = stringResource(R.string.transfer_hidden_artists_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.height(12.dp))
                    if (hiddenArtists.isEmpty()) {
                        Text(
                            text = stringResource(R.string.transfer_hidden_none),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    } else {
                        hiddenArtists.forEachIndexed { index, artist ->
                            HiddenArtistRow(
                                artist = artist,
                                onRestore = {
                                    scope.launch {
                                        runCatching {
                                            container.hiddenArtistsStore.restore(artist.key)
                                        }
                                    }
                                },
                            )
                            if (index < hiddenArtists.lastIndex) {
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                    }
                }
            }

            item(key = "group-storage") {
                SettingsGroupLabel(text = stringResource(R.string.settings_group_storage))
            }

            item(key = "audio-cache") {
                SettingsCard(active = audioCacheEnabled) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_audio_cache_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = Cream,
                            )
                            Spacer(Modifier.height(5.dp))
                            Text(
                                text = stringResource(R.string.settings_audio_cache_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                            )
                        }
                        Spacer(Modifier.size(14.dp))
                        Switch(
                            checked = audioCacheEnabled,
                            onCheckedChange = viewModel::setAudioCacheEnabled,
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = Gold,
                                checkedThumbColor = Ink,
                                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                                uncheckedThumbColor = Muted,
                            ),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.settings_audio_cache_size),
                        style = MaterialTheme.typography.labelMedium,
                        color = Muted,
                    )
                    Spacer(Modifier.height(9.dp))
                    Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                        AudioCacheSize.entries.forEach { size ->
                            BlurLevelChip(
                                label = "${size.bytes / (1024L * 1024L)} MB",
                                selected = AudioCacheSize.fromBytes(audioCacheMaxBytes) == size,
                                onClick = { viewModel.setAudioCacheSize(size.bytes) },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(
                            R.string.settings_audio_cache_usage,
                            formatBytes(cacheStats.audioBytes),
                            formatBytes(AudioCacheSize.fromBytes(audioCacheMaxBytes).bytes),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = stringResource(R.string.settings_audio_cache_restart),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted.copy(alpha = 0.8f),
                    )
                }
            }

            item(key = "cache-stats") {
                SettingsCard {
                    CacheStatRow(
                        title = stringResource(R.string.settings_downloads_title),
                        detail = if (cacheStats.downloadsCount > 0) {
                            "${stringResource(R.string.home_songs_count, cacheStats.downloadsCount)} · ${formatBytes(cacheStats.downloadsBytes)}"
                        } else {
                            stringResource(R.string.settings_downloads_body)
                        },
                        showClear = cacheStats.downloadsCount > 0,
                        onClear = { cacheConfirmTarget = "downloads" },
                    )
                    Spacer(Modifier.height(14.dp))
                    CacheStatRow(
                        title = stringResource(R.string.settings_cache_images),
                        detail = formatBytes(cacheStats.imageBytes),
                        showClear = cacheStats.imageBytes > 0L,
                        onClear = { cacheConfirmTarget = "images" },
                    )
                    Spacer(Modifier.height(14.dp))
                    CacheStatRow(
                        title = stringResource(R.string.settings_cache_lyrics),
                        detail = "${cacheStats.lyricsCount} · ${formatBytes(cacheStats.lyricsBytes)}",
                        showClear = cacheStats.lyricsCount > 0,
                        onClear = { cacheConfirmTarget = "lyrics" },
                    )
                    Spacer(Modifier.height(14.dp))
                    CacheStatRow(
                        title = stringResource(R.string.settings_cache_metadata),
                        detail = "${stringResource(R.string.home_songs_count, cacheStats.metadataCount)} · ${formatBytes(cacheStats.metadataBytes)}",
                        showClear = cacheStats.metadataCount > 0,
                        onClear = { cacheConfirmTarget = "metadata" },
                    )
                    Spacer(Modifier.height(14.dp))
                    CacheStatRow(
                        title = stringResource(R.string.settings_cache_audio_saved),
                        detail = formatBytes(cacheStats.audioBytes),
                        showClear = cacheStats.audioBytes > 0L,
                        onClear = { cacheConfirmTarget = "audio" },
                    )
                    Spacer(Modifier.height(16.dp))
                    RetryButton(
                        onClick = { cacheConfirmTarget = "all" },
                        label = stringResource(R.string.settings_cache_clear_all),
                    )
                }
            }

            item(key = "group-app") {
                SettingsGroupLabel(text = stringResource(R.string.settings_group_app))
            }

            item(key = "app-update") {
                val cardActive = updateState is UpdateUiState.Available ||
                    updateState is UpdateUiState.Ready
                SettingsCard(active = cardActive) {
                    Text(
                        text = stringResource(R.string.update_check_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Cream,
                    )
                    Spacer(Modifier.height(5.dp))
                    val cardBody = when (val state = updateState) {
                        is UpdateUiState.Downloading -> {
                            val total = state.totalBytes.takeIf { it > 0L } ?: state.update.sizeBytes
                            val percent = if (total > 0L) {
                                (state.downloadedBytes * 100L / total).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            stringResource(R.string.update_settings_status_downloading, percent)
                        }
                        is UpdateUiState.Verifying -> stringResource(R.string.update_settings_status_verifying)
                        is UpdateUiState.Ready -> stringResource(
                            R.string.update_settings_status_ready,
                            state.update.versionName,
                        )
                        is UpdateUiState.Available -> stringResource(
                            R.string.update_settings_status_available,
                            state.update.versionName,
                            formatBytes(state.update.sizeBytes),
                        )
                        is UpdateUiState.PermissionRequired -> stringResource(
                            R.string.update_settings_status_permission,
                        )
                        is UpdateUiState.Installing -> stringResource(R.string.update_settings_status_installing)
                        is UpdateUiState.Installed -> stringResource(
                            R.string.update_settings_status_installed,
                            state.update.versionName,
                        )
                        is UpdateUiState.CheckFailed -> updateErrorText(state.error)
                        is UpdateUiState.DownloadFailed -> updateErrorText(state.error)
                        is UpdateUiState.ValidationFailed -> updateErrorText(state.error)
                        is UpdateUiState.InstallFailed -> updateErrorText(state.error)
                        UpdateUiState.Checking -> stringResource(R.string.update_checking)
                        is UpdateUiState.UpToDate -> stringResource(
                            R.string.update_current_version,
                            state.current.name,
                            state.current.code,
                        )
                        UpdateUiState.Idle -> stringResource(
                            R.string.update_current_version,
                            installedAppVersion.name,
                            installedAppVersion.code,
                        )
                    }
                    Text(
                        text = cardBody,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Muted,
                    )
                    if (updateState is UpdateUiState.Idle || updateState is UpdateUiState.UpToDate) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stringResource(R.string.update_card_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted.copy(alpha = 0.8f),
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    val inProgress = updateState is UpdateUiState.Downloading ||
                        updateState is UpdateUiState.Verifying ||
                        updateState is UpdateUiState.Installing
                    RetryButton(
                        enabled = updateState !is UpdateUiState.Checking,
                        onClick = {
                            showUpdateDialog = true
                            when (updateState) {
                                UpdateUiState.Idle,
                                is UpdateUiState.UpToDate,
                                is UpdateUiState.CheckFailed,
                                is UpdateUiState.Installed,
                                -> scope.launch { container.updateManager.checkForUpdates() }
                                else -> Unit
                            }
                        },
                        label = if (inProgress) {
                            stringResource(R.string.update_view_progress)
                        } else {
                            stringResource(R.string.update_check_title)
                        },
                    )
                }
            }
        }
    }

    if (showClearHistoryConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.settings_clear_history),
            body = stringResource(R.string.settings_clear_history_body),
            confirmLabel = stringResource(R.string.common_delete),
            onDismiss = { showClearHistoryConfirm = false },
            onConfirm = {
                viewModel.clearHistory()
                showClearHistoryConfirm = false
            },
        )
    }

    cacheConfirmTarget?.let { target ->
        val title = when (target) {
            "images" -> stringResource(R.string.settings_cache_images)
            "lyrics" -> stringResource(R.string.settings_cache_lyrics)
            "audio" -> stringResource(R.string.settings_cache_audio_saved)
            "metadata" -> stringResource(R.string.settings_cache_metadata)
            "downloads" -> stringResource(R.string.downloads_clear_title)
            else -> stringResource(R.string.settings_cache_clear_all)
        }
        ConfirmDialog(
            title = title,
            body = if (target == "downloads") {
                stringResource(R.string.downloads_clear_body)
            } else {
                stringResource(R.string.settings_cache_clear_body)
            },
            confirmLabel = stringResource(R.string.common_delete),
            onDismiss = { cacheConfirmTarget = null },
            onConfirm = {
                when (target) {
                    "images" -> viewModel.clearImageCache()
                    "lyrics" -> viewModel.clearLyricsCache()
                    "audio" -> viewModel.clearAudioCache()
                    "metadata" -> viewModel.clearMetadataCache()
                    "downloads" -> viewModel.clearDownloads()
                    else -> viewModel.clearAllCaches()
                }
                cacheConfirmTarget = null
            },
        )
    }

    if (showUpdateDialog) {
        UpdateDialog(
            state = updateState,
            installed = installedAppVersion,
            onDismiss = { showUpdateDialog = false },
            onCheckAgain = { scope.launch { container.updateManager.checkForUpdates() } },
            onStartDownload = { scope.launch { container.updateManager.startDownload() } },
            onCancelDownload = { scope.launch { container.updateManager.cancelDownload() } },
            onInstall = { scope.launch { container.updateManager.install() } },
            onRequestPermission = { container.updateManager.requestInstallPermission() },
        )
    }
}

data class PendingExport(
    val name: String,
    val tracks: List<Track>,
)

/** Builds the LibraryData subset for a selective CSV export, preserving
 *  each track's source playlist (and Favorit origin) for lossless return. */
private fun buildExportLibrary(
    library: LibraryData,
    selection: ExportSelection,
): LibraryData {
    if (selection.trackIds.isNotEmpty()) {
        // Per-song picks: keep each track under its first source playlist
        // (or Favorit when it only lives there).
        val favoriteIds = library.favorites.map { it.id }.toSet()
        val favorites = if (selection.includeFavorites) {
            library.favorites
        } else {
            library.favorites.filter { it.id in selection.trackIds }
        }
        val byId = library.favorites.associateBy { it.id }
        val claimed = favorites.map { it.id }.toMutableSet()
        val playlists = library.playlists.mapNotNull { playlist ->
            val tracks = playlist.tracks.filter { track ->
                track.id in selection.trackIds && claimed.add(track.id)
            }
            if (tracks.isEmpty()) {
                null
            } else {
                com.tamamusic.data.local.UserPlaylist(
                    id = playlist.id,
                    name = playlist.name,
                    createdAtMs = playlist.createdAtMs,
                    updatedAtMs = playlist.updatedAtMs,
                    tracks = tracks,
                )
            }
        }
        // Tracks picked per-song that exist only in playlists keep their
        // playlist grouping; favorites-only tracks stay in favorites.
        val covered = claimed + playlists.flatMap { it.tracks }.map { it.id }.toSet()
        val leftovers = selection.trackIds
            .filter { it !in covered }
            .mapNotNull { id ->
                byId[id] ?: library.playlists.flatMap { it.tracks }.firstOrNull { it.id == id }
            }
        return LibraryData(
            playlists = playlists,
            favorites = favorites + leftovers.filter { it.id in favoriteIds },
        )
    }
    return LibraryData(
        favorites = if (selection.includeFavorites) library.favorites else emptyList(),
        playlists = library.playlists.filter { it.id in selection.playlistIds },
    )
}

/** M3U targets grouped by source playlist (plus Favorit), skipping empties. */
private fun buildM3uTargets(
    library: LibraryData,
    selection: ExportSelection,
): List<Pair<String, List<Track>>> {
    if (selection.trackIds.isNotEmpty()) {
        val subset = buildExportLibrary(library, selection)
        val targets = mutableListOf<Pair<String, List<Track>>>()
        if (subset.favorites.isNotEmpty()) {
            targets += "Favorit" to subset.favorites
        }
        subset.playlists.forEach { playlist ->
            if (playlist.tracks.isNotEmpty()) targets += playlist.name to playlist.tracks
        }
        return targets
    }
    val targets = mutableListOf<Pair<String, List<Track>>>()
    if (selection.includeFavorites && library.favorites.isNotEmpty()) {
        targets += "Favorit" to library.favorites
    }
    library.playlists
        .filter { it.id in selection.playlistIds && it.tracks.isNotEmpty() }
        .forEach { targets += it.name to it.tracks }
    return targets
}

/** Short base name for the default CSV file name. */
private fun exportBaseName(library: LibraryData, selection: ExportSelection): String {
    val names = mutableListOf<String>()
    if (selection.includeFavorites) names += "Favorit"
    library.playlists
        .filter { it.id in selection.playlistIds }
        .forEach { names += it.name }
    return when {
        selection.trackIds.isNotEmpty() -> "Pilihan"
        names.size == 1 -> names.first()
        names.isNotEmpty() -> names.joinToString("+")
        else -> "tamamusic-library"
    }
}

@Composable
private fun HiddenArtistRow(
    artist: HiddenArtist,
    onRestore: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        com.tamamusic.ui.components.TrackArtwork(
            url = artist.artworkUrl,
            modifier = Modifier.size(40.dp),
            cornerRadius = TamaRadius.sm,
            placeholderIconSize = 16.dp,
        )
        Spacer(Modifier.width(11.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Cream,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        RetryButton(
            onClick = onRestore,
            label = stringResource(R.string.transfer_hidden_restore),
        )
    }
}

@Composable
private fun SettingsGroupLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = Gold.copy(alpha = 0.8f),
        modifier = Modifier.padding(top = 18.dp, bottom = 2.dp, start = 2.dp),
    )
}

@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    active: Boolean = false,
    content: @Composable () -> Unit,
) {
    val borderColor by animateColorAsState(
        targetValue = if (active) Gold.copy(alpha = 0.32f) else Hairline,
        animationSpec = tween(TamaMotion.standard),
        label = "settings-card-border",
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = Color.White.copy(alpha = 0.035f),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            content()
        }
    }
}

@Composable
private fun BlurLevelChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val background by animateColorAsState(
        targetValue = if (selected) Gold else Ink,
        animationSpec = tween(TamaMotion.standard),
        label = "settings-chip-background",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) Ink else Cream,
        animationSpec = tween(TamaMotion.standard),
        label = "settings-chip-content",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Gold else Hairline,
        animationSpec = tween(TamaMotion.standard),
        label = "settings-chip-border",
    )
    Surface(
        onClick = onClick,
        modifier = Modifier.pressScale(interaction, pressedScale = 0.94f),
        shape = CircleShape,
        color = background,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
        interactionSource = interaction,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun CacheStatRow(
    title: String,
    detail: String,
    showClear: Boolean,
    onClear: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = Cream,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        if (showClear) {
            Spacer(modifier = Modifier.size(12.dp))
            RetryButton(
                onClick = onClear,
                label = stringResource(R.string.common_delete),
            )
        }
    }
}


