package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TextAnimationKind
import com.example.data.model.TransitionKind
import com.example.data.model.evaluateTextAnimation
import com.example.data.model.safeParseColorInt
import com.example.engine.CaptionStyle
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSurfaceAlt
import com.example.ui.theme.DanteText
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared continuous loop progress (0f..1f) for animated effect cards so all
 * visible transition cards stay smoothly synchronized at minimal frame cost.
 */
@Composable
fun rememberEffectLoopProgress(durationMs: Int = 2200, label: String = "effect_loop"): Float {
    val transition = rememberInfiniteTransition(label = label)
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "${label}_phase",
    )
    return progress
}

/**
 * Visual animated transition card demonstrating Clip A -> Clip B motion
 * directly inside the transition picker instead of plain text chips.
 */
@Composable
fun TransitionPreviewCard(
    kind: TransitionKind,
    selected: Boolean,
    loopPhase: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Timing window inside the 2.2s loop:
    // 0.00..0.28 hold A, 0.28..0.68 transition A -> B, 0.68..0.90 hold B, 0.90..1.00 cross back
    val tr = when {
        loopPhase < 0.24f -> 0f
        loopPhase < 0.68f -> ((loopPhase - 0.24f) / 0.44f).coerceIn(0f, 1f)
        loopPhase < 0.92f -> 1f
        else -> 1f - ((loopPhase - 0.92f) / 0.08f).coerceIn(0f, 1f)
    }
    val inv = 1f - tr
    val eased = 1f - inv * inv * inv

    Column(
        modifier = modifier
            .width(96.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) DanteCyan.copy(alpha = 0.14f) else DanteSurfaceAlt)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) DanteCyan else DanteLine,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(6.dp)
            .testTag("transition_card_${kind.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF07090D)),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                clipRect {
                    when (kind) {
                        TransitionKind.NONE -> {
                            if (tr < 0.5f) drawSceneA(w, h, 1f) else drawSceneB(w, h, 1f)
                        }
                        TransitionKind.FADE -> {
                            if (tr < 0.5f) {
                                val a = (1f - tr * 2f).coerceIn(0f, 1f)
                                drawSceneA(w, h, a)
                            } else {
                                val b = ((tr - 0.5f) * 2f).coerceIn(0f, 1f)
                                drawSceneB(w, h, b)
                            }
                        }
                        TransitionKind.DISSOLVE -> {
                            drawSceneA(w, h, (1f - eased).coerceIn(0f, 1f))
                            drawSceneB(w, h, eased.coerceIn(0f, 1f))
                        }
                        TransitionKind.SLIDE_LEFT -> {
                            withTransform({ translate(left = -eased * w) }) {
                                drawSceneA(w, h, 1f)
                            }
                            withTransform({ translate(left = (1f - eased) * w) }) {
                                drawSceneB(w, h, 1f)
                            }
                        }
                        TransitionKind.SLIDE_RIGHT -> {
                            withTransform({ translate(left = eased * w) }) {
                                drawSceneA(w, h, 1f)
                            }
                            withTransform({ translate(left = -(1f - eased) * w) }) {
                                drawSceneB(w, h, 1f)
                            }
                        }
                        TransitionKind.ZOOM_IN -> {
                            val zoomA = 1f + eased * 0.65f
                            val zoomB = 1.48f - eased * 0.48f
                            withTransform({
                                scale(zoomA, zoomA, pivot = Offset(w / 2f, h / 2f))
                            }) {
                                drawSceneA(w, h, (1f - eased).coerceIn(0f, 1f))
                            }
                            withTransform({
                                scale(zoomB, zoomB, pivot = Offset(w / 2f, h / 2f))
                            }) {
                                drawSceneB(w, h, eased.coerceIn(0f, 1f))
                            }
                        }
                        TransitionKind.FLASH -> {
                            if (tr < 0.5f) drawSceneA(w, h, 1f) else drawSceneB(w, h, 1f)
                            val flashAlpha = sin(tr * PI).toFloat().coerceIn(0f, 1f)
                            drawRect(
                                color = Color.White.copy(alpha = flashAlpha * 0.94f),
                                size = size,
                            )
                        }
                    }
                    // Tiny A/B split indicator line for active motion clarity
                    if (kind == TransitionKind.SLIDE_LEFT || kind == TransitionKind.SLIDE_RIGHT) {
                        val seamX = if (kind == TransitionKind.SLIDE_LEFT) (1f - eased) * w else eased * w
                        if (seamX in 2f..(w - 2f)) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.8f),
                                start = Offset(seamX, 0f),
                                end = Offset(seamX, h),
                                strokeWidth = 2f,
                            )
                        }
                    }
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(DanteCyan),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = DanteOnCyan,
                        modifier = Modifier.size(11.dp),
                    )
                }
            }
        }
        Text(
            text = kind.labelId,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) DanteCyan else DanteText,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            fontSize = 11.sp,
        )
    }
}

