package com.example.data.repo

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.R
import com.example.data.db.ClipEntity
import com.example.data.db.DanteDatabase
import com.example.data.db.ExportJobEntity
import com.example.data.db.KeyframeEntity
import com.example.data.db.MarkerEntity
import com.example.data.db.MediaAssetEntity
import com.example.data.db.ProjectEntity
import com.example.data.db.TrackEntity
import com.example.data.model.MediaKind
import com.example.data.model.StudioParams
import com.example.data.model.TemplateMotionStyle
import com.example.data.model.TemplateMusicStyle
import com.example.data.model.TemplatePreset
import com.example.data.model.TemplateSfxKind
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.domain.TimelineEngine
import com.example.engine.DanteTemplateAudioEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.sin

private val Context.dantePrefs by preferencesDataStore(name = "dante_settings")

data class UserSettings(
    val defaultFps: Int = 30,
    val autoSnap: Boolean = true,
    val hapticFeedback: Boolean = true,
    val trimAudioToVideo: Boolean = true,
)

class DanteRepository(private val context: Context) {
    private val db = DanteDatabase.get(context)
    private val projectDao = db.projectDao()
    private val mediaDao = db.mediaAssetDao()
    private val timelineDao = db.timelineDao()
    private val exportDao = db.exportJobDao()

    // In-memory waveform cache keyed by assetId (fixes TimelineBoard disk re-read storm!)
    private val waveformCache = ConcurrentHashMap<String, List<Float>>()
    private val extractedWaveformIds = ConcurrentHashMap.newKeySet<String>()

    private object PrefKeys {
        val DEFAULT_FPS = intPreferencesKey("default_fps")
        val AUTO_SNAP = booleanPreferencesKey("auto_snap")
        val HAPTIC = booleanPreferencesKey("haptic_feedback")
        val TRIM_AUDIO_TO_VIDEO = booleanPreferencesKey("trim_audio_to_video")
    }

    val projects: Flow<List<ProjectEntity>> = projectDao.observeAll()
    val allMedia: Flow<List<MediaAssetEntity>> = mediaDao.observeAll()
    val recentExports: Flow<List<ExportJobEntity>> = exportDao.observeRecent()

    val settings: Flow<UserSettings> = context.dantePrefs.data.map { prefs ->
        UserSettings(
            defaultFps = prefs[PrefKeys.DEFAULT_FPS] ?: 30,
            autoSnap = prefs[PrefKeys.AUTO_SNAP] ?: true,
            hapticFeedback = prefs[PrefKeys.HAPTIC] ?: true,
            trimAudioToVideo = prefs[PrefKeys.TRIM_AUDIO_TO_VIDEO] ?: true,
        )
    }

    suspend fun updateSettings(transform: (UserSettings) -> UserSettings) {
        context.dantePrefs.edit { prefs ->
            val current = UserSettings(
                defaultFps = prefs[PrefKeys.DEFAULT_FPS] ?: 30,
                autoSnap = prefs[PrefKeys.AUTO_SNAP] ?: true,
                hapticFeedback = prefs[PrefKeys.HAPTIC] ?: true,
                trimAudioToVideo = prefs[PrefKeys.TRIM_AUDIO_TO_VIDEO] ?: true,
            )
            val next = transform(current)
            prefs[PrefKeys.DEFAULT_FPS] = next.defaultFps
            prefs[PrefKeys.AUTO_SNAP] = next.autoSnap
            prefs[PrefKeys.HAPTIC] = next.hapticFeedback
            prefs[PrefKeys.TRIM_AUDIO_TO_VIDEO] = next.trimAudioToVideo
        }
    }

    fun observeTracks(projectId: String): Flow<List<TrackEntity>> = timelineDao.observeTracks(projectId)
    fun observeClips(projectId: String): Flow<List<ClipEntity>> = timelineDao.observeClips(projectId)
    fun observeKeyframes(projectId: String): Flow<List<KeyframeEntity>> = timelineDao.observeKeyframes(projectId)
    fun observeMarkers(projectId: String): Flow<List<MarkerEntity>> = timelineDao.observeMarkers(projectId)
    fun observeProjectMedia(projectId: String): Flow<List<MediaAssetEntity>> = mediaDao.observeForProject(projectId)

    suspend fun getProject(id: String): ProjectEntity? = projectDao.getById(id)
    suspend fun getTracksOnce(projectId: String): List<TrackEntity> = timelineDao.getTracksOnce(projectId)
    suspend fun getClipsOnce(projectId: String): List<ClipEntity> = timelineDao.getClipsOnce(projectId)
    suspend fun getKeyframesOnce(projectId: String): List<KeyframeEntity> = timelineDao.getKeyframesOnce(projectId)
    suspend fun getMarkersOnce(projectId: String): List<MarkerEntity> = timelineDao.getMarkersOnce(projectId)
    suspend fun getAllMediaOnce(): List<MediaAssetEntity> = mediaDao.getAllOnce()

