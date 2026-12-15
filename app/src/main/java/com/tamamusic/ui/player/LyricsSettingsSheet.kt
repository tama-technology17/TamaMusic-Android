package com.tamamusic.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tamamusic.R
import com.tamamusic.data.local.LyricsBackgroundBlur
import com.tamamusic.data.local.LyricsPreferences
import com.tamamusic.data.local.LyricsRomanizationMode
import com.tamamusic.di.AppContainer
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.GoldBright
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaRadius
import kotlinx.coroutines.launch

/** Mini settings for the lyrics experience: romanization mode, auto-scroll,
 *  and background blur. Provider choice stays on the lyrics screen itself. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsSettingsSheet(
    container: AppContainer,
    onDismiss: () -> Unit,
) {
    val preferences by container.lyricsStore.preferencesFlow.collectAsStateWithLifecycle(
        initialValue = LyricsPreferences(),
    )
    val scope = rememberCoroutineScope()
    val lyricsStore = container.lyricsStore

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = InkElevated,
        contentColor = Cream,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Cream.copy(alpha = 0.25f)),
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column {
                SectionEyebrow(text = stringResource(R.string.lyrics_settings_title))
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.lyrics_settings_romanization),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Cream,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stringResource(R.string.lyrics_settings_romanization_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LyricsSettingsChip(
                    label = stringResource(R.string.lyrics_romanization_off),
                    selected = preferences.romanizationMode == LyricsRomanizationMode.OFF,
                    onClick = {
                        scope.launch { lyricsStore.setRomanizationMode(LyricsRomanizationMode.OFF) }
                    },
                    modifier = Modifier.weight(1f),
                )
                LyricsSettingsChip(
                    label = stringResource(R.string.lyrics_romanization_below),
                    selected = preferences.romanizationMode == LyricsRomanizationMode.BELOW_LINE,
                    onClick = {
                        scope.launch { lyricsStore.setRomanizationMode(LyricsRomanizationMode.BELOW_LINE) }
                    },
                    modifier = Modifier.weight(1f),
                )
                LyricsSettingsChip(
                    label = stringResource(R.string.lyrics_romanization_word),
                    selected = preferences.romanizationMode == LyricsRomanizationMode.PER_WORD,
                    onClick = {
                        scope.launch { lyricsStore.setRomanizationMode(LyricsRomanizationMode.PER_WORD) }
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            GlassPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(TamaRadius.lg),
                borderColor = Hairline,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Gold.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_locate),
                            contentDescription = null,
                            tint = GoldBright,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.lyrics_auto_scroll_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Cream,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stringResource(R.string.lyrics_auto_scroll_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(
                        checked = preferences.autoScrollEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch { lyricsStore.setAutoScrollEnabled(enabled) }
                        },
                        colors = SwitchDefaults.colors(
                            checkedTrackColor = Gold,
                            checkedThumbColor = Ink,
                            uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                            uncheckedThumbColor = Muted,
                        ),
                    )
                }
            }

            Column {
                SectionEyebrow(text = stringResource(R.string.lyrics_settings_blur))
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LyricsSettingsChip(
                        label = stringResource(R.string.lyrics_blur_off),
                        selected = preferences.backgroundBlur == LyricsBackgroundBlur.OFF,
                        onClick = {
                            scope.launch { lyricsStore.setBackgroundBlur(LyricsBackgroundBlur.OFF) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LyricsSettingsChip(
                        label = stringResource(R.string.lyrics_blur_low),
                        selected = preferences.backgroundBlur == LyricsBackgroundBlur.LOW,
                        onClick = {
                            scope.launch { lyricsStore.setBackgroundBlur(LyricsBackgroundBlur.LOW) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LyricsSettingsChip(
                        label = stringResource(R.string.lyrics_blur_medium),
                        selected = preferences.backgroundBlur == LyricsBackgroundBlur.MEDIUM,
                        onClick = {
                            scope.launch { lyricsStore.setBackgroundBlur(LyricsBackgroundBlur.MEDIUM) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LyricsSettingsChip(
                        label = stringResource(R.string.lyrics_blur_high),
                        selected = preferences.backgroundBlur == LyricsBackgroundBlur.HIGH,
                        onClick = {
                            scope.launch { lyricsStore.setBackgroundBlur(LyricsBackgroundBlur.HIGH) }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun LyricsSettingsChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(if (selected) Gold else Cream.copy(alpha = 0.07f))
            .clickableWithoutRipple(onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            ),
            color = if (selected) Ink else Cream,
            maxLines = 1,
        )
    }
}
