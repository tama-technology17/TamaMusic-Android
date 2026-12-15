package com.tamamusic.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamamusic.R
import com.tamamusic.domain.model.Track
import com.tamamusic.ui.components.GlassPanel
import com.tamamusic.ui.components.SectionEyebrow
import com.tamamusic.ui.components.TrackArtwork
import com.tamamusic.ui.components.clickableWithoutRipple
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.GoldBright
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.Ink
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.TamaRadius

/** Grouped player overflow: replaces the old flat sleep-timer dropdown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerMenuSheet(
    track: Track,
    sleepTimerMinutes: Int,
    onDismiss: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onAbout: () -> Unit,
    onLyricsSettings: () -> Unit,
    onSleepTimerSelected: (Int) -> Unit,
    onShare: (() -> Unit)?,
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
) {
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrackArtwork(
                    url = track.artworkUrl,
                    modifier = Modifier.size(48.dp),
                    cornerRadius = TamaRadius.sm,
                    placeholderIconSize = 20.dp,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Cream,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            GlassPanel(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(TamaRadius.lg),
                borderColor = Hairline,
            ) {
                Column {
                    PlayerMenuRow(
                        iconRes = R.drawable.ic_bookmark_plus,
                        label = stringResource(R.string.track_menu_add_playlist),
                        onClick = onAddToPlaylist,
                    )
                    DividerLine()
                    PlayerMenuRow(
                        iconRes = R.drawable.ic_info,
                        label = stringResource(R.string.player_menu_about),
                        onClick = onAbout,
                    )
                    DividerLine()
                    PlayerMenuRow(
                        iconRes = R.drawable.ic_lyrics,
                        label = stringResource(R.string.player_menu_lyrics_settings),
                        onClick = onLyricsSettings,
                    )
                }
            }

            Column {
                SectionEyebrow(text = stringResource(R.string.player_menu_sleep_section))
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 15, 30, 45, 60).forEach { minutes ->
                        val selected = sleepTimerMinutes == minutes
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(CircleShape)
                                .background(if (selected) Gold else Cream.copy(alpha = 0.07f))
                                .clickableWithoutRipple { onSleepTimerSelected(minutes) }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (minutes == 0) {
                                    stringResource(R.string.player_sleep_off)
                                } else {
                                    stringResource(R.string.player_sleep_minutes, minutes)
                                },
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                ),
                                color = if (selected) Ink else Cream,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (onShare != null || onPlayNext != null || onAddToQueue != null) {
                Column {
                    SectionEyebrow(text = stringResource(R.string.player_menu_more_section))
                    Spacer(Modifier.height(9.dp))
                    GlassPanel(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(TamaRadius.lg),
                        borderColor = Hairline,
                    ) {
                        Column {
                            var first = true
                            onPlayNext?.let { action ->
                                PlayerMenuRow(
                                    iconRes = R.drawable.ic_play_next,
                                    label = stringResource(R.string.track_menu_play_next),
                                    onClick = action,
                                )
                                first = false
                            }
                            onAddToQueue?.let { action ->
                                if (!first) DividerLine()
                                PlayerMenuRow(
                                    iconRes = R.drawable.ic_queue_music,
                                    label = stringResource(R.string.track_menu_add_queue),
                                    onClick = action,
                                )
                                first = false
                            }
                            onShare?.let { action ->
                                if (!first) DividerLine()
                                PlayerMenuRow(
                                    iconRes = R.drawable.ic_share,
                                    label = stringResource(R.string.track_menu_share),
                                    onClick = action,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun PlayerMenuRow(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickableWithoutRipple(onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Gold.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = GoldBright,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(13.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = Cream,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            painter = painterResource(R.drawable.ic_arrow_forward),
            contentDescription = null,
            tint = Muted.copy(alpha = 0.7f),
            modifier = Modifier.size(15.dp),
        )
    }
}

@Composable
private fun DividerLine() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(1.dp)
            .background(Hairline.copy(alpha = 0.55f)),
    )
}
