package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.media.MediaPlayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.AudioFxPreset
import com.example.data.model.FilterPreset
import com.example.data.model.TemplateMotionStyle
import com.example.data.model.TemplateMusicStyle
import com.example.data.model.TemplatePreset
import com.example.data.model.TemplateSfxKind
import com.example.data.model.TransitionKind
import com.example.data.model.safeParseColorInt
import com.example.domain.TemplateCatalog
import com.example.engine.DanteTemplateAudioEngine
import com.example.ui.components.DanteBadge
import com.example.ui.components.DanteEmptyHint
import com.example.ui.theme.DanteBg
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSurface
import com.example.ui.theme.DanteSurfaceAlt
import com.example.ui.theme.DanteSurfaceElevated
import com.example.ui.theme.DanteText
import com.example.ui.theme.DanteWarning
import com.example.ui.theme.TrackAudio
import com.example.ui.theme.TrackText
import com.example.ui.theme.TrackVideo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
internal fun TemplateTab(
    onUseTemplate: (TemplatePreset) -> Unit,
    onTrySample: (TemplatePreset) -> Unit,
) {
    var activeSection by remember { mutableIntStateOf(0) } // 0 = Template, 1 = Panduan & Intro 4K
    var selectedCategory by remember { mutableStateOf("Semua") }
    var searchQuery by remember { mutableStateOf("") }
    var previewTarget by remember { mutableStateOf<TemplatePreset?>(null) }

    val filtered = remember(selectedCategory, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        TemplateCatalog.templates.filter { tpl ->
            val catOk = selectedCategory == "Semua" || tpl.category == selectedCategory
            val qOk = q.isEmpty() ||
                tpl.name.lowercase(Locale.ROOT).contains(q) ||
                tpl.description.lowercase(Locale.ROOT).contains(q) ||
                tpl.filter.labelId.lowercase(Locale.ROOT).contains(q) ||
                tpl.transition.labelId.lowercase(Locale.ROOT).contains(q) ||
                tpl.musicStyle.labelId.lowercase(Locale.ROOT).contains(q) ||
                tpl.transitionSfx.labelId.lowercase(Locale.ROOT).contains(q) ||
                tpl.motionStyle.labelId.lowercase(Locale.ROOT).contains(q) ||
                tpl.tags.any { it.lowercase(Locale.ROOT).contains(q) } ||
                tpl.proHighlights.any { it.lowercase(Locale.ROOT).contains(q) }
            catOk && qOk
        }
    }

    val showFeatured = selectedCategory == "Semua" && searchQuery.isBlank()

    Column(modifier = Modifier.fillMaxSize().background(DanteBg)) {
        // Separated segmented switch between Creative Templates and 4K Introduction & Guide Video
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(DanteSurface)
                .border(1.dp, DanteLine, RoundedCornerShape(10.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TemplateSectionPill(
                label = "Template (${TemplateCatalog.templates.size})",
                selected = activeSection == 0,
                onClick = { activeSection = 0 },
                modifier = Modifier.weight(1f).testTag("template_tab_presets"),
            )
            TemplateSectionPill(
                label = "Panduan & Intro 4K",
                selected = activeSection == 1,
                onClick = { activeSection = 1 },
                modifier = Modifier.weight(1f).testTag("template_tab_guide"),
            )
        }

        if (activeSection == 1) {
            TutorialGuideSection(modifier = Modifier.fillMaxSize())
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize().background(DanteBg)) {
                val cols = when {
                    maxWidth >= 1000.dp -> 4
                    maxWidth >= 700.dp -> 3
                    else -> 2
                }
                val rows = remember(filtered, cols) { filtered.chunked(cols) }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Template Studio",
                            style = MaterialTheme.typography.headlineMedium,
                            color = DanteText,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${TemplateCatalog.templates.size} contoh siap pakai dengan marker & overlay otomatis",
                            style = MaterialTheme.typography.bodySmall,
                            color = DanteMuted,
                        )
                    }
                    DanteBadge("${filtered.size} preset")
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    singleLine = true,
                    placeholder = { Text("Cari reels, vlog, promo, neon…", color = DanteMuted) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = DanteMuted) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Hapus pencarian", tint = DanteMuted)
                            }
                        }
                    },
                    shape = RoundedCornerShape(8.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DanteCyan,
                        unfocusedBorderColor = DanteLine,
                        focusedContainerColor = DanteSurface,
                        unfocusedContainerColor = DanteSurface,
                        focusedTextColor = DanteText,
                        unfocusedTextColor = DanteText,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_search_input"),
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(TemplateCatalog.categories) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat, fontWeight = if (selectedCategory == cat) FontWeight.Bold else FontWeight.Medium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = DanteCyan,
                                selectedLabelColor = DanteOnCyan,
                                containerColor = DanteSurface,
                                labelColor = DanteText,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selectedCategory == cat,
                                borderColor = DanteLine,
                                selectedBorderColor = DanteCyan,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
            }

            if (showFeatured) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Star, contentDescription = null, tint = DanteWarning, modifier = Modifier.size(16.dp))
                            Text(
                                text = "PILIHAN EDITOR",
                                style = MaterialTheme.typography.labelMedium,
                                color = DanteText,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(TemplateCatalog.featuredTemplates, key = { "feat_${it.id}" }) { tpl ->
                                FeaturedTemplateCard(
                                    tpl = tpl,
                                    onClick = { previewTarget = tpl },
                                )
                            }
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    DanteEmptyHint(
                        title = "Template tidak ditemukan",
                        subtitle = "Coba kata kunci lain atau pilih kategori Semua.",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.MovieFilter,
                                contentDescription = null,
                                tint = DanteCyan,
                                modifier = Modifier.size(28.dp),
                            )
                        },
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (selectedCategory == "Semua") "SEMUA CONTOH" else selectedCategory.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelMedium,
                            color = DanteMuted,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                        )
                        Text(
                            text = "Ketuk untuk pratinjau",
                            style = MaterialTheme.typography.labelSmall,
                            color = DanteMuted,
                        )
                    }
                }
                items(rows, key = { row -> row.joinToString("_") { it.id } }) { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowItems.forEach { tpl ->
                            TemplateGridCard(
                                tpl = tpl,
                                modifier = Modifier.weight(1f),
                                onClick = { previewTarget = tpl },
                                onTrySample = { onTrySample(tpl) },
                            )
                        }
                        repeat((cols - rowItems.size).coerceAtLeast(0)) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
                }
            }
        }
    }

    previewTarget?.let { tpl ->
        TemplatePreviewDialog(
            tpl = tpl,
            onDismiss = { previewTarget = null },
            onUseTemplate = {
                previewTarget = null
                onUseTemplate(tpl)
            },
            onTrySample = {
                previewTarget = null
                onTrySample(tpl)
            },
        )
    }
}

