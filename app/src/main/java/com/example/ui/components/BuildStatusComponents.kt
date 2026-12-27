package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.BuildStatus
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MohasinTheme
import com.example.ui.theme.SpaceGroteskFont
import kotlinx.coroutines.delay

@Composable
fun LiveBuildHeroCard(
    projectName: String,
    repoFullName: String,
    status: BuildStatus,
    buildTarget: String?,
    versionName: String?,
    versionCode: Int?,
    commitSha: String?,
    runId: Long?,
    stageTitle: String,
    stageSubtitle: String,
    startedAtMs: Long,
    finishedAtMs: Long?,
    isActiveWorkflow: Boolean,
    reducedMotion: Boolean
) {
    val (gradStart, gradEnd, dotColor, statusLabel, illusRes) = when {
        status == BuildStatus.SUCCESS -> HeroVisuals(
            start = Color(0xFF047857),
            end = Color(0xFF022C22),
            dot = Color(0xFF4ADE80),
            label = "SUCCEEDED",
            illusRes = R.drawable.ic_illus_build_success
        )
        status == BuildStatus.FAILED -> HeroVisuals(
            start = Color(0xFFB91C1C),
            end = Color(0xFF450A0A),
            dot = Color(0xFFFCA5A5),
            label = "FAILED",
            illusRes = R.drawable.ic_illus_build_alert
        )
        status == BuildStatus.CANCELLED -> HeroVisuals(
            start = Color(0xFF475569),
            end = Color(0xFF1E293B),
            dot = Color(0xFFFBBF24),
            label = "CANCELLED",
            illusRes = R.drawable.ic_illus_build_alert
        )
        isActiveWorkflow -> HeroVisuals(
            start = Color(0xFF1D4ED8),
            end = Color(0xFF091B4C),
            dot = Color(0xFF4ADE80),
            label = "LIVE BUILD",
            illusRes = R.drawable.ic_illus_build_pipeline
        )
        else -> HeroVisuals(
            start = Color(0xFF1E40AF),
            end = Color(0xFF0F172A),
            dot = Color(0xFF93C5FD),
            label = "READY",
            illusRes = R.drawable.ic_illus_build_pipeline
        )
    }

    var nowMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAtMs, isActiveWorkflow) {
        if (isActiveWorkflow) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val elapsedMs = when {
        isActiveWorkflow -> (nowMs - startedAtMs).coerceAtLeast(0L)
        finishedAtMs != null && finishedAtMs >= startedAtMs -> finishedAtMs - startedAtMs
        else -> 0L
    }

    val floatOffset: Float
    val pulseScale: Float
    if (isActiveWorkflow && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "build_hero_motion")
        val animFloat by transition.animateFloat(
            initialValue = -3f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(
                animation = tween(2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "float_y"
        )
        val animPulse by transition.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(
                animation = tween(1300, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dot_pulse"
        )
        floatOffset = animFloat
        pulseScale = animPulse
    } else {
        floatOffset = 0f
        pulseScale = 1f
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("build_hero_card"),
        shape = RoundedCornerShape(28.dp),
        color = gradStart,
        shadowElevation = 4.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.linearGradient(colors = listOf(gradStart, gradEnd)))
        ) {
            // Decorative layered translucent orbs
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 32.dp, y = (-34).dp)
                    .size(152.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = (-36).dp, y = 38.dp)
                    .size(116.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.14f))
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Top chip row: Live status + Target + Timer
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                        .scale(pulseScale)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Text(
                                    text = statusLabel,
                                    fontFamily = SpaceGroteskFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    letterSpacing = 0.6.sp,
                                    color = Color.White
                                )
                            }
                        }
                        if (!buildTarget.isNullOrBlank()) {
                            val targetLabel = when (buildTarget.uppercase()) {
                                "RELEASE_APK" -> "Release APK"
                                "DEBUG_APK" -> "Debug APK"
                                "AAB" -> "AAB Bundle"
                                else -> buildTarget
                            }
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = Color.White.copy(alpha = 0.12f)
                            ) {
                                Text(
                                    text = targetLabel,
                                    fontFamily = SpaceGroteskFont,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 11.sp,
                                    color = Color.White.copy(alpha = 0.92f),
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    if (isActiveWorkflow || elapsedMs > 0L) {
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = Color.White.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                            modifier = if (!isActiveWorkflow) Modifier.testTag("build_total_duration") else Modifier
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = formatElapsedDuration(elapsedMs),
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                // Main row: Project & Stage details + lightweight custom SVG-style vector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = projectName,
                            fontFamily = SpaceGroteskFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 23.sp,
                            lineHeight = 27.sp,
                            letterSpacing = (-0.5).sp,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (repoFullName.isNotBlank()) {
                            Text(
                                text = repoFullName,
                                fontFamily = JetBrainsMono,
                                fontSize = 11.5.sp,
                                color = Color.White.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stageTitle,
                            fontFamily = SpaceGroteskFont,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                        Text(
                            text = stageSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.80f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Image(
                        painter = painterResource(id = illusRes),
                        contentDescription = null,
                        modifier = Modifier
                            .size(86.dp)
                            .graphicsLayer { translationY = floatOffset.dp.toPx() }
                    )
                }

                // Metadata glass bar (version, commit, run id)
                if (versionName != null || !commitSha.isNullOrBlank() || runId != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (versionName != null && versionCode != null) {
                                HeroMetaCell(label = "VERSION", value = "v$versionName ($versionCode)")
                            }
                            if (!commitSha.isNullOrBlank()) {
                                HeroMetaCell(label = "COMMIT", value = commitSha.take(7))
                            }
                            if (runId != null) {
                                HeroMetaCell(label = "RUN", value = "#$runId")
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class HeroVisuals(
    val start: Color,
    val end: Color,
    val dot: Color,
    val label: String,
    val illusRes: Int
)

@Composable
private fun HeroMetaCell(
    label: String,
    value: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            fontFamily = SpaceGroteskFont,
            fontWeight = FontWeight.Bold,
            fontSize = 9.5.sp,
            letterSpacing = 0.8.sp,
            color = Color.White.copy(alpha = 0.65f)
        )
        Text(
            text = value,
            fontFamily = JetBrainsMono,
            fontWeight = FontWeight.Medium,
            fontSize = 11.5.sp,
            color = Color.White
        )
    }
}

@Composable
fun BackgroundProtectionStrip() {
    val isDark = MohasinTheme.extended.isDark
    val accent = if (isDark) Color(0xFF34D399) else Color(0xFF047857)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("background_protection_banner"),
        shape = RoundedCornerShape(18.dp),
        color = accent.copy(alpha = if (isDark) 0.14f else 0.09f),
        border = BorderStroke(1.dp, accent.copy(alpha = if (isDark) 0.36f else 0.24f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_illus_shield_guard),
                contentDescription = null,
                modifier = Modifier.size(30.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Background Guard Active",
                    fontFamily = SpaceGroteskFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = accent
                )
                Text(
                    text = "Keeps tracking safely & stops automatically when done",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

data class PipelineStepItem(
    val number: Int,
    val title: String,
    val subtitle: String,
    val state: StepVisualState,
    val progressFraction: Float? = null,
    val monoBadgeText: String? = null
)

@Composable
fun PipelineStepperCard(
    steps: List<PipelineStepItem>,
    reducedMotion: Boolean
) {
    val ext = MohasinTheme.extended
    val isDark = ext.isDark
    val doneAccent = if (isDark) Color(0xFF34D399) else Color(0xFF059669)
    val runAccent = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
    val completedCount = steps.count { it.state == StepVisualState.DONE }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.7f else 0.6f)),
        shadowElevation = if (isDark) 0.dp else 1.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + progress pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Build Pipeline",
                        fontFamily = SpaceGroteskFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        letterSpacing = (-0.3).sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Live step-by-step cloud progress",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = runAccent.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = "$completedCount/${steps.size} done",
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = runAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Segmented mini-progress bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                steps.forEach { step ->
                    val segColor = when (step.state) {
                        StepVisualState.DONE -> doneAccent
                        StepVisualState.RUNNING -> runAccent
                        StepVisualState.FAILED -> MaterialTheme.colorScheme.error
                        StepVisualState.PENDING -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(segColor)
                    )
                }
            }

            Spacer(Modifier.height(2.dp))

            // Connected vertical timeline nodes
            Column(modifier = Modifier.fillMaxWidth()) {
                steps.forEachIndexed { idx, step ->
                    val isLast = idx == steps.lastIndex
                    val nodeAccent = when (step.state) {
                        StepVisualState.DONE -> doneAccent
                        StepVisualState.RUNNING -> runAccent
                        StepVisualState.FAILED -> MaterialTheme.colorScheme.error
                        StepVisualState.PENDING -> MaterialTheme.colorScheme.outlineVariant
                    }
                    val lineColor = when {
                        step.state == StepVisualState.DONE -> doneAccent.copy(alpha = 0.55f)
                        step.state == StepVisualState.RUNNING -> runAccent.copy(alpha = 0.40f)
                        else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        // Left timeline node + connector line
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(34.dp)
                        ) {
                            Box(
                                modifier = Modifier.size(32.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                when (step.state) {
                                    StepVisualState.DONE -> {
                                        Surface(
                                            shape = CircleShape,
                                            color = doneAccent,
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = "Done",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    StepVisualState.RUNNING -> {
                                        if (reducedMotion) {
                                            Surface(
                                                shape = CircleShape,
                                                color = runAccent,
                                                modifier = Modifier.size(26.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(10.dp)
                                                            .clip(CircleShape)
                                                            .background(Color.White)
                                                    )
                                                }
                                            }
                                        } else {
                                            Surface(
                                                shape = CircleShape,
                                                color = runAccent.copy(alpha = 0.14f),
                                                modifier = Modifier.size(30.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(22.dp),
                                                        strokeWidth = 2.6.dp,
                                                        color = runAccent,
                                                        trackColor = runAccent.copy(alpha = 0.18f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    StepVisualState.FAILED -> {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = "Failed",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    StepVisualState.PENDING -> {
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = step.number.toString(),
                                                    fontFamily = JetBrainsMono,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (!isLast) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(lineColor)
                                )
                            }
                        }

                        Spacer(Modifier.width(10.dp))

                        // Right step content card/area
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(bottom = if (isLast) 2.dp else 14.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = step.title,
                                    fontFamily = SpaceGroteskFont,
                                    fontWeight = if (step.state == StepVisualState.RUNNING) FontWeight.Bold else FontWeight.SemiBold,
                                    fontSize = 14.5.sp,
                                    color = if (step.state == StepVisualState.PENDING) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (step.state == StepVisualState.RUNNING && step.progressFraction != null) {
                                    Text(
                                        text = "${(step.progressFraction * 100).toInt().coerceIn(0, 100)}%",
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = nodeAccent
                                    )
                                }
                            }

                            Text(
                                text = step.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (!step.monoBadgeText.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = runAccent.copy(alpha = if (isDark) 0.14f else 0.08f),
                                    border = BorderStroke(1.dp, runAccent.copy(alpha = 0.22f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = step.monoBadgeText,
                                        fontFamily = JetBrainsMono,
                                        fontSize = 11.sp,
                                        color = runAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }

                            if (step.progressFraction != null) {
                                LinearProgressIndicator(
                                    progress = { step.progressFraction.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(100.dp)),
                                    color = runAccent,
                                    trackColor = runAccent.copy(alpha = 0.16f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
