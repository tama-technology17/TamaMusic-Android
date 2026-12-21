package com.tamamusic.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.domain.model.Track
import com.tamamusic.domain.model.TrackVersion
import com.tamamusic.domain.model.versionInfo
import com.tamamusic.ui.components.AmbientWash
import com.tamamusic.ui.components.CenteredMessage
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.MetricDivider
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.components.SearchSkeleton
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TrackRow
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.components.pressScale
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaMotion
import com.tamamusic.ui.theme.TamaRadius
import com.tamamusic.ui.theme.WarmGlass

/** Filter chips shown above search results. "Semua" stays original-first. */
private enum class VersionFilter(val labelRes: Int) {
    ALL(R.string.search_filter_all),
    ORIGINAL(R.string.search_filter_original),
    LIVE(R.string.search_filter_live),
    REMIX(R.string.search_filter_remix),
    SLOW(R.string.search_filter_slow),
}

private fun VersionFilter.matches(track: Track): Boolean = when (this) {
    VersionFilter.ALL -> true
    VersionFilter.ORIGINAL -> track.versionInfo().version.countsAsOriginal
    VersionFilter.LIVE -> track.versionInfo().version == TrackVersion.LIVE
    VersionFilter.REMIX -> track.versionInfo().version in setOf(
        TrackVersion.REMIX,
        TrackVersion.SPED_UP,
        TrackVersion.LOOP,
        TrackVersion.INSTRUMENTAL,
        TrackVersion.KARAOKE,
        TrackVersion.COVER,
    )
    VersionFilter.SLOW -> track.versionInfo().version in setOf(
        TrackVersion.SLOWED,
        TrackVersion.ACOUSTIC,
    )
}

