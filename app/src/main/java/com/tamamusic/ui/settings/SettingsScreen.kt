package com.tamamusic.ui.settings

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamamusic.R
import com.tamamusic.di.AppContainer
import com.tamamusic.ui.components.ConfirmDialog
import com.tamamusic.ui.components.RetryButton
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted

@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(container.preferencesStore, container.listeningHistoryStore),
    )
    val personalizationEnabled by viewModel.personalizationEnabled.collectAsStateWithLifecycle()
    val explorationLevel by viewModel.explorationLevel.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    var showClearHistoryConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
        ) {
            item(key = "title") {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.displayMedium,
                    color = Cream,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            item(key = "personalization") {
                SettingsCard {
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
                    Slider(
                        value = explorationLevel,
                        onValueChange = viewModel::setExplorationLevel,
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
                        text = "${(explorationLevel * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = Gold,
                    )
                }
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
}

@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = InkElevated,
        border = BorderStroke(1.dp, Hairline),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            content()
        }
    }
}
