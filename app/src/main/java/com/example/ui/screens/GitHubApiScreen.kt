package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.SecurePreferences
import com.example.ui.components.MessageBanner
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.viewmodel.ApiKeysViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitHubApiScreen(
    viewModel: ApiKeysViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ext = MohasinTheme.extended
    val context = LocalContext.current

    var showGithubToken by remember { mutableStateOf(false) }
    var showGeminiKey by remember { mutableStateOf(false) }
    var showGroqKey by remember { mutableStateOf(false) }
    var showAppetizeToken by remember { mutableStateOf(false) }

    val openPortal: (String) -> Unit = { url ->
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        runCatching { context.startActivity(intent) }.onFailure {
            viewModel.showTransientError("Could not open browser for $url")
        }
    }

    val isGroqSelected = state.selectedAiEngine == SecurePreferences.AI_ENGINE_GROQ

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    Text(
                        text = stringResource(R.string.github_api_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium
                    )
                },
                actions = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("github_api_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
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
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                state.errorMessage?.let { MessageBanner(text = it, isError = true) }
                state.infoMessage?.let { MessageBanner(text = it, isError = false) }

                // 1. GitHub Personal Access Token Card
                ApiSettingsCard(
                    icon = Icons.Rounded.Code,
                    iconTint = if (state.tokenConnected) ext.success else MaterialTheme.colorScheme.primary,
                    iconContainerColor = if (state.tokenConnected) {
                        ext.successContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    },
                    title = "GitHub API Token",
                    subtitle = when {
                        state.tokenConnected && state.githubUsername.isNotBlank() ->
                            "Connected as @${state.githubUsername}"
                        state.tokenConnected -> "Token saved and ready"
                        else -> "Required for Cloud Builds"
                    },
                    isActive = state.tokenConnected,
                    activeColor = ext.success,
                    activeContainerColor = ext.successContainer
                ) {
                    ApiKeyOutlinedField(
                        value = state.tokenInput,
                        onValueChange = viewModel::updateTokenInput,
                        placeholder = "Your GitHub Token (ghp_...)",
                        visible = showGithubToken,
                        onToggleVisibility = { showGithubToken = !showGithubToken },
                        fieldTestTag = "github_token_input",
                        visibilityTestTag = "github_token_visibility_toggle"
                    )

                    Text(
                        text = "Create a classic token with \"repo\" and \"workflow\" scopes on GitHub. Encrypted on device with Android KeyStore and only sent to GitHub.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ApiCardActionRow(
                        getKeyLabel = "Get Free Token",
                        onGetKeyClick = { openPortal(ApiKeysViewModel.GITHUB_TOKENS_URL) },
                        getKeyTestTag = "github_get_token_button",
                        isVerifying = state.isVerifying,
                        verifyEnabled = state.tokenInput.trim().isNotBlank() && !state.isVerifying,
                        onVerifyAndSave = viewModel::verifyAndSaveGitHubToken,
                        verifyTestTag = "save_github_token_button",
                        showRemove = state.tokenConnected,
                        onRemove = viewModel::clearGitHubToken,
                        removeTestTag = "clear_github_token_button",
                        removeContentDesc = "Remove GitHub token"
                    )

                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Private repositories by default",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Applied when creating new repos in Cloud Build",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.defaultRepoPrivate,
                            onCheckedChange = viewModel::updateDefaultRepoPrivate,
                            modifier = Modifier.testTag("default_private_repo_switch")
                        )
                    }
                }

                // 2. AI Engine — Build Error Fixer Card (Gemini + Groq)
                val activeAiConfigured = if (isGroqSelected) state.groqConfigured else state.geminiConfigured
                val activeAiVerifying = if (isGroqSelected) state.isVerifyingGroq else state.isVerifyingGemini
                val activeAiInput = if (isGroqSelected) state.groqKeyInput else state.geminiKeyInput

                ApiSettingsCard(
                    icon = Icons.Rounded.SmartToy,
                    iconTint = ext.success,
                    iconContainerColor = ext.successContainer.copy(alpha = 0.72f),
                    title = "AI Engine \u2014 Build Error Fixer",
                    subtitle = "Powers automatic build-error repair",
                    isActive = activeAiConfigured,
                    activeColor = ext.success,
                    activeContainerColor = ext.successContainer
                ) {
                    // Segmented pill selector matching screenshot
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        EnginePillChip(
                            label = "Gemini",
                            selected = !isGroqSelected,
                            configured = state.geminiConfigured,
                            accentColor = ext.success,
                            accentContainer = ext.successContainer,
                            onClick = { viewModel.selectAiEngine(SecurePreferences.AI_ENGINE_GEMINI) },
                            testTag = "ai_engine_gemini_chip"
                        )
                        EnginePillChip(
                            label = "Groq (free)",
                            selected = isGroqSelected,
                            configured = state.groqConfigured,
                            accentColor = ext.success,
                            accentContainer = ext.successContainer,
                            onClick = { viewModel.selectAiEngine(SecurePreferences.AI_ENGINE_GROQ) },
                            testTag = "ai_engine_groq_chip"
                        )
                    }

                    Text(
                        text = "The selected engine powers Fix with AI (automatic build-error repair). Switch any time \u2014 each engine uses its own saved key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (!isGroqSelected) {
                        ApiKeyOutlinedField(
                            value = state.geminiKeyInput,
                            onValueChange = viewModel::updateGeminiKeyInput,
                            placeholder = "Your Gemini API Key",
                            visible = showGeminiKey,
                            onToggleVisibility = { showGeminiKey = !showGeminiKey },
                            fieldTestTag = "gemini_api_key_input",
                            visibilityTestTag = "gemini_key_visibility_toggle"
                        )

                        Text(
                            text = "Google AI Studio gives a generous free daily quota for Gemini Flash. Encrypted on device with Android KeyStore and never sent anywhere except the Gemini API.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        ApiCardActionRow(
                            getKeyLabel = "Get Free Key",
                            onGetKeyClick = { openPortal(ApiKeysViewModel.GEMINI_KEYS_URL) },
                            getKeyTestTag = "gemini_get_key_button",
                            isVerifying = state.isVerifyingGemini,
                            verifyEnabled = activeAiInput.trim().isNotBlank() && !activeAiVerifying,
                            onVerifyAndSave = viewModel::verifyAndSaveGeminiKey,
                            verifyTestTag = "save_gemini_key_button",
                            showRemove = state.geminiConfigured,
                            onRemove = viewModel::clearGeminiApiKey,
                            removeTestTag = "clear_gemini_key_button",
                            removeContentDesc = "Remove Gemini API key"
                        )
                    } else {
                        ApiKeyOutlinedField(
                            value = state.groqKeyInput,
                            onValueChange = viewModel::updateGroqKeyInput,
                            placeholder = "Your Groq API Key",
                            visible = showGroqKey,
                            onToggleVisibility = { showGroqKey = !showGroqKey },
                            fieldTestTag = "groq_api_key_input",
                            visibilityTestTag = "groq_key_visibility_toggle"
                        )

                        Text(
                            text = "Groq's free tier is very fast \u2014 a good backup when Gemini's daily quota runs out. Encrypted on device with Android KeyStore and never sent anywhere except the Groq API.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        ApiCardActionRow(
                            getKeyLabel = "Get Free Key",
                            onGetKeyClick = { openPortal(ApiKeysViewModel.GROQ_KEYS_URL) },
                            getKeyTestTag = "groq_get_key_button",
                            isVerifying = state.isVerifyingGroq,
                            verifyEnabled = activeAiInput.trim().isNotBlank() && !activeAiVerifying,
                            onVerifyAndSave = viewModel::verifyAndSaveGroqKey,
                            verifyTestTag = "save_groq_key_button",
                            showRemove = state.groqConfigured,
                            onRemove = viewModel::clearGroqApiKey,
                            removeTestTag = "clear_groq_key_button",
                            removeContentDesc = "Remove Groq API key"
                        )
                    }
                }

                // 3. Live Preview (Appetize) Card
                ApiSettingsCard(
                    icon = Icons.Rounded.PlayArrow,
                    iconTint = ext.success,
                    iconContainerColor = ext.successContainer.copy(alpha = 0.72f),
                    title = "Live Preview (Appetize)",
                    subtitle = "Test builds on a cloud phone",
                    isActive = state.appetizeConfigured,
                    activeColor = ext.success,
                    activeContainerColor = ext.successContainer
                ) {
                    ApiKeyOutlinedField(
                        value = state.appetizeTokenInput,
                        onValueChange = viewModel::updateAppetizeTokenInput,
                        placeholder = "Your Appetize API Token",
                        visible = showAppetizeToken,
                        onToggleVisibility = { showAppetizeToken = !showAppetizeToken },
                        fieldTestTag = "appetize_token_input",
                        visibilityTestTag = "appetize_token_visibility_toggle"
                    )

                    Text(
                        text = "Your built APK runs on a real cloud Android phone \u2014 tap, type and swipe to test every function before installing anything on your phone. Free Appetize plan: 30 minutes/month, sessions up to 3 minutes. The token is encrypted on device and only sent to Appetize.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ApiCardActionRow(
                        getKeyLabel = "Get Free Token",
                        onGetKeyClick = { openPortal(ApiKeysViewModel.APPETIZE_TOKENS_URL) },
                        getKeyTestTag = "appetize_get_token_button",
                        isVerifying = state.isVerifyingAppetize,
                        verifyEnabled = state.appetizeTokenInput.trim().isNotBlank() && !state.isVerifyingAppetize,
                        onVerifyAndSave = viewModel::verifyAndSaveAppetizeToken,
                        verifyTestTag = "save_appetize_token_button",
                        showRemove = state.appetizeConfigured,
                        onRemove = viewModel::clearAppetizeToken,
                        removeTestTag = "clear_appetize_token_button",
                        removeContentDesc = "Remove Appetize token"
                    )
                }

                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun ApiSettingsCard(
    icon: ImageVector,
    iconTint: Color,
    iconContainerColor: Color,
    title: String,
    subtitle: String,
    isActive: Boolean,
    activeColor: Color,
    activeContainerColor: Color,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(iconContainerColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isActive && title.startsWith("GitHub")) {
                            activeColor
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                if (isActive) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = activeContainerColor
                    ) {
                        Text(
                            text = "Saved",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = activeColor,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            content()
        }
    }
}

