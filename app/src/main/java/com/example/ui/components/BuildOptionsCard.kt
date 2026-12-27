package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.BuildOptimizationConfig
import com.example.ui.theme.MohasinTheme

@Composable
fun BuildOptionsCard(
    config: BuildOptimizationConfig,
    geminiConfigured: Boolean,
    title: String = "Build Safety & Optimization",
    enabled: Boolean = true,
    onAutoHealChange: (Boolean) -> Unit,
    onR8MinifyChange: (Boolean) -> Unit,
    onR8SafeCompatChange: (Boolean) -> Unit,
    onR8ShrinkResourcesChange: (Boolean) -> Unit,
    showApplyButton: Boolean = false,
    isApplying: Boolean = false,
    onApplyToRepo: (() -> Unit)? = null
) {
    val ext = MohasinTheme.extended

    MohasinCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Configure Auto-Heal and safe release shrinking",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Auto-Heal Build Errors toggle
            OptionToggleHeaderRow(
                icon = Icons.Outlined.AutoFixHigh,
                title = "Auto-Heal Build Errors",
                subtitle = when {
                    !config.autoHealEnabled -> "OFF · Errors stop for manual review"
                    geminiConfigured -> "ON · Pre-build fixes + up to 5x AI auto-fixes"
                    else -> "ON · Pre-build fixes (LF, memory, cleanup)"
                },
                accentPositive = config.autoHealEnabled,
                checked = config.autoHealEnabled,
                enabled = enabled,
                testTag = "auto_heal_switch",
                onCheckedChange = onAutoHealChange
            )

            AnimatedVisibility(visible = config.autoHealEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = ext.successContainer.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, ext.success.copy(alpha = 0.28f))
                ) {
                    Text(
                        text = if (geminiConfigured) {
                            "Removes local.properties, fixes CRLF scripts, ensures 3 GB Gradle heap, scans the whole project on failure, fixes up to 5 issues together (Gemini / Groq), and commits all fixes before rebuilding."
                        } else {
                            "Removes local.properties, fixes CRLF scripts, and ensures safe Gradle heap. Add a Gemini or Groq API key in Tools to enable full-project AI auto-fix (up to 5 issues)."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 2. R8 Code Shrink & Minify toggle
            OptionToggleHeaderRow(
                icon = Icons.Outlined.Shield,
                title = "R8 Code Shrink & Minify",
                subtitle = if (config.r8MinifyEnabled) {
                    if (config.r8SafeCompatMode) {
                        "ON · Release only · Safe compat rules"
                    } else {
                        "ON · Release only · Strict full mode"
                    }
                } else {
                    "OFF · Recommended for maximum compatibility"
                },
                accentPositive = config.r8MinifyEnabled && config.r8SafeCompatMode,
                checked = config.r8MinifyEnabled,
                enabled = enabled,
                testTag = "r8_minify_switch",
                onCheckedChange = onR8MinifyChange
            )

            AnimatedVisibility(visible = config.r8MinifyEnabled) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(
                        1.dp,
                        if (config.r8SafeCompatMode) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                        } else {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Safe Compatibility Mode sub-toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(enabled = enabled) {
                                    onR8SafeCompatChange(!config.r8SafeCompatMode)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Safe Compatibility Mode",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Sets enableR8.fullMode=false to prevent Gson/Moshi/Retrofit crashes",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = config.r8SafeCompatMode,
                                onCheckedChange = onR8SafeCompatChange,
                                enabled = enabled,
                                modifier = Modifier.testTag("r8_safe_compat_switch")
                            )
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                        // Shrink Unused Resources sub-toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(enabled = enabled) {
                                    onR8ShrinkResourcesChange(!config.r8ShrinkResources)
                                },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Shrink Unused Resources",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Keep OFF if your app loads drawables/strings dynamically by name",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = config.effectiveShrinkResources,
                                onCheckedChange = onR8ShrinkResourcesChange,
                                enabled = enabled,
                                modifier = Modifier.testTag("r8_shrink_resources_switch")
                            )
                        }

                        // Safety summary pill
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = if (config.r8SafeCompatMode) {
                                ext.successContainer.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (config.r8SafeCompatMode) {
                                        Icons.Rounded.CheckCircle
                                    } else {
                                        Icons.Rounded.WarningAmber
                                    },
                                    contentDescription = null,
                                    tint = if (config.r8SafeCompatMode) ext.success else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (config.r8SafeCompatMode) {
                                        "Safe keep rules for Kotlin, Coroutines, Serialization, Gson, Moshi, Retrofit, OkHttp, Room, Parcelable & WebView are auto-injected. Debug builds stay untouched."
                                    } else {
                                        "Strict R8 full mode can crash apps that use reflection without extra ProGuard rules. Test your release APK carefully before publishing."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            if (showApplyButton && onApplyToRepo != null) {
                OutlinedButton(
                    onClick = onApplyToRepo,
                    enabled = enabled && !isApplying,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("apply_build_options_repo_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    if (isApplying) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Updating repository config…")
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Apply Settings to Repo")
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionToggleHeaderRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentPositive: Boolean,
    checked: Boolean,
    enabled: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (accentPositive) {
                MohasinTheme.extended.success
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (checked) {
                    if (accentPositive) MohasinTheme.extended.success else MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag)
        )
    }
}