    /**
     * Copies picked URIs into app-private storage (so offline editing never loses permissions)
     * and probes real metadata via MediaMetadataRetriever.
     */
    suspend fun importMediaUris(uris: List<Uri>, projectId: String? = null): List<MediaAssetEntity> =
        withContext(Dispatchers.IO) {
            val mediaDir = File(context.filesDir, "dante_media").apply { mkdirs() }
            val result = mutableListOf<MediaAssetEntity>()
            for (uri in uris) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val displayName = queryDisplayName(uri) ?: "Klip_${System.currentTimeMillis() % 10000}"
                val rawMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                val mime = if (rawMime.isNullOrBlank() || rawMime == "application/octet-stream") {
                    guessMime(displayName.ifBlank { uri.toString() })
                } else {
                    rawMime
                }
                val kind = when {
                    mime.startsWith("audio/") -> MediaKind.AUDIO
                    mime.startsWith("image/") -> MediaKind.IMAGE
                    else -> MediaKind.VIDEO
                }
                val ext = extensionForMime(mime, kind, displayName)
                val localFile = File(mediaDir, "${UUID.randomUUID()}$ext")
                val copiedOk = runCatching {
                    val stream = context.contentResolver.openInputStream(uri) ?: return@runCatching false
                    stream.use { input ->
                        FileOutputStream(localFile).use { output ->
                            input.copyTo(output, bufferSize = 256 * 1024)
                            output.flush()
                        }
                    }
                    localFile.exists() && localFile.length() > 0L
                }.getOrDefault(false)

                val copiedUri = if (copiedOk) {
                    Uri.fromFile(localFile).toString()
                } else {
                    runCatching { localFile.delete() }
                    uri.toString()
                }

                // Skip URI completely if copy failed AND we cannot even open a read descriptor
                if (!copiedOk) {
                    val canRead = runCatching {
                        context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
                    }.getOrDefault(false)
                    if (!canRead) continue
                }

                var durationUs = if (kind == MediaKind.IMAGE) 3_000_000L else 5_000_000L
                var width = 0
                var height = 0
                if (kind != MediaKind.IMAGE) {
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        if (copiedUri.startsWith("file://")) {
                            retriever.setDataSource(Uri.parse(copiedUri).path)
                        } else {
                            val pfd = context.contentResolver.openFileDescriptor(Uri.parse(copiedUri), "r")
                            if (pfd != null) {
                                pfd.use { retriever.setDataSource(it.fileDescriptor) }
                            } else {
                                retriever.setDataSource(context, Uri.parse(copiedUri))
                            }
                        }
                        val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        if (durMs != null && durMs > 0L) durationUs = durMs * 1000L
                        val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        val rawRot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                        val normRot = ((rawRot % 360) + 360) % 360
                        if ((normRot == 90 || normRot == 270) && rawW > 0 && rawH > 0) {
                            width = rawH
                            height = rawW
                        } else {
                            width = rawW
                            height = rawH
                        }
                    }
                    runCatching { retriever.release() }
                }

