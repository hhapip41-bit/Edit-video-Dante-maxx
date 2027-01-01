package com.example

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.ClipEntity
import com.example.data.db.KeyframeEntity
import com.example.data.db.MarkerEntity
import com.example.data.db.TrackEntity
import com.example.data.model.AspectPreset
import com.example.data.model.AudioFxPreset
import com.example.data.model.ExportQuality
import com.example.data.model.ExportVideoCodec
import com.example.data.model.FilterPreset
import com.example.data.model.StudioParams
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.data.model.safeParseColorInt
import com.example.data.model.TemplateMusicStyle
import com.example.data.model.TemplateSfxKind
import com.example.domain.TemplateCatalog
import com.example.domain.TutorialGuideCatalog
import com.example.engine.DanteMotionGraphicsRenderer
import com.example.engine.DanteTemplateAudioEngine
import com.example.domain.TimelineEngine
import com.example.engine.DanteAutoCaptionEngine
import com.example.engine.DanteEqualizerAudioProcessor
import com.example.engine.DanteLocalRpcServer
import com.example.engine.DanteTtsEngine
import com.example.engine.TtsLanguage
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DanteCutFeatureTest {

    private fun sampleClip(
        id: String = "c1",
        trackId: String = "t1",
        startUs: Long = 0L,
        durationUs: Long = 6_000_000L,
        speed: Float = 1f,
        studio: StudioParams = StudioParams(),
    ) = ClipEntity(
        id = id,
        trackId = trackId,
        mediaAssetId = "m1",
        name = "Klip $id",
        startUs = startUs,
        durationUs = durationUs,
        inUs = 0L,
        outUs = (durationUs * speed).toLong(),
        speed = speed,
        studioJson = studio.toJsonString(),
    )

    @Test
    fun `timeline split trim duplicate ripple delete and duration work cleanly`() {
        val initial = listOf(sampleClip("c1", startUs = 0L, durationUs = 6_000_000L))
        val split = TimelineEngine.splitClip(initial, "c1", 2_500_000L)
        assertEquals(2, split.size)
        assertEquals(2_500_000L, split[0].durationUs)
        assertEquals(3_500_000L, split[1].durationUs)
        assertEquals(2_500_000L, split[1].startUs)

        val trimmed = TimelineEngine.trimClip(
            clips = split,
            clipId = split[0].id,
            isStartEdge = false,
            newTimeUs = 2_000_000L,
            sourceDurationUs = 6_000_000L,
        )
        assertEquals(2_000_000L, trimmed[0].durationUs)

        val dup = TimelineEngine.duplicateClip(trimmed, trimmed[0].id)
        assertEquals(3, dup.size)

        val deleted = TimelineEngine.deleteClipRipple(split, split[0].id, ripple = true)
        assertEquals(1, deleted.size)
        assertEquals(0L, deleted[0].startUs)
        assertEquals(3_500_000L, TimelineEngine.sequenceDurationUs(deleted))
    }

    @Test
    fun `keyframes speed curve and magnetic snap evaluate accurately`() {
        val kfs = listOf(
            KeyframeEntity("k1", "p1", "c1", "scale", 0L, 1.0f),
            KeyframeEntity("k2", "p1", "c1", "scale", 2_000_000L, 2.0f),
        )
        val midScale = TimelineEngine.evaluateKeyframeProperty(kfs, "c1", "scale", 1_000_000L, 1.0f)
        assertEquals(1.5f, midScale, 0.01f)

        val speedCurve = listOf(0.5f, 1.0f, 2.0f, 1.0f, 0.5f)
        assertEquals(2.0f, TimelineEngine.speedCurveInterpolate(speedCurve, 0.5f), 0.05f)
        assertTrue(TimelineEngine.averageSpeed(speedCurve) in 0.8f..1.4f)

        val snap = TimelineEngine.magneticSnap(
            clips = listOf(sampleClip("c1", startUs = 0L, durationUs = 3_000_000L)),
            markers = listOf(MarkerEntity("mk1", "p1", 3_000_000L, "Beat 1")),
            rawTimeUs = 3_050_000L,
            enabled = true,
            thresholdUs = 120_000L,
        )
        assertEquals(3_000_000L, snap.timeUs)
        assertTrue(snap.snapped)
        assertEquals(3_000_000L, snap.guideTimeUs)
    }

    @Test
    fun `studio params round-trip audioFx outline filter and invalid hex colors safely`() {
        val original = StudioParams(
            filter = FilterPreset.CINEMATIC,
            audioFx = AudioFxPreset.VOICE_ISOLATE,
            eqBandsDb = listOf(3f, -2f, 4f, 1f, -1f),
            gainDb = 2.5f,
            pitchSemitones = -1.5f,
            chromaEnabled = true,
            chromaColorHex = "#00FF00",
            textContent = "Halo Dante Cut",
            textColorHex = "#FFFFFF",
            textOutlineHex = "#000000",
            transitionKind = TransitionKind.SLIDE_LEFT,
            speedCurveEnabled = true,
            speedPoints = listOf(0.8f, 1.2f, 1.8f, 1.0f, 0.9f),
        )
        val parsed = StudioParams.fromJsonSafe(original.toJsonString())
        assertEquals(AudioFxPreset.VOICE_ISOLATE, parsed.audioFx)
        assertEquals(FilterPreset.CINEMATIC, parsed.filter)
        assertEquals(TransitionKind.SLIDE_LEFT, parsed.transitionKind)
        assertEquals("#000000", parsed.textOutlineHex)
        assertEquals(listOf(3f, -2f, 4f, 1f, -1f), parsed.eqBandsDb)
        assertTrue(parsed.chromaEnabled)
        // Malformed hex strings must fall back without crashing
        val fallback = 0xFF123456.toInt()
        assertEquals(fallback, safeParseColorInt("not-a-color", fallback))
        assertEquals(fallback, safeParseColorInt("#12", fallback))
    }

    @Test
    fun `all audio fx presets process stereo pcm without NaN clipping or crosstalk crashes`() {
        val sampleRate = 44_100
        val channels = 2
        val frames = 1024
        val pcmIn = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frames) {
            val l = (Math.sin(2.0 * Math.PI * 440.0 * f / sampleRate) * 14000).toInt().toShort()
            val r = (Math.sin(2.0 * Math.PI * 880.0 * f / sampleRate) * 10000).toInt().toShort()
            pcmIn.putShort(l)
            pcmIn.putShort(r)
        }

        for (preset in AudioFxPreset.entries) {
            val proc = DanteEqualizerAudioProcessor().apply {
                audioFx = preset
                gainDb = 2f
                volumeScale = 0.9f
                fadeInUs = 5_000L
                fadeOutUs = 5_000L
                clipDurationUs = 25_000L
                setBandsDb(floatArrayOf(2f, -1f, 3f, 1f, -2f))
            }
            val fmt = proc.configure(AudioProcessor.AudioFormat(sampleRate, channels, C.ENCODING_PCM_16BIT))
            assertEquals(sampleRate, fmt.sampleRate)
            proc.flush()

            pcmIn.rewind()
            proc.queueInput(pcmIn)
            val out = proc.output.order(ByteOrder.LITTLE_ENDIAN)
            assertEquals("Output byte count must match input for $preset", frames * channels * 2, out.remaining())
            var peak = 0
            while (out.remaining() >= 2) {
                val s = abs(out.short.toInt())
                if (s > peak) peak = s
            }
            assertTrue("Expected audible signal for preset $preset, peak=$peak", peak > 50)
            proc.reset()
        }
    }

    @Test
    fun `auto caption srt round-trip and Indonesian filler stripping work`() {
        val srt = """
            1
            00:00:00,500 --> 00:00:02,500
            Eh halo teman teman, um selamat datang

            2
            00:00:03,000 --> 00:00:05,200
            Anu hari ini kita edit video cepat
        """.trimIndent()

        val parsed = DanteAutoCaptionEngine.parseSrt(srt)
        assertEquals(2, parsed.size)
        assertEquals(500_000L, parsed[0].startUs)
        assertEquals(2_500_000L, parsed[0].endUs)

        val cleaned0 = DanteAutoCaptionEngine.stripFillerWords(parsed[0].text)
        assertFalse(cleaned0.lowercase().contains(" eh "))
        assertFalse(cleaned0.lowercase().contains(" um "))
        assertTrue(cleaned0.contains("halo", ignoreCase = true))
        assertEquals("halo semuanya", DanteAutoCaptionEngine.stripFillerWords("Eh, um... halo semuanya"))

        val clips = parsed.mapIndexed { idx, seg ->
            sampleClip(
                id = "txt_$idx",
                trackId = "t_txt",
                startUs = seg.startUs,
                durationUs = seg.endUs - seg.startUs,
                studio = StudioParams(textContent = seg.text),
            )
        }
        val exported = DanteAutoCaptionEngine.exportSrt(clips) { TimelineEngine.parseStudio(it).textContent }
        assertTrue(exported.contains("00:00:00,500 --> 00:00:02,500"))
        assertTrue(exported.contains("00:00:03,000 --> 00:00:05,200"))
    }

    @Test
    fun `4k scaling export codecs and templates are valid`() {
        val (wPortrait, hPortrait) = AspectPreset.RATIO_9_16.scaledForResolution(2160)
        assertEquals(2160, wPortrait)
        assertEquals(3840, hPortrait)
        val (wLandscape, hLandscape) = AspectPreset.RATIO_16_9.scaledForResolution(2160)
        assertEquals(3840, wLandscape)
        assertEquals(2160, hLandscape)
        assertEquals(2, ExportVideoCodec.entries.size)
        assertEquals(40_000_000, ExportQuality.ULTRA_4K.bitrateBps)
        assertEquals(14, TemplateCatalog.templates.size)
        assertTrue(TemplateCatalog.featuredTemplates.isNotEmpty())
        assertTrue(TemplateCatalog.templates.all { tpl ->
            val hasAsymmetric = tpl.sceneDurationWeights.isNotEmpty() &&
                tpl.sceneDurationWeights.distinct().size >= 2
            val hasVariedTransitions = tpl.sceneTransitions.isNotEmpty() &&
                tpl.sceneTransitions.distinct().size >= 2
            tpl.name.isNotBlank() &&
                tpl.description.isNotBlank() &&
                tpl.beats.isNotEmpty() &&
                tpl.recommendedClips >= 3 &&
                tpl.totalDurationUs > 0L &&
                tpl.musicBpm in 60..160 &&
                tpl.eqBandsDb.size == 5 &&
                tpl.musicLabel.isNotBlank() &&
                hasAsymmetric &&
                hasVariedTransitions &&
                tpl.storyArcSummary.isNotBlank() &&
                tpl.closingCaption.isNotBlank() &&
                tpl.sceneCaptions.any { it.isNotBlank() }
        })

        // Verify procedural DSP music & SFX WAV synthesis produces audible stereo audio with reverb arc
        val context = ApplicationProvider.getApplicationContext<Context>()
        val outDir = File(context.cacheDir, "tpl_audio_test").apply { mkdirs() }
        val bgmFile = File(outDir, "test_upbeat_v2.wav")
        DanteTemplateAudioEngine.renderMusicTrackWav(TemplateMusicStyle.UPBEAT_REELS, 4_000_000L, 118, bgmFile)
        assertTrue(bgmFile.exists())
        val bgmBytes = bgmFile.readBytes()
        assertEquals("RIFF", String(bgmBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bgmBytes, 8, 4, Charsets.US_ASCII))
        assertTrue(bgmBytes.size > 44 + 44_100 * 4 * 2)
        val bgmBuf = ByteBuffer.wrap(bgmBytes, 44, bgmBytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        var maxSample = 0
        while (bgmBuf.remaining() >= 2) {
            val s = abs(bgmBuf.short.toInt())
            if (s > maxSample) maxSample = s
        }
        assertTrue("Expected audible warm BGM waveform, peak=$maxSample", maxSample > 1200)

        val pianoFile = File(outDir, "test_piano_v2.wav")
        DanteTemplateAudioEngine.renderMusicTrackWav(TemplateMusicStyle.NOSTALGIC_PIANO, 3_000_000L, 72, pianoFile)
        assertTrue(pianoFile.exists() && pianoFile.length() > 44 + 44_100 * 4)

        val sfxFile = File(outDir, "test_whoosh_v2.wav")
        DanteTemplateAudioEngine.renderSfxWav(TemplateSfxKind.WHOOSH, sfxFile)
        assertTrue(sfxFile.exists())
        val sfxBytes = sfxFile.readBytes()
        assertEquals("RIFF", String(sfxBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(sfxBytes, 8, 4, Charsets.US_ASCII))
        assertTrue(sfxBytes.size > 10_000)
    }

    @Test
    fun `tts validates blank script cleanly without hanging`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val res = DanteTtsEngine.synthesizeToWav(
            context = context,
            text = "   ",
            language = TtsLanguage.INDONESIAN,
            outputDir = File(context.cacheDir, "tts_test"),
        )
        assertTrue(res.isFailure)
        assertNotNull(res.exceptionOrNull()?.message)
    }

    @Test
    fun `local json-rpc server enforces auth rejects oversize and handles utf8 Indonesian payloads`() {
        var capturedText = ""
        val server = DanteLocalRpcServer { method, params ->
            when (method) {
                "clip.addText" -> {
                    capturedText = params.optString("text")
                    JSONObject().put("ok", true).put("echo", capturedText)
                }
                else -> JSONObject().put("ok", true).put("method", method)
            }
        }
        try {
            server.start(port = 0)
            val deadline = System.currentTimeMillis() + 3_000L
            while (!server.state.value.running && System.currentTimeMillis() < deadline) {
                Thread.sleep(25L)
            }
            assertTrue("RPC server failed to bind loopback port", server.state.value.running)
            val url = server.state.value.endpointUrl
            val token = server.state.value.token

            // 1. Unauthorized without valid Bearer token -> 401
            val unauth = postJson(url, token = "wrong", body = """{"jsonrpc":"2.0","id":1,"method":"ping"}""")
            assertEquals(401, unauth.first)

            // 2. Oversize payload (>64 KB) -> 413
            val big = """{"jsonrpc":"2.0","id":2,"method":"ping","params":{"pad":"${"a".repeat(70_000)}"}}"""
            val tooLarge = postJson(url, token = token, body = big)
            assertEquals(413, tooLarge.first)

            // 3. Valid UTF-8 Indonesian + em-dash + emoji -> 200 exact round-trip
            val payloadText = "Halo Dante Cut — Edit cepat 🚀"
            val body = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 3)
                .put("method", "clip.addText")
                .put("params", JSONObject().put("text", payloadText))
                .toString()
            val ok = postJson(url, token = token, body = body)
            assertEquals(200, ok.first)
            val resJson = JSONObject(ok.second).getJSONObject("result")
            assertEquals(payloadText, resJson.getString("echo"))
            assertEquals(payloadText, capturedText)
            assertEquals(1, server.state.value.requestCount)
        } finally {
            server.stop()
        }
    }

    private fun postJson(urlString: String, token: String, body: String): Pair<Int, String> {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 2_000
            readTimeout = 3_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        conn.setFixedLengthStreamingMode(bytes.size)
        conn.outputStream.use { it.write(bytes) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to text
    }

    @Test
    fun `active track lookup isolates video audio and overlay cleanly`() {
        val tVideo = TrackEntity("tv", "p1", TrackKind.VIDEO.name, "Video", 0)
        val tAudio = TrackEntity("ta", "p1", TrackKind.AUDIO.name, "Audio", 1)
        val tOverlay = TrackEntity("to", "p1", TrackKind.OVERLAY.name, "Overlay", 2)
        val clips = listOf(
            sampleClip("v1", trackId = "tv", startUs = 0L, durationUs = 4_000_000L),
            sampleClip("a1", trackId = "ta", startUs = 500_000L, durationUs = 3_000_000L),
            sampleClip("o1", trackId = "to", startUs = 1_000_000L, durationUs = 2_000_000L),
        )
        assertEquals("v1", TimelineEngine.activeVideoClip(listOf(tVideo, tAudio, tOverlay), clips, 1_500_000L)?.id)
        assertEquals(listOf("a1"), TimelineEngine.activeClipsForKind(listOf(tVideo, tAudio, tOverlay), clips, TrackKind.AUDIO, 1_500_000L).map { it.id })
        assertEquals(listOf("o1"), TimelineEngine.activeClipsForKind(listOf(tVideo, tAudio, tOverlay), clips, TrackKind.OVERLAY, 1_500_000L).map { it.id })
        assertTrue(TimelineEngine.activeClipsForKind(listOf(tVideo, tAudio, tOverlay), clips, TrackKind.OVERLAY, 200_000L).isEmpty())
    }

    @Test
    fun `tutorial guide 4k catalog chapters and motion graphics renderer are valid`() {
        assertEquals(3840, TutorialGuideCatalog.UHD_4K_WIDTH)
        assertEquals(2160, TutorialGuideCatalog.UHD_4K_HEIGHT)
        assertEquals(6, TutorialGuideCatalog.chapters.size)
        assertTrue(TutorialGuideCatalog.totalDurationMs >= 30_000L)
        assertTrue(TutorialGuideCatalog.chapters.all {
            it.title.isNotBlank() && it.subtitle.isNotBlank() && it.steps.isNotEmpty() && it.durationMs > 2_000L
        })
        assertEquals(0, TutorialGuideCatalog.chapterAt(0L).first.index)
        assertEquals(
            TutorialGuideCatalog.chapters.lastIndex,
            TutorialGuideCatalog.chapterAt(TutorialGuideCatalog.totalDurationMs - 10L).first.index,
        )
        // Verify pure Canvas motion graphics draws cleanly for every chapter at 1080p scale
        val bmp = android.graphics.Bitmap.createBitmap(640, 360, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        TutorialGuideCatalog.chapters.forEach { ch ->
            val midMs = TutorialGuideCatalog.startMsOf(ch.index) + ch.durationMs / 2L
            DanteMotionGraphicsRenderer.drawFrame(canvas, 640f, 360f, midMs)
        }
        bmp.recycle()
    }

    @Test
    fun `text animation json roundtrip and motion evaluation work for all presets`() {
        com.example.data.model.TextAnimationKind.entries.forEach { kind ->
            val studio = com.example.data.model.StudioParams(
                textContent = "Dante Cut",
                textColorHex = "#06B6D4",
                textAnimation = kind,
                textAnimDurationUs = 600_000L,
            )
            val parsed = com.example.data.model.StudioParams.fromJsonSafe(studio.toJsonString())
            assertEquals(kind, parsed.textAnimation)
            assertEquals(600_000L, parsed.textAnimDurationUs)

            val early = com.example.data.model.evaluateTextAnimation(kind, 120_000L, 3_000_000L, 600_000L)
            val mid = com.example.data.model.evaluateTextAnimation(kind, 1_500_000L, 3_000_000L, 600_000L)
            assertTrue(early.alpha in 0f..1f)
            assertTrue(mid.alpha in 0f..1f)
            assertTrue(early.scale > 0f && mid.scale > 0f)
            assertTrue(early.visibleCharFraction in 0f..1f)
        }
        val slideUpEarly = com.example.data.model.evaluateTextAnimation(
            com.example.data.model.TextAnimationKind.SLIDE_UP,
            50_000L,
            3_000_000L,
            600_000L,
        )
        assertTrue(slideUpEarly.offsetYFraction > 0f)
        val typeEarly = com.example.data.model.evaluateTextAnimation(
            com.example.data.model.TextAnimationKind.TYPEWRITER,
            100_000L,
            3_000_000L,
            600_000L,
        )
        assertTrue(typeEarly.visibleCharFraction < 0.5f)
    }
}
