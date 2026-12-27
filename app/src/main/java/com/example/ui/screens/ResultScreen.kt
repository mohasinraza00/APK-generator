package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderZip
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import android.content.ClipData
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.FormatUtils
import com.example.core.SavedArtifactRecord
import com.example.data.local.BuildTarget
import com.example.ui.components.BuildTargetBadge
import com.example.ui.components.BuildTargetButtonsCard
import com.example.ui.components.MessageBanner
import com.example.ui.components.MohasinCard
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.BuildStatusViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    viewModel: BuildStatusViewModel,
    onBack: () -> Unit,
    onOpenFileEditor: (projectId: Long) -> Unit,
    onRepushZip: (projectId: Long) -> Unit,
    onRebuild: (BuildTarget) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var showPasswords by remember { mutableStateOf(false) }

    val project = state.project
    val build = state.build
    val ks = state.keystoreInfo

    val saveDebugApk = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val artId = build?.debugApkArtifactId
        if (uri != null && artId != null) {
            viewModel.downloadArtifact("debug", artId, uri, ".apk")
        }
    }

    val saveReleaseApk = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val artId = build?.releaseApkArtifactId
        if (uri != null && artId != null) {
            viewModel.downloadArtifact("release", artId, uri, ".apk")
        }
    }

    val saveReleaseAab = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val artId = build?.releaseAabArtifactId
        if (uri != null && artId != null) {
            viewModel.downloadArtifact("aab", artId, uri, ".aab")
        }
    }

    val saveKeystore = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            viewModel.saveKeystoreToUri(uri)
        }
    }

    val ext = MohasinTheme.extended
    val durationMs = if (build?.finishedAt != null && build.startedAt > 0L) {
        build.finishedAt - build.startedAt
    } else {
        0L
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("result_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.result_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Fresh opaque Success Hero Card (fixes elevation shadow bleed through translucent card)
                val gradientStart = lerp(MaterialTheme.colorScheme.surface, ext.successContainer, 0.78f)
                val gradientEnd = lerp(MaterialTheme.colorScheme.surface, ext.successContainer, 0.28f)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("build_succeeded_banner"),
                    shape = RoundedCornerShape(22.dp),
                    color = gradientStart,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, ext.success.copy(alpha = 0.30f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(gradientStart, gradientEnd)
                                )
                            )
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(ext.success.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(CircleShape)
                                        .background(ext.success),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Build succeeded",
                                        tint = MaterialTheme.colorScheme.onSecondary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Build Succeeded!",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Your signed build is ready to download",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            BuildTargetBadge(targetName = build?.buildTarget)
                        }

                        HorizontalDivider(
                            color = ext.success.copy(alpha = 0.16f)
                        )

                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val projName = project?.name?.takeIf { it.isNotBlank() }
                            if (projName != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Apps,
                                            contentDescription = null,
                                            tint = ext.success,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = projName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                            if (build != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp
                                ) {
                                    Text(
                                        text = "v${build.versionName} (${build.versionCode})",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            if (durationMs > 0) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                    tonalElevation = 0.dp,
                                    shadowElevation = 0.dp
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Schedule,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = FormatUtils.formatDuration(durationMs),
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                state.errorMessage?.let { MessageBanner(text = it, isError = true) }
                state.infoMessage?.let { MessageBanner(text = it, isError = false) }

                if (state.savedArtifacts.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = ext.success.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, ext.success.copy(alpha = 0.28f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = ext.success,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Auto-downloaded files are stored in the app cache. Tapping Save to Phone exports instantly without re-downloading.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Four Download Rows specified in the plan
                DownloadItemRow(
                    icon = Icons.Outlined.Android,
                    title = "app-debug.apk",
                    subtitle = "Debug APK for testing",
                    sizeLabel = when {
                        (build?.debugApkSize ?: 0L) > 0L -> FormatUtils.formatBytes(build?.debugApkSize ?: 0L)
                        build?.debugApkArtifactId != null -> "Ready"
                        else -> "Not built in this run"
                    },
                    savedRecord = state.savedArtifacts["debug"],
                    enabled = build?.debugApkArtifactId != null,
                    isDownloading = state.downloadInProgressKey == "debug",
                    downloadProgress = state.downloadProgress,
                    downloadedBytes = state.downloadBytesDone,
                    totalBytes = state.downloadBytesTotal,
                    testTag = "download_debug_apk_button",
                    onInstall = if (state.savedArtifacts["debug"] != null) {
                        { viewModel.installSavedArtifact("debug") }
                    } else null,
                    onDownload = {
                        val name = state.savedArtifacts["debug"]?.fileName ?: "app-debug.apk"
                        saveDebugApk.launch(name)
                    }
                )

                DownloadItemRow(
                    icon = Icons.Outlined.Verified,
                    title = "app-release.apk",
                    subtitle = "Signed Release APK",
                    sizeLabel = when {
                        (build?.releaseApkSize ?: 0L) > 0L -> FormatUtils.formatBytes(build?.releaseApkSize ?: 0L)
                        build?.releaseApkArtifactId != null -> "Ready"
                        else -> "Not built in this run"
                    },
                    savedRecord = state.savedArtifacts["release"],
                    enabled = build?.releaseApkArtifactId != null,
                    isDownloading = state.downloadInProgressKey == "release",
                    downloadProgress = state.downloadProgress,
                    downloadedBytes = state.downloadBytesDone,
                    totalBytes = state.downloadBytesTotal,
                    testTag = "download_release_apk_button",
                    onInstall = if (state.savedArtifacts["release"] != null) {
                        { viewModel.installSavedArtifact("release") }
                    } else null,
                    onDownload = {
                        val name = state.savedArtifacts["release"]?.fileName ?: "app-release.apk"
                        saveReleaseApk.launch(name)
                    }
                )

                DownloadItemRow(
                    icon = Icons.Outlined.Inventory2,
                    title = "app-release.aab",
                    subtitle = "Google Play Store Bundle",
                    sizeLabel = when {
                        (build?.releaseAabSize ?: 0L) > 0L -> FormatUtils.formatBytes(build?.releaseAabSize ?: 0L)
                        build?.releaseAabArtifactId != null -> "Ready"
                        else -> "Not built in this run"
                    },
                    savedRecord = state.savedArtifacts["aab"],
                    enabled = build?.releaseAabArtifactId != null,
                    isDownloading = state.downloadInProgressKey == "aab",
                    downloadProgress = state.downloadProgress,
                    downloadedBytes = state.downloadBytesDone,
                    totalBytes = state.downloadBytesTotal,
                    testTag = "download_release_aab_button",
                    onInstall = null,
                    onDownload = {
                        val name = state.savedArtifacts["aab"]?.fileName ?: "app-release.aab"
                        saveReleaseAab.launch(name)
                    }
                )

                DownloadItemRow(
                    icon = Icons.Outlined.Key,
                    title = "keystore.jks",
                    subtitle = "Signing keystore & passwords",
                    sizeLabel = ks?.let { FormatUtils.formatBytes(it.keystoreBytes.size.toLong()) }
                        ?: "Unavailable",
                    savedRecord = null,
                    enabled = ks != null,
                    isDownloading = false,
                    downloadProgress = null,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    testTag = "download_keystore_button",
                    onInstall = null,
                    onDownload = { saveKeystore.launch("keystore.jks") }
                )

                // Keystore Password Vault Card
                ks?.let { keystore ->
                    MohasinCard {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Keystore Credentials",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                IconButton(
                                    onClick = { showPasswords = !showPasswords },
                                    modifier = Modifier.testTag("toggle_keystore_pw_button")
                                ) {
                                    Icon(
                                        imageVector = if (showPasswords) {
                                            Icons.Outlined.VisibilityOff
                                        } else {
                                            Icons.Outlined.Visibility
                                        },
                                        contentDescription = stringResource(R.string.cd_visibility_toggle)
                                    )
                                }
                            }

                            KeystoreInfoLine(
                                label = "Key Alias",
                                value = keystore.keyAlias,
                                masked = false,
                                onCopy = {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText("key_alias", keystore.keyAlias))
                                        )
                                    }
                                }
                            )
                            KeystoreInfoLine(
                                label = "Store Password",
                                value = keystore.storePassword,
                                masked = !showPasswords,
                                onCopy = {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText("store_password", keystore.storePassword))
                                        )
                                    }
                                }
                            )
                            KeystoreInfoLine(
                                label = "Key Password",
                                value = keystore.keyPassword,
                                masked = !showPasswords,
                                onCopy = {
                                    scope.launch {
                                        clipboard.setClipEntry(
                                            ClipEntry(ClipData.newPlainText("key_password", keystore.keyPassword))
                                        )
                                    }
                                }
                            )
                            Text(
                                text = "Important: Back up this keystore.jks and passwords safely for future Play Store updates.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Three Release / Build Buttons to generate another variant with one tap
                BuildTargetButtonsCard(
                    title = "Release & Rebuild",
                    subtitle = "Build another variant without re-uploading your ZIP",
                    enabled = !state.isPipelineRunning,
                    onSelectTarget = onRebuild
                )

                OutlinedButton(
                    onClick = { project?.let { onOpenFileEditor(it.id) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("result_edit_rebuild_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Edit & Rebuild App")
                }

                Button(
                    onClick = { project?.let { onRepushZip(it.id) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("result_repush_zip_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderZip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Push New ZIP")
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun DownloadItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    sizeLabel: String,
    savedRecord: SavedArtifactRecord?,
    enabled: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float?,
    downloadedBytes: Long,
    totalBytes: Long,
    testTag: String,
    onInstall: (() -> Unit)?,
    onDownload: () -> Unit
) {
    val ext = MohasinTheme.extended
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (savedRecord != null) ext.success.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (savedRecord != null) {
                        ext.success.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    },
                    modifier = Modifier.size(46.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (savedRecord != null) Icons.Rounded.CheckCircle else icon,
                            contentDescription = null,
                            tint = if (savedRecord != null) ext.success else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$subtitle · $sizeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (savedRecord != null) {
                        Text(
                            text = "Saved: ${savedRecord.displayLocation}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = ext.success
                        )
                    }
                }
                if (savedRecord == null || onInstall == null) {
                    Button(
                        onClick = onDownload,
                        enabled = enabled && !isDownloading,
                        modifier = Modifier.testTag(testTag),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            if (downloadProgress != null) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "${(downloadProgress * 100).roundToInt()}%",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.cd_download),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (savedRecord != null && onInstall != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onInstall,
                        enabled = !isDownloading,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("${testTag}_install"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ext.success,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Text("Install APK", fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onDownload,
                        enabled = enabled && !isDownloading,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag(testTag),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Save to phone storage from cache",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Save to Phone", maxLines = 1)
                        }
                    }
                }
            }

            if (isDownloading) {
                val actionWord = if (savedRecord != null) "Saving copy" else "Downloading"
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (downloadProgress != null) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = "$actionWord ${(downloadProgress * 100).roundToInt()}% · ${FormatUtils.formatBytes(downloadedBytes)} / ${FormatUtils.formatBytes(totalBytes)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Text(
                            text = "$actionWord ${FormatUtils.formatBytes(downloadedBytes)}…",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeystoreInfoLine(
    label: String,
    value: String,
    masked: Boolean,
    onCopy: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (masked) "••••••••••••" else value,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono)
                )
            }
            IconButton(onClick = onCopy) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.cd_copy),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
