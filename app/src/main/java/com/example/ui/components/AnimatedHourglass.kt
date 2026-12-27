package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMono
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private val SandLight = Color(0xFFFAD76B)
private val SandMid = Color(0xFFE5A42A)
private val SandDeep = Color(0xFFBC740B)
private val GlassTint = Color(0x18FFFFFF)
private val GlassHighlight = Color(0x55FFFFFF)

/**
 * Formats an elapsed duration in milliseconds as MM:SS (or HH:MM:SS for >= 1 hour).
 */
fun formatElapsedDuration(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs.coerceAtLeast(0L)) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

/**
 * Smooth animated hourglass (sand timer) loading indicator with:
 * - Curved glass bulbs and specular reflection arc
 * - Draining upper sand chamber with concave funnel surface
 * - Continuous falling sand stream plus individual shimmering grains
 * - Rising lower sand cone with bounce splash particles
 * - Smooth eased 180-degree flip at the end of every cycle
 */
@Composable
fun AnimatedHourglass(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    reducedMotion: Boolean = false
) {
    val frameColor = MaterialTheme.colorScheme.primary
    val glassStrokeColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.72f)
    val capHighlight = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)

    val rawCycle: Float = if (reducedMotion) {
        0.42f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "hourglass_cycle")
        val progress by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "hourglass_progress"
        )
        progress
    }

    val grainPhase: Float = if (reducedMotion) {
        0f
    } else {
        val grainTransition = rememberInfiniteTransition(label = "hourglass_grains")
        val p by grainTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "grain_phase"
        )
        p
    }

    Canvas(
        modifier = modifier
            .size(size)
            .testTag("animated_hourglass")
    ) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f

        val drainEnd = 0.82f
        val isFlipping = rawCycle > drainEnd
        val drainProgress = (rawCycle / drainEnd).coerceIn(0f, 1f)
        val flipT = if (isFlipping) {
            FastOutSlowInEasing.transform(((rawCycle - drainEnd) / (1f - drainEnd)).coerceIn(0f, 1f))
        } else {
            0f
        }
        val rotationDeg = flipT * 180f

        val capH = h * 0.095f
        val capW = w * 0.72f
        val capX = cx - capW * 0.5f
        val topCapY = h * 0.06f
        val bottomCapY = h * 0.94f - capH

        val bulbTop = topCapY + capH * 0.92f
        val bulbBottom = bottomCapY + capH * 0.08f
        val bulbHalfSpan = (bulbBottom - bulbTop) * 0.5f
        val neckHalfW = w * 0.048f
        val bulbMaxHalfW = w * 0.285f

        rotate(degrees = rotationDeg, pivot = Offset(cx, cy)) {
            // Outer glass silhouette path
            val glassPath = Path().apply {
                moveTo(cx - bulbMaxHalfW, bulbTop)
                cubicTo(
                    cx - bulbMaxHalfW, bulbTop + bulbHalfSpan * 0.58f,
                    cx - neckHalfW, cy - bulbHalfSpan * 0.26f,
                    cx - neckHalfW, cy
                )
                cubicTo(
                    cx - neckHalfW, cy + bulbHalfSpan * 0.26f,
                    cx - bulbMaxHalfW, bulbBottom - bulbHalfSpan * 0.58f,
                    cx - bulbMaxHalfW, bulbBottom
                )
                lineTo(cx + bulbMaxHalfW, bulbBottom)
                cubicTo(
                    cx + bulbMaxHalfW, bulbBottom - bulbHalfSpan * 0.58f,
                    cx + neckHalfW, cy + bulbHalfSpan * 0.26f,
                    cx + neckHalfW, cy
                )
                cubicTo(
                    cx + neckHalfW, cy - bulbHalfSpan * 0.26f,
                    cx + bulbMaxHalfW, bulbTop + bulbHalfSpan * 0.58f,
                    cx + bulbMaxHalfW, bulbTop
                )
                close()
            }

            // Soft glass background tint
            drawPath(path = glassPath, color = GlassTint)

            val sandBrush = Brush.verticalGradient(
                colors = listOf(SandLight, SandMid, SandDeep),
                startY = bulbTop,
                endY = bulbBottom
            )

            // Clip sand rendering strictly inside the glass bulbs
            clipPath(path = glassPath) {
                // Upper chamber sand (draining with gentle concave dip in center)
                val upperFraction = (1f - drainProgress).coerceIn(0f, 1f)
                if (upperFraction > 0.015f) {
                    val topSurfaceY = cy - bulbHalfSpan * (0.04f + upperFraction * 0.84f)
                    val dipDepth = bulbHalfSpan * (0.05f + (1f - upperFraction) * 0.08f) *
                        if (isFlipping) 0f else 1f
                    val upperSandPath = Path().apply {
                        moveTo(cx - bulbMaxHalfW * 1.15f, topSurfaceY)
                        quadraticTo(
                            cx, topSurfaceY + dipDepth,
                            cx + bulbMaxHalfW * 1.15f, topSurfaceY
                        )
                        lineTo(cx + bulbMaxHalfW * 1.15f, cy + h * 0.01f)
                        lineTo(cx - bulbMaxHalfW * 1.15f, cy + h * 0.01f)
                        close()
                    }
                    drawPath(path = upperSandPath, brush = sandBrush)
                }

                // Lower chamber sand (growing conical mound)
                val lowerFraction = drainProgress.coerceIn(0f, 1f)
                val moundPeakY = bulbBottom - bulbHalfSpan * (0.08f + lowerFraction * 0.72f)
                val moundEdgeY = bulbBottom - bulbHalfSpan * (lowerFraction * 0.48f)
                if (lowerFraction > 0.015f) {
                    val lowerSandPath = Path().apply {
                        moveTo(cx - bulbMaxHalfW * 1.15f, moundEdgeY)
                        quadraticTo(
                            cx, moundPeakY - bulbHalfSpan * 0.04f,
                            cx + bulbMaxHalfW * 1.15f, moundEdgeY
                        )
                        lineTo(cx + bulbMaxHalfW * 1.15f, bulbBottom + h * 0.02f)
                        lineTo(cx - bulbMaxHalfW * 1.15f, bulbBottom + h * 0.02f)
                        close()
                    }
                    drawPath(path = lowerSandPath, brush = sandBrush)
                }

                // Falling sand stream & shimmering individual grains
                if (!isFlipping && drainProgress < 0.985f) {
                    val streamEndY = moundPeakY.coerceAtLeast(cy + 1f)
                    val streamThickness = (w * 0.024f).coerceAtLeast(1.4f)
                    drawLine(
                        brush = Brush.verticalGradient(
                            colors = listOf(SandLight, SandMid, SandLight),
                            startY = cy - h * 0.02f,
                            endY = streamEndY
                        ),
                        start = Offset(cx, cy - h * 0.015f),
                        end = Offset(cx, streamEndY),
                        strokeWidth = streamThickness,
                        cap = StrokeCap.Round
                    )

                    val streamLen = (streamEndY - cy).coerceAtLeast(1f)
                    val grainCount = 8
                    for (i in 0 until grainCount) {
                        val t = (grainPhase + i.toFloat() / grainCount) % 1f
                        val gy = cy + t * streamLen
                        val sway = sin((t * 2f * PI + i * 1.7).toFloat()) * w * 0.014f
                        val radius = (w * (0.011f + (i % 3) * 0.003f)).coerceAtLeast(0.9f)
                        drawCircle(
                            color = if (i % 2 == 0) SandLight else SandMid,
                            radius = radius,
                            center = Offset(cx + sway, gy)
                        )
                    }

                    // Tiny bouncing splash grains at the cone peak
                    for (s in 0 until 5) {
                        val st = (grainPhase * 1.35f + s * 0.2f) % 1f
                        val dir = if (s % 2 == 0) 1f else -1f
                        val spread = w * (0.02f + st * (0.045f + (s % 3) * 0.015f))
                        val hop = sin(st * PI.toFloat()) * h * 0.028f
                        drawCircle(
                            color = SandLight.copy(alpha = (1f - st).coerceIn(0f, 0.9f)),
                            radius = (w * 0.011f).coerceAtLeast(0.8f),
                            center = Offset(cx + dir * spread, (moundPeakY - hop).coerceAtLeast(cy))
                        )
                    }
                }
            }

            // Glass outer border
            drawPath(
                path = glassPath,
                color = glassStrokeColor,
                style = Stroke(width = (w * 0.032f).coerceAtLeast(1.5f), cap = StrokeCap.Round)
            )

            // Subtle specular glass highlight arcs
            val highlightStroke = Stroke(width = (w * 0.022f).coerceAtLeast(1f), cap = StrokeCap.Round)
            val topHighlight = Path().apply {
                moveTo(cx - bulbMaxHalfW * 0.72f, bulbTop + bulbHalfSpan * 0.20f)
                quadraticTo(
                    cx - bulbMaxHalfW * 0.60f, bulbTop + bulbHalfSpan * 0.56f,
                    cx - neckHalfW * 1.8f, cy - bulbHalfSpan * 0.16f
                )
            }
            val bottomHighlight = Path().apply {
                moveTo(cx - neckHalfW * 1.8f, cy + bulbHalfSpan * 0.22f)
                quadraticTo(
                    cx - bulbMaxHalfW * 0.60f, bulbBottom - bulbHalfSpan * 0.45f,
                    cx - bulbMaxHalfW * 0.72f, bulbBottom - bulbHalfSpan * 0.18f
                )
            }
            drawPath(topHighlight, color = GlassHighlight, style = highlightStroke)
            drawPath(bottomHighlight, color = GlassHighlight.copy(alpha = 0.42f), style = highlightStroke)

            // Top and bottom frame caps with subtle highlight bar
            val corner = CornerRadius(capH * 0.42f, capH * 0.42f)
            drawRoundRect(
                color = frameColor,
                topLeft = Offset(capX, topCapY),
                size = Size(capW, capH),
                cornerRadius = corner
            )
            drawRoundRect(
                color = capHighlight.copy(alpha = 0.5f),
                topLeft = Offset(capX + capW * 0.1f, topCapY + capH * 0.18f),
                size = Size(capW * 0.8f, capH * 0.22f),
                cornerRadius = CornerRadius(capH * 0.15f, capH * 0.15f)
            )
            drawRoundRect(
                color = frameColor,
                topLeft = Offset(capX, bottomCapY),
                size = Size(capW, capH),
                cornerRadius = corner
            )
            drawRoundRect(
                color = capHighlight.copy(alpha = 0.5f),
                topLeft = Offset(capX + capW * 0.1f, bottomCapY + capH * 0.18f),
                size = Size(capW * 0.8f, capH * 0.22f),
                cornerRadius = CornerRadius(capH * 0.15f, capH * 0.15f)
            )
        }
    }
}

/**
 * Live Cloud Build progress banner pairing the Animated Hourglass with a ticking elapsed timer.
 */
@Composable
fun CloudBuildHourglassBanner(
    startedAtMs: Long,
    stageTitle: String,
    stageSubtitle: String,
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    var nowMs by remember(startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(startedAtMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val elapsedText = formatElapsedDuration(nowMs - startedAtMs)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("build_hourglass_banner"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.30f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AnimatedHourglass(
                size = 56.dp,
                reducedMotion = reducedMotion
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stageTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stageSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)),
                modifier = Modifier.testTag("build_elapsed_timer")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Schedule,
                        contentDescription = "Elapsed build time",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = elapsedText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
