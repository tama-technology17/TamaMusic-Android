package com.tamamusic.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tamamusic.R
import com.tamamusic.data.update.InstalledVersion
import com.tamamusic.data.update.UpdateError
import com.tamamusic.data.update.UpdateRelease
import com.tamamusic.data.update.UpdateUiState
import com.tamamusic.ui.components.GhostPillButton
import com.tamamusic.ui.components.GoldPillButton
import com.tamamusic.ui.theme.Cream
import com.tamamusic.ui.theme.ErrorRed
import com.tamamusic.ui.theme.Gold
import com.tamamusic.ui.theme.Hairline
import com.tamamusic.ui.theme.InkElevated
import com.tamamusic.ui.theme.Muted
import com.tamamusic.ui.theme.SuccessGreen
import com.tamamusic.ui.theme.TamaRadius
import com.tamamusic.util.formatBytes
import com.tamamusic.util.formatReleaseDate

/**
 * Update flow dialog rendered from the process-lifetime [UpdateUiState].
 * Dismissing it never cancels a background download or an install session.
 */
@Composable
fun UpdateDialog(
    state: UpdateUiState,
    installed: InstalledVersion,
    onDismiss: () -> Unit,
    onCheckAgain: () -> Unit,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onRequestPermission: () -> Unit,
) {
    val title = when (state) {
        is UpdateUiState.Available -> stringResource(R.string.update_title_available)
        is UpdateUiState.Ready -> stringResource(R.string.update_ready_title)
        is UpdateUiState.PermissionRequired -> stringResource(R.string.update_permission_title)
        is UpdateUiState.UpToDate -> stringResource(R.string.update_up_to_date_title)
        is UpdateUiState.Installed -> stringResource(R.string.update_installed_title)
        is UpdateUiState.CheckFailed,
        is UpdateUiState.DownloadFailed,
        is UpdateUiState.ValidationFailed,
        is UpdateUiState.InstallFailed,
        -> stringResource(R.string.update_failed_title)
        else -> stringResource(R.string.update_check_title)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = true),
    ) {
        Surface(
            shape = RoundedCornerShape(TamaRadius.sheet),
            color = InkElevated,
            border = BorderStroke(1.dp, Hairline),
        ) {
            Column(modifier = Modifier.padding(22.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Cream,
                )
                Spacer(Modifier.height(14.dp))

                when (state) {
                    UpdateUiState.Idle, UpdateUiState.Checking -> {
                        BusyRow(text = stringResource(R.string.update_checking))
                        Spacer(Modifier.height(22.dp))
                        GoldPillButton(
                            text = stringResource(R.string.common_close),
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is UpdateUiState.UpToDate -> {
                        Text(
                            text = stringResource(R.string.update_up_to_date_body, state.current.name),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                        )
                        Spacer(Modifier.height(22.dp))
                        GoldPillButton(
                            text = stringResource(R.string.common_close),
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is UpdateUiState.CheckFailed -> {
                        ErrorBody(state.error)
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.common_close),
                            onDismiss = onDismiss,
                            primaryLabel = stringResource(R.string.update_retry_check),
                            onPrimary = onCheckAgain,
                        )
                    }
                    is UpdateUiState.Available -> {
                        ReleaseDetails(state.update, installed)
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.update_later),
                            onDismiss = onDismiss,
                            primaryLabel = stringResource(R.string.update_download),
                            onPrimary = onStartDownload,
                        )
                    }
                    is UpdateUiState.Downloading -> {
                        DownloadProgress(state)
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.update_cancel_download),
                            onDismiss = onCancelDownload,
                            primaryLabel = stringResource(R.string.update_later),
                            onPrimary = onDismiss,
                        )
                    }
                    is UpdateUiState.Verifying -> {
                        BusyRow(text = stringResource(R.string.update_verifying))
                        Spacer(Modifier.height(22.dp))
                        GhostPillButton(
                            text = stringResource(R.string.update_later),
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is UpdateUiState.Ready -> {
                        ReleaseDetails(state.update, installed, showChangelog = false)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.update_ready_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                        )
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.update_later),
                            onDismiss = onDismiss,
                            primaryLabel = stringResource(R.string.update_install_now),
                            onPrimary = onInstall,
                        )
                    }
                    is UpdateUiState.PermissionRequired -> {
                        Text(
                            text = stringResource(R.string.update_permission_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                        )
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.update_later),
                            onDismiss = onDismiss,
                            primaryLabel = stringResource(R.string.update_open_permission_settings),
                            onPrimary = onRequestPermission,
                        )
                    }
                    is UpdateUiState.Installing -> {
                        BusyRow(text = stringResource(R.string.update_installing))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.update_installing_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                        )
                    }
                    is UpdateUiState.Installed -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_check_circle),
                                contentDescription = null,
                                tint = SuccessGreen,
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = stringResource(
                                    R.string.update_installed_body,
                                    state.update.versionName,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                        Spacer(Modifier.height(22.dp))
                        GoldPillButton(
                            text = stringResource(R.string.common_close),
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    is UpdateUiState.DownloadFailed -> {
                        ErrorBody(state.error)
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.common_close),
                            onDismiss = onDismiss,
                            primaryLabel = stringResource(R.string.retry),
                            onPrimary = onStartDownload,
                        )
                    }
                    is UpdateUiState.ValidationFailed -> {
                        ErrorBody(state.error)
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.common_close),
                            onDismiss = onDismiss,
                            primaryLabel = stringResource(R.string.retry),
                            onPrimary = onStartDownload,
                        )
                    }
                    is UpdateUiState.InstallFailed -> {
                        ErrorBody(state.error)
                        Spacer(Modifier.height(22.dp))
                        ButtonRow(
                            dismissLabel = stringResource(R.string.common_close),
                            onDismiss = onDismiss,
                            primaryLabel = stringResource(R.string.retry),
                            onPrimary = onInstall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BusyRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(
            color = Gold,
            modifier = Modifier.size(36.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
            modifier = Modifier.padding(start = 14.dp),
        )
    }
}

@Composable
private fun DownloadProgress(state: UpdateUiState.Downloading) {
    val total = state.totalBytes.takeIf { it > 0L } ?: state.update.sizeBytes
    val percent = if (total > 0L) {
        (state.downloadedBytes * 100L / total).toInt().coerceIn(0, 100)
    } else {
        0
    }
    Column {
        Text(
            text = stringResource(R.string.update_downloading),
            style = MaterialTheme.typography.bodyMedium,
            color = Muted,
        )
        Spacer(Modifier.height(12.dp))
        if (total > 0L) {
            LinearProgressIndicator(
                progress = { percent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape),
                color = Gold,
                trackColor = Cream.copy(alpha = 0.12f),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = Gold,
                trackColor = Cream.copy(alpha = 0.12f),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(
                    R.string.update_downloading_status,
                    formatBytes(state.downloadedBytes),
                    formatBytes(total),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
            Text(
                text = stringResource(R.string.update_percent, percent),
                style = MaterialTheme.typography.labelLarge,
                color = Gold,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.update_background_note),
            style = MaterialTheme.typography.bodySmall,
            color = Muted.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun ReleaseDetails(
    update: UpdateRelease,
    installed: InstalledVersion,
    showChangelog: Boolean = true,
) {
    val released = remember(update.publishedAt) { formatReleaseDate(update.publishedAt) }
    Column {
        DetailLine(stringResource(R.string.update_current_version, installed.name, installed.code))
        Spacer(Modifier.height(4.dp))
        DetailLine(stringResource(R.string.update_version_line, update.versionName, update.versionCode))
        Spacer(Modifier.height(4.dp))
        DetailLine(stringResource(R.string.update_size_label, formatBytes(update.sizeBytes)))
        if (released != null) {
            Spacer(Modifier.height(4.dp))
            DetailLine(stringResource(R.string.update_released_on, released))
        }
        if (showChangelog) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.update_changelog_title),
                style = MaterialTheme.typography.titleSmall,
                color = Cream,
            )
            Spacer(Modifier.height(6.dp))
            val changelog = update.changelog.trim()
            Box(modifier = Modifier.heightIn(max = 180.dp)) {
                val scrollState = rememberScrollState()
                Text(
                    text = changelog.ifBlank { stringResource(R.string.update_changelog_empty) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    modifier = Modifier.verticalScroll(scrollState),
                )
            }
        }
    }
}

@Composable
private fun DetailLine(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = Muted,
    )
}

@Composable
private fun ErrorBody(error: UpdateError) {
    Text(
        text = updateErrorText(error),
        style = MaterialTheme.typography.bodyMedium,
        color = ErrorRed,
    )
}

@Composable
private fun ButtonRow(
    dismissLabel: String,
    onDismiss: () -> Unit,
    primaryLabel: String,
    onPrimary: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GhostPillButton(
            text = dismissLabel,
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        )
        GoldPillButton(
            text = primaryLabel,
            onClick = onPrimary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun updateErrorText(error: UpdateError): String = stringResource(
    when (error) {
        UpdateError.NO_CONNECTION -> R.string.update_error_no_connection
        UpdateError.TIMEOUT -> R.string.update_error_timeout
        UpdateError.RATE_LIMITED -> R.string.update_error_rate_limited
        UpdateError.SERVER_ERROR -> R.string.update_error_server
        UpdateError.NO_RELEASES -> R.string.update_error_no_releases
        UpdateError.INVALID_RELEASE -> R.string.update_error_invalid_release
        UpdateError.APK_MISSING -> R.string.update_error_apk_missing
        UpdateError.APK_INVALID -> R.string.update_error_apk_invalid
        UpdateError.CHECKSUM_MISMATCH -> R.string.update_error_checksum
        UpdateError.SIZE_MISMATCH -> R.string.update_error_size
        UpdateError.PACKAGE_MISMATCH -> R.string.update_error_package
        UpdateError.SIGNATURE_MISMATCH -> R.string.update_error_signature
        UpdateError.VERSION_INVALID -> R.string.update_error_version
        UpdateError.DOWNLOAD_FAILED -> R.string.update_error_download
        UpdateError.STORAGE_FAILED -> R.string.update_error_storage
        UpdateError.CANCELLED -> R.string.update_error_cancelled
        UpdateError.INSTALL_BLOCKED -> R.string.update_error_install_blocked
        UpdateError.INSTALL_CONFLICT -> R.string.update_error_install_conflict
        UpdateError.INSTALL_INCOMPATIBLE -> R.string.update_error_install_incompatible
        UpdateError.INSTALL_INVALID -> R.string.update_error_install_invalid
        UpdateError.INSTALL_STORAGE -> R.string.update_error_install_storage
        UpdateError.INSTALL_TIMEOUT -> R.string.update_error_install_timeout
        UpdateError.INSTALL_FAILED -> R.string.update_error_install_failed
    },
)
