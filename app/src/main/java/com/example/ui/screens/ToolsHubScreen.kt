package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.core.AppUpdateHelper
import com.example.core.FormatUtils
import com.example.ui.components.AppCacheDialog
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.AppUpdateViewModel
import com.example.ui.viewmodel.BackupManagerTab
import com.example.ui.viewmodel.DirectApkTab
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.OfflineTab
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsHubScreen(
    mainViewModel: MainViewModel,
    appUpdateViewModel: AppUpdateViewModel,
    onBack: () -> Unit,
    onOpenGitHubApi: () -> Unit,
    onOpenDirectPush: () -> Unit,
    onOpenOfflineBuilder: (OfflineTab) -> Unit,
    onOpenDirectApkEditor: (DirectApkTab) -> Unit,
    onOpenKeystoreGenerator: () -> Unit,
    onOpenBackupManager: (BackupManagerTab) -> Unit,
    onOpenThemePicker: () -> Unit
) {
    val state by mainViewModel.uiState.collectAsStateWithLifecycle()
    val cacheState by mainViewModel.cacheDialog.collectAsStateWithLifecycle()
    val updateState by appUpdateViewModel.uiState.collectAsStateWithLifecycle()
    val ext = MohasinTheme.extended
    val isDark = ext.isDark

    // High-contrast semantic accents that remain crisp regardless of custom accent hue
    val offlineAccent = if (isDark) Color(0xFF34D399) else Color(0xFF047857)
    val editorAccent = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
    val keystoreAccent = if (isDark) Color(0xFFA78BFA) else Color(0xFF6D28D9)
    val backupAccent = if (isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
    val pushAccent = if (isDark) Color(0xFFFB923C) else Color(0xFFC2410C)
    val themeAccent = if (isDark) Color(0xFFF472B6) else Color(0xFFBE185D)
    val cacheAccent = if (isDark) Color(0xFF38BDF8) else Color(0xFF0369A1)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                ),
                navigationIcon = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.padding(start = 10.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("tools_hub_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                title = {
                    Row(
                        modifier = Modifier.padding(start = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.tools_hub_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = editorAccent.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = editorAccent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            editorAccent.copy(alpha = if (isDark) 0.10f else 0.05f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1) Featured Hero Card — GitHub & API Keys
                GitHubConnectionHeroCard(
                    connected = state.tokenConnected,
                    username = state.githubUsername,
                    onClick = onOpenGitHubApi
                )

                // 2) Expressive Console Strip — Direct GitHub Push
                DirectPushMenuStrip(
                    accent = pushAccent,
                    onClick = onOpenDirectPush
                )

                // 3) Build & APK Tools — Crisp 2x2 Bento Grid
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BentoSectionLabel(title = "Build & APK Tools")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ToolsBentoCard(
                            icon = Icons.Outlined.CloudOff,
                            title = "Offline Studio",
                            subtitle = "Build & sign offline",
                            accent = offlineAccent,
                            testTag = "tools_offline_studio_row",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onOpenOfflineBuilder(OfflineTab.BUILD_APK) }
                        )
                        ToolsBentoCard(
                            icon = Icons.Rounded.Tune,
                            title = "APK Editor",
                            subtitle = "Name, icon & perms",
                            accent = editorAccent,
                            testTag = "tools_apk_editor_row",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onOpenDirectApkEditor(DirectApkTab.INFO) }
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ToolsBentoCard(
                            icon = Icons.Rounded.Key,
                            title = "Keystore Gen",
                            subtitle = "RSA-2048 .jks keys",
                            accent = keystoreAccent,
                            testTag = "tools_keystore_row",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = onOpenKeystoreGenerator
                        )
                        ToolsBentoCard(
                            icon = Icons.Outlined.Inventory2,
                            title = "Backup & Files",
                            subtitle = "XAPK & file manager",
                            accent = backupAccent,
                            testTag = "tools_backup_manager_row",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onOpenBackupManager(BackupManagerTab.APPS) }
                        )
                    }
                }

                // 4) Appearance & Storage — Balanced Compact Bento Pair
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BentoSectionLabel(title = "Appearance & Storage")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ToolsCompactCard(
                            icon = Icons.Rounded.Palette,
                            title = "Theme",
                            subtitle = "Colors & mode",
                            accent = themeAccent,
                            testTag = "tools_theme_row",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = onOpenThemePicker
                        )
                        ToolsCompactCard(
                            icon = Icons.Outlined.CleaningServices,
                            title = "App Cache",
                            subtitle = "Safe temp clean",
                            accent = cacheAccent,
                            testTag = "tools_cache_row",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = mainViewModel::openCacheDialog
                        )
                    }
                }

                // 5) App Updates — Elevated Grouped Bento Card
                val hasNewerUpdate = updateState.customUpdate?.let {
                    AppUpdateHelper.isUpdateNewer(it, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
                } == true
                val updateAccent = when {
                    hasNewerUpdate -> offlineAccent
                    updateState.statusIsError -> MaterialTheme.colorScheme.error
                    else -> editorAccent
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BentoSectionLabel(title = "App Updates")
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            updateAccent.copy(alpha = if (isDark) 0.28f else 0.16f)
                        ),
                        shadowElevation = if (isDark) 0.dp else 1.5.dp
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("tools_latest_version_update_row")
                                    .clickable(enabled = !updateState.isChecking) {
                                        appUpdateViewModel.reopenUpdateDialogIfAvailable()
                                    }
                                    .padding(horizontal = 16.dp, vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = updateAccent.copy(alpha = if (isDark) 0.20f else 0.12f),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.SystemUpdate,
                                            contentDescription = null,
                                            tint = updateAccent,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "Latest Version Update",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subtitleText = when {
                                        updateState.isDownloading -> {
                                            val p = updateState.downloadProgress
                                            if (p != null) {
                                                "Downloading ${(p * 100).roundToInt()}% (${FormatUtils.formatBytes(updateState.downloadedBytes)})"
                                            } else {
                                                "Downloading ${FormatUtils.formatBytes(updateState.downloadedBytes)}"
                                            }
                                        }
                                        updateState.isChecking -> "Checking for latest version…"
                                        !updateState.statusMessage.isNullOrBlank() -> updateState.statusMessage.orEmpty()
                                        else -> "Tap to check for new releases"
                                    }
                                    Text(
                                        text = subtitleText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = when {
                                            hasNewerUpdate -> offlineAccent
                                            updateState.statusIsError -> MaterialTheme.colorScheme.error
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (updateState.isChecking) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = updateAccent
                                    )
                                } else if (hasNewerUpdate) {
                                    Surface(
                                        shape = RoundedCornerShape(100.dp),
                                        color = offlineAccent.copy(alpha = 0.16f)
                                    ) {
                                        Text(
                                            text = "Update",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = offlineAccent,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(100.dp),
                                        color = editorAccent.copy(alpha = 0.12f)
                                    ) {
                                        Text(
                                            text = "v${BuildConfig.VERSION_NAME}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMono,
                                                fontWeight = FontWeight.Bold
                                            ),
                                            color = editorAccent,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }

                            if (updateState.isDownloading) {
                                val progress = updateState.downloadProgress
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 72.dp, end = 16.dp, bottom = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (progress != null) {
                                        LinearProgressIndicator(
                                            progress = { progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(100.dp)),
                                            color = updateAccent
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(100.dp)),
                                            color = updateAccent
                                        )
                                    }
                                }
                            }

                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        appUpdateViewModel.setAutoUpdateEnabled(!updateState.autoUpdateEnabled)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Auto-Check on Launch",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (updateState.autoUpdateEnabled) {
                                            "Checks automatically when the app opens"
                                        } else {
                                            "Manual update check only"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = updateState.autoUpdateEnabled,
                                    onCheckedChange = appUpdateViewModel::setAutoUpdateEnabled,
                                    modifier = Modifier.testTag("tools_auto_update_switch")
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (cacheState.visible) {
        AppCacheDialog(
            summary = cacheState.summary,
            isClearing = cacheState.isClearing,
            message = cacheState.message,
            onClearCache = mainViewModel::clearAppCache,
            onDismiss = mainViewModel::dismissCacheDialog
        )
    }
}

@Composable
private fun BentoSectionLabel(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun GitHubConnectionHeroCard(
    connected: Boolean,
    username: String,
    onClick: () -> Unit
) {
    val startColor = if (connected) Color(0xFF047857) else Color(0xFF1D4ED8)
    val endColor = if (connected) Color(0xFF022C22) else Color(0xFF0B1F54)
    val statusDot = if (connected) Color(0xFF4ADE80) else Color(0xFFFBBF24)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .testTag("tools_github_api_row")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(26.dp),
        color = startColor,
        shadowElevation = 3.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(colors = listOf(startColor, endColor)))
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 28.dp, y = (-32).dp)
                    .size(136.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.09f))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-32).dp, y = 36.dp)
                    .size(100.dp)
                    .clip(CircleShape)
                    .background(statusDot.copy(alpha = 0.14f))
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = Color.White.copy(alpha = 0.15f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(statusDot)
                            )
                            Text(
                                text = if (connected) "CONNECTED" else "SETUP NEEDED",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = Color.White
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (connected) Icons.Rounded.CheckCircle else Icons.Outlined.Key,
                                contentDescription = "GitHub & API Keys",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "GitHub & API Keys",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                connected && username.isNotBlank() -> "Signed in as @$username"
                                connected -> "GitHub token active & ready"
                                else -> "Add your Personal Access Token"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.84f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = Color.White
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (connected) "Manage" else "Setup",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = startColor
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = null,
                                tint = startColor,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DirectPushMenuStrip(
    accent: Color,
    onClick: () -> Unit
) {
    val isDark = MohasinTheme.extended.isDark
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .testTag("tools_direct_push_row")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accent.copy(alpha = if (isDark) 0.40f else 0.25f)),
        shadowElevation = if (isDark) 0.dp else 1.5.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isDark) 0.16f else 0.09f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = accent.copy(alpha = if (isDark) 0.22f else 0.14f),
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Direct GitHub Push",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Fast push for manual GitHub builds",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = if (isDark) 0.20f else 0.12f),
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolsBentoCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val isDark = MohasinTheme.extended.isDark
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .testTag(testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accent.copy(alpha = if (isDark) 0.32f else 0.20f)),
        shadowElevation = if (isDark) 0.dp else 1.5.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isDark) 0.15f else 0.08f),
                            Color.Transparent
                        )
                    )
                )
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 20.dp, y = 22.dp)
                    .size(70.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = if (isDark) 0.10f else 0.06f))
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Surface(
                        shape = RoundedCornerShape(15.dp),
                        color = accent.copy(alpha = if (isDark) 0.22f else 0.14f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = icon,
                                contentDescription = title,
                                tint = accent,
                                modifier = Modifier.size(23.dp)
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ArrowOutward,
                        contentDescription = null,
                        tint = accent.copy(alpha = 0.80f),
                        modifier = Modifier.size(17.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolsCompactCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val isDark = MohasinTheme.extended.isDark
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .testTag(testTag)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accent.copy(alpha = if (isDark) 0.30f else 0.18f)),
        shadowElevation = if (isDark) 0.dp else 1.5.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isDark) 0.14f else 0.08f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 13.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(13.dp),
                color = accent.copy(alpha = if (isDark) 0.22f else 0.14f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = accent,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
