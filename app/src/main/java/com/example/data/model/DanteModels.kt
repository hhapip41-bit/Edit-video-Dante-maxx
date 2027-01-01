package com.example.data.model

import android.graphics.Color as AndroidColor
import org.json.JSONArray
import org.json.JSONObject

enum class TrackKind(val labelId: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    TEXT("Teks"),
    STICKER("Stiker"),
    OVERLAY("Overlay");

    companion object {
        fun fromName(raw: String): TrackKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: VIDEO
    }
}

enum class MediaKind {
    VIDEO, IMAGE, AUDIO;

    companion object {
        fun fromName(raw: String): MediaKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: VIDEO
    }
}

enum class TransitionKind(val labelId: String) {
    NONE("Tanpa"),
    FADE("Pudar"),
    DISSOLVE("Larut"),
    SLIDE_LEFT("Geser Kiri"),
    SLIDE_RIGHT("Geser Kanan"),
    ZOOM_IN("Zoom Masuk"),
    FLASH("Kilat Putih");

    companion object {
        fun fromName(raw: String): TransitionKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class AudioFxPreset(val labelId: String) {
    NORMAL("Normal"),
    VOICE_ISOLATE("Isolasi Vokal"),
    PODCAST("Podcast"),
    TELEPHONE("Telepon"),
    ROBOT("Robot"),
    ECHO("Gema");

    companion object {
        fun fromName(raw: String): AudioFxPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

enum class FilterPreset(val labelId: String, val brightness: Float, val contrast: Float, val saturation: Float) {
    NONE("Asli", 0f, 1f, 1f),
    CINEMATIC("Sinematik", -0.05f, 1.22f, 0.92f),
    WARM("Hangat", 0.04f, 1.08f, 1.2f),
    COOL("Dingin", 0.0f, 1.1f, 0.85f),
    BW("Hitam Putih", 0.0f, 1.28f, 0f),
    NOIR("Noir", -0.10f, 1.48f, 0f),
    VIVID("Tajam", 0.06f, 1.15f, 1.38f),
    RETRO("Retro", -0.03f, 0.96f, 0.72f),
    GOLDEN("Golden Hour", 0.08f, 1.08f, 1.32f),
    CYBERPUNK("Cyberpunk", -0.02f, 1.34f, 1.52f),
    VHS_FADE("VHS Fade", 0.07f, 0.84f, 0.68f),
    TEAL_AMBER("Teal & Amber", -0.04f, 1.26f, 1.18f),
    PASTEL("Pastel", 0.11f, 0.88f, 0.82f),
    MOODY("Drama Gelap", -0.14f, 1.36f, 0.78f);

    companion object {
        fun fromName(raw: String): FilterPreset =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class AspectPreset(val label: String, val width: Int, val height: Int) {
    RATIO_9_16("9:16", 1080, 1920),
    RATIO_16_9("16:9", 1920, 1080),
    RATIO_1_1("1:1", 1080, 1080),
    RATIO_4_5("4:5", 1080, 1350);

    fun scaledForResolution(targetShortSide: Int): Pair<Int, Int> {
        val ratio = width.toFloat() / height.toFloat()
        return if (width >= height) {
            val h = (targetShortSide / 2) * 2
            val w = ((h * ratio).toInt() / 2) * 2
            w to h
        } else {
            val w = (targetShortSide / 2) * 2
            val h = ((w / ratio).toInt() / 2) * 2
            w to h
        }
    }
}

enum class ExportQuality(val labelId: String, val bitrateBps: Int) {
    HEMAT("Hemat", 4_500_000),
    STANDAR("Standar", 8_000_000),
    TINGGI("Tinggi", 14_000_000),
    MAKSIMAL("Maksimal", 24_000_000),
    ULTRA_4K("Ultra 4K", 40_000_000),
}

enum class ExportVideoCodec(val labelId: String, val mimeType: String) {
    H264("H.264 (Kompatibel)", "video/avc"),
    HEVC("H.265 / HEVC (Hemat)", "video/hevc"),
}

enum class ExportSpeedMode(val labelId: String, val subtitle: String) {
    TURBO("Turbo HW", "Prioritas hardware tercepat & smart transmux"),
    SEIMBANG("Seimbang", "Cepat dengan kualitas tajam untuk sosmed"),
    TERBAIK("Kualitas Pro", "Fokus ketajaman & detail warna maksimal"),
}

enum class StickerItem(val id: String, val label: String, val colorHex: String) {
    STAR("bintang", "Bintang", "#F59E0B"),
    BADGE_NEW("lencana", "BARU", "#06B6D4"),
    REC("bingkai-rec", "REC", "#EF4444"),
    HEART("hati", "Hati", "#FF5A7A"),
    SPARK("kilau", "Kilau", "#F4C27A"),
    CHECK("centang", "Centang", "#4ADE80"),
    SUB("subscribe", "FOLLOW", "#EF4444"),
    LIKE("like", "LIKE", "#06B6D4"),
    PRICE("label-harga", "Rp", "#F59E0B"),
    ARROW("panah", "Panah", "#67E8F9"),
}

data class StudioParams(
    val filter: FilterPreset = FilterPreset.NONE,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val rotation: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val posX: Float = 0.5f,
    val posY: Float = 0.5f,
    val eqBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val pitchSemitones: Float = 0f,
    val gainDb: Float = 0f,
    val fadeInUs: Long = 0L,
    val fadeOutUs: Long = 0L,
    val audioFx: AudioFxPreset = AudioFxPreset.NORMAL,
    val transitionKind: TransitionKind = TransitionKind.NONE,
    val transitionDurationUs: Long = 450_000L,
    val speedPoints: List<Float> = listOf(1f, 1f, 1f, 1f, 1f),
    val speedCurveEnabled: Boolean = false,
    val chromaEnabled: Boolean = false,
    val chromaColorHex: String = "#00FF00",
    val chromaSimilarity: Float = 0.28f,
    val chromaSmoothness: Float = 0.12f,
    val chromaSpill: Float = 0.20f,
    val stickerId: String? = null,
    val stickerScale: Float = 1f,
    val stickerRotation: Float = 0f,
    val textContent: String? = null,
    val textColorHex: String = "#FFFFFF",
    val textSizeSp: Float = 24f,
    val textBgHex: String? = "#880A0A0D",
    val textOutlineHex: String? = null,
    val textAnimation: TextAnimationKind = TextAnimationKind.NONE,
    val textAnimDurationUs: Long = 550_000L,
) {
    fun toJsonString(): String = JSONObject().apply {
        put("filter", filter.name)
        put("brightness", brightness.toDouble())
        put("contrast", contrast.toDouble())
        put("saturation", saturation.toDouble())
        put("rotation", rotation.toDouble())
        put("flipH", flipH)
        put("flipV", flipV)
        put("scaleX", scaleX.toDouble())
        put("scaleY", scaleY.toDouble())
        put("posX", posX.toDouble())
        put("posY", posY.toDouble())
        put("eq", JSONArray(eqBandsDb.map { it.toDouble() }))
        put("pitch", pitchSemitones.toDouble())
        put("gainDb", gainDb.toDouble())
        put("fadeInUs", fadeInUs)
        put("fadeOutUs", fadeOutUs)
        put("audioFx", audioFx.name)
        put("transition", transitionKind.name)
        put("transitionDurationUs", transitionDurationUs)
        put("speedPoints", JSONArray(speedPoints.map { it.toDouble() }))
        put("speedCurveEnabled", speedCurveEnabled)
        put("chromaEnabled", chromaEnabled)
        put("chromaColorHex", chromaColorHex)
        put("chromaSimilarity", chromaSimilarity.toDouble())
        put("chromaSmoothness", chromaSmoothness.toDouble())
        put("chromaSpill", chromaSpill.toDouble())
        if (stickerId != null) put("stickerId", stickerId)
        put("stickerScale", stickerScale.toDouble())
        put("stickerRotation", stickerRotation.toDouble())
        if (textContent != null) put("textContent", textContent)
        put("textColorHex", textColorHex)
        put("textSizeSp", textSizeSp.toDouble())
        if (textBgHex != null) put("textBgHex", textBgHex)
        if (textOutlineHex != null) put("textOutlineHex", textOutlineHex)
        put("textAnimation", textAnimation.name)
        put("textAnimDurationUs", textAnimDurationUs)
    }.toString()

    companion object {
        fun fromJsonSafe(raw: String?): StudioParams {
            if (raw.isNullOrBlank()) return StudioParams()
            return runCatching {
                val obj = JSONObject(raw)
                val eqArr = obj.optJSONArray("eq")
                val eq = if (eqArr != null && eqArr.length() == 5) {
                    List(5) { eqArr.optDouble(it, 0.0).toFloat().coerceIn(-12f, 12f) }
                } else {
                    listOf(0f, 0f, 0f, 0f, 0f)
                }
                val speedArr = obj.optJSONArray("speedPoints")
                val speedPts = if (speedArr != null && speedArr.length() >= 2) {
                    List(speedArr.length()) { speedArr.optDouble(it, 1.0).toFloat().coerceIn(0.25f, 4f) }
                } else {
                    listOf(1f, 1f, 1f, 1f, 1f)
                }
                StudioParams(
                    filter = FilterPreset.fromName(obj.optString("filter", "NONE")),
                    brightness = obj.optDouble("brightness", 0.0).toFloat().coerceIn(-1f, 1f),
                    contrast = obj.optDouble("contrast", 1.0).toFloat().coerceIn(0.2f, 2.5f),
                    saturation = obj.optDouble("saturation", 1.0).toFloat().coerceIn(0f, 2.5f),
                    rotation = obj.optDouble("rotation", 0.0).toFloat(),
                    flipH = obj.optBoolean("flipH", false),
                    flipV = obj.optBoolean("flipV", false),
                    scaleX = obj.optDouble("scaleX", 1.0).toFloat().coerceIn(0.2f, 4f),
                    scaleY = obj.optDouble("scaleY", 1.0).toFloat().coerceIn(0.2f, 4f),
                    posX = obj.optDouble("posX", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                    posY = obj.optDouble("posY", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                    eqBandsDb = eq,
                    pitchSemitones = obj.optDouble("pitch", 0.0).toFloat().coerceIn(-12f, 12f),
                    gainDb = obj.optDouble("gainDb", 0.0).toFloat().coerceIn(-18f, 18f),
                    fadeInUs = obj.optLong("fadeInUs", 0L).coerceAtLeast(0L),
                    fadeOutUs = obj.optLong("fadeOutUs", 0L).coerceAtLeast(0L),
                    audioFx = AudioFxPreset.fromName(obj.optString("audioFx", "NORMAL")),
                    transitionKind = TransitionKind.fromName(obj.optString("transition", "NONE")),
                    transitionDurationUs = obj.optLong("transitionDurationUs", 450_000L).coerceIn(100_000L, 2_000_000L),
                    speedPoints = speedPts,
                    speedCurveEnabled = obj.optBoolean("speedCurveEnabled", false),
                    chromaEnabled = obj.optBoolean("chromaEnabled", false),
                    chromaColorHex = obj.optString("chromaColorHex", "#00FF00").ifBlank { "#00FF00" },
                    chromaSimilarity = obj.optDouble("chromaSimilarity", 0.28).toFloat().coerceIn(0.05f, 0.75f),
                    chromaSmoothness = obj.optDouble("chromaSmoothness", 0.12).toFloat().coerceIn(0.01f, 0.45f),
                    chromaSpill = obj.optDouble("chromaSpill", 0.20).toFloat().coerceIn(0f, 1f),
                    stickerId = obj.optString("stickerId").takeIf { it.isNotBlank() },
                    stickerScale = obj.optDouble("stickerScale", 1.0).toFloat().coerceIn(0.4f, 3f),
                    stickerRotation = obj.optDouble("stickerRotation", 0.0).toFloat(),
                    textContent = obj.optString("textContent").takeIf { it.isNotBlank() },
                    textColorHex = obj.optString("textColorHex", "#FFFFFF").ifBlank { "#FFFFFF" },
                    textSizeSp = obj.optDouble("textSizeSp", 24.0).toFloat().coerceIn(12f, 64f),
                    textBgHex = obj.optString("textBgHex").takeIf { it.isNotBlank() },
                    textOutlineHex = obj.optString("textOutlineHex").takeIf { it.isNotBlank() },
                    textAnimation = TextAnimationKind.fromName(obj.optString("textAnimation", "NONE")),
                    textAnimDurationUs = obj.optLong("textAnimDurationUs", 550_000L).coerceIn(200_000L, 1_500_000L),
                )
            }.getOrDefault(StudioParams())
        }
    }
}

enum class TextAnimationKind(val labelId: String) {
    NONE("Statis"),
    FADE("Pudar"),
    POP_IN("Pop Memantul"),
    SLIDE_UP("Naik Halus"),
    SLIDE_LEFT("Geser Kiri"),
    TYPEWRITER("Mesin Tik"),
    PULSE("Denyut"),
    WAVE("Melayang"),
    NEON_GLOW("Kilau Neon"),
    SHAKE("Guncang");

    companion object {
        fun fromName(raw: String): TextAnimationKind =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

data class TextAnimState(
    val alpha: Float = 1f,
    val scale: Float = 1f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f,
    val rotationDeg: Float = 0f,
    val visibleCharFraction: Float = 1f,
    val glowStrength: Float = 0f,
)

fun evaluateTextAnimation(
    kind: TextAnimationKind,
    localUs: Long,
    clipDurationUs: Long,
    animDurationUs: Long = 550_000L,
): TextAnimState {
    if (kind == TextAnimationKind.NONE) return TextAnimState()
    val safeClipDur = clipDurationUs.coerceAtLeast(300_000L)
    val safeAnimDur = animDurationUs.coerceIn(200_000L, (safeClipDur / 2L).coerceAtLeast(200_000L))
    val enterT = (localUs.toFloat() / safeAnimDur.toFloat()).coerceIn(0f, 1f)
    val invEnter = 1f - enterT
    val easeOut = 1f - invEnter * invEnter * invEnter
    val exitWindow = (safeAnimDur * 0.65f).toLong().coerceAtLeast(150_000L)
    val exitAlpha = if (localUs > safeClipDur - exitWindow) {
        ((safeClipDur - localUs).toFloat() / exitWindow.toFloat()).coerceIn(0f, 1f)
    } else {
        1f
    }
    val timeSec = localUs / 1_000_000f

    return when (kind) {
        TextAnimationKind.NONE -> TextAnimState()
        TextAnimationKind.FADE -> TextAnimState(
            alpha = (easeOut * exitAlpha).coerceIn(0f, 1f),
        )
        TextAnimationKind.POP_IN -> {
            // Back-out overshoot bounce for lively social-media pop feel
            val c1 = 1.70158f
            val c3 = c1 + 1f
            val p = enterT - 1f
            val backOut = (1f + c3 * p * p * p + c1 * p * p).coerceIn(0f, 1.3f)
            TextAnimState(
                alpha = (enterT * 3f).coerceIn(0f, 1f) * exitAlpha,
                scale = (0.35f + 0.65f * backOut).coerceIn(0.35f, 1.28f),
            )
        }
        TextAnimationKind.SLIDE_UP -> TextAnimState(
            alpha = (easeOut * exitAlpha).coerceIn(0f, 1f),
            offsetYFraction = (1f - easeOut) * 0.14f,
        )
        TextAnimationKind.SLIDE_LEFT -> TextAnimState(
            alpha = (easeOut * exitAlpha).coerceIn(0f, 1f),
            offsetXFraction = (1f - easeOut) * 0.20f,
        )
        TextAnimationKind.TYPEWRITER -> {
            val typeDur = (safeClipDur * 0.55f).coerceIn(500_000f, 2_200_000f)
            val charProg = (localUs.toFloat() / typeDur).coerceIn(0.05f, 1f)
            TextAnimState(
                alpha = exitAlpha,
                visibleCharFraction = charProg,
            )
        }
        TextAnimationKind.PULSE -> {
            val beat = kotlin.math.sin(timeSec * Math.PI.toFloat() * 2.6f)
            TextAnimState(
                alpha = (easeOut * exitAlpha).coerceIn(0f, 1f),
                scale = 1f + beat * 0.085f,
            )
        }
        TextAnimationKind.WAVE -> {
            val bob = kotlin.math.sin(timeSec * Math.PI.toFloat() * 1.9f)
            val tilt = kotlin.math.cos(timeSec * Math.PI.toFloat() * 1.2f)
            TextAnimState(
                alpha = (easeOut * exitAlpha).coerceIn(0f, 1f),
                offsetYFraction = bob * 0.024f,
                rotationDeg = tilt * 3.5f,
            )
        }
        TextAnimationKind.NEON_GLOW -> {
            val glow = 0.45f + 0.55f * (0.5f + 0.5f * kotlin.math.sin(timeSec * Math.PI.toFloat() * 3.2f))
            TextAnimState(
                alpha = (easeOut * exitAlpha).coerceIn(0f, 1f),
                scale = 0.96f + 0.04f * glow,
                glowStrength = glow,
            )
        }
        TextAnimationKind.SHAKE -> {
            val decay = (1f - (localUs.toFloat() / (safeClipDur.toFloat() * 0.6f))).coerceIn(0.18f, 1f)
            val jx = kotlin.math.sin(timeSec * 38f) * 0.018f * decay
            val jr = kotlin.math.cos(timeSec * 31f) * 4.5f * decay
            TextAnimState(
                alpha = (easeOut * exitAlpha).coerceIn(0f, 1f),
                offsetXFraction = jx,
                rotationDeg = jr,
            )
        }
    }
}

fun safeParseColorInt(hex: String?, fallback: Int = AndroidColor.WHITE): Int {
    if (hex.isNullOrBlank()) return fallback
    return runCatching {
        val normalized = if (hex.startsWith("#")) hex else "#$hex"
        AndroidColor.parseColor(normalized)
    }.getOrDefault(fallback)
}

data class TimelineSnapshot(
    val tracks: List<TrackSnapshot>,
    val clips: List<ClipSnapshot>,
    val markers: List<MarkerSnapshot>,
    val playheadUs: Long,
)

data class TrackSnapshot(
    val id: String,
    val projectId: String,
    val kind: TrackKind,
    val name: String,
    val sortIndex: Int,
    val muted: Boolean = false,
    val locked: Boolean = false,
    val hidden: Boolean = false,
)

data class ClipSnapshot(
    val id: String,
    val trackId: String,
    val mediaAssetId: String?,
    val name: String,
    val startUs: Long,
    val durationUs: Long,
    val inUs: Long,
    val outUs: Long,
    val speed: Float = 1f,
    val opacity: Float = 1f,
    val volume: Float = 1f,
    val studio: StudioParams = StudioParams(),
)

data class MarkerSnapshot(
    val id: String,
    val projectId: String,
    val timeUs: Long,
    val label: String,
)

enum class TemplateMusicStyle(val labelId: String, val mood: String) {
    NONE("Tanpa Musik", "Hening"),
    UPBEAT_REELS("Upbeat Pop", "Energik & Cerah"),
    CINEMATIC_AMBIENT("Ambient Sinematik", "Megah & Hangat"),
    LUXURY_GROOVE("Lo-Fi Produk", "Elegan & Bersih"),
    CYBER_BASS("Cyberpunk Bass", "Neon & Berenergi"),
    NOSTALGIC_PIANO("Piano Kenangan", "Hangat & Emosional"),
    PODCAST_BED("Lo-Fi Talk Bed", "Halus di Bawah Vokal"),
}

enum class TemplateSfxKind(val labelId: String, val durationUs: Long) {
    NONE("Tanpa SFX", 0L),
    WHOOSH("Whoosh Cut", 480_000L),
    IMPACT("Bass Impact", 750_000L),
    SHUTTER("Camera Shutter", 260_000L),
    FLASH_POP("Flash Pop", 320_000L),
    CHIME("Airy Chime", 680_000L),
    RISER("Beat Riser", 950_000L),
}

enum class TemplateMotionStyle(val labelId: String) {
    NONE("Statis"),
    KEN_BURNS("Ken Burns"),
    PUNCH_ZOOM("Punch Zoom"),
    SMOOTH_DRIFT("Smooth Drift"),
    DROP_PULSE("Beat Pulse"),
}

data class TemplatePreset(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val aspect: AspectPreset,
    val filter: FilterPreset,
    val transition: TransitionKind,
    val clipDurationUs: Long,
    val titleOverlay: String,
    val subtitleOverlay: String = "",
    val recommendedClips: Int = 4,
    val accentHex: String = "#22D3EE",
    val isFeatured: Boolean = false,
    val previewImageKey: String = "reels",
    val tags: List<String> = emptyList(),
    val speedHint: Float = 1f,
    val audioFx: AudioFxPreset = AudioFxPreset.NORMAL,
    val textColorHex: String = "#FFFFFF",
    val textBgHex: String? = null,
    val textOutlineHex: String? = "#000000",
    val beats: List<String> = emptyList(),
    val musicStyle: TemplateMusicStyle = TemplateMusicStyle.UPBEAT_REELS,
    val musicBpm: Int = 120,
    val musicVolume: Float = 0.55f,
    val introSfx: TemplateSfxKind = TemplateSfxKind.IMPACT,
    val transitionSfx: TemplateSfxKind = TemplateSfxKind.WHOOSH,
    val sfxVolume: Float = 0.72f,
    val motionStyle: TemplateMotionStyle = TemplateMotionStyle.KEN_BURNS,
    val enableSpeedCurve: Boolean = false,
    val speedCurvePreset: List<Float> = listOf(1f, 1f, 1f, 1f, 1f),
    val eqBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
    val fadeInUs: Long = 350_000L,
    val fadeOutUs: Long = 650_000L,
    val proHighlights: List<String> = emptyList(),
    val sceneDurationWeights: List<Float> = emptyList(),
    val sceneCaptions: List<String> = emptyList(),
    val closingCaption: String = "",
    val sceneTransitions: List<TransitionKind> = emptyList(),
    val storyArcSummary: String = "",
) {
    fun durationForSceneUs(index: Int, totalScenes: Int = recommendedClips): Long {
        val safeTotal = totalScenes.coerceAtLeast(1)
        val weight = if (sceneDurationWeights.isNotEmpty()) {
            sceneDurationWeights.getOrElse(index) {
                val mapped = ((index.toFloat() / safeTotal.toFloat()) * sceneDurationWeights.size).toInt()
                    .coerceIn(0, sceneDurationWeights.lastIndex)
                sceneDurationWeights[mapped]
            }.coerceIn(0.45f, 2.2f)
        } else {
            1f
        }
        return (clipDurationUs * weight).toLong().coerceIn(750_000L, 7_500_000L)
    }

    fun transitionForCut(index: Int, totalScenes: Int = recommendedClips): TransitionKind {
        sceneTransitions.getOrNull(index)?.let { return it }
        return if (index >= totalScenes - 1 && totalScenes > 1) TransitionKind.FADE else transition
    }

    val totalDurationUs: Long
        get() {
            val count = recommendedClips.coerceAtLeast(1)
            return (0 until count).sumOf { durationForSceneUs(it, count) }.coerceAtLeast(clipDurationUs)
        }

    val musicLabel: String
        get() = if (musicStyle == TemplateMusicStyle.NONE) {
            "Tanpa musik latar"
        } else {
            "${musicStyle.labelId} • $musicBpm BPM"
        }
}
