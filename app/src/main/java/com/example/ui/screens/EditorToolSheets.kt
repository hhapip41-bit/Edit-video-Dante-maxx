package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import com.example.data.db.ClipEntity
import com.example.data.model.AspectPreset
import com.example.data.model.AudioFxPreset
import com.example.data.model.ExportQuality
import com.example.data.model.ExportSpeedMode
import com.example.data.model.ExportVideoCodec
import com.example.data.model.FilterPreset
import com.example.data.model.MediaKind
import com.example.data.model.StickerItem
import com.example.data.model.StudioParams
import com.example.data.model.TextAnimationKind
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.data.model.safeParseColorInt
import com.example.domain.TimelineEngine
import com.example.engine.CaptionLanguage
import com.example.engine.CaptionSegment
import com.example.engine.CaptionStyle
import com.example.engine.DanteAutoCaptionEngine
import com.example.engine.DanteExportEngine
import com.example.engine.ExportState
import com.example.engine.TtsLanguage
import com.example.engine.VoiceOverRecorder
import com.example.engine.VoiceProfile
import com.example.ui.EditorTool
import com.example.ui.EditorUiState
import com.example.ui.components.CaptionStylePreviewCard
import com.example.ui.components.DanteLabeledSlider
import com.example.ui.components.TextAnimationPreviewCard
import com.example.ui.components.TextLivePreviewStage
import com.example.ui.components.TransitionPreviewCard
import com.example.ui.components.rememberEffectLoopProgress
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteDanger
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSnapGreen
import com.example.ui.theme.DanteSurface
import com.example.ui.theme.DanteSurfaceAlt
import com.example.ui.theme.DanteWarning
import com.example.ui.theme.DanteText
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@UnstableApi
@Composable
fun EditorToolSheet(
    tool: EditorTool,
    state: EditorUiState,
    exportState: ExportState,
    isBusy: Boolean = false,
    onClose: () -> Unit,
    onUpdateSelected: ((ClipEntity, StudioParams) -> Pair<ClipEntity, StudioParams>) -> Unit,
    onUpdateSelectedLive: ((ClipEntity, StudioParams) -> Pair<ClipEntity, StudioParams>) -> Unit = onUpdateSelected,
    onApplyFilter: (FilterPreset) -> Unit,
    onRemoveBackground: () -> Unit,
    onSetTransition: (clipId: String, TransitionKind, Long) -> Unit,
    onAddText: (String, String, TextAnimationKind) -> Unit,
    onAddSticker: (StickerItem) -> Unit,
    onUpdateAspectFps: (AspectPreset, Int) -> Unit,
    onVoiceOverFinished: (File, Long) -> Unit,
    onTrimStartDelta: (Long) -> Unit,
    onTrimEndDelta: (Long) -> Unit,
    onAddOverlayMedia: () -> Unit,
    onUpdateSpeedCurve: (Boolean, List<Float>) -> Unit,
    onAddKeyframeProp: (String) -> Unit,
    onAddAllKeyframes: () -> Unit,
    onDeleteKeyframe: (String) -> Unit,
    onSeekKeyframe: (Long) -> Unit,
    onTranscribeClipOffline: (CaptionLanguage, CaptionStyle) -> Unit,
    onAddCaptionSegments: (List<CaptionSegment>, CaptionStyle) -> Unit,
    onImportSrt: (Uri, CaptionStyle) -> Unit,
    onExportSrt: () -> String,
    onDetectBeats: () -> Unit = {},
    onAutoAlignToBeats: () -> Unit = {},
    onRemoveSilence: () -> Unit = {},
    onConvertLongToShort: (Int) -> Unit = {},
    onSynthesizeTts: (String, TtsLanguage, Float, Float) -> Unit = { _, _, _, _ -> },
    onAnalyzeVoiceFile: (Uri, String) -> Unit = { _, _ -> },
    onAnalyzeVoiceRecording: (File, Long) -> Unit = { _, _ -> },
    onClearVoiceProfile: () -> Unit = {},
    onUpdateCaptionText: (String, String) -> Unit = { _, _ -> },
    onDeleteCaption: (String) -> Unit = {},
    onStripFillers: () -> Unit = {},
    onSeekToTime: (Long) -> Unit = {},
    onStartExport: (resolution: Int, fps: Int, ExportQuality, ExportSpeedMode, ExportVideoCodec) -> Unit,
    onCancelExport: () -> Unit,
    onResetExport: () -> Unit,
) {
    val selected = state.selectedClip
    val studio = remember(selected?.studioJson) {
        selected?.let { TimelineEngine.parseStudio(it) } ?: StudioParams()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DanteSurface),
    ) {
        // Crisp flat NLE Inspector Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(DanteSurfaceAlt)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Rounded.Close, contentDescription = "Tutup panel alat", tint = DanteText, modifier = Modifier.size(18.dp))
            }
            Text(
                text = tool.label.uppercase(Locale.getDefault()),
                style = MaterialTheme.typography.labelLarge,
                color = DanteText,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClose) {
                Text("Selesai", color = DanteCyan, fontWeight = FontWeight.Bold)
            }
        }
        HorizontalDivider(thickness = 1.dp, color = DanteLine)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tool) {
                EditorTool.TRIM -> {
                    if (selected == null) {
                        Text("Pilih klip di timeline untuk memangkas.", color = DanteMuted)
                    } else {
                        Text(
                            text = "Durasi saat ini: ${TimelineEngine.formatTimecode(selected.durationUs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = DanteCyan,
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onTrimStartDelta(-500_000L) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Text("Awal -0.5d", color = DanteText)
                            }
                            OutlinedButton(onClick = { onTrimStartDelta(500_000L) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Text("Awal +0.5d", color = DanteText)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onTrimEndDelta(-500_000L) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Text("Akhir -0.5d", color = DanteText)
                            }
                            OutlinedButton(onClick = { onTrimEndDelta(500_000L) }, modifier = Modifier.weight(1f).height(48.dp)) {
                                Text("Akhir +0.5d", color = DanteText)
                            }
                        }
                    }
                }

                EditorTool.SPEED -> {
                    if (selected == null) {
                        Text("Pilih klip terlebih dahulu.", color = DanteMuted)
                    } else {
                        DanteLabeledSlider(
                            label = "Kecepatan Putar",
                            valueText = String.format(Locale.US, "%.2fx", selected.speed),
                            value = selected.speed,
                            valueRange = 0.25f..4f,
                            onValueChange = { speed ->
                                onUpdateSelectedLive { clip, s ->
                                    val newDur = ((clip.durationUs * clip.speed) / speed).toLong().coerceAtLeast(250_000L)
                                    clip.copy(speed = speed, durationUs = newDur) to s
                                }
                            },
                        )
                        Text("Preset Kecepatan", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(0.5f, 0.75f, 1f, 1.5f, 2f, 3f)) { preset ->
                                FilterChip(
                                    selected = kotlin.math.abs(selected.speed - preset) < 0.05f,
                                    onClick = {
                                        onUpdateSelected { clip, s ->
                                            val newDur = ((clip.durationUs * clip.speed) / preset).toLong().coerceAtLeast(250_000L)
                                            clip.copy(speed = preset, durationUs = newDur) to s
                                        }
                                    },
                                    label = { Text("${preset}x") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DanteCyan,
                                        selectedLabelColor = DanteOnCyan,
                                        containerColor = DanteSurfaceAlt,
                                        labelColor = DanteText,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Kurva Kecepatan (Speed Ramp)", style = MaterialTheme.typography.titleMedium, color = DanteCyan)
                                Text("Ubah kecepatan secara dinamis di 5 titik klip.", style = MaterialTheme.typography.labelSmall, color = DanteMuted)
                            }
                            Switch(
                                checked = studio.speedCurveEnabled,
                                onCheckedChange = { enabled -> onUpdateSpeedCurve(enabled, studio.speedPoints) },
                                colors = SwitchDefaults.colors(checkedThumbColor = DanteOnCyan, checkedTrackColor = DanteCyan),
                            )
                        }
                        if (studio.speedCurveEnabled) {
                            val rampPresets = listOf(
                                "Normal" to listOf(1f, 1f, 1f, 1f, 1f),
                                "Montage" to listOf(0.5f, 1.5f, 2.8f, 1.2f, 0.5f),
                                "Hero" to listOf(1.6f, 0.5f, 0.35f, 0.7f, 1.8f),
                                "Flash In" to listOf(3.0f, 2.0f, 1.2f, 0.8f, 0.6f),
                                "Flash Out" to listOf(0.6f, 0.8f, 1.3f, 2.2f, 3.2f),
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(rampPresets) { (name, pts) ->
                                    FilterChip(
                                        selected = false,
                                        onClick = { onUpdateSpeedCurve(true, pts) },
                                        label = { Text(name) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = DanteSurfaceAlt,
                                            labelColor = DanteText,
                                        ),
                                    )
                                }
                            }
                            val pointLabels = listOf("Titik 1 (Awal)", "Titik 2 (25%)", "Titik 3 (Tengah)", "Titik 4 (75%)", "Titik 5 (Akhir)")
                            pointLabels.forEachIndexed { idx, lbl ->
                                val valPt = studio.speedPoints.getOrElse(idx) { 1f }
                                DanteLabeledSlider(
                                    label = lbl,
                                    valueText = String.format(Locale.US, "%.2fx", valPt),
                                    value = valPt,
                                    valueRange = 0.25f..4f,
                                    onValueChange = { next ->
                                        val nextList = List(5) { i ->
                                            if (i == idx) next else studio.speedPoints.getOrElse(i) { 1f }
                                        }
                                        onUpdateSpeedCurve(true, nextList)
                                    },
                                )
                            }
                        }
                    }
                }

                EditorTool.AUDIO -> {
                    if (selected == null) {
                        Text("Pilih klip untuk mengatur volume, efek vokal & EQ 5-band.", color = DanteMuted)
                    } else {
                        Text("Efek Suara & Isolasi Vokal (Live DSP)", style = MaterialTheme.typography.titleMedium, color = DanteCyan)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(AudioFxPreset.entries) { fx ->
                                FilterChip(
                                    selected = studio.audioFx == fx,
                                    onClick = { onUpdateSelected { c, s -> c to s.copy(audioFx = fx) } },
                                    label = { Text(fx.labelId) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DanteCyan,
                                        selectedLabelColor = DanteOnCyan,
                                        containerColor = DanteSurfaceAlt,
                                        labelColor = DanteText,
                                    ),
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onDetectBeats,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("detect_beats_button"),
                            ) {
                                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Deteksi Beat", color = DanteText, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onRemoveSilence,
                                enabled = !isBusy,
                                modifier = Modifier.weight(1f).height(48.dp).testTag("remove_silence_button"),
                            ) {
                                Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Potong Jeda", color = DanteText, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = onAutoAlignToBeats,
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("align_beats_button"),
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Susun Klip ke Beat (Beat-Sync)", color = DanteText, maxLines = 1)
                        }
                        DanteLabeledSlider(
                            label = "Volume Klip",
                            valueText = "${(selected.volume * 100).toInt()}%",
                            value = selected.volume,
                            valueRange = 0f..1f,
                            onValueChange = { v -> onUpdateSelectedLive { c, s -> c.copy(volume = v) to s } },
                        )
                        DanteLabeledSlider(
                            label = "Gain (dB)",
                            valueText = String.format(Locale.US, "%+.1f dB", studio.gainDb),
                            value = studio.gainDb,
                            valueRange = -12f..12f,
                            onValueChange = { g -> onUpdateSelectedLive { c, s -> c to s.copy(gainDb = g) } },
                        )
                        DanteLabeledSlider(
                            label = "Nada / Pitch",
                            valueText = String.format(Locale.US, "%+.1f st", studio.pitchSemitones),
                            value = studio.pitchSemitones,
                            valueRange = -6f..6f,
                            onValueChange = { p -> onUpdateSelectedLive { c, s -> c to s.copy(pitchSemitones = p) } },
                        )
                        DanteLabeledSlider(
                            label = "Fade In Audio",
                            valueText = String.format(Locale.US, "%.2f dtk", studio.fadeInUs / 1_000_000f),
                            value = (studio.fadeInUs / 1_000_000f).coerceIn(0f, 2f),
                            valueRange = 0f..2f,
                            onValueChange = { sec ->
                                onUpdateSelectedLive { c, s -> c to s.copy(fadeInUs = (sec * 1_000_000L).toLong().coerceAtLeast(0L)) }
                            },
                        )
                        DanteLabeledSlider(
                            label = "Fade Out Audio",
                            valueText = String.format(Locale.US, "%.2f dtk", studio.fadeOutUs / 1_000_000f),
                            value = (studio.fadeOutUs / 1_000_000f).coerceIn(0f, 2f),
                            valueRange = 0f..2f,
                            onValueChange = { sec ->
                                onUpdateSelectedLive { c, s -> c to s.copy(fadeOutUs = (sec * 1_000_000L).toLong().coerceAtLeast(0L)) }
                            },
                        )
                        Text("Equalizer 5-Band Live", style = MaterialTheme.typography.titleMedium, color = DanteCyan)
                        val eqLabels = listOf("60Hz (Bass)", "250Hz (Hangat)", "1kHz (Vokal)", "4kHz (Jernih)", "12kHz (Udara)")
                        eqLabels.forEachIndexed { idx, label ->
                            val currentDb = studio.eqBandsDb.getOrElse(idx) { 0f }
                            DanteLabeledSlider(
                                label = label,
                                valueText = String.format(Locale.US, "%+.1f dB", currentDb),
                                value = currentDb,
                                valueRange = -12f..12f,
                                onValueChange = { db ->
                                    onUpdateSelectedLive { c, s ->
                                        val nextBands = List(5) { i ->
                                            if (i == idx) db else s.eqBandsDb.getOrElse(i) { 0f }
                                        }
                                        c to s.copy(eqBandsDb = nextBands)
                                    }
                                },
                            )
                        }
                    }
                }

                EditorTool.FILTER -> {
                    if (selected == null) {
                        Text("Pilih klip terlebih dahulu.", color = DanteMuted)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(FilterPreset.entries) { filter ->
                                FilterChip(
                                    selected = studio.filter == filter,
                                    onClick = { onApplyFilter(filter) },
                                    label = { Text(filter.labelId) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DanteCyan,
                                        selectedLabelColor = DanteOnCyan,
                                        containerColor = DanteSurfaceAlt,
                                        labelColor = DanteText,
                                    ),
                                )
                            }
                        }
                        DanteLabeledSlider(
                            label = "Kecerahan",
                            valueText = String.format(Locale.US, "%+.2f", studio.brightness),
                            value = studio.brightness,
                            valueRange = -0.5f..0.5f,
                            onValueChange = { b -> onUpdateSelectedLive { c, s -> c to s.copy(brightness = b) } },
                        )
                        DanteLabeledSlider(
                            label = "Kontras",
                            valueText = String.format(Locale.US, "%.2fx", studio.contrast),
                            value = studio.contrast,
                            valueRange = 0.5f..1.8f,
                            onValueChange = { ct -> onUpdateSelectedLive { c, s -> c to s.copy(contrast = ct) } },
                        )
                        DanteLabeledSlider(
                            label = "Saturasi",
                            valueText = String.format(Locale.US, "%.2fx", studio.saturation),
                            value = studio.saturation,
                            valueRange = 0f..2f,
                            onValueChange = { sat -> onUpdateSelectedLive { c, s -> c to s.copy(saturation = sat) } },
                        )
                    }
                }

                EditorTool.CHROMA -> {
                    if (selected == null) {
                        Text("Pilih klip video atau foto (disarankan di trek Overlay) untuk mengaktifkan Chroma Key.", color = DanteMuted)
                    } else {
                        val chromaColors = listOf(
                            "#00FF00" to "Hijau",
                            "#0000FF" to "Biru",
                            "#00FFFF" to "Cyan",
                            "#FF00FF" to "Magenta",
                            "#000000" to "Hitam",
                            "#FFFFFF" to "Putih",
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Aktifkan Chroma Key", style = MaterialTheme.typography.titleMedium, color = DanteCyan)
                                Text("Hapus latar hijau/biru secara real-time di preview & ekspor.", style = MaterialTheme.typography.labelSmall, color = DanteMuted)
                            }
                            Switch(
                                checked = studio.chromaEnabled,
                                onCheckedChange = { en -> onUpdateSelected { c, s -> c to s.copy(chromaEnabled = en) } },
                                colors = SwitchDefaults.colors(checkedThumbColor = DanteOnCyan, checkedTrackColor = DanteCyan),
                            )
                        }
                        Text("Warna Kunci", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(chromaColors) { (hex, label) ->
                                val swColor = Color(safeParseColorInt(hex))
                                val isSel = studio.chromaColorHex.equals(hex, ignoreCase = true)
                                FilterChip(
                                    selected = isSel,
                                    onClick = { onUpdateSelected { c, s -> c to s.copy(chromaEnabled = true, chromaColorHex = hex) } },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(14.dp)
                                                .clip(CircleShape)
                                                .background(swColor)
                                                .border(1.dp, DanteLine, CircleShape),
                                        )
                                    },
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DanteCyan,
                                        selectedLabelColor = DanteOnCyan,
                                        containerColor = DanteSurfaceAlt,
                                        labelColor = DanteText,
                                    ),
                                )
                            }
                        }
                        DanteLabeledSlider(
                            label = "Kemiripan Warna (Similarity)",
                            valueText = String.format(Locale.US, "%.2f", studio.chromaSimilarity),
                            value = studio.chromaSimilarity,
                            valueRange = 0.05f..0.75f,
                            onValueChange = { v -> onUpdateSelectedLive { c, s -> c to s.copy(chromaSimilarity = v) } },
                        )
                        DanteLabeledSlider(
                            label = "Kehalusan Tepi (Smoothness)",
                            valueText = String.format(Locale.US, "%.2f", studio.chromaSmoothness),
                            value = studio.chromaSmoothness,
                            valueRange = 0.01f..0.45f,
                            onValueChange = { v -> onUpdateSelectedLive { c, s -> c to s.copy(chromaSmoothness = v) } },
                        )
                        DanteLabeledSlider(
                            label = "Hapus Pantulan (Spill)",
                            valueText = "${(studio.chromaSpill * 100).toInt()}%",
                            value = studio.chromaSpill,
                            valueRange = 0f..1f,
                            onValueChange = { v -> onUpdateSelectedLive { c, s -> c to s.copy(chromaSpill = v) } },
                        )
                        OutlinedButton(
                            onClick = onAddOverlayMedia,
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("chroma_add_overlay_button"),
                        ) {
                            Icon(Icons.Rounded.Layers, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Tambah Video/Foto Overlay (PiP)", color = DanteText)
                        }
                    }
                }

                EditorTool.KEYFRAME -> {
                    if (selected == null) {
                        Text("Pilih klip (video, foto, overlay, teks, atau stiker) untuk mengatur keyframe.", color = DanteMuted)
                    } else {
                        val clipKfs = remember(state.keyframes, selected.id) {
                            state.keyframes.filter { it.clipId == selected.id }.sortedBy { it.localUs }
                        }
                        Text(
                            text = "Playhead: ${TimelineEngine.formatTimecode(state.playheadUs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = DanteCyan,
                        )
                        Button(
                            onClick = onAddAllKeyframes,
                            colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("keyframe_record_all_button"),
                        ) {
                            Icon(Icons.Rounded.Diamond, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Rekam Semua Properti (5)", fontWeight = FontWeight.Bold)
                        }
                        val propItems = listOf(
                            "scale" to "Skala",
                            "posX" to "Posisi X",
                            "posY" to "Posisi Y",
                            "rotation" to "Rotasi",
                            "opacity" to "Opasitas",
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(propItems) { (key, label) ->
                                OutlinedButton(
                                    onClick = { onAddKeyframeProp(key) },
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("+ $label", color = DanteText)
                                }
                            }
                        }
                        if (clipKfs.isEmpty()) {
                            Text("Belum ada keyframe pada klip ini. Atur posisi/skala/rotasi/opasitas lalu tekan Rekam.", style = MaterialTheme.typography.bodyMedium, color = DanteMuted)
                        } else {
                            clipKfs.forEach { kf ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(DanteSurfaceAlt)
                                        .clickable { onSeekKeyframe(selected.startUs + kf.localUs) }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.Diamond, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${kf.property} • ${String.format(Locale.US, "%.2f", kf.value)}",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = DanteText,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = TimelineEngine.formatTimecode(selected.startUs + kf.localUs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DanteMuted,
                                    )
                                    IconButton(onClick = { onDeleteKeyframe(kf.id) }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Hapus keyframe", tint = DanteDanger, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                EditorTool.OPACITY -> {
                    if (selected == null) {
                        Text("Pilih klip terlebih dahulu.", color = DanteMuted)
                    } else {
                        DanteLabeledSlider(
                            label = "Opasitas",
                            valueText = "${(selected.opacity * 100).toInt()}%",
                            value = selected.opacity,
                            valueRange = 0.1f..1f,
                            onValueChange = { op -> onUpdateSelectedLive { c, s -> c.copy(opacity = op) to s } },
                        )
                        DanteLabeledSlider(
                            label = "Skala",
                            valueText = String.format(Locale.US, "%.2fx", studio.scaleX),
                            value = studio.scaleX,
                            valueRange = 0.5f..2.2f,
                            onValueChange = { sc -> onUpdateSelectedLive { c, s -> c to s.copy(scaleX = sc, scaleY = sc) } },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onUpdateSelected { c, s -> c to s.copy(rotation = (s.rotation + 90f) % 360f) } },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Icon(Icons.Rounded.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Putar 90°", color = DanteText)
                            }
                            OutlinedButton(
                                onClick = { onUpdateSelected { c, s -> c to s.copy(flipH = !s.flipH) } },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Icon(Icons.Rounded.Flip, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Balik H", color = DanteText)
                            }
                        }
                        val selectedMedia = selected.mediaAssetId?.let { state.mediaById[it] }
                        val isImage = selectedMedia != null && MediaKind.fromName(selectedMedia.kind) == MediaKind.IMAGE
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onRemoveBackground,
                            enabled = isImage && !isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DanteSurfaceAlt,
                                contentColor = DanteCyan,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .border(1.dp, if (isImage) DanteCyan.copy(alpha = 0.6f) else DanteLine, RoundedCornerShape(999.dp))
                                .testTag("remove_bg_button"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(color = DanteCyan, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Memproses latar foto…", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Hapus Latar Foto (ML Kit)", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (!isImage) {
                            Text(
                                text = "Pilih klip foto untuk menggunakan hapus latar lokal ML Kit.",
                                style = MaterialTheme.typography.labelSmall,
                                color = DanteMuted,
                            )
                        }
                    }
                }

                EditorTool.TEXT -> {
                    val keyboard = LocalSoftwareKeyboardController.current
                    val focusManager = LocalFocusManager.current
                    val selectedTextClip = selected?.takeIf { studio.textContent != null }
                    var textInput by remember(selectedTextClip?.id) { mutableStateOf(selectedTextClip?.let { studio.textContent } ?: "") }
                    val palette = listOf("#FFFFFF", "#06B6D4", "#F59E0B", "#FF6B6B", "#4ADE80", "#0A0A0D")
                    var selectedColor by remember(selectedTextClip?.id) { mutableStateOf(selectedTextClip?.let { studio.textColorHex } ?: "#FFFFFF") }
                    var selectedAnim by remember(selectedTextClip?.id) { mutableStateOf(selectedTextClip?.let { studio.textAnimation } ?: TextAnimationKind.POP_IN) }
                    val loopPhase = rememberEffectLoopProgress(durationMs = 2400, label = "text_effect_loop")

                    TextLivePreviewStage(
                        text = textInput,
                        colorHex = selectedColor,
                        animationKind = selectedAnim,
                        loopPhase = loopPhase,
                    )
                    OutlinedTextField(
                        value = textInput,
                        onValueChange = { if (it.length <= 200) textInput = it },
                        label = { Text(if (selectedTextClip != null) "Ubah teks terpilih" else "Tulis teks overlay") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("text_overlay_input"),
                    )
                    Text("Warna Teks", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        palette.forEach { hex ->
                            val swatchColor = Color(safeParseColorInt(hex))
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                                    .border(
                                        width = if (selectedColor == hex) 3.dp else 1.dp,
                                        color = if (selectedColor == hex) DanteCyan else DanteLine,
                                        shape = CircleShape,
                                    )
                                    .clickable {
                                        selectedColor = hex
                                        if (selectedTextClip != null) {
                                            onUpdateSelected { c, s -> c to s.copy(textColorHex = hex) }
                                        }
                                    },
                            )
                        }
                    }
                    Text("Efek Animasi Teks", style = MaterialTheme.typography.labelMedium, color = DanteCyan)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(TextAnimationKind.entries) { animKind ->
                            TextAnimationPreviewCard(
                                kind = animKind,
                                accentColorHex = selectedColor,
                                selected = selectedAnim == animKind,
                                loopPhase = loopPhase,
                                onClick = {
                                    selectedAnim = animKind
                                    if (selectedTextClip != null) {
                                        onUpdateSelected { c, s -> c to s.copy(textAnimation = animKind) }
                                    }
                                },
                            )
                        }
                    }
                    if (selectedTextClip != null && selectedAnim != TextAnimationKind.NONE) {
                        DanteLabeledSlider(
                            label = "Durasi Animasi",
                            valueText = String.format(Locale.US, "%.2fd", studio.textAnimDurationUs / 1_000_000f),
                            value = (studio.textAnimDurationUs / 1_000_000f).coerceIn(0.2f, 1.5f),
                            valueRange = 0.2f..1.5f,
                            onValueChange = { secs ->
                                onUpdateSelectedLive { c, s -> c to s.copy(textAnimDurationUs = (secs * 1_000_000L).toLong()) }
                            },
                        )
                    }
                    if (selectedTextClip != null) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    keyboard?.hide()
                                    focusManager.clearFocus()
                                    val updatedText = textInput.trim().ifBlank { selectedTextClip.name }
                                    onUpdateSelected { c, s ->
                                        c.copy(name = updatedText.take(20)) to s.copy(
                                            textContent = updatedText,
                                            textColorHex = selectedColor,
                                            textAnimation = selectedAnim,
                                        )
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("apply_text_button"),
                            ) { Text("Terapkan", fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = {
                                    keyboard?.hide()
                                    focusManager.clearFocus()
                                    onAddText(textInput, selectedColor, selectedAnim)
                                    textInput = ""
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("add_text_button"),
                            ) { Text("+ Teks Baru", color = DanteCyan, fontWeight = FontWeight.Bold) }
                        }
                    } else {
                        Button(
                            onClick = {
                                keyboard?.hide()
                                focusManager.clearFocus()
                                onAddText(textInput, selectedColor, selectedAnim)
                                textInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_text_button"),
                        ) { Text("Tambah Teks di Playhead", fontWeight = FontWeight.Bold) }
                    }
                }

                EditorTool.STICKER -> {
                    Text("Ketuk stiker untuk menambahkan di playhead.", style = MaterialTheme.typography.bodyMedium, color = DanteMuted)
                    StickerItem.entries.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { st ->
                                val chipCol = Color(safeParseColorInt(st.colorHex))
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(DanteSurfaceAlt)
                                        .border(1.dp, chipCol.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                                        .clickable { onAddSticker(st) }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                ) {
                                    Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(chipCol))
                                    Spacer(Modifier.width(8.dp))
                                    Text(st.label, color = DanteText, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                EditorTool.TRANSITION -> {
                    val targetClipId = state.pendingTransitionClipId ?: selected?.id
                    val targetClip = state.clips.firstOrNull { it.id == targetClipId }
                    if (targetClip == null) {
                        Text("Pilih klip atau ketuk ikon transisi di antara 2 klip.", color = DanteMuted)
                    } else {
                        val trStudio = TimelineEngine.parseStudio(targetClip)
                        val trLoopPhase = rememberEffectLoopProgress(durationMs = 2200, label = "transition_loop")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Klip: ${targetClip.name}", style = MaterialTheme.typography.labelMedium, color = DanteCyan)
                            Text("Pratinjau animasi langsung", style = MaterialTheme.typography.labelSmall, color = DanteMuted)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(TransitionKind.entries) { kind ->
                                TransitionPreviewCard(
                                    kind = kind,
                                    selected = trStudio.transitionKind == kind,
                                    loopPhase = trLoopPhase,
                                    onClick = { onSetTransition(targetClip.id, kind, trStudio.transitionDurationUs) },
                                )
                            }
                        }
                        DanteLabeledSlider(
                            label = "Durasi Transisi",
                            valueText = String.format(Locale.US, "%.2fd", trStudio.transitionDurationUs / 1_000_000f),
                            value = trStudio.transitionDurationUs / 1_000_000f,
                            valueRange = 0.2f..1.5f,
                            onValueChange = { secs ->
                                onSetTransition(targetClip.id, trStudio.transitionKind, (secs * 1_000_000L).toLong())
                            },
                        )
                    }
                }

                EditorTool.RATIO -> {
                    val project = state.project
                    val currentFps = project?.fpsNum ?: 30
                    Text("Rasio Kanvas", style = MaterialTheme.typography.titleMedium, color = DanteText)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AspectPreset.entries.forEach { preset ->
                            val isSelected = project != null && project.width == preset.width && project.height == preset.height
                            FilterChip(
                                selected = isSelected,
                                onClick = { onUpdateAspectFps(preset, currentFps) },
                                label = { Text(preset.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = DanteCyan,
                                    selectedLabelColor = DanteOnCyan,
                                    containerColor = DanteSurfaceAlt,
                                    labelColor = DanteText,
                                ),
                            )
                        }
                    }
                    Text("Frame Rate Proyek", style = MaterialTheme.typography.titleMedium, color = DanteText)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(24, 30, 60).forEach { fps ->
                            FilterChip(
                                selected = currentFps == fps,
                                onClick = {
                                    val aspect = AspectPreset.entries.firstOrNull {
                                        project != null && it.width == project.width && it.height == project.height
                                    } ?: AspectPreset.RATIO_9_16
                                    onUpdateAspectFps(aspect, fps)
                                },
                                label = { Text("${fps}fps") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = DanteCyan,
                                    selectedLabelColor = DanteOnCyan,
                                    containerColor = DanteSurfaceAlt,
                                    labelColor = DanteText,
                                ),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(DanteSurfaceAlt)
                            .border(1.dp, DanteLine, RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Smartphone, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(18.dp))
                            Text(
                                "Auto-Shorts 9:16 (Highlight Otomatis)",
                                style = MaterialTheme.typography.titleSmall,
                                color = DanteText,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            "Mendeteksi bagian audio paling aktif secara otomatis, memotong ke durasi Shorts, dan mengubah kanvas ke 9:16.",
                            style = MaterialTheme.typography.labelSmall,
                            color = DanteMuted,
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(15, 30, 45).forEach { sec ->
                                OutlinedButton(
                                    onClick = { onConvertLongToShort(sec) },
                                    enabled = !isBusy && state.durationUs > 0L,
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("auto_shorts_${sec}_button"),
                                ) {
                                    Text("${sec} dtk", color = DanteCyan, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                EditorTool.VOICEOVER -> {
                    VoiceOverRecorderPane(onRecorded = onVoiceOverFinished)
                }

                EditorTool.TTS -> {
                    TtsVoicePane(
                        isBusy = isBusy,
                        activeVoiceProfile = state.activeVoiceProfile,
                        onSynthesizeTts = onSynthesizeTts,
                        onAnalyzeVoiceFile = onAnalyzeVoiceFile,
                        onAnalyzeVoiceRecording = onAnalyzeVoiceRecording,
                        onClearVoiceProfile = onClearVoiceProfile,
                    )
                }

                EditorTool.CAPTION -> {
                    CaptionPane(
                        state = state,
                        isBusy = isBusy,
                        onTranscribeClipOffline = onTranscribeClipOffline,
                        onAddCaptionSegments = onAddCaptionSegments,
                        onImportSrt = onImportSrt,
                        onExportSrt = onExportSrt,
                        onUpdateCaptionText = onUpdateCaptionText,
                        onDeleteCaption = onDeleteCaption,
                        onStripFillers = onStripFillers,
                        onSeekToTime = onSeekToTime,
                        onRemoveSilence = onRemoveSilence,
                    )
                }

                EditorTool.EXPORT -> {
                    ExportPane(
                        durationUs = state.durationUs,
                        exportState = exportState,
                        onStart = onStartExport,
                        onCancel = onCancelExport,
                        onReset = onResetExport,
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptionPane(
    state: EditorUiState,
    isBusy: Boolean,
    onTranscribeClipOffline: (CaptionLanguage, CaptionStyle) -> Unit,
    onAddCaptionSegments: (List<CaptionSegment>, CaptionStyle) -> Unit,
    onImportSrt: (Uri, CaptionStyle) -> Unit,
    onExportSrt: () -> String,
    onUpdateCaptionText: (String, String) -> Unit,
    onDeleteCaption: (String) -> Unit,
    onStripFillers: () -> Unit,
    onSeekToTime: (Long) -> Unit,
    onRemoveSilence: () -> Unit,
) {
    val context = LocalContext.current
    val capability = remember(context) { DanteAutoCaptionEngine.checkCapability(context) }

    var selectedLang by remember { mutableStateOf(CaptionLanguage.INDONESIAN) }
    var selectedStyle by remember { mutableStateOf(CaptionStyle.BOLD_YELLOW) }
    var isDictating by remember { mutableStateOf(false) }
    var partialText by remember { mutableStateOf("") }
    var localMessage by remember { mutableStateOf<String?>(null) }
    var recognizerRef by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var phraseStartMs by remember { mutableStateOf(0L) }
    var cursorTimelineUs by remember { mutableStateOf(state.playheadUs) }

    val srtPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            localMessage = null
            onImportSrt(uri, selectedStyle)
        }
    }

    fun stopDictation() {
        isDictating = false
        runCatching { recognizerRef?.stopListening() }
        runCatching { recognizerRef?.destroy() }
        recognizerRef = null
    }

    fun startDictation() {
        stopDictation()
        localMessage = null
        partialText = ""
        cursorTimelineUs = state.playheadUs
        phraseStartMs = System.currentTimeMillis()
        runCatching {
            val rec = DanteAutoCaptionEngine.createLiveOfflineRecognizer(context)
            recognizerRef = rec
            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    phraseStartMs = System.currentTimeMillis()
                    localMessage = "Mendengarkan suara offline (${selectedLang.label})…"
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    val p = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (p.isNotBlank()) partialText = p
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotBlank()) {
                        val elapsedUs = ((System.currentTimeMillis() - phraseStartMs) * 1000L)
                            .coerceIn(1_200_000L, 12_000_000L)
                        val startUs = cursorTimelineUs.coerceAtLeast(0L)
                        val endUs = startUs + elapsedUs
                        val chunks = DanteAutoCaptionEngine.splitSegmentIntoReadableCaptions(
                            CaptionSegment(startUs, endUs, text),
                            maxWords = 6,
                        )
                        onAddCaptionSegments(chunks, selectedStyle)
                        cursorTimelineUs = endUs + 120_000L
                        partialText = ""
                        localMessage = "Tercatat: \"$text\""
                    } else {
                        localMessage = "Tidak ada teks yang tertangkap. Coba bicara lebih dekat."
                    }
                    stopDictation()
                }

                override fun onError(error: Int) {
                    localMessage = DanteAutoCaptionEngine.mapSpeechError(error, selectedLang.code)
                    partialText = ""
                    stopDictation()
                }
            })
            rec.startListening(DanteAutoCaptionEngine.buildLiveOfflineIntent(selectedLang.code))
            isDictating = true
        }.onFailure { err ->
            localMessage = "Gagal membuka pengenalan suara: ${err.message ?: "tidak tersedia"}"
            stopDictation()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startDictation()
        else localMessage = "Izin mikrofon diperlukan untuk dikte caption langsung."
    }

    DisposableEffect(Unit) {
        onDispose { stopDictation() }
    }

    // Status badge reflecting actual device capability honestly
    val (capColor, capTitle, capDetail) = when {
        capability.supportsAudioFilePipe -> Triple(
            DanteSnapGreen,
            "Transkripsi Offline Siap",
            "Perangkat ini mendukung transkripsi file video/audio langsung (Android 13+) & dikte mikrofon.",
        )
        capability.isOnDeviceAvailable -> Triple(
            DanteCyan,
            "Dikte Offline Siap",
            "Transkripsi langsung file butuh Android 13+. Gunakan 'Dikte Caption (Mic)' atau 'Impor .SRT'.",
        )
        else -> Triple(
            Color(0xFFF59E0B),
            "Paket Bahasa Offline Belum Aktif",
            "Unduh bahasa offline di Pengaturan HP > Sistem > Bahasa / Voice Input, atau gunakan 'Impor .SRT'.",
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DanteSurfaceAlt)
            .border(1.dp, capColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (capability.supportsAudioFilePipe) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
            contentDescription = null,
            tint = capColor,
            modifier = Modifier.size(20.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(capTitle, style = MaterialTheme.typography.labelLarge, color = capColor, fontWeight = FontWeight.Bold)
            Text(capDetail, style = MaterialTheme.typography.labelSmall, color = DanteMuted)
        }
    }

    Text("Bahasa Suara", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(CaptionLanguage.entries) { lang ->
            FilterChip(
                selected = selectedLang == lang,
                onClick = { selectedLang = lang },
                label = { Text(lang.label) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = DanteCyan,
                    selectedLabelColor = DanteOnCyan,
                    containerColor = DanteSurfaceAlt,
                    labelColor = DanteText,
                ),
            )
        }
    }

    Text("Gaya Subtitle", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(CaptionStyle.entries) { st ->
            CaptionStylePreviewCard(
                style = st,
                selected = selectedStyle == st,
                onClick = { selectedStyle = st },
            )
        }
    }

    // Live style preview pill (uses safeParseColorInt + crisp outline preview!)
    val previewColor = remember(selectedStyle.textColorHex) {
        Color(safeParseColorInt(selectedStyle.textColorHex))
    }
    val previewBg = remember(selectedStyle.bgHex) {
        selectedStyle.bgHex?.let { Color(safeParseColorInt(it, 0x00000000)) } ?: Color.Transparent
    }
    val previewOutline = remember(selectedStyle.outlineHex) {
        selectedStyle.outlineHex?.let { Color(safeParseColorInt(it, 0xFF000000.toInt())) }
    }
    val previewLabel = if (partialText.isNotBlank()) partialText else "Contoh caption otomatis"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0A0A0D))
            .border(1.dp, DanteLine, RoundedCornerShape(10.dp))
            .padding(vertical = 10.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(previewBg)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            if (previewOutline != null) {
                Text(
                    text = previewLabel,
                    color = previewOutline,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyMedium.merge(
                        TextStyle(drawStyle = Stroke(width = 6f, join = StrokeJoin.Round))
                    ),
                )
            }
            Text(
                text = previewLabel,
                color = previewColor,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }

    val targetClip = state.selectedClip ?: TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
    Text(
        text = if (targetClip != null) "Target klip: ${targetClip.name} (${TimelineEngine.formatTimecode(targetClip.durationUs)})"
        else "Pilih klip video atau audio di timeline terlebih dahulu.",
        style = MaterialTheme.typography.labelSmall,
        color = if (targetClip != null) DanteCyan else DanteMuted,
    )

    // Primary offline clip transcription button
    Button(
        onClick = { onTranscribeClipOffline(selectedLang, selectedStyle) },
        enabled = !isBusy && !isDictating && targetClip != null,
        colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .testTag("caption_transcribe_button"),
    ) {
        if (isBusy) {
            CircularProgressIndicator(color = DanteOnCyan, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Memproses Caption Offline…", fontWeight = FontWeight.Bold)
        } else {
            Icon(Icons.Rounded.ClosedCaption, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Transkripsi Klip (Offline)", fontWeight = FontWeight.Bold)
        }
    }

    // Live offline mic dictation (works on API 24+)
    Button(
        onClick = {
            if (isDictating) {
                stopDictation()
            } else {
                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (granted) startDictation()
                else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        enabled = !isBusy,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isDictating) DanteDanger else DanteSurfaceAlt,
            contentColor = if (isDictating) Color.White else DanteCyan,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .border(1.dp, if (isDictating) DanteDanger else DanteCyan.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
            .testTag("caption_live_mic_button"),
    ) {
        Icon(if (isDictating) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            if (isDictating) "Hentikan Dikte" else "Dikte Caption Langsung (Mic)",
            fontWeight = FontWeight.Bold,
        )
    }

    // SRT import & share row
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {
                runCatching {
                    srtPicker.launch(arrayOf("text/plain", "application/x-subrip", "*/*"))
                }.onFailure {
                    localMessage = "Tidak dapat membuka pemilih file .SRT."
                }
            },
            enabled = !isBusy && !isDictating,
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("caption_import_srt_button"),
        ) {
            Icon(Icons.Rounded.FileOpen, contentDescription = null, tint = DanteText, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Impor .SRT", color = DanteText, maxLines = 1)
        }
        OutlinedButton(
            onClick = {
                val srt = onExportSrt()
                if (srt.isBlank()) {
                    localMessage = "Belum ada teks/caption untuk diekspor."
                } else {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Dante Cut Subtitle.srt")
                        putExtra(Intent.EXTRA_TEXT, srt)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(shareIntent, "Bagikan Subtitle .SRT"))
                    }.onFailure {
                        localMessage = "Tidak ada aplikasi penerima untuk membagikan .SRT."
                    }
                }
            },
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .testTag("caption_export_srt_button"),
        ) {
            Icon(Icons.Rounded.Share, contentDescription = null, tint = DanteText, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Bagikan .SRT", color = DanteText, maxLines = 1)
        }
    }

    val statusToShow = localMessage ?: state.captionStatus
    if (!statusToShow.isNullOrBlank()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(DanteSurfaceAlt)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
            Text(statusToShow, style = MaterialTheme.typography.labelSmall, color = DanteText)
        }
    }

    // Concat-inspired Transcript Editing & Quick Cleanup section
    val textTrackIds = remember(state.tracks) {
        state.tracks.filter { TrackKind.fromName(it.kind) == TrackKind.TEXT }.map { it.id }.toSet()
    }
    val captionClips = remember(state.clips, textTrackIds) {
        state.clips.filter { it.trackId in textTrackIds }.sortedBy { it.startUs }
    }
    var editingClipId by remember { mutableStateOf<String?>(null) }
    var editingText by remember { mutableStateOf("") }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onStripFillers,
            enabled = captionClips.isNotEmpty() && !isBusy,
            modifier = Modifier.weight(1f).height(48.dp).testTag("caption_strip_fillers_button"),
        ) {
            Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Hapus Eh/Em", color = DanteText, maxLines = 1)
        }
        OutlinedButton(
            onClick = onRemoveSilence,
            enabled = targetClip != null && !isBusy,
            modifier = Modifier.weight(1f).height(48.dp).testTag("caption_trim_silence_button"),
        ) {
            Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Potong Jeda", color = DanteText, maxLines = 1)
        }
    }

    if (captionClips.isNotEmpty()) {
        Text(
            text = "Editor Transkrip (${captionClips.size} baris)",
            style = MaterialTheme.typography.titleMedium,
            color = DanteCyan,
        )
        captionClips.take(24).forEach { clip ->
            val ts = remember(clip.studioJson) { TimelineEngine.parseStudio(clip) }
            val content = ts.textContent ?: clip.name
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(DanteSurfaceAlt)
                    .border(
                        width = if (clip.id == state.selectedClipId) 1.dp else 0.dp,
                        color = if (clip.id == state.selectedClipId) DanteCyan else Color.Transparent,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .clickable { onSeekToTime(clip.startUs) }
                    .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = TimelineEngine.formatTimecode(clip.startUs),
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteCyan,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = content,
                    style = MaterialTheme.typography.bodySmall,
                    color = DanteText,
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        editingClipId = clip.id
                        editingText = content
                    },
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = "Edit baris transkrip", tint = DanteText, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { onDeleteCaption(clip.id) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Hapus baris transkrip", tint = DanteDanger, modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    if (editingClipId != null) {
        AlertDialog(
            onDismissRequest = { editingClipId = null },
            containerColor = DanteSurfaceAlt,
            title = { Text("Edit Baris Transkrip", color = DanteText) },
            text = {
                OutlinedTextField(
                    value = editingText,
                    onValueChange = { if (it.length <= 200) editingText = it },
                    label = { Text("Teks subtitle") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        editingClipId?.let { onUpdateCaptionText(it, editingText) }
                        editingClipId = null
                    },
                ) {
                    Text("Simpan", color = DanteCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingClipId = null }) {
                    Text("Batal", color = DanteMuted)
                }
            },
        )
    }

    Text(
        text = "100% lokal tanpa unggah ke server. Anda bisa mengedit baris transkrip, menghapus kata pengisi (eh/em/anu/um), atau memotong jeda hening otomatis.",
        style = MaterialTheme.typography.labelSmall,
        color = DanteMuted,
    )
}

@Composable
private fun VoiceOverRecorderPane(onRecorded: (File, Long) -> Unit) {
    val context = LocalContext.current
    val recorder = remember { VoiceOverRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var permissionMessage by remember { mutableStateOf<String?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            permissionMessage = null
            runCatching {
                recorder.start()
                elapsedSec = 0
                isRecording = true
            }.onFailure {
                permissionMessage = "Gagal membuka mikrofon: ${it.message}"
            }
        } else {
            permissionMessage = "Izin mikrofon diperlukan untuk merekam voice-over."
        }
    }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(1000L)
            elapsedSec += 1
        }
    }

    DisposableEffect(Unit) {
        onDispose { recorder.stopAndDiscard() }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = if (isRecording) "Merekam: ${String.format(Locale.US, "%02d:%02d", elapsedSec / 60, elapsedSec % 60)}" else "Siap Merekam Voice-Over",
            style = MaterialTheme.typography.titleLarge,
            color = if (isRecording) DanteDanger else DanteText,
        )
        Text(
            text = "Kontrol penuh Mulai/Berhenti (menggantikan batas 2,5 detik sebelumnya).",
            style = MaterialTheme.typography.bodyMedium,
            color = DanteMuted,
        )
        Button(
            onClick = {
                if (isRecording) {
                    val result = recorder.stop()
                    isRecording = false
                    if (result != null) onRecorded(result.first, result.second)
                } else {
                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        runCatching {
                            recorder.start()
                            elapsedSec = 0
                            isRecording = true
                        }.onFailure { permissionMessage = "Gagal membuka mikrofon." }
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isRecording) DanteDanger else DanteCyan,
                contentColor = DanteOnCyan,
            ),
            shape = CircleShape,
            modifier = Modifier.height(56.dp),
        ) {
            Icon(if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isRecording) "Berhenti & Simpan" else "Mulai Rekam", fontWeight = FontWeight.Bold)
        }
        permissionMessage?.let {
            Text(it, color = DanteDanger, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@UnstableApi
@Composable
private fun ExportPane(
    durationUs: Long,
    exportState: ExportState,
    onStart: (Int, Int, ExportQuality, ExportSpeedMode, ExportVideoCodec) -> Unit,
    onCancel: () -> Unit,
    onReset: () -> Unit,
) {
    val context = LocalContext.current
    var resolution by remember { mutableIntStateOf(1080) }
    var fps by remember { mutableIntStateOf(30) }
    var quality by remember { mutableStateOf(ExportQuality.TINGGI) }
    var speedMode by remember { mutableStateOf(ExportSpeedMode.TURBO) }
    var codec by remember { mutableStateOf(ExportVideoCodec.H264) }
    val hevcSupported = remember { DanteExportEngine.isHevcEncoderAvailable() }
    var pendingExportParams by remember { mutableStateOf<Triple<Triple<Int, Int, ExportQuality>, ExportSpeedMode, ExportVideoCodec>?>(null) }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        val pending = pendingExportParams
        pendingExportParams = null
        if (pending != null) {
            onStart(pending.first.first, pending.first.second, pending.first.third, pending.second, pending.third)
        }
    }
    val estBytes = remember(durationUs, quality, codec) {
        val raw = TimelineEngine.estimateExportBytes(durationUs, quality.bitrateBps)
        if (codec == ExportVideoCodec.HEVC && hevcSupported) (raw * 0.68).toLong() else raw
    }

    when (exportState) {
        is ExportState.Running -> {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(exportState.statusText, style = MaterialTheme.typography.titleMedium, color = DanteText)
                if (exportState.speedHint.isNotBlank()) {
                    Text(exportState.speedHint, style = MaterialTheme.typography.labelMedium, color = DanteCyan)
                }
                LinearProgressIndicator(
                    progress = { exportState.progress.coerceIn(0f, 1f) },
                    color = DanteCyan,
                    trackColor = DanteLine,
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                )
                OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Batalkan Ekspor", color = DanteDanger)
                }
            }
        }

        is ExportState.Completed -> {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = DanteSnapGreen, modifier = Modifier.size(44.dp))
                Text("Ekspor Berhasil!", style = MaterialTheme.typography.titleLarge, color = DanteText)
                val speedTag = if (exportState.usedTransmux) "Transmux Kilat" else "Hardware Encode"
                Text(
                    text = String.format(Locale.US, "Selesai dalam %.1f dtk • %s", exportState.elapsedSec, speedTag),
                    color = DanteCyan,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    text = if (exportState.galleryUri != null) "Video disimpan ke Movies/DanteCut." else "File disimpan di penyimpanan lokal aplikasi.",
                    color = DanteMuted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (exportState.note.isNotBlank()) {
                    Text(
                        text = exportState.note,
                        color = DanteWarning,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(onClick = onReset, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Ekspor Lagi")
                }
            }
        }

        is ExportState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Ekspor Gagal", style = MaterialTheme.typography.titleMedium, color = DanteDanger)
                Text(exportState.error, style = MaterialTheme.typography.bodyMedium, color = DanteMuted)
                Button(onClick = onReset, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Coba Lagi")
                }
            }
        }

        else -> {
            Text("Mode Kecepatan Ekspor", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ExportSpeedMode.entries) { mode ->
                    FilterChip(
                        selected = speedMode == mode,
                        onClick = { speedMode = mode },
                        label = { Text(mode.labelId) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = DanteCyan,
                            selectedLabelColor = DanteOnCyan,
                            containerColor = DanteSurfaceAlt,
                            labelColor = DanteText,
                        ),
                    )
                }
            }
            Text(speedMode.subtitle, style = MaterialTheme.typography.labelSmall, color = DanteMuted)
            Text("Resolusi", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(480 to "480p", 720 to "720p", 1080 to "1080p", 2160 to "2160p (4K)")) { (value, label) ->
                    FilterChip(
                        selected = resolution == value,
                        onClick = {
                            resolution = value
                            if (value == 2160 && quality.bitrateBps < ExportQuality.ULTRA_4K.bitrateBps) {
                                quality = ExportQuality.ULTRA_4K
                            }
                        },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = DanteCyan,
                            selectedLabelColor = DanteOnCyan,
                            containerColor = DanteSurfaceAlt,
                            labelColor = DanteText,
                        ),
                    )
                }
            }
            Text("Codec Video", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ExportVideoCodec.entries) { c ->
                    FilterChip(
                        selected = codec == c,
                        onClick = { codec = c },
                        label = { Text(c.labelId) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = DanteCyan,
                            selectedLabelColor = DanteOnCyan,
                            containerColor = DanteSurfaceAlt,
                            labelColor = DanteText,
                        ),
                    )
                }
            }
            if (codec == ExportVideoCodec.HEVC && !hevcSupported) {
                Text(
                    "Encoder H.265/HEVC perangkat tidak tersedia; ekspor otomatis beralih ke H.264.",
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteMuted,
                )
            }
            Text("Frame Rate", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(24, 30, 60).forEach { value ->
                    FilterChip(
                        selected = fps == value,
                        onClick = { fps = value },
                        label = { Text("${value}fps") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = DanteCyan,
                            selectedLabelColor = DanteOnCyan,
                            containerColor = DanteSurfaceAlt,
                            labelColor = DanteText,
                        ),
                    )
                }
            }
            Text("Kualitas Bitrate", style = MaterialTheme.typography.labelMedium, color = DanteMuted)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ExportQuality.entries) { q ->
                    FilterChip(
                        selected = quality == q,
                        onClick = { quality = q },
                        label = { Text(q.labelId) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = DanteCyan,
                            selectedLabelColor = DanteOnCyan,
                            containerColor = DanteSurfaceAlt,
                            labelColor = DanteText,
                        ),
                    )
                }
            }
            Text(
                text = "Estimasi ukuran: ${TimelineEngine.formatFileSize(estBytes)} • Tanpa watermark",
                style = MaterialTheme.typography.labelSmall,
                color = DanteCyan,
            )
            Button(
                onClick = {
                    val needsNotifPrompt = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (needsNotifPrompt) {
                        pendingExportParams = Triple(Triple(resolution, fps, quality), speedMode, codec)
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        onStart(resolution, fps, quality, speedMode, codec)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("start_export_button"),
            ) {
                Text("Mulai Ekspor MP4", fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}
