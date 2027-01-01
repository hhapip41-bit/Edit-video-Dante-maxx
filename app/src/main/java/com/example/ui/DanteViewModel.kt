package com.example.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import com.example.data.db.ClipEntity
import com.example.data.db.ExportJobEntity
import com.example.data.db.KeyframeEntity
import com.example.data.db.MarkerEntity
import com.example.data.db.MediaAssetEntity
import com.example.data.db.ProjectEntity
import com.example.data.db.TrackEntity
import com.example.data.model.AspectPreset
import com.example.data.model.ExportQuality
import com.example.data.model.ExportSpeedMode
import com.example.data.model.ExportVideoCodec
import com.example.data.model.FilterPreset
import com.example.data.model.MediaKind
import com.example.data.model.StickerItem
import com.example.data.model.StudioParams
import com.example.data.model.TemplatePreset
import com.example.data.model.TextAnimationKind
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.data.repo.DanteRepository
import com.example.data.repo.UserSettings
import com.example.domain.TimelineEngine
import com.example.engine.CaptionLanguage
import com.example.engine.CaptionSegment
import com.example.engine.CaptionStyle
import com.example.engine.DanteAudioAnalyzer
import com.example.engine.DanteAutoCaptionEngine
import com.example.engine.DanteBackgroundRemover
import com.example.engine.DanteExportEngine
import com.example.engine.DanteExportService
import com.example.engine.DanteLocalRpcServer
import com.example.engine.DanteTtsEngine
import com.example.engine.ExportRequestSpec
import com.example.engine.ExportState
import com.example.engine.LocalRpcState
import com.example.engine.TtsLanguage
import com.example.engine.VoiceProfile
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class AppRoute { HOME, EDITOR }
enum class HomeTab(val label: String) { EDIT("Edit"), TEMPLATE("Template"), LIBRARY("Pustaka"), SETTINGS("Setelan") }
enum class EditorTool(val label: String) {
    TRIM("Pangkas"),
    SPEED("Kecepatan"),
    AUDIO("Audio & EQ"),
    FILTER("Filter"),
    CHROMA("Chroma Key"),
    OPACITY("Opasitas"),
    KEYFRAME("Keyframe"),
    CAPTION("Caption"),
    TEXT("Teks"),
    STICKER("Stiker"),
    TRANSITION("Transisi"),
    RATIO("Rasio"),
    TTS("Suara TTS"),
    VOICEOVER("Rekam Suara"),
    EXPORT("Ekspor"),
}

private data class HistoryEntry(
    val tracks: List<TrackEntity>,
    val clips: List<ClipEntity>,
    val markers: List<MarkerEntity>,
    val keyframes: List<KeyframeEntity>,
)

data class EditorUiState(
    val project: ProjectEntity? = null,
    val tracks: List<TrackEntity> = emptyList(),
    val clips: List<ClipEntity> = emptyList(),
    val markers: List<MarkerEntity> = emptyList(),
    val keyframes: List<KeyframeEntity> = emptyList(),
    val mediaById: Map<String, MediaAssetEntity> = emptyMap(),
    val selectedClipId: String? = null,
    val playheadUs: Long = 0L,
    val isPlaying: Boolean = false,
    val snapping: Boolean = true,
    val zoomPxPerSec: Float = 64f,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val activeTool: EditorTool? = null,
    val activeSnapGuideUs: Long? = null,
    val toastMessage: String? = null,
    val fullscreenPreview: Boolean = false,
    val pendingTransitionClipId: String? = null,
    val captionStatus: String? = null,
    val activeVoiceProfile: VoiceProfile? = null,
) {
    val selectedClip: ClipEntity?
        get() = clips.firstOrNull { it.id == selectedClipId }

    val selectedTrack: TrackEntity?
        get() = selectedClip?.let { clip -> tracks.firstOrNull { it.id == clip.trackId } }

    val durationUs: Long
        get() = TimelineEngine.sequenceDurationUs(clips)
}

@UnstableApi
class DanteViewModel(application: Application) : AndroidViewModel(application) {
    val repo = DanteRepository(application.applicationContext)

    private val _route = MutableStateFlow(AppRoute.HOME)
    val route: StateFlow<AppRoute> = _route.asStateFlow()

    private val _homeTab = MutableStateFlow(HomeTab.EDIT)
    val homeTab: StateFlow<HomeTab> = _homeTab.asStateFlow()