                result += MediaAssetEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    displayName = displayName,
                    uri = copiedUri,
                    kind = kind.name,
                    durationUs = durationUs.coerceAtLeast(500_000L),
                    width = width,
                    height = height,
                    mimeType = mime,
                )
            }
            if (result.isNotEmpty()) {
                mediaDao.upsertAll(result)
            }
            result
        }

    suspend fun registerAudioFile(file: File, projectId: String, displayName: String, durationUs: Long): MediaAssetEntity {
        val asset = MediaAssetEntity(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            displayName = displayName,
            uri = Uri.fromFile(file).toString(),
            kind = MediaKind.AUDIO.name,
            durationUs = durationUs.coerceAtLeast(500_000L),
            mimeType = if (file.extension.equals("wav", ignoreCase = true)) "audio/wav" else "audio/mp4",
        )
        mediaDao.upsertAll(listOf(asset))
        return asset
    }

    suspend fun registerCutoutImageFile(
        file: File,
        projectId: String,
        displayName: String,
        durationUs: Long,
        width: Int,
        height: Int,
    ): MediaAssetEntity {
        val asset = MediaAssetEntity(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            displayName = displayName,
            uri = Uri.fromFile(file).toString(),
            kind = MediaKind.IMAGE.name,
            durationUs = durationUs.coerceAtLeast(500_000L),
            width = width,
            height = height,
            mimeType = "image/png",
        )
        mediaDao.upsertAll(listOf(asset))
        return asset
    }

    /**
     * Fixes HomeScreen orphan-project bug: creates a project ONLY after media is already selected!
     */
    suspend fun createProjectWithAssets(
        name: String,
        assets: List<MediaAssetEntity>,
        width: Int = 1080,
        height: Int = 1920,
        fps: Int = 30,
        template: TemplatePreset? = null,
    ): ProjectEntity {
        val projectId = UUID.randomUUID().toString()
        val finalWidth = template?.aspect?.width ?: inferAspect(assets).first.takeIf { it > 0 } ?: width
        val finalHeight = template?.aspect?.height ?: inferAspect(assets).second.takeIf { it > 0 } ?: height

        val videoTrackId = UUID.randomUUID().toString()
        val audioTrackId = UUID.randomUUID().toString()
        val textTrackId = UUID.randomUUID().toString()
        val tracks = mutableListOf(
            TrackEntity(id = videoTrackId, projectId = projectId, kind = TrackKind.VIDEO.name, name = "Video Utama", sortIndex = 0),
            TrackEntity(id = audioTrackId, projectId = projectId, kind = TrackKind.AUDIO.name, name = "Audio", sortIndex = 1),
            TrackEntity(id = textTrackId, projectId = projectId, kind = TrackKind.TEXT.name, name = "Teks", sortIndex = 2),
        )

        var cursorUs = 0L
        val clips = mutableListOf<ClipEntity>()
        val audioStudioBase = if (template != null) {
            StudioParams(
                audioFx = template.audioFx,
                eqBandsDb = template.eqBandsDb,
                fadeInUs = template.fadeInUs,
                fadeOutUs = template.fadeOutUs,
            )
        } else {
            StudioParams()
        }

        val visualAssetsCount = assets.count { MediaKind.fromName(it.kind) != MediaKind.AUDIO }.coerceAtLeast(1)
        val keyframes = mutableListOf<KeyframeEntity>()
        val createdAssets = mutableListOf<MediaAssetEntity>()
        // (clipId, startUs, clipDurUs, index)
        val visualClipRecords = mutableListOf<VisualClipRecord>()

        var visualIdx = 0
        for (asset in assets) {
            val kind = MediaKind.fromName(asset.kind)
            if (kind == MediaKind.AUDIO) {
                clips += ClipEntity(
                    id = UUID.randomUUID().toString(),
                    trackId = audioTrackId,
                    mediaAssetId = asset.id,
                    name = asset.displayName,
                    startUs = 0L,
                    durationUs = asset.durationUs,
                    inUs = 0L,
                    outUs = asset.durationUs,
                    studioJson = audioStudioBase.toJsonString(),
                )
            } else {
                val clipDur = template?.durationForSceneUs(visualIdx, visualAssetsCount) ?: asset.durationUs
                val isClimax = template != null && visualAssetsCount >= 3 && visualIdx == ((visualAssetsCount * 2) / 3).coerceAtMost(visualAssetsCount - 2)
                val isOutro = template != null && visualAssetsCount >= 2 && visualIdx == visualAssetsCount - 1
                val clipTransition = template?.transitionForCut(visualIdx, visualAssetsCount) ?: TransitionKind.DISSOLVE
                val transitionDurUs = if (template != null) {
                    val base = when {
                        isOutro -> (clipDur * 0.34f).toLong()
                        isClimax -> (clipDur * 0.20f).toLong()
                        else -> (clipDur * 0.26f).toLong()
                    }
                    base.coerceIn(220_000L, 900_000L)
                } else {
                    450_000L
                }
                val clipSpeed = if (kind == MediaKind.VIDEO && template != null) {
                    when {
                        isOutro -> (template.speedHint * 0.90f).coerceIn(0.65f, 1.5f)
                        isClimax -> (template.speedHint * 1.06f).coerceIn(0.75f, 2.2f)
                        else -> template.speedHint.coerceIn(0.5f, 2.5f)
                    }
                } else {
                    1f
                }
                val clipStudio = if (template != null) {
                    // Subtle emotional color micro-arc: calmer open/outro, richer contrast/warmth at climax
                    val contrastArc = if (isClimax) 0.05f else if (isOutro) -0.03f else 0f
                    val satArc = if (isClimax) 0.06f else if (isOutro) -0.05f else -0.01f
                    val brightArc = if (isOutro) -0.02f else if (isClimax) 0.02f else 0f
                    StudioParams(
                        filter = template.filter,
                        brightness = (template.filter.brightness + brightArc).coerceIn(-0.4f, 0.4f),
                        contrast = (template.filter.contrast + contrastArc).coerceIn(0.7f, 1.6f),
                        saturation = (template.filter.saturation + satArc).coerceIn(0f, 1.8f),
                        transitionKind = clipTransition,
                        transitionDurationUs = transitionDurUs,
                        eqBandsDb = template.eqBandsDb,
                        fadeInUs = if (visualIdx == 0 && template.fadeInUs > 0L) minOf(template.fadeInUs, 550_000L) else 0L,
                        fadeOutUs = if (isOutro && template.fadeOutUs > 0L) minOf(template.fadeOutUs, 950_000L) else 0L,
                        speedCurveEnabled = kind == MediaKind.VIDEO && template.enableSpeedCurve && !isOutro,
                        speedPoints = if (kind == MediaKind.VIDEO && template.enableSpeedCurve && !isOutro) template.speedCurvePreset else listOf(1f, 1f, 1f, 1f, 1f),
                    )
                } else {
                    StudioParams()
                }
                val clipId = UUID.randomUUID().toString()
                clips += ClipEntity(
                    id = clipId,
                    trackId = videoTrackId,
                    mediaAssetId = asset.id,
                    name = asset.displayName,
                    startUs = cursorUs,
                    durationUs = clipDur,
                    inUs = 0L,
                    outUs = if (kind == MediaKind.IMAGE) clipDur else minOf(clipDur, asset.durationUs),
                    speed = clipSpeed,
                    studioJson = clipStudio.toJsonString(),
                )
                visualClipRecords += VisualClipRecord(clipId, cursorUs, clipDur, visualIdx)
                cursorUs += clipDur
                visualIdx++
            }
        }

        val markers = mutableListOf<MarkerEntity>()
        if (template != null && cursorUs > 0L) {
            val totalVisuals = visualClipRecords.size
            val climaxIndex = if (totalVisuals >= 3) ((totalVisuals * 2) / 3).coerceAtMost(totalVisuals - 2) else -1

            // 1. Eased story-role motion keyframes on every visual clip
            for (rec in visualClipRecords) {
                val role = when {
                    rec.index == 0 -> SceneRole.HOOK
                    rec.index == totalVisuals - 1 && totalVisuals > 1 -> SceneRole.OUTRO
                    rec.index == climaxIndex -> SceneRole.CLIMAX
                    else -> SceneRole.STORY
                }
                keyframes += buildTemplateMotionKeyframes(
                    projectId = projectId,
                    clipId = rec.clipId,
                    clipDurUs = rec.durationUs,
                    clipIndex = rec.index,
                    role = role,
                    style = template.motionStyle,
                )
            }

            // 2. Three-act narrative captions across ALL scenes (Hook -> Mid-story -> Closing line)
            val firstRec = visualClipRecords.firstOrNull()
            if (firstRec != null) {
                val titleDur = minOf(maxOf(2_000_000L, firstRec.durationUs - 120_000L), cursorUs)
                val titleClipId = UUID.randomUUID().toString()
                clips += ClipEntity(
                    id = titleClipId,
                    trackId = textTrackId,
                    mediaAssetId = null,
                    name = template.titleOverlay,
                    startUs = 0L,
                    durationUs = titleDur,
                    inUs = 0L,
                    outUs = titleDur,
                    studioJson = StudioParams(
                        textContent = template.titleOverlay,
                        textSizeSp = 27f,
                        textColorHex = template.textColorHex,
                        textBgHex = template.textBgHex,
                        textOutlineHex = template.textOutlineHex,
                        posX = 0.5f,
                        posY = 0.24f,
                    ).toJsonString(),
                )
                val fadeDur = minOf(420_000L, titleDur / 3L)
                keyframes += listOf(
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "opacity", 0L, 0f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "opacity", fadeDur, 1f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "opacity", (titleDur - fadeDur).coerceAtLeast(fadeDur), 1f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "opacity", titleDur, 0f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "scale", 0L, 0.90f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "scale", fadeDur, 1.0f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "posY", 0L, 0.26f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, titleClipId, "posY", fadeDur, 0.24f),
                )

                if (template.subtitleOverlay.isNotBlank() && titleDur >= 1_200_000L) {
                    val subStart = minOf(380_000L, titleDur / 5L)
                    val subDur = (titleDur - subStart).coerceAtLeast(900_000L).coerceAtMost(cursorUs - subStart)
                    val subClipId = UUID.randomUUID().toString()
                    clips += ClipEntity(
                        id = subClipId,
                        trackId = textTrackId,
                        mediaAssetId = null,
                        name = template.subtitleOverlay,
                        startUs = subStart,
                        durationUs = subDur,
                        inUs = 0L,
                        outUs = subDur,
                        studioJson = StudioParams(
                            textContent = template.subtitleOverlay,
                            textSizeSp = 16f,
                            textColorHex = "#EDF0F5",
                            textBgHex = "#800D0E11",
                            textOutlineHex = null,
                            posX = 0.5f,
                            posY = 0.78f,
                        ).toJsonString(),
                    )
                    val subFade = minOf(340_000L, subDur / 3L)
                    keyframes += listOf(
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, subClipId, "opacity", 0L, 0f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, subClipId, "opacity", subFade, 1f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, subClipId, "opacity", (subDur - subFade).coerceAtLeast(subFade), 1f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, subClipId, "opacity", subDur, 0f),
                    )
                }
            }

            // Story captions on middle & closing scenes
            for (rec in visualClipRecords.drop(1)) {
                val captionText = template.sceneCaptions.getOrNull(rec.index).orEmpty()
                if (captionText.isBlank()) continue
                val padIn = minOf(220_000L, rec.durationUs / 6L)
                val padOut = minOf(180_000L, rec.durationUs / 7L)
                val capStart = rec.startUs + padIn
                val capDur = (rec.durationUs - padIn - padOut).coerceAtLeast(800_000L).coerceAtMost(cursorUs - capStart)
                if (capDur <= 400_000L) continue
                val isOutroScene = rec.index == totalVisuals - 1
                val capId = UUID.randomUUID().toString()
                clips += ClipEntity(
                    id = capId,
                    trackId = textTrackId,
                    mediaAssetId = null,
                    name = captionText.take(28),
                    startUs = capStart,
                    durationUs = capDur,
                    inUs = 0L,
                    outUs = capDur,
                    studioJson = StudioParams(
                        textContent = captionText,
                        textSizeSp = if (isOutroScene) 19f else 17f,
                        textColorHex = if (isOutroScene) template.textColorHex else "#F8FAFC",
                        textBgHex = if (isOutroScene) template.textBgHex else "#880D0E11",
                        textOutlineHex = template.textOutlineHex,
                        posX = 0.5f,
                        posY = if (isOutroScene) 0.48f else 0.78f,
                    ).toJsonString(),
                )
                val cFade = minOf(340_000L, capDur / 3L)
                keyframes += listOf(
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, capId, "opacity", 0L, 0f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, capId, "opacity", cFade, 1f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, capId, "opacity", (capDur - cFade).coerceAtLeast(cFade), 1f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, capId, "opacity", capDur, 0f),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, capId, "posY", 0L, (if (isOutroScene) 0.50f else 0.80f)),
                    KeyframeEntity(UUID.randomUUID().toString(), projectId, capId, "posY", cFade, (if (isOutroScene) 0.48f else 0.78f)),
                )
            }

            // Gentle resonant closing CTA line on final scene
            val lastRec = visualClipRecords.lastOrNull()
            if (lastRec != null && template.closingCaption.isNotBlank() && totalVisuals >= 2 && lastRec.durationUs >= 1_800_000L) {
                val closeStart = lastRec.startUs + (lastRec.durationUs * 0.42f).toLong()
                val closeDur = (cursorUs - closeStart).coerceAtLeast(900_000L)
                if (closeStart < cursorUs - 400_000L) {
                    val closeId = UUID.randomUUID().toString()
                    clips += ClipEntity(
                        id = closeId,
                        trackId = textTrackId,
                        mediaAssetId = null,
                        name = template.closingCaption.take(28),
                        startUs = closeStart,
                        durationUs = closeDur,
                        inUs = 0L,
                        outUs = closeDur,
                        studioJson = StudioParams(
                            textContent = template.closingCaption,
                            textSizeSp = 15f,
                            textColorHex = "#E2E8F0",
                            textBgHex = "#800D0E11",
                            textOutlineHex = null,
                            posX = 0.5f,
                            posY = 0.66f,
                        ).toJsonString(),
                    )
                    val clFade = minOf(320_000L, closeDur / 3L)
                    keyframes += listOf(
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, closeId, "opacity", 0L, 0f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, closeId, "opacity", clFade, 1f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, closeId, "opacity", (closeDur - clFade).coerceAtLeast(clFade), 1f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, closeId, "opacity", closeDur, 0f),
                    )
                }
            }

            // 3. Warm synthesized background music & emotionally weighted transition SFX
            withContext(Dispatchers.IO) {
                val audioDir = File(context.filesDir, "dante_media").apply { mkdirs() }

                val userHasAudio = assets.any { MediaKind.fromName(it.kind) == MediaKind.AUDIO }
                if (!userHasAudio && template.musicStyle != TemplateMusicStyle.NONE) {
                    val musicFile = File(audioDir, "tpl_bgm_v2_${template.id}_${UUID.randomUUID().toString().take(6)}.wav")
                    runCatching {
                        DanteTemplateAudioEngine.renderMusicTrackWav(
                            style = template.musicStyle,
                            durationUs = cursorUs,
                            bpm = template.musicBpm,
                            outputFile = musicFile,
                        )
                        val musicAsset = MediaAssetEntity(
                            id = UUID.randomUUID().toString(),
                            projectId = projectId,
                            displayName = "${template.musicStyle.labelId} (${template.musicBpm} BPM)",
                            uri = Uri.fromFile(musicFile).toString(),
                            kind = MediaKind.AUDIO.name,
                            durationUs = cursorUs,
                            mimeType = "audio/wav",
                        )
                        createdAssets += musicAsset
                        clips += ClipEntity(
                            id = UUID.randomUUID().toString(),
                            trackId = audioTrackId,
                            mediaAssetId = musicAsset.id,
                            name = musicAsset.displayName,
                            startUs = 0L,
                            durationUs = cursorUs,
                            inUs = 0L,
                            outUs = cursorUs,
                            volume = template.musicVolume.coerceIn(0.15f, 1f),
                            studioJson = StudioParams(
                                eqBandsDb = template.eqBandsDb,
                                fadeInUs = template.fadeInUs,
                                fadeOutUs = template.fadeOutUs,
                            ).toJsonString(),
                        )
                    }
                }

                val needsSfx = template.introSfx != TemplateSfxKind.NONE ||
                    (template.transitionSfx != TemplateSfxKind.NONE && visualClipRecords.size >= 2)
                if (needsSfx) {
                    val sfxTrackId = UUID.randomUUID().toString()
                    tracks += TrackEntity(
                        id = sfxTrackId,
                        projectId = projectId,
                        kind = TrackKind.AUDIO.name,
                        name = "Efek Suara",
                        sortIndex = tracks.size,
                    )
                    val sfxAssetCache = mutableMapOf<TemplateSfxKind, MediaAssetEntity>()
                    fun getOrCreateSfxAsset(kind: TemplateSfxKind): MediaAssetEntity? {
                        if (kind == TemplateSfxKind.NONE) return null
                        sfxAssetCache[kind]?.let { return it }
                        return runCatching {
                            val file = File(audioDir, "tpl_sfx_v2_${kind.name.lowercase()}_${UUID.randomUUID().toString().take(6)}.wav")
                            DanteTemplateAudioEngine.renderSfxWav(kind, file)
                            val asset = MediaAssetEntity(
                                id = UUID.randomUUID().toString(),
                                projectId = projectId,
                                displayName = "SFX ${kind.labelId}",
                                uri = Uri.fromFile(file).toString(),
                                kind = MediaKind.AUDIO.name,
                                durationUs = kind.durationUs.coerceAtLeast(200_000L),
                                mimeType = "audio/wav",
                            )
                            sfxAssetCache[kind] = asset
                            createdAssets += asset
                            asset
                        }.getOrNull()
                    }

                    var lastSfxEndUs = 0L
                    if (template.introSfx != TemplateSfxKind.NONE) {
                        getOrCreateSfxAsset(template.introSfx)?.let { introAsset ->
                            val dur = minOf(introAsset.durationUs, cursorUs)
                            clips += ClipEntity(
                                id = UUID.randomUUID().toString(),
                                trackId = sfxTrackId,
                                mediaAssetId = introAsset.id,
                                name = introAsset.displayName,
                                startUs = 0L,
                                durationUs = dur,
                                inUs = 0L,
                                outUs = dur,
                                volume = (template.sfxVolume * 0.88f).coerceIn(0.18f, 1f),
                                studioJson = StudioParams().toJsonString(),
                            )
                            lastSfxEndUs = dur
                        }
                    }
                    if (template.transitionSfx != TemplateSfxKind.NONE && visualClipRecords.size >= 2) {
                        getOrCreateSfxAsset(template.transitionSfx)?.let { transAsset ->
                            val preOffsetUs = transAsset.durationUs / 3L
                            for (cutIdx in 1 until visualClipRecords.size) {
                                val cutRec = visualClipRecords[cutIdx]
                                val isClimaxCut = cutIdx == climaxIndex
                                val isOutroCut = cutIdx == visualClipRecords.lastIndex
                                // Calm outro cut stays gentler so the emotion can breathe
                                val intensity = when {
                                    isClimaxCut -> 1.0f
                                    isOutroCut -> 0.52f
                                    else -> 0.72f
                                }
                                val cutUs = cutRec.startUs
                                val startUs = (cutUs - preOffsetUs).coerceAtLeast(lastSfxEndUs + 80_000L)
                                if (startUs + 150_000L >= cursorUs) break
                                val dur = minOf(transAsset.durationUs, cursorUs - startUs)
                                clips += ClipEntity(
                                    id = UUID.randomUUID().toString(),
                                    trackId = sfxTrackId,
                                    mediaAssetId = transAsset.id,
                                    name = transAsset.displayName,
                                    startUs = startUs,
                                    durationUs = dur,
                                    inUs = 0L,
                                    outUs = dur,
                                    volume = (template.sfxVolume * intensity).coerceIn(0.18f, 1f),
                                    studioJson = StudioParams().toJsonString(),
                                )
                                lastSfxEndUs = startUs + dur
                            }
                        }
                    }
                }
            }

            // 4. Storyboard beat markers synced to EXACT asymmetric scene starts
            template.beats.forEachIndexed { idx, label ->
                val exactStart = visualClipRecords.getOrNull(idx)?.startUs
                    ?: ((idx.toFloat() / template.beats.size.coerceAtLeast(1)) * cursorUs).toLong()
                val beatTimeUs = exactStart.coerceAtMost((cursorUs - 100_000L).coerceAtLeast(0L))
                markers += MarkerEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    timeUs = beatTimeUs,
                    label = label.take(28),
                )
            }
        }

        val totalDur = TimelineEngine.sequenceDurationUs(clips)
        val thumb = assets.firstOrNull { MediaKind.fromName(it.kind) != MediaKind.AUDIO }?.uri
        val project = ProjectEntity(
            id = projectId,
            name = name,
            width = finalWidth,
            height = finalHeight,
            fpsNum = fps,
            fpsDen = 1,
            durationUs = totalDur,
            thumbnailUri = thumb,
        )
        projectDao.upsert(project)
        val allAssetsToSave = (assets.map { it.copy(projectId = projectId) } + createdAssets)
        if (allAssetsToSave.isNotEmpty()) {
            mediaDao.upsertAll(allAssetsToSave)
        }
        timelineDao.replaceTimeline(projectId, tracks, clips, markers, keyframes)
        return project
    }

    private data class VisualClipRecord(
        val clipId: String,
        val startUs: Long,
        val durationUs: Long,
        val index: Int,
    )

    private enum class SceneRole {
        HOOK,
        STORY,
        CLIMAX,
        OUTRO,
    }

    private fun easeInOutCubic(t: Float): Float =
        if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t
        return 1f - inv * inv * inv
    }

    private fun buildTemplateMotionKeyframes(
        projectId: String,
        clipId: String,
        clipDurUs: Long,
        clipIndex: Int,
        role: SceneRole,
        style: TemplateMotionStyle,
    ): List<KeyframeEntity> {
        if (clipDurUs < 450_000L || style == TemplateMotionStyle.NONE) return emptyList()
        val kfs = mutableListOf<KeyframeEntity>()
        fun addSampled(prop: String, steps: Int = 5, eval: (Float) -> Float) {
            for (s in 0 until steps) {
                val p = s.toFloat() / (steps - 1).coerceAtLeast(1)
                val tUs = (clipDurUs * p).toLong()
                kfs += KeyframeEntity(UUID.randomUUID().toString(), projectId, clipId, prop, tUs, eval(p))
            }
        }

        val dirX = if (clipIndex % 2 == 0) 1f else -1f
        val dirY = if (clipIndex % 3 == 0) -1f else 1f

        when (style) {
            TemplateMotionStyle.NONE -> Unit
            TemplateMotionStyle.KEN_BURNS -> when (role) {
                SceneRole.HOOK -> {
                    addSampled("scale", 5) { p -> 1.11f - 0.08f * easeOutCubic(p) }
                    addSampled("posY", 4) { p -> 0.515f - 0.015f * easeOutCubic(p) }
                }
                SceneRole.CLIMAX -> {
                    addSampled("scale", 5) { p -> 1.02f + 0.12f * easeInOutCubic(p) }
                    addSampled("posX", 4) { p -> 0.5f + dirX * 0.015f * (easeInOutCubic(p) - 0.5f) }
                }
                SceneRole.OUTRO -> {
                    // Calm slow exhale pull-out
                    addSampled("scale", 5) { p -> 1.10f - 0.10f * easeInOutCubic(p) }
                    addSampled("posY", 4) { p -> 0.49f + 0.01f * easeInOutCubic(p) }
                }
                SceneRole.STORY -> {
                    val zoomIn = clipIndex % 2 == 0
                    addSampled("scale", 5) { p ->
                        val e = easeInOutCubic(p)
                        if (zoomIn) 1.01f + 0.09f * e else 1.10f - 0.08f * e
                    }
                    addSampled("posX", 4) { p -> 0.5f + dirX * 0.022f * (easeInOutCubic(p) - 0.5f) }
                    addSampled("posY", 4) { p -> 0.5f + dirY * 0.012f * (easeInOutCubic(p) - 0.5f) }
                }
            }
            TemplateMotionStyle.PUNCH_ZOOM -> when (role) {
                SceneRole.OUTRO -> addSampled("scale", 5) { p -> 1.08f - 0.08f * easeInOutCubic(p) }
                SceneRole.CLIMAX -> addSampled("scale", 6) { p ->
                    when {
                        p < 0.25f -> 1.02f + (p / 0.25f) * 0.17f
                        else -> 1.19f - 0.11f * easeOutCubic((p - 0.25f) / 0.75f)
                    }
                }
                else -> addSampled("scale", 5) { p -> 1.18f - 0.16f * easeOutCubic(p) + 0.04f * p }
            }
            TemplateMotionStyle.SMOOTH_DRIFT -> {
                val baseZoom = if (role == SceneRole.CLIMAX) 1.09f else 1.06f
                val deltaZoom = if (role == SceneRole.OUTRO) -0.05f else 0.06f
                addSampled("scale", 5) { p -> baseZoom + deltaZoom * easeInOutCubic(p) }
                addSampled("posX", 5) { p -> 0.5f + dirX * 0.032f * (easeInOutCubic(p) - 0.5f) }
                addSampled("posY", 4) { p -> 0.5f + dirY * 0.016f * (easeInOutCubic(p) - 0.5f) }
            }
            TemplateMotionStyle.DROP_PULSE -> when (role) {
                SceneRole.HOOK -> addSampled("scale", 5) { p -> 1.01f + 0.08f * easeInOutCubic(p) } // calm anticipation
                SceneRole.OUTRO -> addSampled("scale", 5) { p -> 1.10f - 0.10f * easeInOutCubic(p) } // calm landing
                else -> {
                    val mid = clipDurUs / 2L
                    val q1 = clipDurUs / 4L
                    val q3 = (clipDurUs * 3L) / 4L
                    kfs += listOf(
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, clipId, "scale", 0L, 1.17f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, clipId, "scale", q1, 1.02f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, clipId, "scale", mid, 1.12f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, clipId, "scale", q3, 1.01f),
                        KeyframeEntity(UUID.randomUUID().toString(), projectId, clipId, "scale", clipDurUs, 1.05f),
                    )
                }
            }
        }
        return kfs
    }

    /**
     * Builds a real, editable, playable sample project using bundled template studio artwork
     * so users can test a template's pacing, transitions, overlays, and markers immediately.
     */
    suspend fun createSampleProjectFromTemplate(
        template: TemplatePreset,
        fps: Int = 30,
    ): ProjectEntity = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "dante_media").apply { mkdirs() }
        val primaryKey = template.previewImageKey
        val orderedKeys = (listOf(primaryKey) + listOf("reels", "vlog", "product", "memory", "podcast").filter { it != primaryKey })
        val clipCount = template.recommendedClips.coerceIn(3, 6)
        val assets = mutableListOf<MediaAssetEntity>()
        for (i in 0 until clipCount) {
            val key = orderedKeys[i % orderedKeys.size]
            val resId = drawableForTemplateKey(key)
            val file = File(dir, "sample_${template.id}_${i}_${UUID.randomUUID().toString().take(6)}.jpg")
            context.resources.openRawResource(resId).use { input ->
                file.outputStream().use { out -> input.copyTo(out) }
            }
            val sceneTitle = template.beats.getOrNull(i)?.take(24) ?: "Scene ${i + 1}"
            assets += MediaAssetEntity(
                id = UUID.randomUUID().toString(),
                projectId = "",
                displayName = sceneTitle,
                uri = Uri.fromFile(file).toString(),
                kind = MediaKind.IMAGE.name,
                durationUs = template.durationForSceneUs(i, clipCount),
                width = template.aspect.width,
                height = template.aspect.height,
                mimeType = "image/jpeg",
            )
        }
        createProjectWithAssets(
            name = "${template.name} (Contoh)",
            assets = assets,
            fps = fps,
            template = template,
        )
    }

    private fun drawableForTemplateKey(key: String): Int = when (key) {
        "vlog" -> R.drawable.img_tpl_vlog
        "product" -> R.drawable.img_tpl_product
        "memory" -> R.drawable.img_tpl_memory
        "podcast" -> R.drawable.img_tpl_podcast
        else -> R.drawable.img_tpl_reels
    }

    suspend fun saveTimelineDebounced(
        projectId: String,
        tracks: List<TrackEntity>,
        clips: List<ClipEntity>,
        markers: List<MarkerEntity>,
        keyframes: List<KeyframeEntity>? = null,
        thumbnailUri: String? = null,
    ) {
        timelineDao.replaceTimeline(projectId, tracks, clips, markers, keyframes)
        val dur = TimelineEngine.sequenceDurationUs(clips)
        projectDao.updateMeta(projectId, dur, thumbnailUri)
    }

    suspend fun upsertKeyframe(kf: KeyframeEntity) = timelineDao.upsertKeyframe(kf)
    suspend fun deleteKeyframe(id: String) = timelineDao.deleteKeyframe(id)
    suspend fun renameProject(id: String, name: String) = projectDao.rename(id, name.ifBlank { "Proyek" })
    suspend fun updateProjectSpec(id: String, width: Int, height: Int, fps: Int) =
        projectDao.updateSpec(id, width, height, fps, 1)

    suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        val projectAssets = mediaDao.getForProjectOnce(id)
        for (asset in projectAssets) {
            waveformCache.remove(asset.id)
            extractedWaveformIds.remove(asset.id)
            safeDeleteInternalFile(asset.uri)
        }
        mediaDao.deleteForProject(id)
        projectDao.deleteById(id)
    }

    suspend fun duplicateProject(projectId: String): ProjectEntity? {
        val src = projectDao.getById(projectId) ?: return null
        val newId = UUID.randomUUID().toString()
        val copy = src.copy(
            id = newId,
            name = "${src.name} (Salinan)",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        val tracks = timelineDao.getTracksOnce(projectId)
        val clips = timelineDao.getClipsOnce(projectId)
        val markers = timelineDao.getMarkersOnce(projectId)
        val keyframes = timelineDao.getKeyframesOnce(projectId)
        val trackMap = tracks.associate { it.id to UUID.randomUUID().toString() }
        val newTracks = tracks.map { it.copy(id = trackMap[it.id]!!, projectId = newId) }
        val clipMap = clips.associate { it.id to UUID.randomUUID().toString() }
        val newClips = clips.mapNotNull { clip ->
            val mappedTrack = trackMap[clip.trackId] ?: return@mapNotNull null
            clip.copy(id = clipMap[clip.id]!!, trackId = mappedTrack)
        }
        val newMarkers = markers.map { it.copy(id = UUID.randomUUID().toString(), projectId = newId) }
        val newKeyframes = keyframes.mapNotNull { kf ->
            val mappedClip = clipMap[kf.clipId] ?: return@mapNotNull null
            kf.copy(id = UUID.randomUUID().toString(), projectId = newId, clipId = mappedClip)
        }
        projectDao.upsert(copy)
        timelineDao.replaceTimeline(newId, newTracks, newClips, newMarkers, newKeyframes)
        return copy
    }

    suspend fun deleteMediaAsset(id: String) = withContext(Dispatchers.IO) {
        val existing = mediaDao.getById(id)
        waveformCache.remove(id)
        extractedWaveformIds.remove(id)
        mediaDao.deleteById(id)
        existing?.let { safeDeleteInternalFile(it.uri) }
    }

    private fun safeDeleteInternalFile(uriString: String) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme != "file") return
            val path = uri.path ?: return
            val file = File(path).canonicalFile
            val root = context.filesDir.canonicalFile
            if (file.path.startsWith(root.path + File.separator) && file.exists()) {
                file.delete()
            }
        }
    }

    suspend fun saveExportJob(job: ExportJobEntity) = exportDao.upsert(job)
    suspend fun updateExportJob(id: String, status: String, progress: Float, message: String) =
        exportDao.updateStatus(id, status, progress, message)

    fun getWaveformBars(assetId: String, barCount: Int = 36): List<Float> {
        return waveformCache.getOrPut(assetId) {
            val seed = abs(assetId.hashCode()).coerceAtLeast(1)
            List(barCount) { idx ->
                val phase = (seed % 97) * 0.13 + idx * 0.48
                val base = 0.25f + 0.55f * abs(sin(phase)).toFloat()
                val mod = 0.65f + 0.35f * abs(sin(idx * 1.17 + seed)).toFloat()
                (base * mod).coerceIn(0.12f, 0.98f)
            }
        }
    }

    /**
     * Decodes real PCM amplitude peaks across the media duration using MediaExtractor + MediaCodec.
     * Samples up to [barCount] windows across the timeline so long files finish in tens of milliseconds.
     * Falls back cleanly to deterministic bars if no audio track exists or decode fails.
     */
    suspend fun extractWaveformPeaks(asset: MediaAssetEntity, barCount: Int = 36): Boolean =
        withContext(Dispatchers.IO) {
            if (MediaKind.fromName(asset.kind) == MediaKind.IMAGE) return@withContext false
            if (!extractedWaveformIds.add(asset.id)) return@withContext false

            val peaks = FloatArray(barCount)
            var extractedAny = false
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                val uri = Uri.parse(asset.uri)
                if (asset.uri.startsWith("file://")) {
                    val path = uri.path ?: return@withContext false
                    extractor.setDataSource(path)
                } else {
                    extractor.setDataSource(context, uri, null)
                }

                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val tf = extractor.getTrackFormat(i)
                    val mime = tf.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        format = tf
                        break
                    }
                }
                if (audioTrackIndex < 0 || format == null) return@withContext false

                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext false
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else {
                    asset.durationUs
                }.coerceAtLeast(100_000L)

                extractor.selectTrack(audioTrackIndex)
                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(format, null, null, 0)
                    start()
                }
                val info = MediaCodec.BufferInfo()
                var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    pcmEncoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }

                for (slot in 0 until barCount) {
                    val targetUs = ((slot.toDouble() + 0.5) / barCount.toDouble() * durationUs).toLong()
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()

                    var slotPeak = 0f
                    var inputDone = false
                    var decodedBuffers = 0
                    var attempts = 0
                    while (decodedBuffers < 3 && attempts < 14) {
                        attempts++
                        if (!inputDone) {
                            val inIdx = codec.dequeueInputBuffer(5_000L)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)
                                val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                        if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && codec.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = codec.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        } else if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
                                if (isFloat) {
                                    val fb = outBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                                    val step = (fb.remaining() / 64).coerceAtLeast(1)
                                    var i = 0
                                    while (i < fb.remaining()) {
                                        val v = abs(fb.get(i))
                                        if (v > slotPeak) slotPeak = v
                                        i += step
                                    }
                                } else {
                                    val sb = outBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val step = (sb.remaining() / 64).coerceAtLeast(1)
                                    var i = 0
                                    while (i < sb.remaining()) {
                                        val v = abs(sb.get(i).toInt()) / 32768f
                                        if (v > slotPeak) slotPeak = v
                                        i += step
                                    }
                                }
                                extractedAny = true
                                decodedBuffers++
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                    peaks[slot] = slotPeak
                }
            } catch (_: Exception) {
                return@withContext false
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }

            if (!extractedAny) return@withContext false
            val maxPeak = peaks.maxOrNull()?.takeIf { it > 0.005f } ?: return@withContext false
            waveformCache[asset.id] = peaks.map { p -> (p / maxPeak).coerceIn(0.12f, 0.98f) }
            true
        }

    private fun inferAspect(assets: List<MediaAssetEntity>): Pair<Int, Int> {
        val video = assets.firstOrNull { MediaKind.fromName(it.kind) == MediaKind.VIDEO && it.width > 0 && it.height > 0 }
            ?: return 0 to 0
        val ratio = video.width.toFloat() / video.height.toFloat()
        return when {
            ratio > 1.4f -> 1920 to 1080
            ratio < 0.7f -> 1080 to 1920
            abs(ratio - 1f) < 0.12f -> 1080 to 1080
            else -> 1080 to 1350
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun guessMime(nameOrUri: String): String {
        val lower = nameOrUri.lowercase()
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".ogg") -> "audio/ogg"
            lower.endsWith(".flac") -> "audio/flac"
            lower.endsWith(".aac") -> "audio/aac"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".webm") -> "video/webm"
            else -> "video/mp4"
        }
    }

    private fun extensionForMime(mime: String, kind: MediaKind, displayName: String): String {
        val fromMime = when (mime.lowercase()) {
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/jpeg" -> ".jpg"
            "audio/mpeg" -> ".mp3"
            "audio/wav", "audio/x-wav" -> ".wav"
            "audio/ogg" -> ".ogg"
            "audio/flac" -> ".flac"
            "audio/aac" -> ".aac"
            "audio/mp4", "audio/x-m4a" -> ".m4a"
            "video/webm" -> ".webm"
            "video/quicktime" -> ".mov"
            "video/x-matroska" -> ".mkv"
            else -> null
        }
        if (fromMime != null) return fromMime
        val dotExt = displayName.substringAfterLast('.', "").lowercase()
        if (dotExt.length in 2..4 && dotExt.all { it.isLetterOrDigit() }) return ".$dotExt"
        return when (kind) {
            MediaKind.IMAGE -> ".jpg"
            MediaKind.AUDIO -> ".m4a"
            MediaKind.VIDEO -> ".mp4"
        }
    }
}