private fun DrawScope.drawSceneA(w: Float, h: Float, alpha: Float) {
    if (alpha <= 0.01f) return
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF431407).copy(alpha = alpha),
                Color(0xFFEA580C).copy(alpha = alpha),
                Color(0xFFFBBF24).copy(alpha = alpha),
            ),
            start = Offset.Zero,
            end = Offset(w, h),
        ),
        size = Size(w, h),
    )
    // Glowing sun disc
    drawCircle(
        color = Color(0xFFFFF7ED).copy(alpha = alpha * 0.9f),
        radius = h * 0.22f,
        center = Offset(w * 0.68f, h * 0.34f),
    )
    // Layered mountain silhouette
    val hill = Path().apply {
        moveTo(0f, h)
        lineTo(0f, h * 0.68f)
        lineTo(w * 0.28f, h * 0.42f)
        lineTo(w * 0.56f, h * 0.72f)
        lineTo(w * 0.80f, h * 0.52f)
        lineTo(w, h * 0.66f)
        lineTo(w, h)
        close()
    }
    drawPath(hill, color = Color(0xFF1C0F0A).copy(alpha = alpha * 0.78f))
}

private fun DrawScope.drawSceneB(w: Float, h: Float, alpha: Float) {
    if (alpha <= 0.01f) return
    drawRect(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xFF042F2E).copy(alpha = alpha),
                Color(0xFF0E7490).copy(alpha = alpha),
                Color(0xFF38BDF8).copy(alpha = alpha),
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h),
        ),
        size = Size(w, h),
    )
    // Crisp horizon glow & stylized city skyline bars
    drawCircle(
        color = Color(0xFFE0F2FE).copy(alpha = alpha * 0.82f),
        radius = h * 0.14f,
        center = Offset(w * 0.28f, h * 0.28f),
    )
    val bars = floatArrayOf(0.10f, 0.38f, 0.24f, 0.52f, 0.42f, 0.30f, 0.62f, 0.44f, 0.80f, 0.50f)
    for (i in bars.indices step 2) {
        val bx = w * bars[i]
        val top = h * bars[i + 1]
        drawRect(
            color = Color(0xFF05131F).copy(alpha = alpha * 0.82f),
            topLeft = Offset(bx, top),
            size = Size(w * 0.11f, h - top),
        )
    }
}

/**
 * Animated text effect card showing real looping motion (bounce, slide,
 * typewriter, pulse, wave, neon glow, shake) rather than static labels.
 */
@Composable
fun TextAnimationPreviewCard(
    kind: TextAnimationKind,
    accentColorHex: String,
    selected: Boolean,
    loopPhase: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fakeDurationUs = 2_400_000L
    val localUs = (loopPhase * fakeDurationUs).toLong()
    val anim = evaluateTextAnimation(
        kind = kind,
        localUs = localUs,
        clipDurationUs = fakeDurationUs,
        animDurationUs = 520_000L,
    )
    val textColor = remember(accentColorHex) {
        val c = Color(safeParseColorInt(accentColorHex, 0xFFFFFFFF.toInt()))
        // Keep dark text readable on dark mini preview stage
        if ((c.red * 0.299f + c.green * 0.587f + c.blue * 0.114f) < 0.18f) Color.White else c
    }
    val sampleFull = if (kind == TextAnimationKind.TYPEWRITER) "Halo!" else "Aa"
    val displayedSample = remember(kind, sampleFull, anim.visibleCharFraction) {
        if (kind == TextAnimationKind.TYPEWRITER) {
            val count = (sampleFull.length * anim.visibleCharFraction).roundToInt().coerceIn(1, sampleFull.length)
            sampleFull.take(count) + if (count < sampleFull.length) "|" else ""
        } else {
            sampleFull
        }
    }

    Column(
        modifier = modifier
            .width(92.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) DanteCyan.copy(alpha = 0.14f) else DanteSurfaceAlt)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) DanteCyan else DanteLine,
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(6.dp)
            .testTag("text_anim_card_${kind.name.lowercase()}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF0A0F18), Color(0xFF141C29)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = displayedSample,
                color = textColor,
                fontSize = if (kind == TextAnimationKind.TYPEWRITER) 15.sp else 20.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                style = if (anim.glowStrength > 0.05f) {
                    TextStyle(
                        shadow = Shadow(
                            color = DanteCyan.copy(alpha = anim.glowStrength.coerceIn(0f, 1f)),
                            offset = Offset.Zero,
                            blurRadius = 18f * anim.glowStrength,
                        ),
                    )
                } else {
                    TextStyle.Default
                },
                modifier = Modifier.graphicsLayer {
                    alpha = anim.alpha.coerceIn(0f, 1f)
                    scaleX = anim.scale
                    scaleY = anim.scale
                    translationX = anim.offsetXFraction * 96f
                    translationY = anim.offsetYFraction * 72f
                    rotationZ = anim.rotationDeg
                },
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(15.dp)
                        .clip(CircleShape)
                        .background(DanteCyan),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = DanteOnCyan,
                        modifier = Modifier.size(10.dp),
                    )
                }
            }
        }
        Text(
            text = kind.labelId,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) DanteCyan else DanteText,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            fontSize = 11.sp,
        )
    }
}