@Composable
fun SearchScreen(
    container: AppContainer,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onImageSearchClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: SearchViewModel = viewModel(
        factory = SearchViewModel.factory(container.musicRepository, container.preferencesStore),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    SearchContent(
        state = state,
        onQueryChange = viewModel::onQueryChange,
        onRetry = viewModel::retry,
        onPlay = onPlay,
        onImageSearchClick = onImageSearchClick,
        modifier = modifier,
    )
}

@Composable
private fun SearchContent(
    state: SearchUiState,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onPlay: (tracks: List<Track>, startIndex: Int, sourceTag: String?) -> Unit,
    onImageSearchClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by rememberSaveable { mutableStateOf(VersionFilter.ALL) }
    val trimmedQuery = state.query.trim()

    val visibleResults = remember(state.results, filter) {
        if (filter == VersionFilter.ALL) state.results
        else state.results.filter { filter.matches(it) }
    }
    val originalCount = remember(state.results) {
        state.results.count { it.versionInfo().version.countsAsOriginal }
    }
    val variantCount = state.results.size - originalCount

    Box(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        val wash = com.tamamusic.ui.components.rememberArtworkColor(
            visibleResults.firstOrNull()?.artworkUrl,
        )
        AmbientWash(
            color = wash,
            modifier = Modifier
                .fillMaxWidth()
                .height(380.dp),
            intensity = 0.7f,
        )

        Column(Modifier.fillMaxSize()) {
            SearchMasthead(
                query = state.query,
                onQueryChange = onQueryChange,
                isLoading = state.isLoading,
                onImageSearchClick = onImageSearchClick,
            )

            when {
                trimmedQuery.isEmpty() -> SearchIdle(
                    recentSearches = state.recentSearches,
                    onSelect = onQueryChange,
                )

                state.errorMessage != null && state.results.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CenteredMessage(
                        title = stringResource(R.string.search_error_title),
                        body = state.errorMessage,
                        iconRes = R.drawable.ic_refresh,
                        action = { RetryButton(onClick = onRetry) },
                    )
                }

                state.isLoading && state.results.isEmpty() -> SearchSkeleton(
                    modifier = Modifier.padding(top = 12.dp),
                )

                state.hasSearched && state.results.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    CenteredMessage(
                        title = stringResource(R.string.search_empty_title),
                        body = stringResource(R.string.search_empty_body),
                        iconRes = R.drawable.ic_search,
                    )
                }

                state.results.isNotEmpty() -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    SearchFilterStrip(
                        selected = filter,
                        onSelect = { filter = it },
                        total = state.results.size,
                        originals = originalCount,
                    )
                    SearchResultsHeader(
                        query = trimmedQuery,
                        shown = visibleResults.size,
                        total = state.results.size,
                        isLoading = state.isLoading,
                    )
                    if (visibleResults.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            CenteredMessage(
                                title = stringResource(R.string.search_filter_empty_title),
                                body = stringResource(R.string.search_filter_empty_body),
                                iconRes = R.drawable.ic_filter,
                                action = {
                                    RetryButton(
                                        onClick = { filter = VersionFilter.ALL },
                                        label = stringResource(R.string.search_filter_reset),
                                    )
                                },
                            )
                        }
                    } else {
                        if (filter == VersionFilter.ALL && originalCount > 0 && variantCount > 0) {
                            OriginalityNote(
                                originals = originalCount,
                                variants = variantCount,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            )
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentPadding = PaddingValues(
                                start = 14.dp,
                                end = 14.dp,
                                top = 6.dp,
                                bottom = 28.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            itemsIndexed(
                                items = visibleResults,
                                key = { _, track -> track.id },
                            ) { index, track ->
                                TrackRow(
                                    track = track,
                                    modifier = Modifier.animateItem(),
                                    onClick = { onPlay(visibleResults, index, "search") },
                                    showVersionBadge = true,
                                )
                            }
                        }
                    }
                }

                else -> SearchSkeleton(modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
}

@Composable
private fun SearchMasthead(
    query: String,
    onQueryChange: (String) -> Unit,
    isLoading: Boolean,
    onImageSearchClick: () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldInteraction = remember { MutableInteractionSource() }
    val focused by fieldInteraction.collectIsFocusedAsState()
    val active = focused || query.isNotEmpty()
    val borderColor by animateColorAsState(
        targetValue = if (active) Gold.copy(alpha = 0.42f) else Hairline,
        animationSpec = tween(TamaMotion.standard),
        label = "search-field-border",
    )
    val iconTint by animateColorAsState(
        targetValue = if (active) Gold else Muted,
        animationSpec = tween(TamaMotion.standard),
        label = "search-field-icon",
    )
    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(24.dp))
        SectionEyebrow(text = stringResource(R.string.search_eyebrow))
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.search_title),
            style = MaterialTheme.typography.displayMedium,
            color = Cream,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.search_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
        Spacer(Modifier.height(18.dp))
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            borderColor = borderColor,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(12.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.search_hint),
                            style = MaterialTheme.typography.bodyLarge,
                            color = Muted,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Cream),
                        cursorBrush = SolidColor(Gold),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                        interactionSource = fieldInteraction,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        color = Gold,
                        strokeWidth = 1.5.dp,
                    )
                } else if (query.isNotEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable(onClick = { onQueryChange("") }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.search_clear),
                            tint = Cream,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Surface(
            onClick = onImageSearchClick,
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = Gold.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, Gold.copy(alpha = 0.30f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_image),
                    contentDescription = null,
                    tint = Gold,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.image_search_entry),
                        style = MaterialTheme.typography.labelLarge,
                        color = Cream,
                    )
                    Text(
                        text = stringResource(R.string.image_search_entry_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_forward),
                    contentDescription = null,
                    tint = Gold.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SearchFilterStrip(
    selected: VersionFilter,
    onSelect: (VersionFilter) -> Unit,
    total: Int,
    originals: Int,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(VersionFilter.entries.toList(), key = { it.name }) { filter ->
            val isSelected = filter == selected
            val interaction = remember(filter) { MutableInteractionSource() }
            val chipBackground by animateColorAsState(
                targetValue = if (isSelected) Gold else Color.White.copy(alpha = 0.05f),
                animationSpec = tween(TamaMotion.standard),
                label = "chip-background",
            )
            val chipContent by animateColorAsState(
                targetValue = if (isSelected) Ink else Cream,
                animationSpec = tween(TamaMotion.standard),
                label = "chip-content",
            )
            val chipBorder by animateColorAsState(
                targetValue = if (isSelected) Gold else Hairline,
                animationSpec = tween(TamaMotion.standard),
                label = "chip-border",
            )
            val chipCount by animateColorAsState(
                targetValue = if (isSelected) Ink.copy(alpha = 0.65f) else Muted.copy(alpha = 0.8f),
                animationSpec = tween(TamaMotion.standard),
                label = "chip-count",
            )
            val count = when (filter) {
                VersionFilter.ALL -> total
                VersionFilter.ORIGINAL -> originals
                else -> null
            }
            Surface(
                onClick = { onSelect(filter) },
                modifier = Modifier.pressScale(interaction, pressedScale = 0.94f),
                shape = CircleShape,
                color = chipBackground,
                contentColor = chipContent,
                border = BorderStroke(1.dp, chipBorder),
                interactionSource = interaction,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(filter.labelRes),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        ),
                        color = chipContent,
                        maxLines = 1,
                    )
                    if (count != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                letterSpacing = 0.4.sp,
                            ),
                            color = chipCount,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultsHeader(
    query: String,
    shown: Int,
    total: Int,
    isLoading: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.search_results_for, query).uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(13.dp),
                color = Gold,
                strokeWidth = 1.5.dp,
            )
        } else {
            Text(
                text = if (shown == total) {
                    pluralStringResource(R.plurals.search_results_count, total, total)
                } else {
                    stringResource(R.string.search_results_shown, shown, total)
                },
                style = MaterialTheme.typography.labelSmall,
                color = Muted.copy(alpha = 0.7f),
            )
        }
    }
}