@Composable
private fun EnginePillChip(
    label: String,
    selected: Boolean,
    configured: Boolean,
    accentColor: Color,
    accentContainer: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accentContainer.copy(alpha = 0.85f) else Color.Transparent,
        border = if (selected) {
            null
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (configured) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun ApiKeyOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    fieldTestTag: String,
    visibilityTestTag: String
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = {
            Text(
                text = placeholder,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
        visualTransformation = if (visible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        trailingIcon = {
            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier.testTag(visibilityTestTag)
            ) {
                Icon(
                    imageVector = if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = stringResource(R.string.cd_visibility_toggle),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedBorderColor = MaterialTheme.colorScheme.primary
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(fieldTestTag)
    )
}

@Composable
private fun ApiCardActionRow(
    getKeyLabel: String,
    onGetKeyClick: () -> Unit,
    getKeyTestTag: String,
    isVerifying: Boolean,
    verifyEnabled: Boolean,
    onVerifyAndSave: () -> Unit,
    verifyTestTag: String,
    showRemove: Boolean,
    onRemove: () -> Unit,
    removeTestTag: String,
    removeContentDesc: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onGetKeyClick,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag(getKeyTestTag)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = getKeyLabel,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            onClick = onVerifyAndSave,
            enabled = verifyEnabled,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                disabledContainerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            ),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag(verifyTestTag)
        ) {
            if (isVerifying) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Verifying\u2026",
                    maxLines = 1,
                    softWrap = false
                )
            } else {
                Text(
                    text = "Verify & Save",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (showRemove) {
            OutlinedButton(
                onClick = onRemove,
                enabled = !isVerifying,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier
                    .size(48.dp)
                    .testTag(removeTestTag)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = removeContentDesc,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