/**
 * Full-width live preview stage inside the Text tool sheet so the user watches
 * their actual typed text animate continuously before adding or updating it.
 */
@Composable
fun TextLivePreviewStage(
    text: String,
    colorHex: String,
    animationKind: TextAnimationKind,
    loopPhase: Float,
    modifier: Modifier = Modifier,
) {
    val fakeDurationUs = 2_400_000L
    val localUs = (loopPhase * fakeDurationUs).toLong()
    val anim = evaluateTextAnimation(
        kind = animationKind,
        localUs = localUs,
        clipDurationUs = fakeDurationUs,
        animDurationUs = 550_000L,
    )
    val content = text.ifBlank { "Contoh Teks Animasi" }
    val shown = remember(content, animationKind, anim.visibleCharFraction) {
        if (animationKind == TextAnimationKind.TYPEWRITER) {
            val count = (content.length * anim.visibleCharFraction).roundToInt().coerceIn(1, content.length)
            content.take(count) + if (count < content.length) "|" else ""
        } else {
            content
        }
    }
    val fgColor = remember(colorHex) { Color(safeParseColorInt(colorHex, 0xFFFFFFFF.toInt())) }
    val isDarkFg = (fgColor.red * 0.299f + fgColor.green * 0.587f + fgColor.blue * 0.114f) < 0.18f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                Brush.linearGradient(
                    colors = if (isDarkFg) {
                        listOf(Color(0xFFE2E8F0), Color(0xFFCBD5E1))
                    } else {
                        listOf(Color(0xFF0A0D14), Color(0xFF151E2E))
                    },
                ),
            )
            .border(1.dp, DanteLine, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = shown,
            color = fgColor,
            fontSize = 19.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = if (anim.glowStrength > 0.05f) {
                TextStyle(
                    shadow = Shadow(
                        color = DanteCyan.copy(alpha = anim.glowStrength.coerceIn(0f, 1f)),
                        offset = Offset.Zero,
                        blurRadius = 24f * anim.glowStrength,
                    ),
                )
            } else {
                TextStyle.Default
            },
            modifier = Modifier.graphicsLayer {
                alpha = anim.alpha.coerceIn(0f, 1f)
                scaleX = anim.scale
                scaleY = anim.scale
                translationX = anim.offsetXFraction * 180f
                translationY = anim.offsetYFraction * 90f
                rotationZ = anim.rotationDeg
            },
        )
    }
}

/**
 * Visual swatch card for CaptionStyle showing actual color, outline, and box style.
 */
@Composable
fun CaptionStylePreviewCard(
    style: CaptionStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fg = remember(style.textColorHex) { Color(safeParseColorInt(style.textColorHex)) }
    val bg = remember(style.bgHex) {
        style.bgHex?.let { Color(safeParseColorInt(it, 0x00000000)) } ?: Color.Transparent
    }
    val outline = remember(style.outlineHex) {
        style.outlineHex?.let { Color(safeParseColorInt(it, 0xFF000000.toInt())) }
    }

    Column(
        modifier = modifier
            .width(96.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) DanteCyan.copy(alpha = 0.14f) else DanteSurfaceAlt)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) DanteCyan else DanteLine,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF0B0E14)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(bg)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                if (outline != null) {
                    Text(
                        text = "Abc",
                        color = outline,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        style = TextStyle(drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f, join = StrokeJoin.Round)),
                    )
                }
                Text(
                    text = "Abc",
                    color = fg,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = style.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) DanteCyan else DanteText,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 10.sp,
            )
        }
    }
}
