package com.example.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun GhostPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    backgroundColor: Color = MaterialTheme.colorScheme.surface,
    padding: Dp = 14.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val clickableModifier = if (onClick != null) {
        Modifier.clickable(onClick = onClick)
    } else Modifier

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(clickableModifier),
        color = backgroundColor,
        shape = RoundedCornerShape(2.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun DotMatrixDivider(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.outline,
    dotSpacing: Dp = 6.dp,
    dotRadius: Dp = 1.dp,
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(6.dp)
    ) {
        val spacingPx = dotSpacing.toPx()
        val radiusPx = dotRadius.toPx()
        val y = size.height / 2f
        var x = radiusPx
        while (x < size.width) {
            drawCircle(color = color, radius = radiusPx, center = Offset(x, y))
            x += spacingPx
        }
    }
}

@Composable
fun DotMatrixBackgroundBand(
    modifier: Modifier = Modifier,
    activeColor: Color = GlyphMuted,
    accentColor: Color = SignalRed,
    dotSpacing: Dp = 10.dp,
) {
    val transition = rememberInfiniteTransition(label = "matrix_pulse")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )
    Canvas(modifier = modifier) {
        val step = dotSpacing.toPx()
        val cols = (size.width / step).toInt()
        val rows = (size.height / step).toInt()
        for (r in 0..rows) {
            for (c in 0..cols) {
                val x = c * step + step * 0.5f
                val y = r * step + step * 0.5f
                val wave = ((c.toFloat() / cols.coerceAtLeast(1)) - phase)
                val dist = kotlin.math.abs(wave)
                val isHighlight = dist < 0.08f && ((r + c) % 3 == 0)
                val color = if (isHighlight) accentColor.copy(alpha = 0.7f) else activeColor.copy(alpha = 0.35f)
                val radius = if (isHighlight) 1.8.dp.toPx() else 1.dp.toPx()
                drawCircle(color = color, radius = radius, center = Offset(x, y))
            }
        }
    }
}

@Composable
fun StatusGlyph(
    color: Color,
    pulsing: Boolean = false,
    size: Dp = 8.dp,
    description: String = "Status indicator",
) {
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "status_pulse")
        val value by transition.animateFloat(
            initialValue = 1f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "alpha",
        )
        value
    } else 1f

    Box(
        modifier = Modifier
            .size(size)
            .alpha(alpha)
            .background(color, CircleShape)
            .semantics { contentDescription = description }
    )
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    meta: String? = null,
    accentDotColor: Color? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (accentDotColor != null) {
                StatusGlyph(color = accentDotColor, size = 6.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        if (meta != null) {
            Text(
                text = meta.uppercase(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun MetricReadout(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onBackground,
    subtext: String? = null,
    onClick: (() -> Unit)? = null,
) {
    GhostPanel(
        modifier = modifier,
        padding = 12.dp,
        onClick = onClick,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.displaySmall.copy(fontSize = 24.sp),
            color = valueColor,
            maxLines = 1,
        )
        if (subtext != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtext.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = GlyphDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun SignalBadge(
    text: String,
    color: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(backgroundColor, RoundedCornerShape(2.dp))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(2.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
fun GhostChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
) {
    val border = if (selected) accentColor else MaterialTheme.colorScheme.outline
    val bg = if (selected) accentColor else MaterialTheme.colorScheme.surface
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(34.dp)
            .background(bg, RoundedCornerShape(2.dp))
            .border(1.dp, border, RoundedCornerShape(2.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun GhostActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
) {
    val bg = when {
        !enabled -> SurfacePanel
        destructive -> SignalRedDim
        primary -> GlyphWhite
        else -> SurfacePanel
    }
    val fg = when {
        !enabled -> GlyphDim
        destructive -> SignalRed
        primary -> OledBlack
        else -> GlyphWhite
    }
    val border = when {
        !enabled -> HairlineBorder
        destructive -> SignalRed
        primary -> GlyphWhite
        else -> ActiveBorder
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(48.dp)
            .background(bg, RoundedCornerShape(2.dp))
            .border(1.dp, border, RoundedCornerShape(2.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun PipelineStrip(
    activeStage: Int,
    modifier: Modifier = Modifier,
) {
    val stages = listOf("PERCEIVE", "UNDERSTAND", "PLAN", "VERIFY", "EXECUTE", "REMEMBER")
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        stages.forEachIndexed { idx, stage ->
            val isActive = idx == activeStage
            val isDone = idx < activeStage
            val bg = when {
                isActive -> SignalRed
                isDone -> GlyphWhite
                else -> SurfacePanel
            }
            val fg = when {
                isActive -> GlyphWhite
                isDone -> OledBlack
                else -> GlyphDim
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(bg, RoundedCornerShape(1.dp))
                    .border(
                        width = 0.5.dp,
                        color = if (isActive || isDone) Color.Transparent else HairlineBorder,
                        shape = RoundedCornerShape(1.dp),
                    )
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stage.take(4),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp, letterSpacing = 0.4.sp),
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}