@Composable
private fun TemplateSectionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) DanteCyan else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) DanteOnCyan else DanteMuted,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FeaturedTemplateCard(
    tpl: TemplatePreset,
    onClick: () -> Unit,
) {
    val accent = Color(safeParseColorInt(tpl.accentHex, 0xFF22D3EE.toInt()))
    val durationSec = String.format(Locale.US, "%.1f dtk", tpl.totalDurationUs / 1_000_000f)

    Box(
        modifier = Modifier
            .width(268.dp)
            .aspectRatio(16f / 10f)
            .clip(RoundedCornerShape(10.dp))
            .background(DanteSurface)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("featured_template_${tpl.id}"),
    ) {
        TemplateArtwork(
            previewKey = tpl.previewImageKey,
            filter = tpl.filter,
            contentDescription = tpl.name,
            modifier = Modifier.fillMaxSize(),
        )
        // Subtle editorial vignette scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0x880D0E11),
                        0.45f to Color(0x280D0E11),
                        1f to Color(0xEE0D0E11),
                    )
                )
        )
        // Top studio strip
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(accent)
                .align(Alignment.TopCenter)
        )
        // Top badges
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                color = Color(0xCC0D0E11),
                shape = RoundedCornerShape(4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
                    Text(
                        text = tpl.aspect.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = DanteText,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Surface(
                color = Color(0xCC0D0E11),
                shape = RoundedCornerShape(4.dp),
            ) {
                Text(
                    text = "$durationSec • ${tpl.recommendedClips} klip",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
        // Bottom info + mini timeline rhythm bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = tpl.titleOverlay,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tpl.name,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MiniTimelineStrip(
                segments = tpl.recommendedClips,
                accentColor = accent,
                modifier = Modifier.fillMaxWidth().height(5.dp),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = accent, modifier = Modifier.size(12.dp))
                Text(
                    text = "${tpl.musicStyle.labelId} ${tpl.musicBpm} BPM  •  ${tpl.transitionSfx.labelId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFD1D5DB),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TemplateGridCard(
    tpl: TemplatePreset,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onTrySample: () -> Unit,
) {
    val accent = Color(safeParseColorInt(tpl.accentHex, 0xFF22D3EE.toInt()))
    val durationSec = String.format(Locale.US, "%.1fd", tpl.totalDurationUs / 1_000_000f)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(DanteSurface)
            .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .testTag("template_card_${tpl.id}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .background(DanteSurfaceAlt),
        ) {
            TemplateArtwork(
                previewKey = tpl.previewImageKey,
                filter = tpl.filter,
                contentDescription = tpl.name,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0x550D0E11),
                            0.55f to Color(0x220D0E11),
                            1f to Color(0xE00D0E11),
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(accent)
                    .align(Alignment.TopCenter)
            )
            // Aspect + duration badges
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(color = Color(0xCC0D0E11), shape = RoundedCornerShape(4.dp)) {
                    Text(
                        text = tpl.aspect.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = DanteText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                Surface(color = Color(0xCC0D0E11), shape = RoundedCornerShape(4.dp)) {
                    Text(
                        text = durationSec,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
            // Centered miniature overlay title preview
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 8.dp)
                    .background(
                        color = tpl.textBgHex?.let { Color(safeParseColorInt(it, 0x990D0E11.toInt())) } ?: Color.Transparent,
                        shape = RoundedCornerShape(4.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = tpl.titleOverlay,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(safeParseColorInt(tpl.textColorHex, 0xFFFFFFFF.toInt())),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 9.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
            // Mini cut-rhythm strip showing asymmetric emotional pacing
            MiniTimelineStrip(
                segments = tpl.recommendedClips,
                accentColor = accent,
                weights = tpl.sceneDurationWeights,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(4.dp),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = tpl.name,
                style = MaterialTheme.typography.titleSmall,
                color = DanteText,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = tpl.description,
                style = MaterialTheme.typography.bodySmall,
                color = DanteMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp,
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = accent, modifier = Modifier.size(12.dp))
                Text(
                    text = if (tpl.musicStyle == TemplateMusicStyle.NONE) {
                        "${tpl.recommendedClips} klip • ${tpl.transition.labelId}"
                    } else {
                        "${tpl.musicBpm} BPM • ${tpl.transitionSfx.labelId}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (tpl.enableSpeedCurve || tpl.motionStyle != TemplateMotionStyle.NONE) {
                Text(
                    text = buildString {
                        append(tpl.motionStyle.labelId)
                        if (tpl.enableSpeedCurve) append(" • Speed Ramp")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteMuted,
                    fontSize = 9.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onTrySample,
                shape = RoundedCornerShape(6.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .height(48.dp)
                    .testTag("try_sample_${tpl.id}"),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Coba Contoh", color = DanteText, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TemplatePreviewDialog(
    tpl: TemplatePreset,
    onDismiss: () -> Unit,
    onUseTemplate: () -> Unit,
    onTrySample: () -> Unit,
) {
    val context = LocalContext.current
    val accent = Color(safeParseColorInt(tpl.accentHex, 0xFF22D3EE.toInt()))
    val scenes = remember(tpl.id) {
        val base = listOf(tpl.previewImageKey) + listOf("reels", "vlog", "product", "memory", "podcast").filter { it != tpl.previewImageKey }
        (0 until tpl.recommendedClips.coerceAtLeast(1)).map { idx ->
            base[idx % base.size] to (tpl.beats.getOrNull(idx) ?: "Adegan ${idx + 1}")
        }
    }
    val sceneDurationsUs = remember(tpl.id) {
        List(scenes.size) { idx -> tpl.durationForSceneUs(idx, scenes.size) }
    }
    val sceneStartsUs = remember(sceneDurationsUs) {
        var acc = 0L
        sceneDurationsUs.map { d ->
            val start = acc
            acc += d
            start
        }
    }
    val climaxIndex = remember(scenes.size) {
        if (scenes.size >= 3) ((scenes.size * 2) / 3).coerceAtMost(scenes.size - 2) else -1
    }

    var isPlaying by remember(tpl.id) { mutableStateOf(true) }
    var soundEnabled by remember(tpl.id) { mutableStateOf(true) }
    var activeSceneIndex by remember(tpl.id) { mutableIntStateOf(0) }
    var flashAlpha by remember(tpl.id) { mutableStateOf(0f) }
    var musicFile by remember(tpl.id) { mutableStateOf<File?>(null) }
    var sfxFile by remember(tpl.id) { mutableStateOf<File?>(null) }
    var introSfxFile by remember(tpl.id) { mutableStateOf<File?>(null) }
    var musicPlayer by remember(tpl.id) { mutableStateOf<MediaPlayer?>(null) }
    var sfxPlayer by remember(tpl.id) { mutableStateOf<MediaPlayer?>(null) }

    val activeTransition = tpl.transitionForCut(activeSceneIndex, scenes.size)

    // Generate warm v2 cached WAV preview assets on IO thread
    LaunchedEffect(tpl.id) {
        val previewDir = File(context.cacheDir, "tpl_preview").apply { mkdirs() }
        withContext(Dispatchers.IO) {
            if (tpl.musicStyle != TemplateMusicStyle.NONE) {
                val mf = File(previewDir, "bgm_v2_${tpl.id}_${tpl.musicBpm}.wav")
                if (!mf.exists() || mf.length() < 1024L) {
                    runCatching {
                        DanteTemplateAudioEngine.renderMusicTrackWav(
                            style = tpl.musicStyle,
                            durationUs = tpl.totalDurationUs.coerceIn(5_000_000L, 18_000_000L),
                            bpm = tpl.musicBpm,
                            outputFile = mf,
                        )
                    }
                }
                if (mf.exists() && mf.length() >= 1024L) musicFile = mf
            }
            if (tpl.transitionSfx != TemplateSfxKind.NONE) {
                val sf = File(previewDir, "sfx_v2_${tpl.transitionSfx.name.lowercase()}.wav")
                if (!sf.exists() || sf.length() < 512L) {
                    runCatching { DanteTemplateAudioEngine.renderSfxWav(tpl.transitionSfx, sf) }
                }
                if (sf.exists() && sf.length() >= 512L) sfxFile = sf
            }
            if (tpl.introSfx != TemplateSfxKind.NONE) {
                val inf = File(previewDir, "sfx_v2_${tpl.introSfx.name.lowercase()}.wav")
                if (!inf.exists() || inf.length() < 512L) {
                    runCatching { DanteTemplateAudioEngine.renderSfxWav(tpl.introSfx, inf) }
                }
                if (inf.exists() && inf.length() >= 512L) introSfxFile = inf
            }
        }
    }

    // Manage looping background music player
    LaunchedEffect(musicFile, isPlaying, soundEnabled) {
        val mf = musicFile ?: return@LaunchedEffect
        if (musicPlayer == null) {
            runCatching {
                val mp = MediaPlayer().apply {
                    setDataSource(mf.absolutePath)
                    isLooping = true
                    val v = tpl.musicVolume.coerceIn(0.2f, 0.9f)
                    setVolume(v, v)
                    prepare()
                }
                musicPlayer = mp
            }
        }
        val mp = musicPlayer ?: return@LaunchedEffect
        runCatching {
            val v = if (soundEnabled) tpl.musicVolume.coerceIn(0.2f, 0.9f) else 0f
            mp.setVolume(v, v)
            if (isPlaying && soundEnabled) {
                if (!mp.isPlaying) mp.start()
            } else {
                if (mp.isPlaying) mp.pause()
            }
        }
    }

    // Play organic intro/transition SFX synced to asymmetric scene cut
    fun playPreviewSfx(file: File?, intensity: Float = 1f) {
        if (!soundEnabled || file == null || !file.exists()) return
        runCatching {
            sfxPlayer?.release()
            sfxPlayer = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                val v = (tpl.sfxVolume * intensity).coerceIn(0.18f, 1f)
                setVolume(v, v)
                setOnCompletionListener { mp -> runCatching { mp.release() } }
                prepare()
                start()
            }
        }
    }

    LaunchedEffect(introSfxFile, soundEnabled) {
        if (introSfxFile != null && isPlaying && soundEnabled && activeSceneIndex == 0) {
            playPreviewSfx(introSfxFile, intensity = 0.88f)
        }
    }

    DisposableEffect(tpl.id) {
        onDispose {
            runCatching {
                musicPlayer?.stop()
                musicPlayer?.release()
            }
            musicPlayer = null
            runCatching {
                sfxPlayer?.stop()
                sfxPlayer?.release()
            }
            sfxPlayer = null
        }
    }

    LaunchedEffect(isPlaying, scenes.size, sceneDurationsUs, soundEnabled, sfxFile, introSfxFile) {
        while (isPlaying && scenes.isNotEmpty()) {
            val currentDurMs = ((sceneDurationsUs.getOrNull(activeSceneIndex) ?: tpl.clipDurationUs) / 1000L)
                .coerceIn(1150L, 4200L)
            delay(currentDurMs)
            val nextIdx = (activeSceneIndex + 1) % scenes.size
            activeSceneIndex = nextIdx
            val nextTransition = tpl.transitionForCut(nextIdx, scenes.size)
            val sfxIntensity = when {
                nextIdx == 0 -> 0.88f
                nextIdx == climaxIndex -> 1.0f
                nextIdx == scenes.lastIndex -> 0.52f
                else -> 0.72f
            }
            playPreviewSfx(if (nextIdx == 0) introSfxFile ?: sfxFile else sfxFile, sfxIntensity)
            if (nextTransition == TransitionKind.FLASH) {
                flashAlpha = 0.62f
                delay(110L)
                flashAlpha = 0f
            }
        }
    }

    val animatedFlash by animateFloatAsState(
        targetValue = flashAlpha,
        animationSpec = tween(durationMillis = 220, easing = LinearEasing),
        label = "tpl_flash",
    )
    val zoomScale by animateFloatAsState(
        targetValue = when {
            activeSceneIndex == climaxIndex -> 1.13f
            activeSceneIndex == scenes.lastIndex -> 1.00f
            tpl.motionStyle == TemplateMotionStyle.PUNCH_ZOOM -> if (activeSceneIndex % 2 == 0) 1.10f else 1.02f
            tpl.motionStyle == TemplateMotionStyle.DROP_PULSE -> if (activeSceneIndex % 2 == 0) 1.14f else 1.02f
            tpl.motionStyle == TemplateMotionStyle.KEN_BURNS -> if (activeSceneIndex % 2 == 0) 1.08f else 1.01f
            tpl.motionStyle == TemplateMotionStyle.SMOOTH_DRIFT -> 1.06f
            else -> 1.0f
        },
        animationSpec = tween(durationMillis = if (activeSceneIndex == climaxIndex) 420 else 950),
        label = "tpl_zoom",
    )
    val driftOffsetX by animateFloatAsState(
        targetValue = if (tpl.motionStyle == TemplateMotionStyle.SMOOTH_DRIFT || tpl.motionStyle == TemplateMotionStyle.KEN_BURNS) {
            if (activeSceneIndex % 2 == 0) 8f else -8f
        } else 0f,
        animationSpec = tween(durationMillis = 1200),
        label = "tpl_drift_x",
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = DanteSurface,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .border(1.dp, DanteLine, RoundedCornerShape(12.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tpl.category.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp,
                        )
                        Text(
                            text = tpl.name,
                            style = MaterialTheme.typography.titleLarge,
                            color = DanteText,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Tutup pratinjau", tint = DanteMuted)
                    }
                }

                // Live animated storyboard preview monitor
                val aspectFloat = (tpl.aspect.width.toFloat() / tpl.aspect.height.toFloat()).coerceIn(0.65f, 1.85f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DanteBg, RoundedCornerShape(8.dp))
                        .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .aspectRatio(aspectFloat)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black),
                    ) {
                        AnimatedContent(
                            targetState = activeSceneIndex,
                            transitionSpec = {
                                when (activeTransition) {
                                    TransitionKind.SLIDE_LEFT -> (slideInHorizontally { it } + fadeIn(tween(340))) togetherWith (slideOutHorizontally { -it } + fadeOut(tween(340)))
                                    TransitionKind.SLIDE_RIGHT -> (slideInHorizontally { -it } + fadeIn(tween(340))) togetherWith (slideOutHorizontally { it } + fadeOut(tween(340)))
                                    TransitionKind.ZOOM_IN -> fadeIn(tween(360)) togetherWith fadeOut(tween(360))
                                    else -> fadeIn(tween(520)) togetherWith fadeOut(tween(520))
                                }
                            },
                            label = "tpl_scene",
                        ) { idx ->
                            val (imgKey, _) = scenes[idx]
                            TemplateArtwork(
                                previewKey = imgKey,
                                filter = tpl.filter,
                                contentDescription = tpl.name,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoomScale
                                        scaleY = zoomScale
                                        translationX = driftOffsetX
                                    },
                            )
                        }
                        // Cinematic vignette gradient for comfortable text readability
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color(0x66000000),
                                        0.48f to Color(0x18000000),
                                        1f to Color(0xCC000000),
                                    )
                                )
                        )
                        // Flash overlay
                        if (animatedFlash > 0.01f) {
                            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = animatedFlash)))
                        }
                        // Opening poetic title on scene 0
                        val activeCaption = tpl.sceneCaptions.getOrNull(activeSceneIndex).orEmpty()
                        val isOutroScene = activeSceneIndex == scenes.lastIndex && scenes.size >= 2
                        if (activeSceneIndex == 0 || scenes.size <= 1) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 20.dp, start = 10.dp, end = 10.dp)
                                    .background(
                                        color = tpl.textBgHex?.let { Color(safeParseColorInt(it, 0x990D0E11.toInt())) } ?: Color.Transparent,
                                        shape = RoundedCornerShape(4.dp),
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = tpl.titleOverlay,
                                    color = Color(safeParseColorInt(tpl.textColorHex, 0xFFFFFFFF.toInt())),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                )
                            }
                        }
                        // Per-scene narrative caption (subtitle on scene 0, story line on middle/final scenes)
                        val bottomLine = when {
                            activeSceneIndex == 0 -> tpl.subtitleOverlay
                            activeCaption.isNotBlank() -> activeCaption
                            else -> ""
                        }
                        if (bottomLine.isNotBlank()) {
                            Column(
                                modifier = Modifier
                                    .align(if (isOutroScene) Alignment.Center else Alignment.BottomCenter)
                                    .padding(
                                        bottom = if (isOutroScene) 0.dp else 24.dp,
                                        start = 10.dp,
                                        end = 10.dp,
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .background(Color(0xA60D0E11), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = bottomLine,
                                        color = if (isOutroScene) Color(safeParseColorInt(tpl.textColorHex, 0xFFFFFFFF.toInt())) else DanteText,
                                        style = if (isOutroScene) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isOutroScene) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isOutroScene && tpl.closingCaption.isNotBlank()) {
                                    Text(
                                        text = tpl.closingCaption,
                                        color = DanteText.copy(alpha = 0.88f),
                                        style = MaterialTheme.typography.labelSmall,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2,
                                    )
                                }
                            }
                        }
                        // Scene counter badge
                        Surface(
                            color = Color(0xCC0D0E11),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(6.dp),
                        ) {
                            val roleLabel = when {
                                activeSceneIndex == 0 -> "Pembuka"
                                activeSceneIndex == climaxIndex -> "Puncak"
                                isOutroScene -> "Penutup"
                                else -> "Cerita"
                            }
                            Text(
                                text = "${activeSceneIndex + 1}/${scenes.size} • $roleLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        // Asymmetric segmented storyboard progress bar
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            scenes.indices.forEach { i ->
                                val w = (sceneDurationsUs.getOrNull(i) ?: 1L).toFloat().coerceAtLeast(1f)
                                Box(
                                    modifier = Modifier
                                        .weight(w)
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(if (i <= activeSceneIndex) accent else Color.White.copy(alpha = 0.3f))
                                )
                            }
                        }
                    }

                    // Sound & Play/Pause controls (48dp touch targets)
                    Row(
                        modifier = Modifier.align(Alignment.BottomEnd),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { soundEnabled = !soundEnabled },
                            modifier = Modifier
                                .background(DanteSurfaceElevated, CircleShape)
                                .testTag("template_preview_mute_button"),
                        ) {
                            Icon(
                                imageVector = if (soundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = if (soundEnabled) "Bisukan musik pratinjau" else "Aktifkan musik pratinjau",
                                tint = if (soundEnabled) DanteCyan else DanteMuted,
                            )
                        }
                        IconButton(
                            onClick = { isPlaying = !isPlaying },
                            modifier = Modifier.background(DanteSurfaceElevated, CircleShape),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Jeda pratinjau" else "Putar pratinjau",
                                tint = accent,
                            )
                        }
                    }
                }

                if (tpl.storyArcSummary.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.10f))
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                        Text(
                            text = tpl.storyArcSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = DanteText,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Text(tpl.description, style = MaterialTheme.typography.bodyMedium, color = DanteMuted)

                // Multi-track pro timeline layer summary with asymmetric clip pacing
                TemplateMultiTrackPreview(
                    tpl = tpl,
                    activeSceneIndex = activeSceneIndex,
                    accent = accent,
                )

                // Full pro spec chips (Music, SFX, Motion, Speed Ramp, EQ, Audio FX)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { SpecChip(Icons.Rounded.MusicNote, tpl.musicLabel, accent) }
                    if (tpl.transitionSfx != TemplateSfxKind.NONE) {
                        item { SpecChip(Icons.Rounded.GraphicEq, "SFX: ${tpl.transitionSfx.labelId}", DanteCyan) }
                    }
                    if (tpl.motionStyle != TemplateMotionStyle.NONE) {
                        item { SpecChip(Icons.Rounded.Animation, "Gerak: ${tpl.motionStyle.labelId}", DanteText) }
                    }
                    if (tpl.enableSpeedCurve) {
                        item { SpecChip(Icons.Rounded.Speed, "Speed Ramp", DanteWarning) }
                    } else if (tpl.speedHint != 1f) {
                        item {
                            SpecChip(
                                Icons.Rounded.Speed,
                                String.format(Locale.US, "Speed %.2fx", tpl.speedHint),
                                DanteWarning,
                            )
                        }
                    }
                    if (tpl.eqBandsDb.any { it != 0f }) {
                        item { SpecChip(Icons.Rounded.Equalizer, "Mastering EQ", DanteCyan) }
                    }
                    item { SpecChip(Icons.Rounded.AutoAwesome, "Filter: ${tpl.filter.labelId}", accent) }
                    item { SpecChip(Icons.Rounded.MovieFilter, "Transisi: ${activeTransition.labelId}", DanteText) }
                    if (tpl.audioFx != AudioFxPreset.NORMAL) {
                        item { SpecChip(Icons.Rounded.GraphicEq, tpl.audioFx.labelId, DanteCyan) }
                    }
                }

                // Storyboard beats timeline guide with exact asymmetric timestamps & captions
                if (tpl.beats.isNotEmpty()) {
                    HorizontalDivider(color = DanteLine)
                    Text(
                        text = "CONTOH ALUR ADEGAN (${tpl.recommendedClips} KLIP • ${String.format(Locale.US, "%.1f dtk", tpl.totalDurationUs / 1_000_000f)})",
                        style = MaterialTheme.typography.labelSmall,
                        color = DanteMuted,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tpl.beats.forEachIndexed { idx, beat ->
                            val isActive = idx == activeSceneIndex
                            val startSec = (sceneStartsUs.getOrNull(idx) ?: 0L) / 1_000_000f
                            val durSec = (sceneDurationsUs.getOrNull(idx) ?: tpl.clipDurationUs) / 1_000_000f
                            val ts = String.format(Locale.US, "%.1fd", startSec)
                            val cap = tpl.sceneCaptions.getOrNull(idx).orEmpty()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isActive) accent.copy(alpha = 0.14f) else DanteBg)
                                    .border(
                                        width = 1.dp,
                                        color = if (isActive) accent.copy(alpha = 0.6f) else DanteLine,
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                    .clickable {
                                        isPlaying = false
                                        activeSceneIndex = idx
                                    }
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = ts,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isActive) accent else DanteMuted,
                                    fontWeight = FontWeight.Bold,
                                )
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(22.dp)
                                        .background(if (isActive) accent else DanteLine)
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = "$beat • ${String.format(Locale.US, "%.1fd", durSec)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DanteText,
                                        fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                    if (cap.isNotBlank()) {
                                        Text(
                                            text = "\"$cap\"",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DanteMuted,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Actions
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onUseTemplate,
                        colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("dialog_use_template_button"),
                    ) {
                        Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Pilih Media & Pakai Template", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onTrySample,
                        shape = RoundedCornerShape(6.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("dialog_try_sample_button"),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Buka Contoh Langsung di Editor", color = DanteText, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(DanteBg)
            .border(1.dp, DanteLine, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = DanteText)
    }
}

@Composable
private fun TemplateMultiTrackPreview(
    tpl: TemplatePreset,
    activeSceneIndex: Int,
    accent: Color,
) {
    val clipCount = tpl.recommendedClips.coerceIn(2, 6)
    val weights = remember(tpl.id, clipCount) {
        List(clipCount) { idx -> tpl.durationForSceneUs(idx, clipCount).toFloat().coerceAtLeast(1f) }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(DanteBg)
            .border(1.dp, DanteLine, RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "LAYER OTOMATIS DI TIMELINE",
            style = MaterialTheme.typography.labelSmall,
            color = DanteMuted,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
            letterSpacing = 0.8.sp,
        )
        // Video track with asymmetric story pacing widths
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TrackTag("V", TrackVideo)
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                weights.forEachIndexed { i, w ->
                    Box(
                        modifier = Modifier
                            .weight(w)
                            .height(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (i == activeSceneIndex) accent else TrackVideo)
                    )
                }
            }
        }
        // Text track spanning scenes with captions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TrackTag("T", TrackText)
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                weights.forEachIndexed { i, w ->
                    val hasText = i == 0 || tpl.sceneCaptions.getOrNull(i).orEmpty().isNotBlank() ||
                        (i == clipCount - 1 && tpl.closingCaption.isNotBlank())
                    Box(
                        modifier = Modifier
                            .weight(w)
                            .height(8.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (hasText) TrackText.copy(alpha = if (i == activeSceneIndex) 1f else 0.7f) else Color.Transparent)
                    )
                }
            }
        }
        // Music track with soft energy arc gradient
        if (tpl.musicStyle != TemplateMusicStyle.NONE) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TrackTag("M", TrackAudio)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    TrackAudio.copy(alpha = 0.42f),
                                    TrackAudio.copy(alpha = 0.85f),
                                    TrackAudio,
                                    TrackAudio.copy(alpha = 0.40f),
                                )
                            )
                        )
                )
            }
        }
        // SFX markers track weighted dynamically
        if (tpl.introSfx != TemplateSfxKind.NONE || tpl.transitionSfx != TemplateSfxKind.NONE) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TrackTag("FX", DanteWarning)
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    repeat(clipCount) { i ->
                        Box(
                            modifier = Modifier
                                .width(12.dp)
                                .height(8.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    if (i == 0 && tpl.introSfx != TemplateSfxKind.NONE) DanteWarning
                                    else if (i == clipCount - 1) DanteWarning.copy(alpha = 0.42f)
                                    else if (i > 0 && tpl.transitionSfx != TemplateSfxKind.NONE) DanteWarning.copy(alpha = 0.78f)
                                    else Color.Transparent
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackTag(label: String, color: Color) {
    Box(
        modifier = Modifier
            .width(22.dp)
            .height(14.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(color.copy(alpha = 0.25f))
            .border(1.dp, color.copy(alpha = 0.7f), RoundedCornerShape(2.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = DanteText,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun MiniTimelineStrip(
    segments: Int,
    accentColor: Color,
    weights: List<Float> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val count = segments.coerceIn(2, 8)
    val safeWeights = List(count) { i -> (weights.getOrNull(i) ?: 1f).coerceIn(0.45f, 2.2f) }
    val totalWeight = safeWeights.sum().coerceAtLeast(1f)
    Canvas(modifier = modifier) {
        val gap = 3.dp.toPx()
        val usableW = (size.width - gap * (count - 1)).coerceAtLeast(12f)
        var x = 0f
        for (i in 0 until count) {
            val segW = (usableW * (safeWeights[i] / totalWeight)).coerceAtLeast(4f)
            val color = when {
                i == 0 -> accentColor
                i == count - 1 -> Color.White.copy(alpha = 0.56f)
                else -> accentColor.copy(alpha = 0.72f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
                cornerRadius = CornerRadius(2f, 2f),
            )
            x += segW + gap
        }
    }
}

@Composable
private fun TemplateArtwork(
    previewKey: String,
    filter: FilterPreset,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val resId = when (previewKey) {
        "vlog" -> R.drawable.img_tpl_vlog
        "product" -> R.drawable.img_tpl_product
        "memory" -> R.drawable.img_tpl_memory
        "podcast" -> R.drawable.img_tpl_podcast
        else -> R.drawable.img_tpl_reels
    }
    val colorFilter = remember(filter) {
        if (filter == FilterPreset.NONE) {
            null
        } else {
            val sat = ColorMatrix().apply { setToSaturation(filter.saturation.coerceIn(0f, 1.8f)) }
            val contrast = filter.contrast.coerceIn(0.7f, 1.6f)
            val translate = (1f - contrast) * 128f + (filter.brightness * 120f)
            val adjust = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            sat.timesAssign(adjust)
            ColorFilter.colorMatrix(sat)
        }
    }
    val previewPainter = if (LocalInspectionMode.current) painterResource(resId) else null
    AsyncImage(
        model = resId,
        contentDescription = contentDescription,
        placeholder = previewPainter,
        error = previewPainter,
        colorFilter = colorFilter,
        contentScale = ContentScale.Crop,
        modifier = modifier,
    )
}
