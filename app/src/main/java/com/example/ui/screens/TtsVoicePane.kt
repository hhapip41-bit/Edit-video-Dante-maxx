package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.engine.TtsLanguage
import com.example.engine.VoiceOverRecorder
import com.example.engine.VoiceProfile
import com.example.ui.components.DanteLabeledSlider
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteDanger
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSnapGreen
import com.example.ui.theme.DanteSurfaceAlt
import com.example.ui.theme.DanteText
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@Composable
fun TtsVoicePane(
    isBusy: Boolean,
    activeVoiceProfile: VoiceProfile?,
    onSynthesizeTts: (text: String, language: TtsLanguage, pitch: Float, rate: Float) -> Unit,
    onAnalyzeVoiceFile: (Uri, String) -> Unit,
    onAnalyzeVoiceRecording: (File, Long) -> Unit,
    onClearVoiceProfile: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    var script by remember { mutableStateOf("") }
    var selectedLang by remember { mutableStateOf(TtsLanguage.INDONESIAN) }
    var pitch by remember { mutableFloatStateOf(activeVoiceProfile?.ttsPitchScale ?: 1.0f) }
    var speechRate by remember { mutableFloatStateOf(1.0f) }

    LaunchedEffect(activeVoiceProfile) {
        if (activeVoiceProfile != null) {
            pitch = activeVoiceProfile.ttsPitchScale.coerceIn(0.6f, 1.6f)
        }
    }

    // Voice sample recorder for real F0 pitch & EQ profile extraction
    val recorder = remember { VoiceOverRecorder(context) }
    var isRecording by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var localMsg by remember { mutableStateOf<String?>(null) }

    val sampleFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            localMsg = null
            onAnalyzeVoiceFile(uri, "Sampel File")
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            runCatching {
                recorder.start()
                elapsedSec = 0
                isRecording = true
                localMsg = null
            }.onFailure { localMsg = "Gagal membuka mikrofon." }
        } else {
            localMsg = "Izin mikrofon diperlukan untuk merekam sampel suara."
        }
    }

    LaunchedEffect(isRecording) {
        while (isRecording) {
            delay(1000L)
            elapsedSec++
            if (elapsedSec >= 6) {
                val res = recorder.stop()
                isRecording = false
                if (res != null) onAnalyzeVoiceRecording(res.first, res.second)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { recorder.stopAndDiscard() }
    }

    Text("Text-to-Speech Lokal (Offline)", style = MaterialTheme.typography.titleMedium, color = DanteCyan)
    OutlinedTextField(
        value = script,
        onValueChange = { if (it.length <= 450) script = it },
        label = { Text("Tulis naskah narasi suara") },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth().testTag("tts_script_input"),
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(TtsLanguage.entries) { lang ->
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
    DanteLabeledSlider(
        label = "Tinggi Nada (Pitch)",
        valueText = String.format(Locale.US, "%.2fx", pitch),
        value = pitch,
        valueRange = 0.6f..1.6f,
        onValueChange = { pitch = it },
    )
    DanteLabeledSlider(
        label = "Kecepatan Bicara",
        valueText = String.format(Locale.US, "%.2fx", speechRate),
        value = speechRate,
        valueRange = 0.6f..1.8f,
        onValueChange = { speechRate = it },
    )

    Button(
        onClick = {
            keyboard?.hide()
            focusManager.clearFocus()
            onSynthesizeTts(script, selectedLang, pitch, speechRate)
        },
        enabled = !isBusy && !isRecording && script.isNotBlank(),
        colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("tts_generate_button"),
    ) {
        if (isBusy) {
            CircularProgressIndicator(color = DanteOnCyan, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Membuat Audio TTS…", fontWeight = FontWeight.Bold)
        } else {
            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Buat Suara TTS di Playhead", fontWeight = FontWeight.Bold)
        }
    }

    // Voice Profile Matcher (from short recorded or imported sample)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DanteSurfaceAlt)
            .border(1.dp, if (activeVoiceProfile != null) DanteSnapGreen.copy(alpha = 0.5f) else DanteLine, RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Profil Suara dari Sampel (Pitch + EQ)", style = MaterialTheme.typography.titleSmall, color = DanteText, fontWeight = FontWeight.Bold)
                Text(
                    "Menganalisis nada dasar (Hz) & karakter EQ dari sampel 2–6 detik lalu menerapkannya ke audio TTS.",
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteMuted,
                )
            }
            if (activeVoiceProfile != null) {
                IconButton(onClick = onClearVoiceProfile) {
                    Icon(Icons.Rounded.Close, contentDescription = "Hapus profil suara", tint = DanteDanger, modifier = Modifier.size(18.dp))
                }
            }
        }
        if (activeVoiceProfile != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = DanteSnapGreen, modifier = Modifier.size(16.dp))
                Text(
                    text = "${activeVoiceProfile.name} • ~${activeVoiceProfile.estimatedPitchHz} Hz (Pitch ${String.format(Locale.US, "%.2fx", activeVoiceProfile.ttsPitchScale)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteSnapGreen,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    if (isRecording) {
                        val res = recorder.stop()
                        isRecording = false
                        if (res != null) onAnalyzeVoiceRecording(res.first, res.second)
                    } else {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            runCatching {
                                recorder.start()
                                elapsedSec = 0
                                isRecording = true
                            }.onFailure { localMsg = "Gagal membuka mikrofon." }
                        } else {
                            micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                },
                enabled = !isBusy,
                modifier = Modifier.weight(1f).height(48.dp).testTag("voice_profile_record_button"),
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (isRecording) DanteDanger else DanteCyan,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (isRecording) "Stop (${elapsedSec}d)" else "Rekam Sampel",
                    color = DanteText,
                    maxLines = 1,
                )
            }
            OutlinedButton(
                onClick = {
                    runCatching {
                        sampleFilePicker.launch(arrayOf("audio/*"))
                    }.onFailure { localMsg = "Tidak dapat membuka pemilih file audio." }
                },
                enabled = !isBusy && !isRecording,
                modifier = Modifier.weight(1f).height(48.dp).testTag("voice_profile_import_button"),
            ) {
                Icon(Icons.Rounded.FileOpen, contentDescription = null, tint = DanteCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Pilih Audio", color = DanteText, maxLines = 1)
            }
        }
        localMsg?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = DanteDanger) }
    }

    Text(
        text = "Berjalan 100% lokal menggunakan mesin Text-to-Speech Android + pencocokan nada/EQ DSP dari sampel Anda (bukan kloning neural berbasis server).",
        style = MaterialTheme.typography.labelSmall,
        color = DanteMuted,
    )
}