@Composable
private fun OriginalityNote(
    originals: Int,
    variants: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(WarmGlass)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_star),
            contentDescription = null,
            tint = Gold,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = stringResource(R.string.search_original_first_note, originals, variants),
            style = MaterialTheme.typography.bodySmall,
            color = Cream.copy(alpha = 0.82f),
            maxLines = 2,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchIdle(
    recentSearches: List<String>,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        if (recentSearches.isNotEmpty()) {
            SectionEyebrow(text = stringResource(R.string.search_recent_title))
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                recentSearches.forEach { term ->
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.05f),
                        border = BorderStroke(1.dp, Hairline),
                    ) {
                        Row(
                            modifier = Modifier
                                .clickableWithoutRipple { onSelect(term) }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_search),
                                contentDescription = null,
                                tint = Muted,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = term,
                                style = MaterialTheme.typography.labelLarge,
                                color = Cream,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(26.dp))
        }

        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(TamaRadius.lg),
            borderColor = Hairline,
            contentPadding = PaddingValues(18.dp),
        ) {
            Column {
                SectionEyebrow(text = stringResource(R.string.search_tip_eyebrow))
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.search_tip_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Cream,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.search_tip_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    listOf(
                        R.string.search_filter_original,
                        R.string.search_filter_live,
                        R.string.search_filter_remix,
                    ).forEach { res ->
                        Surface(
                            shape = CircleShape,
                            color = Gold.copy(alpha = 0.10f),
                            border = BorderStroke(1.dp, Gold.copy(alpha = 0.24f)),
                        ) {
                            Text(
                                text = stringResource(res),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    letterSpacing = 0.6.sp,
                                ),
                                color = Gold,
                                modifier = Modifier.padding(
                                    horizontal = 10.dp,
                                    vertical = 5.dp,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}
