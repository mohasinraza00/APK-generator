package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.FormatUtils
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.AppUpdateUiState
import kotlin.math.roundToInt

@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onUpdateClick: () -> Unit,
    onInstallClick: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenPermissionSettings: () -> Unit,
    onOpenBrowser: () -> Unit,
    onDismiss: () -> Unit,
    onSkipVersion: () -> Unit
) {
    val customInfo = state.customUpdate ?: return
    if (!state.showDialog) return

    val ext = MohasinTheme.extended
    val versionTransition = if (customInfo.versionCode > 0) {
        "v${state.currentVersionName} (${state.currentVersionCode}) → v${customInfo.versionName} (${customInfo.versionCode})"
    } else {
        "v${state.currentVersionName} → v${customInfo.versionName.removePrefix("v")}"
    }
    val notes = customInfo.notes.trim()
    val hasDownloadedApk = state.downloadedFile != null && state.downloadedFile.exists()
    val hasDirectDownload = state.hasDirectDownload
    val browserUrl = state.browserUrl

    AlertDialog(
        onDismissRequest = { if (!state.isDownloading) onDismiss() },
        icon = {
            Icon(
                imageVector = if (hasDownloadedApk && !state.isDownloading) {
                    Icons.Rounded.CheckCircle
                } else {
                    Icons.Rounded.SystemUpdate
                },
                contentDescription = null,
                tint = if (hasDownloadedApk && !state.isDownloading) {
                    ext.success
                } else {
                    MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(32.dp)
            )
        },
        title = {
            Text(
                text = if (state.isDownloading) {
                    "Downloading v${customInfo.versionName}"
                } else if (hasDownloadedApk) {
                    "Ready to Install"
                } else {
                    "New Update v${customInfo.versionName}"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = versionTransition,
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = customInfo.sourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Polished In-App Download Card
                if (state.isDownloading) {
                    val progress = state.downloadProgress
                    val pct = progress?.let { (it * 100).roundToInt() }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("in_app_download_card"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = "Downloading in app…",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = if (pct != null) "$pct%" else "…",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            if (progress != null) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(100.dp))
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(100.dp))
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val sizeLabel = if (state.totalBytes > 0L) {
                                    "${FormatUtils.formatBytes(state.downloadedBytes)} / ${FormatUtils.formatBytes(state.totalBytes)}"
                                } else {
                                    FormatUtils.formatBytes(state.downloadedBytes)
                                }
                                Text(
                                    text = sizeLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (state.downloadSpeedBytesPerSec > 0L) {
                                    Text(
                                        text = "${FormatUtils.formatBytes(state.downloadSpeedBytesPerSec)}/s",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                } else if (hasDownloadedApk) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("in_app_download_complete_card"),
                        shape = RoundedCornerShape(14.dp),
                        color = ext.successContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, ext.success.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = ext.success,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Download complete",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = ext.success,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "${FormatUtils.formatBytes(state.downloadedFile.length())} · Tap Install to update now",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (notes.isNotBlank() && !state.isDownloading) {
                    Text(
                        text = "What's new in this update:",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Text(
                            text = notes.take(2000),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        )
                    }
                } else if (!state.isDownloading && !hasDownloadedApk) {
                    Text(
                        text = "Tap Update to download and install inside the app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                state.dialogError?.let { err ->
                    MessageBanner(text = err, isError = true)
                }

                if (state.needsInstallPermission) {
                    OutlinedButton(
                        onClick = onOpenPermissionSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("update_permission_settings_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Open Permission Settings")
                    }
                }

                if (!state.isDownloading) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onSkipVersion,
                            modifier = Modifier.testTag("update_skip_version_button")
                        ) {
                            Text("Skip this version", style = MaterialTheme.typography.labelMedium)
                        }
                        if (browserUrl.isNotBlank()) {
                            TextButton(
                                onClick = onOpenBrowser,
                                modifier = Modifier.testTag("update_open_browser_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInBrowser,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Browser", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (state.isDownloading) {
                OutlinedButton(
                    onClick = onCancelDownload,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_cancel_download_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Cancel")
                }
            } else {
                Button(
                    onClick = { if (hasDownloadedApk) onInstallClick() else onUpdateClick() },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_confirm_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (hasDownloadedApk) {
                        Icon(
                            imageVector = Icons.Rounded.InstallMobile,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Install")
                    } else if (!hasDirectDownload) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInBrowser,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Open Link")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Update")
                    }
                }
            }
        },
        dismissButton = {
            if (!state.isDownloading) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_later_button")
                ) {
                    Text("Later")
                }
            }
        }
    )
}