    private val _editor = MutableStateFlow(EditorUiState())
    val editor: StateFlow<EditorUiState> = _editor.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    val projects: StateFlow<List<ProjectEntity>> = repo.projects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allMedia: StateFlow<List<MediaAssetEntity>> = repo.allMedia
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recentExports: StateFlow<List<ExportJobEntity>> = repo.recentExports
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val settings: StateFlow<UserSettings> = repo.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserSettings())

    val exportState: StateFlow<ExportState> = DanteExportEngine.state

    private val localRpcServer = DanteLocalRpcServer { method, params ->
        dispatchLocalRpc(method, params)
    }
    val rpcState: StateFlow<LocalRpcState> = localRpcServer.state

    private val undoStack = ArrayDeque<HistoryEntry>()
    private val redoStack = ArrayDeque<HistoryEntry>()
    private var saveJob: Job? = null
    private var lastHapticSnapUs: Long? = null

    init {
        viewModelScope.launch {
            DanteExportEngine.state.collect { state ->
                when (state) {
                    is ExportState.Running -> repo.updateExportJob(state.jobId, "running", state.progress, state.statusText)
                    is ExportState.Completed -> {
                        repo.updateExportJob(state.jobId, "completed", 1f, "Tersimpan ke Movies/DanteCut")
                        stopExportForegroundService()
                    }
                    is ExportState.Cancelled -> {
                        repo.updateExportJob(state.jobId, "cancelled", 0f, "Ekspor dibatalkan")
                        stopExportForegroundService()
                    }
                    is ExportState.Failed -> {
                        repo.updateExportJob(state.jobId, "failed", 0f, state.error)
                        stopExportForegroundService()
                    }
                    ExportState.Idle -> Unit
                }
            }
        }
    }

    fun selectHomeTab(tab: HomeTab) {
        _homeTab.value = tab
    }

    fun navigateHome() {
        _editor.update { it.copy(isPlaying = false, activeTool = null, fullscreenPreview = false) }
        _route.value = AppRoute.HOME
    }

    fun clearToast() {
        _editor.update { it.copy(toastMessage = null) }
    }

    fun showToast(message: String) {
        _editor.update { it.copy(toastMessage = message) }
    }

    /**
     * Fixes HomeScreen orphan-project & double openProject bugs:
     * project is only created after Photo Picker actually returns media URIs.
     */
    fun createProjectFromPickedMedia(
        uris: List<Uri>,
        template: TemplatePreset? = null,
        pendingTool: EditorTool? = null,
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val assets = repo.importMediaUris(uris)
                if (assets.isEmpty()) {
                    showToast("Gagal membaca media yang dipilih.")
                    return@launch
                }
                val project = repo.createProjectWithAssets(
                    name = template?.name ?: "Video Baru",
                    assets = assets,
                    fps = settings.value.defaultFps,
                    template = template,
                )
                openProjectInternal(project.id, pendingTool)
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun createSampleProjectFromTemplate(template: TemplatePreset) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val project = repo.createSampleProjectFromTemplate(
                    template = template,
                    fps = settings.value.defaultFps,
                )
                openProjectInternal(project.id, null)
                showToast("Contoh \"${template.name}\" siap diputar & diedit.")
            } catch (_: Exception) {
                showToast("Gagal membuat contoh proyek template.")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun createProjectFromMediaAsset(asset: MediaAssetEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val project = repo.createProjectWithAssets(
                    name = asset.displayName.substringBeforeLast('.').ifBlank { "Video Baru" },
                    assets = listOf(asset),
                    fps = settings.value.defaultFps,
                )
                openProjectInternal(project.id, null)
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun importLibraryMedia(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val assets = repo.importMediaUris(uris)
                if (assets.isEmpty()) {
                    showToast("File tidak dapat dibaca dari perangkat.")
                } else {
                    showToast("${assets.size} file ditambahkan ke pustaka.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addMediaToActiveProject(uris: List<Uri>) {
        val proj = _editor.value.project ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val assets = repo.importMediaUris(uris, proj.id)
                if (assets.isEmpty()) {
                    showToast("File tidak dapat dibaca dari perangkat.")
                    return@launch
                }
                var firstNewVideoId: String? = null
                mutateTimeline(pushHistory = true) { state ->
                    val nextMedia = state.mediaById + assets.associateBy { it.id }
                    var tracks = state.tracks
                    var clips = state.clips
                    val videoTrack = tracks.firstOrNull { TrackKind.fromName(it.kind) == TrackKind.VIDEO }
                        ?: TrackEntity(UUID.randomUUID().toString(), proj.id, TrackKind.VIDEO.name, "Video Utama", 0).also { tracks = tracks + it }
                    val audioTrack = tracks.firstOrNull { TrackKind.fromName(it.kind) == TrackKind.AUDIO }
                        ?: TrackEntity(UUID.randomUUID().toString(), proj.id, TrackKind.AUDIO.name, "Audio 1", tracks.size).also { tracks = tracks + it }

                    var videoEnd = clips.filter { it.trackId == videoTrack.id }.maxOfOrNull { it.startUs + it.durationUs } ?: 0L
                    var audioEnd = clips.filter { it.trackId == audioTrack.id }.maxOfOrNull { it.startUs + it.durationUs } ?: 0L

                    for (asset in assets) {
                        val isAudio = MediaKind.fromName(asset.kind) == MediaKind.AUDIO
                        if (isAudio) {
                            clips = clips + ClipEntity(
                                id = UUID.randomUUID().toString(),
                                trackId = audioTrack.id,
                                mediaAssetId = asset.id,
                                name = asset.displayName,
                                startUs = audioEnd,
                                durationUs = asset.durationUs,
                                inUs = 0L,
                                outUs = asset.durationUs,
                            )
                            audioEnd += asset.durationUs
                        } else {
                            val newId = UUID.randomUUID().toString()
                            if (firstNewVideoId == null) firstNewVideoId = newId
                            clips = clips + ClipEntity(
                                id = newId,
                                trackId = videoTrack.id,
                                mediaAssetId = asset.id,
                                name = asset.displayName,
                                startUs = videoEnd,
                                durationUs = asset.durationUs,
                                inUs = 0L,
                                outUs = asset.durationUs,
                            )
                            videoEnd += asset.durationUs
                        }
                    }
                    state.copy(
                        tracks = tracks,
                        clips = clips,
                        mediaById = nextMedia,
                        selectedClipId = firstNewVideoId ?: state.selectedClipId,
                    )
                }
                showToast("${assets.size} media ditambahkan ke timeline.")
            } catch (e: Exception) {
                showToast("Gagal menambahkan video/media: ${e.message ?: "kesalahan tidak diketahui"}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addOverlayMediaToActiveProject(uris: List<Uri>) {
        val proj = _editor.value.project ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val assets = repo.importMediaUris(uris, proj.id)
                    .filter { MediaKind.fromName(it.kind) != MediaKind.AUDIO }
                if (assets.isEmpty()) {
                    showToast("Pilih file video atau foto untuk overlay PiP.")
                    return@launch
                }
                mutateTimeline(pushHistory = true) { state ->
                    val nextMedia = state.mediaById + assets.associateBy { it.id }
                    var tracks = state.tracks
                    var clips = state.clips
                    val overlayCount = tracks.count { TrackKind.fromName(it.kind) == TrackKind.OVERLAY }
                    val newOverlayTrack = TrackEntity(
                        id = UUID.randomUUID().toString(),
                        projectId = proj.id,
                        kind = TrackKind.OVERLAY.name,
                        name = "Overlay ${overlayCount + 1}",
                        sortIndex = tracks.size,
                    )
                    tracks = tracks + newOverlayTrack
                    var cursor = state.playheadUs.coerceAtLeast(0L)
                    var lastClipId: String? = null
                    for (asset in assets) {
                        val c = ClipEntity(
                            id = UUID.randomUUID().toString(),
                            trackId = newOverlayTrack.id,
                            mediaAssetId = asset.id,
                            name = asset.displayName,
                            startUs = cursor,
                            durationUs = asset.durationUs,
                            inUs = 0L,
                            outUs = asset.durationUs,
                            studioJson = StudioParams(
                                scaleX = 0.55f,
                                scaleY = 0.55f,
                                posX = 0.5f,
                                posY = 0.5f,
                            ).toJsonString(),
                        )
                        clips = clips + c
                        lastClipId = c.id
                        cursor += asset.durationUs
                    }
                    state.copy(
                        tracks = tracks,
                        clips = clips,
                        mediaById = nextMedia,
                        selectedClipId = lastClipId ?: state.selectedClipId,
                    )
                }
                showToast("${assets.size} overlay PiP ditambahkan di playhead.")
            } catch (e: Exception) {
                showToast("Gagal menambahkan overlay: ${e.message ?: "kesalahan tidak diketahui"}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addAudioToNewTrack(uris: List<Uri>) {
        val proj = _editor.value.project ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val assets = repo.importMediaUris(uris, proj.id)
                    .filter { MediaKind.fromName(it.kind) == MediaKind.AUDIO }
                if (assets.isEmpty()) {
                    showToast("Pilih file audio (MP3/M4A/WAV) dari HP Anda.")
                    return@launch
                }
                mutateTimeline(pushHistory = true) { state ->
                    val nextMedia = state.mediaById + assets.associateBy { it.id }
                    var tracks = state.tracks
                    var clips = state.clips
                    val audioCount = tracks.count { TrackKind.fromName(it.kind) == TrackKind.AUDIO }
                    val newAudioTrack = TrackEntity(
                        id = UUID.randomUUID().toString(),
                        projectId = proj.id,
                        kind = TrackKind.AUDIO.name,
                        name = "Audio ${audioCount + 1}",
                        sortIndex = tracks.size,
                    )
                    tracks = tracks + newAudioTrack
                    var cursor = state.playheadUs.coerceAtLeast(0L)
                    var lastClipId: String? = null
                    for (asset in assets) {
                        val c = ClipEntity(
                            id = UUID.randomUUID().toString(),
                            trackId = newAudioTrack.id,
                            mediaAssetId = asset.id,
                            name = asset.displayName,
                            startUs = cursor,
                            durationUs = asset.durationUs,
                            inUs = 0L,
                            outUs = asset.durationUs,
                        )
                        clips = clips + c
                        lastClipId = c.id
                        cursor += asset.durationUs
                    }
                    state.copy(
                        tracks = tracks,
                        clips = clips,
                        mediaById = nextMedia,
                        selectedClipId = lastClipId ?: state.selectedClipId,
                    )
                }
                showToast("Trek audio baru ditambahkan (${assets.size} file).")
            } catch (e: Exception) {
                showToast("Gagal menambahkan audio: ${e.message ?: "kesalahan tidak diketahui"}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun openProject(projectId: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                openProjectInternal(projectId, null)
            } finally {
                _isBusy.value = false
            }
        }
    }

    private suspend fun openProjectInternal(projectId: String, pendingTool: EditorTool?) {
        val project = repo.getProject(projectId) ?: return
        val tracks = repo.getTracksOnce(projectId)
        val clips = repo.getClipsOnce(projectId)
        val markers = repo.getMarkersOnce(projectId)
        val keyframes = repo.getKeyframesOnce(projectId)
        val mediaMap = repo.getAllMediaOnce().associateBy { it.id }

        undoStack.clear()
        redoStack.clear()

        val initialSelected = TimelineEngine.activeVideoClip(tracks, clips, 0L)?.id ?: clips.firstOrNull()?.id
        _editor.value = EditorUiState(
            project = project,
            tracks = tracks,
            clips = clips,
            markers = markers,
            keyframes = keyframes,
            mediaById = mediaMap,
            selectedClipId = initialSelected,
            playheadUs = 0L,
            isPlaying = false,
            snapping = settings.value.autoSnap,
            activeTool = pendingTool,
            captionStatus = null,
        )
        _route.value = AppRoute.EDITOR
    }

    fun renameProject(id: String, name: String) = viewModelScope.launch { repo.renameProject(id, name) }
    fun duplicateProject(id: String) = viewModelScope.launch { repo.duplicateProject(id) }
    fun deleteProject(id: String) = viewModelScope.launch { repo.deleteProject(id) }
    fun deleteMediaAsset(id: String) = viewModelScope.launch { repo.deleteMediaAsset(id) }

    fun updateSettings(transform: (UserSettings) -> UserSettings) = viewModelScope.launch {
        repo.updateSettings(transform)
    }

    // --- Editor Playback & Controls ---

    fun togglePlaying() {
        _editor.update { state ->
            val atEnd = state.durationUs > 0L && state.playheadUs >= state.durationUs - 40_000L
            state.copy(
                isPlaying = !state.isPlaying,
                playheadUs = if (!state.isPlaying && atEnd) 0L else state.playheadUs,
            )
        }
    }

    fun pausePlayback() {
        _editor.update { if (it.isPlaying) it.copy(isPlaying = false) else it }
    }

    fun setFullscreen(enabled: Boolean) {
        _editor.update { it.copy(fullscreenPreview = enabled) }
    }

    fun toggleSnapping() {
        _editor.update { it.copy(snapping = !it.snapping, activeSnapGuideUs = null) }
    }

    fun setZoom(zoomPxPerSec: Float) {
        _editor.update { it.copy(zoomPxPerSec = zoomPxPerSec.coerceIn(16f, 320f)) }
    }

    fun setActiveTool(tool: EditorTool?, transitionClipId: String? = null) {
        _editor.update {
            it.copy(
                activeTool = tool,
                pendingTransitionClipId = transitionClipId ?: it.selectedClipId,
                isPlaying = if (tool != null) false else it.isPlaying,
            )
        }
    }

    fun selectClip(clipId: String?) {
        _editor.update { state ->
            val clip = clipId?.let { id -> state.clips.firstOrNull { it.id == id } }
            val nextPlayhead = if (clip != null && (state.playheadUs < clip.startUs || state.playheadUs > clip.startUs + clip.durationUs)) {
                clip.startUs
            } else {
                state.playheadUs
            }
            state.copy(selectedClipId = clipId, playheadUs = nextPlayhead)
        }
    }

    /**
     * Called directly from ExoPlayer master clock during active playback.
     */
    fun syncPlayheadFromEngine(timeUs: Long) {
        _editor.update { state ->
            if (!state.isPlaying) state
            else state.copy(playheadUs = timeUs.coerceIn(0L, state.durationUs.coerceAtLeast(1L)))
        }
    }

    fun onActiveClipPlaybackEnded() {
        _editor.update { state ->
            val currentClip = TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
            val nextStart = if (currentClip != null) currentClip.startUs + currentClip.durationUs + 10_000L else state.durationUs
            if (nextStart >= state.durationUs) {
                state.copy(isPlaying = false, playheadUs = state.durationUs)
            } else {
                state.copy(playheadUs = nextStart.coerceAtMost(state.durationUs))
            }
        }
    }

    fun scrubTo(rawTimeUs: Long) {
        val current = _editor.value
        val snap = TimelineEngine.magneticSnap(
            clips = current.clips,
            markers = current.markers,
            rawTimeUs = rawTimeUs.coerceIn(0L, current.durationUs.coerceAtLeast(1_000_000L)),
            enabled = current.snapping,
        )
        // Fire haptic ONLY when crossing onto a new snap target!
        if (snap.snapped && snap.guideTimeUs != lastHapticSnapUs) {
            triggerLightHaptic()
            lastHapticSnapUs = snap.guideTimeUs
        } else if (!snap.snapped) {
            lastHapticSnapUs = null
        }
        _editor.update {
            it.copy(
                playheadUs = snap.timeUs,
                isPlaying = false,
                activeSnapGuideUs = snap.guideTimeUs,
            )
        }
    }

    fun endScrub() {
        lastHapticSnapUs = null
        _editor.update { it.copy(activeSnapGuideUs = null) }
    }

    // --- Timeline Editing Actions ---

    fun splitSelectedClip() {
        val state = _editor.value
        val target = state.selectedClip
            ?: TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
            ?: return
        val oldIds = state.clips.map { it.id }.toSet()
        val nextClips = TimelineEngine.splitClip(state.clips, target.id, state.playheadUs)
        if (nextClips === state.clips) {
            showToast("Geser playhead ke tengah klip untuk memotong.")
            return
        }
        val rightClip = nextClips.firstOrNull { it.id !in oldIds }
        val firstDur = (state.playheadUs - target.startUs).coerceAtLeast(0L)
        val nextKeyframes = state.keyframes.mapNotNull { kf ->
            if (kf.clipId != target.id) {
                kf
            } else if (kf.localUs < firstDur) {
                kf
            } else if (rightClip != null) {
                kf.copy(clipId = rightClip.id, localUs = (kf.localUs - firstDur).coerceIn(0L, rightClip.durationUs))
            } else {
                null
            }
        }
        triggerLightHaptic()
        mutateTimeline(pushHistory = true) { it.copy(clips = nextClips, keyframes = nextKeyframes) }
    }

    fun deleteSelectedClip() {
        val targetId = _editor.value.selectedClipId ?: return
        mutateTimeline(pushHistory = true) { state ->
            val next = TimelineEngine.deleteClipRipple(state.clips, targetId, ripple = true)
            val nextKfs = state.keyframes.filterNot { it.clipId == targetId }
            state.copy(clips = next, keyframes = nextKfs, selectedClipId = next.firstOrNull()?.id)
        }
    }

    fun duplicateSelectedClip() {
        val targetId = _editor.value.selectedClipId ?: return
        mutateTimeline(pushHistory = true) { state ->
            state.copy(clips = TimelineEngine.duplicateClip(state.clips, targetId))
        }
    }

    fun trimClipEdge(clipId: String, isStartEdge: Boolean, rawTimeUs: Long) {
        val state = _editor.value
        val snap = TimelineEngine.magneticSnap(state.clips, state.markers, rawTimeUs, state.snapping, excludeClipId = clipId)
        val clip = state.clips.firstOrNull { it.id == clipId } ?: return
        val sourceDur = clip.mediaAssetId?.let { state.mediaById[it]?.durationUs }
        val nextClips = TimelineEngine.trimClip(state.clips, clipId, isStartEdge, snap.timeUs, sourceDur)
        val updatedClip = nextClips.firstOrNull { it.id == clipId } ?: clip
        val shiftUs = updatedClip.startUs - clip.startUs
        val nextKeyframes = state.keyframes.mapNotNull { kf ->
            if (kf.clipId != clipId) {
                kf
            } else {
                val shifted = if (isStartEdge) kf.localUs - shiftUs else kf.localUs
                if (shifted in 0L..updatedClip.durationUs) kf.copy(localUs = shifted) else null
            }
        }
        if (snap.snapped) triggerLightHaptic()
        mutateTimeline(pushHistory = true) {
            it.copy(clips = nextClips, keyframes = nextKeyframes, playheadUs = snap.timeUs, activeSnapGuideUs = null)
        }
    }

    fun reorderClip(clipId: String, rawDropStartUs: Long) {
        val state = _editor.value
        val snap = TimelineEngine.magneticSnap(state.clips, state.markers, rawDropStartUs, state.snapping, excludeClipId = clipId)
        val nextClips = TimelineEngine.reorderClipOnTrack(state.clips, clipId, snap.timeUs)
        if (snap.snapped) triggerLightHaptic()
        mutateTimeline(pushHistory = true) { it.copy(clips = nextClips, activeSnapGuideUs = null) }
    }

    fun updateSnapGuide(guideUs: Long?) {
        _editor.update { it.copy(activeSnapGuideUs = guideUs) }
    }

    fun toggleTrackMute(trackId: String) {
        mutateTimeline(pushHistory = true) { state ->
            state.copy(tracks = state.tracks.map { if (it.id == trackId) it.copy(muted = !it.muted) else it })
        }
    }

    fun toggleTrackLock(trackId: String) {
        mutateTimeline(pushHistory = true) { state ->
            state.copy(tracks = state.tracks.map { if (it.id == trackId) it.copy(locked = !it.locked) else it })
        }
    }

    fun addTrack(kind: TrackKind) {
        val proj = _editor.value.project ?: return
        mutateTimeline(pushHistory = true) { state ->
            val newTrack = TrackEntity(
                id = UUID.randomUUID().toString(),
                projectId = proj.id,
                kind = kind.name,
                name = "${kind.labelId} ${state.tracks.count { TrackKind.fromName(it.kind) == kind } + 1}",
                sortIndex = state.tracks.size,
            )
            state.copy(tracks = state.tracks + newTrack)
        }
    }

    fun updateSelectedClip(
        pushHistory: Boolean = true,
        transform: (ClipEntity, StudioParams) -> Pair<ClipEntity, StudioParams>,
    ) {
        val targetId = _editor.value.selectedClipId ?: return
        mutateTimeline(pushHistory = pushHistory) { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == targetId) {
                        val (updatedClip, updatedStudio) = transform(clip, TimelineEngine.parseStudio(clip))
                        updatedClip.copy(studioJson = updatedStudio.toJsonString())
                    } else clip
                }
            )
        }
    }

    fun setClipTransition(clipId: String, kind: TransitionKind, durationUs: Long) {
        mutateTimeline(pushHistory = true) { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == clipId) {
                        val s = TimelineEngine.parseStudio(clip).copy(
                            transitionKind = kind,
                            transitionDurationUs = durationUs,
                        )
                        clip.copy(studioJson = s.toJsonString())
                    } else clip
                }
            )
        }
    }

    fun applyFilterToSelected(filter: FilterPreset) {
        updateSelectedClip { clip, studio ->
            clip to studio.copy(
                filter = filter,
                brightness = filter.brightness,
                contrast = filter.contrast,
                saturation = filter.saturation,
            )
        }
    }

    fun removeBackgroundFromSelectedPhoto() {
        val state = _editor.value
        val proj = state.project ?: return
        val clip = state.selectedClip ?: run {
            showToast("Pilih klip foto terlebih dahulu.")
            return
        }
        val asset = clip.mediaAssetId?.let { state.mediaById[it] } ?: run {
            showToast("Fitur hapus latar hanya untuk klip foto.")
            return
        }
        if (MediaKind.fromName(asset.kind) != MediaKind.IMAGE) {
            showToast("Hapus latar ML Kit saat ini khusus untuk klip foto.")
            return
        }

        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = DanteBackgroundRemover.removeBackground(getApplication(), asset.uri)
                val outFile = result.getOrElse { err ->
                    showToast(err.message ?: "Gagal menghapus latar foto.")
                    return@launch
                }
                val cutoutAsset = try {
                    repo.registerCutoutImageFile(
                        file = outFile,
                        projectId = proj.id,
                        displayName = "${asset.displayName.substringBeforeLast('.')} (Tanpa Latar)",
                        durationUs = asset.durationUs,
                        width = asset.width,
                        height = asset.height,
                    )
                } catch (e: Exception) {
                    runCatching { outFile.delete() }
                    showToast(e.message ?: "Gagal menyimpan hasil hapus latar.")
                    return@launch
                }
                mutateTimeline(pushHistory = true) { s ->
                    s.copy(
                        mediaById = s.mediaById + (cutoutAsset.id to cutoutAsset),
                        clips = s.clips.map { c ->
                            if (c.id == clip.id) c.copy(mediaAssetId = cutoutAsset.id, name = cutoutAsset.displayName) else c
                        },
                    )
                }
                triggerLightHaptic()
                showToast("Latar foto berhasil dihapus.")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addTextOverlay(
        text: String,
        colorHex: String = "#FFFFFF",
        textAnimation: TextAnimationKind = TextAnimationKind.NONE,
    ) {
        val proj = _editor.value.project ?: return
        val content = text.trim().take(200).ifBlank { "Teks Baru" }
        val safeHex = if (colorHex.startsWith("#")) colorHex else "#$colorHex"
        mutateTimeline(pushHistory = true) { state ->
            var tracks = state.tracks
            val textTrack = tracks.firstOrNull { TrackKind.fromName(it.kind) == TrackKind.TEXT }
                ?: TrackEntity(UUID.randomUUID().toString(), proj.id, TrackKind.TEXT.name, "Teks", tracks.size).also { tracks = tracks + it }
            val newClip = ClipEntity(
                id = UUID.randomUUID().toString(),
                trackId = textTrack.id,
                mediaAssetId = null,
                name = content.take(20),
                startUs = state.playheadUs.coerceAtLeast(0L),
                durationUs = 3_000_000L,
                inUs = 0L,
                outUs = 3_000_000L,
                studioJson = StudioParams(
                    textContent = content,
                    textColorHex = safeHex,
                    posX = 0.5f,
                    posY = 0.3f,
                    textAnimation = textAnimation,
                ).toJsonString(),
            )
            state.copy(tracks = tracks, clips = state.clips + newClip, selectedClipId = newClip.id)
        }
        triggerLightHaptic()
        showToast("Teks ditambahkan di playhead.")
    }

    fun transcribeSelectedClipOffline(language: CaptionLanguage, style: CaptionStyle) {
        val state = _editor.value
        val clip = state.selectedClip
            ?: TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
            ?: run {
                showToast("Pilih klip video atau audio yang memiliki suara terlebih dahulu.")
                return
            }
        val asset = clip.mediaAssetId?.let { state.mediaById[it] } ?: run {
            showToast("Klip terpilih bukan video atau audio.")
            return
        }
        if (MediaKind.fromName(asset.kind) == MediaKind.IMAGE) {
            showToast("Klip foto tidak memiliki suara. Pilih klip video atau audio.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _editor.update { it.copy(captionStatus = "Memulai transkripsi offline…") }
            try {
                val res = DanteAutoCaptionEngine.transcribeClipOffline(
                    context = getApplication(),
                    uriString = asset.uri,
                    clipStartTimelineUs = clip.startUs,
                    inUs = clip.inUs,
                    outUs = clip.outUs,
                    clipDurationUs = clip.durationUs,
                    languageCode = language.code,
                    onStatus = { status -> _editor.update { it.copy(captionStatus = status) } },
                )
                res.onSuccess { segments ->
                    addCaptionSegments(segments, style, toastPrefix = "Auto-caption")
                    _editor.update { it.copy(captionStatus = "Berhasil menambahkan ${segments.size} baris caption.") }
                }.onFailure { err ->
                    val msg = err.message ?: "Transkripsi offline gagal."
                    _editor.update { it.copy(captionStatus = msg) }
                    showToast(msg)
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addCaptionSegments(
        segments: List<CaptionSegment>,
        style: CaptionStyle,
        toastPrefix: String = "Caption",
    ) {
        val proj = _editor.value.project ?: return
        if (segments.isEmpty()) return
        mutateTimeline(pushHistory = true) { state ->
            var tracks = state.tracks
            val captionTrack = tracks.firstOrNull {
                TrackKind.fromName(it.kind) == TrackKind.TEXT && it.name.equals("Caption", ignoreCase = true)
            } ?: TrackEntity(
                id = UUID.randomUUID().toString(),
                projectId = proj.id,
                kind = TrackKind.TEXT.name,
                name = "Caption",
                sortIndex = tracks.size,
            ).also { tracks = tracks + it }

            val newClips = segments.map { seg ->
                val dur = (seg.endUs - seg.startUs).coerceAtLeast(TimelineEngine.MIN_CLIP_DURATION_US)
                ClipEntity(
                    id = UUID.randomUUID().toString(),
                    trackId = captionTrack.id,
                    mediaAssetId = null,
                    name = seg.text.take(22),
                    startUs = seg.startUs.coerceAtLeast(0L),
                    durationUs = dur,
                    inUs = 0L,
                    outUs = dur,
                    studioJson = StudioParams(
                        textContent = seg.text,
                        textColorHex = style.textColorHex,
                        textBgHex = style.bgHex,
                        textOutlineHex = style.outlineHex,
                        textSizeSp = style.sizeSp,
                        posX = 0.5f,
                        posY = style.posY,
                    ).toJsonString(),
                )
            }
            state.copy(
                tracks = tracks,
                clips = state.clips + newClips,
                selectedClipId = newClips.firstOrNull()?.id ?: state.selectedClipId,
            )
        }
        triggerLightHaptic()
        showToast("$toastPrefix: ${segments.size} baris ditambahkan.")
    }

    fun detectBeatsOnSelectedClip() {
        val state = _editor.value
        val proj = state.project ?: return
        val clip = state.selectedClip
            ?: TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
            ?: run {
                showToast("Pilih klip audio atau video terlebih dahulu.")
                return
            }
        val asset = clip.mediaAssetId?.let { state.mediaById[it] } ?: run {
            showToast("Klip terpilih tidak memiliki file media.")
            return
        }
        if (MediaKind.fromName(asset.kind) == MediaKind.IMAGE) {
            showToast("Foto tidak memiliki ritme suara. Pilih klip video atau musik.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = DanteAudioAnalyzer.detectBeats(
                    context = getApplication(),
                    uriString = asset.uri,
                    clipStartTimelineUs = clip.startUs,
                    inUs = clip.inUs,
                    outUs = clip.outUs,
                    clipDurationUs = clip.durationUs,
                    speed = clip.speed,
                )
                res.onSuccess { analysis ->
                    mutateTimeline(pushHistory = true) { s ->
                        val cleaned = s.markers.filterNot { it.label.startsWith("Beat ") }
                        val newMarkers = analysis.beatTimelineUs.map { t ->
                            MarkerEntity(
                                id = UUID.randomUUID().toString(),
                                projectId = proj.id,
                                timeUs = t,
                                label = "Beat ${analysis.bpm}",
                            )
                        }
                        s.copy(markers = cleaned + newMarkers)
                    }
                    triggerLightHaptic()
                    showToast("Terdeteksi ${analysis.bpm} BPM • ${analysis.beatTimelineUs.size} penanda beat ditambahkan.")
                }.onFailure { err ->
                    showToast(err.message ?: "Gagal menganalisis beat musik.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun removeSilenceOnSelectedClip() {
        val state = _editor.value
        val clip = state.selectedClip
            ?: TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
            ?: run {
                showToast("Pilih klip video atau suara terlebih dahulu.")
                return
            }
        val asset = clip.mediaAssetId?.let { state.mediaById[it] } ?: run {
            showToast("Klip terpilih tidak memiliki file media.")
            return
        }
        if (MediaKind.fromName(asset.kind) == MediaKind.IMAGE) {
            showToast("Klip foto tidak memiliki jeda suara.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = DanteAudioAnalyzer.detectActiveSpeechRanges(
                    context = getApplication(),
                    uriString = asset.uri,
                    inUs = clip.inUs,
                    outUs = clip.outUs,
                    clipDurationUs = clip.durationUs,
                    speed = clip.speed,
                )
                res.onSuccess { ranges ->
                    val safeSpeed = clip.speed.coerceIn(0.25f, 4f)
                    val totalNewDurUs = ranges.sumOf { ((it.sourceEndUs - it.sourceStartUs) / safeSpeed).toLong() }
                    val savedUs = (clip.durationUs - totalNewDurUs).coerceAtLeast(0L)
                    if (ranges.size == 1 && savedUs < 250_000L) {
                        showToast("Tidak ditemukan jeda hening panjang (>0,5 detik) pada klip ini.")
                        return@onSuccess
                    }
                    mutateTimeline(pushHistory = true) { s ->
                        val others = s.clips.filterNot { it.id == clip.id }
                        var cursor = clip.startUs
                        val replacements = ranges.mapIndexed { idx, rng ->
                            val segDur = ((rng.sourceEndUs - rng.sourceStartUs) / safeSpeed)
                                .toLong()
                                .coerceAtLeast(TimelineEngine.MIN_CLIP_DURATION_US)
                            val c = clip.copy(
                                id = if (idx == 0) clip.id else UUID.randomUUID().toString(),
                                startUs = cursor,
                                durationUs = segDur,
                                inUs = rng.sourceStartUs,
                                outUs = rng.sourceEndUs,
                            )
                            cursor += segDur
                            c
                        }
                        val firstDur = replacements.firstOrNull()?.durationUs ?: clip.durationUs
                        val nextKeyframes = s.keyframes.mapNotNull { kf ->
                            if (kf.clipId != clip.id) kf
                            else if (kf.localUs in 0L..firstDur) kf
                            else null
                        }
                        s.copy(
                            clips = others + replacements,
                            keyframes = nextKeyframes,
                            selectedClipId = replacements.firstOrNull()?.id ?: s.selectedClipId,
                        )
                    }
                    val savedSec = String.format(java.util.Locale.US, "%.1f", savedUs / 1_000_000f)
                    triggerLightHaptic()
                    showToast("Jeda hening dipotong! Hemat ${savedSec} dtk (${ranges.size} segmen aktif).")
                }.onFailure { err ->
                    showToast(err.message ?: "Gagal mendeteksi jeda hening.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updateCaptionClipText(clipId: String, newText: String) {
        val cleaned = newText.trim().take(200)
        if (cleaned.isBlank()) {
            deleteCaptionClip(clipId)
            return
        }
        mutateTimeline(pushHistory = true) { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == clipId) {
                        val s = TimelineEngine.parseStudio(clip).copy(textContent = cleaned)
                        clip.copy(name = cleaned.take(22), studioJson = s.toJsonString())
                    } else clip
                }
            )
        }
    }

    fun deleteCaptionClip(clipId: String) {
        mutateTimeline(pushHistory = true) { state ->
            state.copy(
                clips = state.clips.filterNot { it.id == clipId },
                selectedClipId = if (state.selectedClipId == clipId) null else state.selectedClipId,
            )
        }
        showToast("Baris transkrip dihapus.")
    }

    fun stripFillerWordsFromCaptions() {
        var changedCount = 0
        val textTrackIds = _editor.value.tracks
            .filter { TrackKind.fromName(it.kind) == TrackKind.TEXT }
            .map { it.id }
            .toSet()
        if (textTrackIds.isEmpty()) {
            showToast("Belum ada teks/caption di timeline.")
            return
        }
        mutateTimeline(pushHistory = true) { state ->
            val updated = state.clips.mapNotNull { clip ->
                if (clip.trackId !in textTrackIds) return@mapNotNull clip
                val s = TimelineEngine.parseStudio(clip)
                val raw = s.textContent ?: return@mapNotNull clip
                val cleaned = DanteAutoCaptionEngine.stripFillerWords(raw)
                if (cleaned != raw) changedCount++
                if (cleaned.isBlank()) null
                else clip.copy(
                    name = cleaned.take(22),
                    studioJson = s.copy(textContent = cleaned).toJsonString(),
                )
            }
            state.copy(clips = updated)
        }
        if (changedCount > 0) {
            triggerLightHaptic()
            showToast("Berhasil membersihkan kata pengisi di $changedCount baris.")
        } else {
            showToast("Tidak ditemukan kata pengisi (eh/em/anu/um/uh).")
        }
    }

    fun seekToTimelineUs(timeUs: Long) {
        scrubTo(timeUs)
        endScrub()
    }

    fun synthesizeTtsToTimeline(
        text: String,
        language: TtsLanguage,
        pitch: Float,
        rate: Float,
    ) {
        val proj = _editor.value.project ?: return
        val app = getApplication<Application>()
        val profile = _editor.value.activeVoiceProfile
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val ttsDir = File(app.filesDir, "dante_tts")
                val res = DanteTtsEngine.synthesizeToWav(
                    context = app,
                    text = text,
                    language = language,
                    pitch = pitch,
                    speechRate = rate,
                    outputDir = ttsDir,
                )
                res.onSuccess { synth ->
                    val label = "TTS: ${text.trim().take(18)}"
                    val asset = try {
                        repo.registerAudioFile(synth.file, proj.id, label, synth.durationUs)
                    } catch (e: Exception) {
                        runCatching { synth.file.delete() }
                        showToast(e.message ?: "Gagal menyimpan file audio TTS.")
                        return@onSuccess
                    }
                    val studio = if (profile != null) {
                        StudioParams(eqBandsDb = profile.eqBandsDb, gainDb = profile.gainDb)
                    } else {
                        StudioParams()
                    }
                    mutateTimeline(pushHistory = true) { state ->
                        var tracks = state.tracks
                        val audioTrack = tracks.firstOrNull {
                            TrackKind.fromName(it.kind) == TrackKind.AUDIO && it.name.contains("TTS", ignoreCase = true)
                        } ?: tracks.firstOrNull {
                            TrackKind.fromName(it.kind) == TrackKind.AUDIO
                        } ?: TrackEntity(
                            UUID.randomUUID().toString(),
                            proj.id,
                            TrackKind.AUDIO.name,
                            "Audio TTS",
                            tracks.size,
                        ).also { tracks = tracks + it }
                        val newClip = ClipEntity(
                            id = UUID.randomUUID().toString(),
                            trackId = audioTrack.id,
                            mediaAssetId = asset.id,
                            name = label,
                            startUs = state.playheadUs.coerceAtLeast(0L),
                            durationUs = asset.durationUs,
                            inUs = 0L,
                            outUs = asset.durationUs,
                            studioJson = studio.toJsonString(),
                        )
                        state.copy(
                            tracks = tracks,
                            clips = state.clips + newClip,
                            mediaById = state.mediaById + (asset.id to asset),
                            selectedClipId = newClip.id,
                        )
                    }
                    triggerLightHaptic()
                    val profileNote = if (profile != null) " + profil ${profile.name}" else ""
                    showToast("Audio TTS (${synth.usedLocaleLabel}$profileNote) ditambahkan.")
                }.onFailure { err ->
                    showToast(err.message ?: "Gagal membuat audio TTS.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun analyzeVoiceSampleUri(uri: Uri, name: String) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = DanteTtsEngine.analyzeVoiceSample(getApplication(), uri.toString(), name)
                res.onSuccess { profile ->
                    _editor.update { it.copy(activeVoiceProfile = profile) }
                    triggerLightHaptic()
                    showToast("Profil suara aktif: ~${profile.estimatedPitchHz} Hz (Pitch ${String.format(java.util.Locale.US, "%.2fx", profile.ttsPitchScale)})")
                }.onFailure { err ->
                    showToast(err.message ?: "Gagal menganalisis sampel suara.")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun analyzeVoiceSampleFile(file: File, durationUs: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = DanteTtsEngine.analyzeVoiceSample(getApplication(), Uri.fromFile(file).toString(), "Rekaman ${durationUs / 1_000_000L}d")
                res.onSuccess { profile ->
                    _editor.update { it.copy(activeVoiceProfile = profile) }
                    triggerLightHaptic()
                    showToast("Profil suara aktif: ~${profile.estimatedPitchHz} Hz.")
                }.onFailure { err ->
                    showToast(err.message ?: "Gagal menganalisis rekaman suara.")
                }
            } finally {
                runCatching { file.delete() }
                _isBusy.value = false
            }
        }
    }

    fun clearVoiceProfile() {
        _editor.update { it.copy(activeVoiceProfile = null) }
        showToast("Profil suara dihapus.")
    }

    fun autoAlignClipsToBeats() {
        val state = _editor.value
        val beatTimes = state.markers
            .filter { it.label.startsWith("Beat ") }
            .map { it.timeUs }
            .distinct()
            .sorted()
        if (beatTimes.size < 2) {
            showToast("Deteksi Beat terlebih dahulu agar penanda beat tersedia di timeline.")
            return
        }
        val mainVideoTrack = state.tracks.firstOrNull { TrackKind.fromName(it.kind) == TrackKind.VIDEO } ?: return
        val videoClips = state.clips.filter { it.trackId == mainVideoTrack.id }.sortedBy { it.startUs }
        if (videoClips.size < 2) {
            showToast("Tambahkan minimal 2 klip video/foto untuk disusun ke beat.")
            return
        }
        mutateTimeline(pushHistory = true) { s ->
            val others = s.clips.filterNot { it.trackId == mainVideoTrack.id }
            val snapped = videoClips.mapIndexed { idx, clip ->
                val targetStart = beatTimes.getOrElse(idx) {
                    if (idx == 0) 0L else beatTimes.last() + (idx - beatTimes.lastIndex) * 1_500_000L
                }
                val targetEnd = beatTimes.getOrElse(idx + 1) {
                    targetStart + clip.durationUs.coerceAtLeast(600_000L)
                }
                val desiredDur = (targetEnd - targetStart).coerceAtLeast(TimelineEngine.MIN_CLIP_DURATION_US)
                val safeSpeed = clip.speed.coerceIn(0.25f, 4f)
                val asset = clip.mediaAssetId?.let { s.mediaById[it] }
                val isVideo = asset != null && MediaKind.fromName(asset.kind) == MediaKind.VIDEO && asset.durationUs > 0L
                val maxSourceDur = if (isVideo) (asset!!.durationUs - clip.inUs).coerceAtLeast(TimelineEngine.MIN_CLIP_DURATION_US) else Long.MAX_VALUE
                val clampedDur = if (isVideo) {
                    desiredDur.coerceAtMost((maxSourceDur / safeSpeed).toLong().coerceAtLeast(TimelineEngine.MIN_CLIP_DURATION_US))
                } else desiredDur
                val nextOut = if (isVideo) {
                    (clip.inUs + (clampedDur * safeSpeed).toLong()).coerceAtMost(asset!!.durationUs)
                } else {
                    clip.inUs + (clampedDur * safeSpeed).toLong()
                }
                clip.copy(
                    startUs = targetStart,
                    durationUs = clampedDur,
                    outUs = nextOut,
                )
            }
            s.copy(clips = others + snapped, playheadUs = beatTimes.firstOrNull() ?: s.playheadUs)
        }
        triggerLightHaptic()
        showToast("${videoClips.size} klip diselaraskan ke penanda beat.")
    }

    fun convertLongToShort(targetSeconds: Int = 30) {
        val state = _editor.value
        val proj = state.project ?: return
        val clip = state.selectedClip
            ?: TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
            ?: run {
                showToast("Pilih klip video terlebih dahulu.")
                return
            }
        val asset = clip.mediaAssetId?.let { state.mediaById[it] } ?: return
        if (MediaKind.fromName(asset.kind) == MediaKind.IMAGE) {
            showToast("Fitur Auto-Shorts memerlukan klip video.")
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            try {
                // Switch canvas aspect to vertical 9:16
                repo.updateProjectSpec(proj.id, AspectPreset.RATIO_9_16.width, AspectPreset.RATIO_9_16.height, proj.fpsNum)
                val targetUs = targetSeconds.coerceIn(10, 60) * 1_000_000L
                val highlightRes = DanteAudioAnalyzer.findTopHighlightRange(
                    context = getApplication(),
                    uriString = asset.uri,
                    inUs = clip.inUs,
                    outUs = clip.outUs,
                    clipDurationUs = clip.durationUs,
                    targetDurationUs = targetUs,
                    speed = clip.speed,
                )
                val rng = highlightRes.getOrNull()
                val sameTrackClips = _editor.value.clips.filter { it.trackId == clip.trackId }
                val keepStartUs = if (sameTrackClips.size == 1) 0L else clip.startUs
                var trimmedToHighlight = false
                mutateTimeline(pushHistory = true) { s ->
                    val nextClips = if (rng != null && clip.durationUs > targetUs + 500_000L) {
                        val safeSpeed = clip.speed.coerceIn(0.25f, 4f)
                        val dur = ((rng.sourceEndUs - rng.sourceStartUs) / safeSpeed)
                            .toLong()
                            .coerceAtLeast(1_000_000L)
                        trimmedToHighlight = true
                        s.clips.map { c ->
                            if (c.id == clip.id) c.copy(startUs = keepStartUs, durationUs = dur, inUs = rng.sourceStartUs, outUs = rng.sourceEndUs)
                            else c
                        }
                    } else if (clip.durationUs > targetUs + 500_000L) {
                        val safeSpeed = clip.speed.coerceIn(0.25f, 4f)
                        val newOut = (clip.inUs + (targetUs * safeSpeed).toLong()).coerceAtMost(
                            asset.durationUs.takeIf { it > 0L } ?: (clip.inUs + (targetUs * safeSpeed).toLong())
                        )
                        val dur = ((newOut - clip.inUs) / safeSpeed).toLong().coerceAtLeast(1_000_000L)
                        s.clips.map { c ->
                            if (c.id == clip.id) c.copy(startUs = keepStartUs, durationUs = dur, outUs = newOut)
                            else c
                        }
                    } else s.clips
                    val marker = MarkerEntity(UUID.randomUUID().toString(), proj.id, keepStartUs, "Highlight Short ${targetSeconds}d")
                    s.copy(
                        project = proj.copy(width = AspectPreset.RATIO_9_16.width, height = AspectPreset.RATIO_9_16.height),
                        clips = nextClips,
                        markers = s.markers.filterNot { it.label.startsWith("Highlight Short") } + marker,
                        playheadUs = keepStartUs,
                    )
                }
                triggerLightHaptic()
                if (trimmedToHighlight) {
                    showToast("Auto-Shorts 9:16 selesai! Highlight terbaik (${targetSeconds} dtk) siap diedit.")
                } else if (rng == null && clip.durationUs > targetUs + 500_000L) {
                    showToast("Kanvas diubah ke 9:16 dan dipotong ${targetSeconds} dtk (klip tidak memiliki audio untuk analisis highlight).")
                } else {
                    showToast("Kanvas diubah ke 9:16 untuk Shorts (${TimelineEngine.formatDurationShort(clip.durationUs)}).")
                }
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun toggleLocalRpcServer(enabled: Boolean) {
        if (enabled) {
            localRpcServer.start()
            showToast("Server JSON-RPC lokal diaktifkan di 127.0.0.1:17420.")
        } else {
            localRpcServer.stop()
            showToast("Server JSON-RPC lokal dihentikan.")
        }
    }

    private fun dispatchLocalRpc(method: String, params: JSONObject): JSONObject {
        val state = _editor.value
        return when (method) {
            "ping" -> JSONObject().put("ok", true).put("app", "Dante Cut").put("version", "1.0")
            "project.info" -> JSONObject().apply {
                put("name", state.project?.name ?: "")
                put("width", state.project?.width ?: 1080)
                put("height", state.project?.height ?: 1920)
                put("fps", state.project?.fpsNum ?: 30)
                put("durationUs", state.durationUs)
                put("clipCount", state.clips.size)
                put("trackCount", state.tracks.size)
            }
            "timeline.summary" -> JSONObject().apply {
                put("playheadUs", state.playheadUs)
                put("clips", JSONArray(state.clips.map { c ->
                    JSONObject().put("id", c.id).put("name", c.name).put("startUs", c.startUs).put("durationUs", c.durationUs)
                }))
                put("markers", JSONArray(state.markers.map { m ->
                    JSONObject().put("label", m.label).put("timeUs", m.timeUs)
                }))
            }
            "marker.add" -> {
                if (state.project == null) throw IllegalStateException("Tidak ada proyek yang sedang dibuka.")
                val label = params.optString("label", "Penanda RPC").take(40).ifBlank { "Penanda RPC" }
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) { addMarkerAtPlayhead(label) }
                JSONObject().put("ok", true).put("label", label)
            }
            "clip.addText" -> {
                if (state.project == null) throw IllegalStateException("Tidak ada proyek yang sedang dibuka.")
                val text = params.optString("text", "").take(200)
                val color = params.optString("color", "#FFFFFF").take(9)
                if (text.isBlank()) throw IllegalArgumentException("Parameter 'text' wajib diisi")
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) { addTextOverlay(text, color) }
                JSONObject().put("ok", true).put("text", text)
            }
            "project.setAspect" -> {
                if (state.project == null) throw IllegalStateException("Tidak ada proyek yang sedang dibuka.")
                val aspectStr = params.optString("aspect", "9:16")
                val fps = params.optInt("fps", 30).let { if (it in listOf(24, 30, 60)) it else 30 }
                val aspect = AspectPreset.entries.firstOrNull { it.label == aspectStr } ?: AspectPreset.RATIO_9_16
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) { updateProjectAspectAndFps(aspect, fps) }
                JSONObject().put("ok", true).put("aspect", aspect.label).put("fps", fps)
            }
            "caption.stripFillers" -> {
                if (state.project == null) throw IllegalStateException("Tidak ada proyek yang sedang dibuka.")
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.Main) { stripFillerWordsFromCaptions() }
                JSONObject().put("ok", true)
            }
            "export.status" -> {
                val es = exportState.value
                JSONObject().apply {
                    when (es) {
                        ExportState.Idle -> put("status", "idle")
                        is ExportState.Running -> {
                            put("status", "running")
                            put("progress", es.progress.toDouble())
                            put("message", es.statusText)
                        }
                        is ExportState.Completed -> {
                            put("status", "completed")
                            put("elapsedSec", es.elapsedSec.toDouble())
                        }
                        is ExportState.Cancelled -> put("status", "cancelled")
                        is ExportState.Failed -> {
                            put("status", "failed")
                            put("error", es.error)
                        }
                    }
                }
            }
            else -> throw IllegalArgumentException("Method tidak dikenal: $method")
        }
    }

    fun importSrtFile(uri: Uri, style: CaptionStyle) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val raw = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
                val segments = DanteAutoCaptionEngine.parseSrt(raw)
                if (segments.isEmpty()) {
                    showToast("File .SRT kosong atau format waktu tidak valid.")
                } else {
                    addCaptionSegments(segments, style, toastPrefix = "Impor SRT")
                    _editor.update { it.copy(captionStatus = "Impor selesai: ${segments.size} baris subtitle.") }
                }
            } catch (e: Exception) {
                showToast("Gagal membaca file .SRT: ${e.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportCaptionsToSrt(): String {
        val state = _editor.value
        val textTrackIds = state.tracks
            .filter { TrackKind.fromName(it.kind) == TrackKind.TEXT }
            .map { it.id }
            .toSet()
        val textClips = state.clips.filter { it.trackId in textTrackIds }
        return DanteAutoCaptionEngine.exportSrt(textClips) { clip ->
            TimelineEngine.parseStudio(clip).textContent
        }
    }

    fun addStickerOverlay(sticker: StickerItem) {
        val proj = _editor.value.project ?: return
        mutateTimeline(pushHistory = true) { state ->
            var tracks = state.tracks
            val stickerTrack = tracks.firstOrNull { TrackKind.fromName(it.kind) == TrackKind.STICKER }
                ?: TrackEntity(UUID.randomUUID().toString(), proj.id, TrackKind.STICKER.name, "Stiker", tracks.size).also { tracks = tracks + it }
            val newClip = ClipEntity(
                id = UUID.randomUUID().toString(),
                trackId = stickerTrack.id,
                mediaAssetId = null,
                name = sticker.label,
                startUs = state.playheadUs,
                durationUs = 2_800_000L,
                inUs = 0L,
                outUs = 2_800_000L,
                studioJson = StudioParams(stickerId = sticker.id, posX = 0.5f, posY = 0.45f).toJsonString(),
            )
            state.copy(tracks = tracks, clips = state.clips + newClip, selectedClipId = newClip.id)
        }
    }

    fun moveOverlayClip(clipId: String, posX: Float, posY: Float) {
        mutateTimeline(pushHistory = false) { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == clipId) {
                        val s = TimelineEngine.parseStudio(clip).copy(
                            posX = posX.coerceIn(0.08f, 0.92f),
                            posY = posY.coerceIn(0.08f, 0.92f),
                        )
                        clip.copy(studioJson = s.toJsonString())
                    } else clip
                }
            )
        }
    }

    fun addVoiceOverClip(file: File, durationUs: Long) {
        val proj = _editor.value.project ?: run {
            runCatching { file.delete() }
            return
        }
        viewModelScope.launch {
            val asset = try {
                repo.registerAudioFile(file, proj.id, "Rekaman Suara", durationUs)
            } catch (e: Exception) {
                runCatching { file.delete() }
                showToast(e.message ?: "Gagal menyimpan rekaman suara.")
                return@launch
            }
            mutateTimeline(pushHistory = true) { state ->
                var tracks = state.tracks
                val audioTrack = tracks.firstOrNull { TrackKind.fromName(it.kind) == TrackKind.AUDIO }
                    ?: TrackEntity(UUID.randomUUID().toString(), proj.id, TrackKind.AUDIO.name, "Audio", tracks.size).also { tracks = tracks + it }
                val newClip = ClipEntity(
                    id = UUID.randomUUID().toString(),
                    trackId = audioTrack.id,
                    mediaAssetId = asset.id,
                    name = "Rekaman Suara",
                    startUs = state.playheadUs,
                    durationUs = asset.durationUs,
                    inUs = 0L,
                    outUs = asset.durationUs,
                )
                state.copy(
                    tracks = tracks,
                    clips = state.clips + newClip,
                    mediaById = state.mediaById + (asset.id to asset),
                    selectedClipId = newClip.id,
                )
            }
            showToast("Rekaman suara ditambahkan ke timeline.")
        }
    }

    fun addKeyframeAtPlayhead(property: String = "scale") {
        val state = _editor.value
        val proj = state.project ?: return
        val clip = state.selectedClip ?: run {
            showToast("Pilih klip terlebih dahulu.")
            return
        }
        val localUs = (state.playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
        val studio = TimelineEngine.parseStudio(clip)
        val value = when (property) {
            "posX" -> studio.posX
            "posY" -> studio.posY
            "rotation" -> studio.rotation
            "opacity" -> clip.opacity
            else -> studio.scaleX
        }
        val kf = KeyframeEntity(
            id = UUID.randomUUID().toString(),
            projectId = proj.id,
            clipId = clip.id,
            property = property,
            localUs = localUs,
            value = value,
        )
        mutateTimeline(pushHistory = true) { s ->
            val cleaned = s.keyframes.filterNot {
                it.clipId == clip.id && it.property == property && kotlin.math.abs(it.localUs - localUs) < 40_000L
            }
            s.copy(keyframes = cleaned + kf)
        }
        triggerLightHaptic()
        showToast("Keyframe $property di ${TimelineEngine.formatTimecode(state.playheadUs)}")
    }

    fun addAllKeyframesAtPlayhead() {
        val state = _editor.value
        val proj = state.project ?: return
        val clip = state.selectedClip ?: run {
            showToast("Pilih klip terlebih dahulu.")
            return
        }
        val localUs = (state.playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
        val studio = TimelineEngine.parseStudio(clip)
        val props = listOf(
            "scale" to studio.scaleX,
            "posX" to studio.posX,
            "posY" to studio.posY,
            "rotation" to studio.rotation,
            "opacity" to clip.opacity,
        )
        val newKfs = props.map { (prop, value) ->
            KeyframeEntity(
                id = UUID.randomUUID().toString(),
                projectId = proj.id,
                clipId = clip.id,
                property = prop,
                localUs = localUs,
                value = value,
            )
        }
        mutateTimeline(pushHistory = true) { s ->
            val cleaned = s.keyframes.filterNot {
                it.clipId == clip.id && kotlin.math.abs(it.localUs - localUs) < 40_000L
            }
            s.copy(keyframes = cleaned + newKfs)
        }
        triggerLightHaptic()
        showToast("5 keyframe direkam di ${TimelineEngine.formatTimecode(state.playheadUs)}")
    }

    fun deleteKeyframe(keyframeId: String) {
        mutateTimeline(pushHistory = true) { s ->
            s.copy(keyframes = s.keyframes.filterNot { it.id == keyframeId })
        }
    }

    fun retimeKeyframe(keyframeId: String, newLocalUs: Long) {
        val state = _editor.value
        val existing = state.keyframes.firstOrNull { it.id == keyframeId } ?: return
        val clip = state.clips.firstOrNull { it.id == existing.clipId } ?: return
        val updated = existing.copy(localUs = newLocalUs.coerceIn(0L, clip.durationUs))
        mutateTimeline(pushHistory = true) { s ->
            s.copy(keyframes = s.keyframes.map { if (it.id == keyframeId) updated else it })
        }
    }

    fun updateSpeedCurve(enabled: Boolean, points: List<Float>) {
        val targetId = _editor.value.selectedClipId ?: return
        val safePts = if (points.size >= 2) points.map { it.coerceIn(0.25f, 4f) } else listOf(1f, 1f, 1f, 1f, 1f)
        mutateTimeline(pushHistory = true) { state ->
            state.copy(
                clips = state.clips.map { clip ->
                    if (clip.id == targetId) {
                        val oldStudio = TimelineEngine.parseStudio(clip)
                        val oldAvg = if (oldStudio.speedCurveEnabled) {
                            TimelineEngine.averageSpeed(oldStudio.speedPoints, clip.speed)
                        } else {
                            clip.speed.coerceIn(0.25f, 4f)
                        }
                        val sourceSpan = (clip.durationUs * oldAvg).toLong()
                        val newAvg = if (enabled) TimelineEngine.averageSpeed(safePts, clip.speed) else clip.speed.coerceIn(0.25f, 4f)
                        val nextDur = (sourceSpan / newAvg).toLong().coerceAtLeast(TimelineEngine.MIN_CLIP_DURATION_US)
                        val nextStudio = oldStudio.copy(speedCurveEnabled = enabled, speedPoints = safePts)
                        clip.copy(durationUs = nextDur, studioJson = nextStudio.toJsonString())
                    } else clip
                }
            )
        }
    }

    fun updateProjectAspectAndFps(aspect: AspectPreset, fps: Int) {
        val proj = _editor.value.project ?: return
        viewModelScope.launch {
            repo.updateProjectSpec(proj.id, aspect.width, aspect.height, fps)
            _editor.update {
                it.copy(project = proj.copy(width = aspect.width, height = aspect.height, fpsNum = fps, fpsDen = 1))
            }
            showToast("Kanvas diubah ke ${aspect.label} · ${fps}fps")
        }
    }

    fun addMarkerAtPlayhead(label: String = "Penanda") {
        val proj = _editor.value.project ?: return
        mutateTimeline(pushHistory = true) { state ->
            val m = MarkerEntity(UUID.randomUUID().toString(), proj.id, state.playheadUs, label)
            state.copy(markers = state.markers + m)
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        val cur = _editor.value
        redoStack.addLast(HistoryEntry(cur.tracks, cur.clips, cur.markers, cur.keyframes))
        _editor.update {
            it.copy(
                tracks = prev.tracks,
                clips = prev.clips,
                markers = prev.markers,
                keyframes = prev.keyframes,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleDebouncedSave()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        val cur = _editor.value
        undoStack.addLast(HistoryEntry(cur.tracks, cur.clips, cur.markers, cur.keyframes))
        _editor.update {
            it.copy(
                tracks = next.tracks,
                clips = next.clips,
                markers = next.markers,
                keyframes = next.keyframes,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleDebouncedSave()
    }

    fun startExport(
        resolutionShortSide: Int,
        fps: Int,
        quality: ExportQuality,
        speedMode: ExportSpeedMode = ExportSpeedMode.TURBO,
        codec: ExportVideoCodec = ExportVideoCodec.H264,
    ) {
        if (DanteExportEngine.state.value is ExportState.Running) {
            showToast("Ekspor lain sedang berjalan. Tunggu hingga selesai atau batalkan.")
            return
        }
        val state = _editor.value
        val proj = state.project ?: return
        val app = getApplication<Application>()
        val aspect = AspectPreset.entries.minByOrNull {
            kotlin.math.abs((it.width.toFloat() / it.height) - (proj.width.toFloat() / proj.height))
        } ?: AspectPreset.RATIO_9_16
        val (outW, outH) = aspect.scaledForResolution(resolutionShortSide)
        val jobId = UUID.randomUUID().toString()
        val exportDir = File(app.filesDir, "dante_exports").apply { mkdirs() }
        val outputFile = File(exportDir, "dantecut_${jobId.take(8)}.mp4")

        val jobEntity = ExportJobEntity(
            id = jobId,
            projectId = proj.id,
            projectName = proj.name,
            outputPath = outputFile.absolutePath,
            status = "running",
            resolutionLabel = "${resolutionShortSide}p · ${fps}fps · ${codec.name} · ${speedMode.labelId}",
            message = "Menyiapkan…",
        )
        viewModelScope.launch {
            repo.saveExportJob(jobEntity)
        }
        startExportForegroundService()
        DanteExportEngine.startExport(
            app,
            ExportRequestSpec(
                jobId = jobId,
                projectName = proj.name,
                width = outW,
                height = outH,
                fps = fps,
                videoBitrateBps = quality.bitrateBps,
                codec = codec,
                speedMode = speedMode,
                tracks = state.tracks,
                clips = state.clips,
                keyframes = state.keyframes,
                mediaById = state.mediaById,
                trimAudioToVideo = settings.value.trimAudioToVideo,
                outputFile = outputFile,
            ),
        )
    }

    fun cancelExport() {
        DanteExportEngine.cancelExport()
    }

    fun resetExportState() {
        DanteExportEngine.resetState()
    }

    private fun mutateTimeline(pushHistory: Boolean, transform: (EditorUiState) -> EditorUiState) {
        val cur = _editor.value
        if (pushHistory) {
            undoStack.addLast(HistoryEntry(cur.tracks, cur.clips, cur.markers, cur.keyframes))
            while (undoStack.size > 40) undoStack.removeFirst()
            redoStack.clear()
        }
        _editor.update {
            transform(it).copy(
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
            )
        }
        scheduleDebouncedSave()
    }

    /**
     * FIXES Dante-cut audit bug: debounces SQLite writes by 600ms instead of writing full
     * project snapshot + version row on every single micro-edit!
     */
    private fun scheduleDebouncedSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(600L)
            val s = _editor.value
            val proj = s.project ?: return@launch
            val thumb = s.clips
                .firstOrNull { it.mediaAssetId != null && MediaKind.fromName(s.mediaById[it.mediaAssetId]?.kind ?: "") != MediaKind.AUDIO }
                ?.mediaAssetId?.let { s.mediaById[it]?.uri }
            repo.saveTimelineDebounced(proj.id, s.tracks, s.clips, s.markers, s.keyframes, thumb)
        }
    }

    private fun triggerLightHaptic() {
        if (!settings.value.hapticFeedback) return
        val app = getApplication<Application>()
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(VibrationEffect.createOneShot(12L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(12L)
            }
        }
    }

    private fun startExportForegroundService() {
        val app = getApplication<Application>()
        runCatching {
            val intent = Intent(app, DanteExportService::class.java)
                .putExtra(DanteExportService.EXTRA_TITLE, "Mengekspor video Dante Cut…")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent)
            } else {
                app.startService(intent)
            }
        }
    }

    private fun stopExportForegroundService() {
        val app = getApplication<Application>()
        runCatching {
            app.startService(Intent(app, DanteExportService::class.java).setAction(DanteExportService.ACTION_STOP))
        }
    }

    override fun onCleared() {
        localRpcServer.stop()
        super.onCleared()
    }
}
