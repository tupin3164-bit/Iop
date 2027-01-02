package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AiProvider
import com.example.ui.theme.LocalGlassTokens
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusEmerald
import kotlin.math.sin

@Composable
fun AuroraBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalGlassTokens.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(tokens.backdropTop, tokens.backdropBottom, Color(0xFF03050A))
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tokens.glowPrimary.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(size.width * 0.12f, size.height * 0.08f),
                    radius = size.width * 0.85f
                ),
                center = Offset(size.width * 0.12f, size.height * 0.08f),
                radius = size.width * 0.85f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tokens.glowSecondary.copy(alpha = 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.9f, size.height * 0.45f),
                    radius = size.width * 0.78f
                ),
                center = Offset(size.width * 0.9f, size.height * 0.45f),
                radius = size.width * 0.78f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tokens.glowPrimary.copy(alpha = 0.08f), Color.Transparent),
                    center = Offset(size.width * 0.3f, size.height * 0.92f),
                    radius = size.width * 0.72f
                ),
                center = Offset(size.width * 0.3f, size.height * 0.92f),
                radius = size.width * 0.72f
            )
        }
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    borderColor: Color = LocalGlassTokens.current.cardBorder,
    fillColor: Color = LocalGlassTokens.current.cardFill,
    contentPadding: Dp = 16.dp,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = fillColor,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    borderColor,
                    Color.White.copy(alpha = 0.06f),
                    LocalGlassTokens.current.glowSecondary.copy(alpha = 0.18f)
                )
            )
        )
    ) {
        Box(modifier = Modifier.padding(contentPadding)) {
            content()
        }
    }
}

@Composable
fun ModelBadgePill(
    provider: AiProvider,
    modelLabel: String,
    isConnected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, tokens.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isConnected) StatusEmerald else MaterialTheme.colorScheme.primary)
            )
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = tokens.glowPrimary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "${provider.shortName} · $modelLabel",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Switch model",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * Safe native Compose Markdown & fenced code block renderer.
 * Avoids HTML injection, WebView risk, or arbitrary code execution.
 */
@Composable
fun MarkdownMessageBody(
    text: String,
    modifier: Modifier = Modifier
) {
    val segments = remember(text) { parseMarkdownSegments(text) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        segments.forEach { seg ->
            when (seg) {
                is MarkdownSegment.Code -> CodeBlockCard(language = seg.language, code = seg.code)
                is MarkdownSegment.Paragraph -> {
                    val annotated = remember(seg.text) { buildInlineAnnotatedString(seg.text) }
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun CodeBlockCard(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    val tokens = LocalGlassTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tokens.codeBackground)
            .border(1.dp, tokens.cardBorder.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.04f))
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = language.ifBlank { "code" }.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = tokens.glowPrimary
            )
            IconButton(
                onClick = { clipboard.setText(AnnotatedString(code)) }
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy code",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = code.trimEnd(),
                fontFamily = MonoFontFamily,
                fontSize = 12.5.sp,
                lineHeight = 19.sp,
                color = Color(0xFFE2E8F0)
            )
        }
    }
}

private sealed interface MarkdownSegment {
    data class Paragraph(val text: String) : MarkdownSegment
    data class Code(val language: String, val code: String) : MarkdownSegment
}

private fun parseMarkdownSegments(input: String): List<MarkdownSegment> {
    if (!input.contains("```")) return listOf(MarkdownSegment.Paragraph(input))
    val result = mutableListOf<MarkdownSegment>()
    var cursor = 0
    while (cursor < input.length) {
        val openIdx = input.indexOf("```", cursor)
        if (openIdx == -1) {
            val tail = input.substring(cursor).trim('\n')
            if (tail.isNotEmpty()) result.add(MarkdownSegment.Paragraph(tail))
            break
        }
        if (openIdx > cursor) {
            val before = input.substring(cursor, openIdx).trim('\n')
            if (before.isNotEmpty()) result.add(MarkdownSegment.Paragraph(before))
        }
        val langEnd = input.indexOf('\n', openIdx + 3).let { if (it == -1) input.length else it }
        val lang = input.substring(openIdx + 3, langEnd).trim()
        val closeIdx = input.indexOf("```", langEnd)
        if (closeIdx == -1) {
            val code = input.substring((langEnd + 1).coerceAtMost(input.length))
            result.add(MarkdownSegment.Code(lang, code))
            break
        } else {
            val code = input.substring((langEnd + 1).coerceAtMost(closeIdx), closeIdx)
            result.add(MarkdownSegment.Code(lang, code))
            cursor = closeIdx + 3
        }
    }
    return result.ifEmpty { listOf(MarkdownSegment.Paragraph(input)) }
}

private fun buildInlineAnnotatedString(raw: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < raw.length) {
        when {
            raw.startsWith("**", i) -> {
                val end = raw.indexOf("**", i + 2)
                if (end != -1) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(raw.substring(i + 2, end))
                    pop()
                    i = end + 2
                } else {
                    append(raw[i])
                    i++
                }
            }
            raw[i] == '`' -> {
                val end = raw.indexOf('`', i + 1)
                if (end != -1) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = MonoFontFamily,
                            fontSize = 13.sp,
                            background = Color(0xFF1A2540),
                            color = Color(0xFF7DD3FC)
                        )
                    )
                    append(raw.substring(i + 1, end))
                    pop()
                    i = end + 1
                } else {
                    append(raw[i])
                    i++
                }
            }
            else -> {
                append(raw[i])
                i++
            }
        }
    }
}

@Composable
fun WaveformBars(
    active: Boolean,
    level: Float,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Canvas(modifier = modifier.height(42.dp)) {
        val bars = 24
        val gap = size.width / (bars * 2f)
        val barWidth = (size.width - gap * (bars - 1)) / bars
        val midY = size.height / 2f

        for (i in 0 until bars) {
            val wave = ((sin(phase + i * 0.48f) + 1f) * 0.5f)
            val amplitude = if (active) {
                (0.18f + wave * 0.55f + level * 0.45f).coerceIn(0.15f, 1f)
            } else {
                0.12f
            }
            val barH = size.height * amplitude
            val x = i * (barWidth + gap)
            val blend = i.toFloat() / bars.toFloat()
            val color = Brush.verticalGradient(
                colors = listOf(
                    tokens.glowPrimary.copy(alpha = 0.9f - blend * 0.25f),
                    tokens.glowSecondary.copy(alpha = 0.7f + blend * 0.25f)
                )
            )
            drawRoundRect(
                brush = color,
                topLeft = Offset(x, midY - barH / 2f),
                size = Size(barWidth.coerceAtLeast(3f), barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}
