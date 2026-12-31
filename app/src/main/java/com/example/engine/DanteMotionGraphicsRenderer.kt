package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.domain.TutorialChapter
import com.example.domain.TutorialGuideCatalog
import com.example.domain.TutorialSceneKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Photorealistic studio showcase renderer powering both the 60fps live guide player
 * and the real 4K UHD (3840x2160) MP4 export via MediaCodec Surface Canvas.
 *
 * Composites high-resolution studio photography (hero glass filmstrip, Big Sur coast,
 * urban neon reels, studio product, warm golden memory, moody podcast) with realistic
 * 2.5D parallax camera moves, smartphone mockup bezels, tiled photo filmstrip slicing,
 * real photographic LOG vs Teal-Amber split-wipe grading, frosted glass mastering racks,
 * specular anamorphic flares, and authentic cinema vignette/letterbox chrome.
 */
object DanteMotionGraphicsRenderer {
    private const val BG_DARK = 0xFF07090D.toInt()
    private const val SURFACE_GLASS = 0xD9121620.toInt()
    private const val SURFACE_CARD = 0xE6181D29.toInt()
    private const val LINE_GLASS = 0xFF313B4F.toInt()
    private const val TEXT_PRIMARY = 0xFFF8FAFC.toInt()
    private const val TEXT_MUTED = 0xFFCBD5E1.toInt()

    fun drawFrame(
        canvas: Canvas,
        width: Float,
        height: Float,
        globalTimeMs: Long,
        mediaBank: TutorialMediaBank? = null,
    ) {
        if (width <= 2f || height <= 2f) return
        val totalMs = TutorialGuideCatalog.totalDurationMs.coerceAtLeast(1L)
        val clampedMs = globalTimeMs.coerceIn(0L, totalMs)
        val (chapter, localP) = TutorialGuideCatalog.chapterAt(clampedMs)
        val accent = chapter.accentHex.toInt()
        val u = minOf(width / 16f, height / 9f)
        val tSec = clampedMs / 1000f
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Base dark frame
        p.style = Paint.Style.FILL
        p.color = BG_DARK
        canvas.drawRect(0f, 0f, width, height, p)

        // Smooth cross-chapter transition envelope
        val enterP = easeOutCubic((localP / 0.12f).coerceIn(0f, 1f))
        val exitP = if (chapter.index < TutorialGuideCatalog.chapters.lastIndex) {
            1f - easeInCubic(((localP - 0.89f) / 0.11f).coerceIn(0f, 1f))
        } else {
            1f
        }
        val sceneAlpha = (enterP * exitP).coerceIn(0f, 1f)

        // 1. Full-bleed photorealistic moving cinema backdrop unique to each chapter
        drawChapterPhotoBackdrop(canvas, width, height, u, chapter.kind, localP, tSec, accent, sceneAlpha, mediaBank, p)

        // 2. Photorealistic foreground showcase UI + moving real-photo elements
        when (chapter.kind) {
            TutorialSceneKind.INTRO -> drawIntroScene(canvas, width, height, u, localP, tSec, accent, sceneAlpha, mediaBank, p)
            TutorialSceneKind.IMPORT_ASPECT -> drawImportAspectScene(canvas, width, height, u, localP, tSec, accent, sceneAlpha, mediaBank, p)
            TutorialSceneKind.TIMELINE_EDIT -> drawTimelineEditScene(canvas, width, height, u, localP, tSec, accent, sceneAlpha, mediaBank, p)
            TutorialSceneKind.EFFECTS_AUDIO -> drawEffectsAudioScene(canvas, width, height, u, localP, tSec, accent, sceneAlpha, mediaBank, p)
            TutorialSceneKind.TEMPLATES_STORY -> drawTemplatesStoryScene(canvas, width, height, u, localP, tSec, accent, sceneAlpha, mediaBank, p)
            TutorialSceneKind.EXPORT_4K -> drawExport4kScene(canvas, width, height, u, localP, tSec, accent, sceneAlpha, mediaBank, p)
        }

        // 3. Optical 35mm vignette, subtle anamorphic glow & studio HUD chrome
        drawCinemaAtmosphere(canvas, width, height, u, tSec, accent, sceneAlpha, p)
        drawStudioHud(canvas, width, height, u, chapter, clampedMs, totalMs, sceneAlpha, accent, p)
    }

    private fun drawChapterPhotoBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        kind: TutorialSceneKind,
        localP: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        bank: TutorialMediaBank?,
        p: Paint,
    ) {
        val bgBmp = when (kind) {
            TutorialSceneKind.INTRO -> bank?.heroStudio
            TutorialSceneKind.IMPORT_ASPECT -> bank?.vlog
            TutorialSceneKind.TIMELINE_EDIT -> bank?.reels
            TutorialSceneKind.EFFECTS_AUDIO -> bank?.podcast
            TutorialSceneKind.TEMPLATES_STORY -> bank?.memory
            TutorialSceneKind.EXPORT_4K -> {
                val list = bank?.allScenePhotos().orEmpty()
                if (list.isNotEmpty()) list[((localP * list.size).toInt()).coerceIn(0, list.lastIndex)] else bank?.heroStudio
            }
        }
        val dest = RectF(0f, 0f, w, h)
        if (bgBmp != null && !bgBmp.isRecycled) {
            // Smooth subtle horizontal/vertical cinema dolly pan (never jarring zoom-in/zoom-out!)
            val panX = sin(tSec * 0.35f) * 0.035f
            val panY = cos(tSec * 0.28f) * 0.025f
            val filter = if (kind == TutorialSceneKind.INTRO) null else bank?.darkBackdropFilter
            drawBitmapCover(
                canvas = canvas,
                bmp = bgBmp,
                dest = dest,
                panX = panX,
                panY = panY,
                zoom = 1.08f,
                alpha = (if (kind == TutorialSceneKind.INTRO) 0.92f else 0.72f) * alpha,
                colorFilter = filter,
                p = p,
            )
            // Soft dark editorial tint so foreground mockups pop like a real film commercial
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    withAlpha(BG_DARK, if (kind == TutorialSceneKind.INTRO) 0.28f else 0.56f),
                    withAlpha(0xFF0A0F1A.toInt(), if (kind == TutorialSceneKind.INTRO) 0.34f else 0.44f),
                    withAlpha(BG_DARK, 0.72f),
                ),
                null, Shader.TileMode.CLAMP,
            )
            canvas.drawRect(dest, p)
            p.shader = null
        } else {
            // Safe fallback gradient for headless unit tests
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xFF090C12.toInt(), withAlpha(accent, 0.22f), BG_DARK), null, Shader.TileMode.CLAMP)
            canvas.drawRect(dest, p)
            p.shader = null
        }

        // Drifting warm bokeh particles (soft out-of-focus lens depth)
        p.style = Paint.Style.FILL
        for (i in 0 until 14) {
            val bx = ((i * 0.143f + tSec * (0.015f + (i % 3) * 0.008f)) % 1.15f - 0.07f) * w
            val by = ((i * 0.211f + sin(tSec * 0.5f + i * 1.4f) * 0.04f + 1f) % 1f) * h
            val r = u * (0.08f + (i % 4) * 0.09f)
            val c = if (i % 3 == 0) accent else 0xFFFFF7ED.toInt()
            p.shader = RadialGradient(bx, by, r, intArrayOf(withAlpha(c, 0.14f * alpha), withAlpha(c, 0f)), null, Shader.TileMode.CLAMP)
            canvas.drawCircle(bx, by, r, p)
        }
        p.shader = null
    }

    // --- Bab 1: Cinematic Studio Intro over Real 3D Filmstrip Hero ---
    private fun drawIntroScene(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        localP: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        bank: TutorialMediaBank?,
        p: Paint,
    ) {
        val cx = w * 0.58f
        val cy = h * 0.44f

        // Moving diagonal anamorphic cyan light streak across the real 3D filmstrip hero
        val streakX = lerp(-w * 0.2f, w * 1.2f, ((localP * 1.35f) % 1f))
        p.shader = RadialGradient(
            streakX, cy - u * 0.3f, u * 3.8f,
            intArrayOf(withAlpha(accent, 0.30f * alpha), withAlpha(accent, 0f)),
            null, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, cy - u * 0.55f, w, cy + u * 0.15f, p)
        p.shader = null

        // Real Dante Cut glossy app icon card floating with drop shadow
        val iconEnter = easeOutBack((localP / 0.28f).coerceIn(0f, 1f))
        val iconSize = u * 1.65f * iconEnter.coerceIn(0.4f, 1.05f)
        val iconRect = RectF(cx - iconSize * 0.5f, cy - u * 2.05f, cx + iconSize * 0.5f, cy - u * 2.05f + iconSize)
        drawSoftShadow(canvas, iconRect, u * 0.34f, u * 0.26f, 0.65f * alpha, p)
        val iconBmp = bank?.appIcon
        if (iconBmp != null && !iconBmp.isRecycled) {
            drawRoundedPhoto(canvas, iconBmp, iconRect, u * 0.34f, alpha, null, p)
        } else {
            p.style = Paint.Style.FILL
            p.color = withAlpha(accent, alpha)
            canvas.drawRoundRect(iconRect, u * 0.34f, u * 0.34f, p)
        }
        // Specular rim around icon
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.04f
        p.color = withAlpha(TEXT_PRIMARY, 0.55f * alpha)
        canvas.drawRoundRect(iconRect, u * 0.34f, u * 0.34f, p)

        // Crisp flagship title sliding in cleanly over dark negative space
        val textShift = (1f - easeOutCubic((localP / 0.26f).coerceIn(0f, 1f))) * u * 1.4f
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 1.18f
        p.setShadowLayer(u * 0.22f, 0f, u * 0.06f, withAlpha(0xFF000000.toInt(), 0.75f * alpha))
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawText("DANTE CUT", cx - textShift * 0.25f, cy + u * 0.78f, p)
        p.clearShadowLayer()

        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        p.textSize = u * 0.34f
        p.color = withAlpha(accent, alpha)
        canvas.drawText("STUDIO EDITING MOBILE • 4K ULTRA HD", cx + textShift * 0.25f, cy + u * 1.28f, p)

        // 3 glossy real-photo preview pills sliding underneath
        val thumbs = listOfNotNull(bank?.vlog, bank?.product, bank?.reels)
        val thumbLabels = arrayOf("MULTITRACK", "COLOR FILM", "TANPA WATERMARK")
        val cardW = u * 2.55f
        val cardH = u * 0.62f
        val gap = u * 0.26f
        val rowStart = cx - (cardW * 3 + gap * 2) * 0.5f
        val rowY = cy + u * 1.72f
        for (i in 0 until 3) {
            val slide = easeOutBack(((localP - 0.16f - i * 0.08f) / 0.28f).coerceIn(0f, 1f))
            val rx = rowStart + i * (cardW + gap)
            val ry = rowY + (1f - slide.coerceIn(0f, 1f)) * u * 0.7f
            val r = RectF(rx, ry, rx + cardW, ry + cardH)
            drawGlassPanel(canvas, r, u * 0.16f, alpha * slide.coerceIn(0f, 1f), accent, p)
            thumbs.getOrNull(i)?.let { tb ->
                val tr = RectF(r.left + u * 0.10f, r.top + u * 0.09f, r.left + u * 0.72f, r.bottom - u * 0.09f)
                drawRoundedPhoto(canvas, tb, tr, u * 0.09f, alpha * slide.coerceIn(0f, 1f), null, p)
            }
            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.LEFT
            p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            p.textSize = u * 0.19f
            p.color = withAlpha(TEXT_PRIMARY, alpha * slide.coerceIn(0f, 1f))
            canvas.drawText(thumbLabels[i], r.left + u * 0.84f, r.centerY() + u * 0.065f, p)
        }

        // Sleek floating audio waveform bar dancing subtly near the bottom
        val waveY = h - u * 1.85f
        val bars = 36
        val bw = u * 0.08f
        val bgap = u * 0.09f
        val wx0 = cx - (bars * (bw + bgap)) * 0.5f
        for (i in 0 until bars) {
            val env = sin(PI * i / (bars - 1)).toFloat()
            val bh = u * (0.08f + 0.34f * env * (0.35f + 0.65f * abs(sin(tSec * 4.2f + i * 0.45f))))
            val bx = wx0 + i * (bw + bgap)
            p.color = withAlpha(accent, (0.28f + 0.62f * env) * alpha)
            canvas.drawRoundRect(bx, waveY - bh * 0.5f, bx + bw, waveY + bh * 0.5f, bw, bw, p)
        }
    }

    // --- Bab 2: Real Photo Gallery Stack Flying Into Realistic Smartphone Mockup ---
    private fun drawImportAspectScene(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        localP: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        bank: TutorialMediaBank?,
        p: Paint,
    ) {
        val photos = listOf(bank?.reels, bank?.vlog, bank?.product, bank?.memory)
        val durations = arrayOf("00:08", "00:14", "00:11", "00:19")
        val names = arrayOf("Reels Kota", "Pantai Senja", "Produk", "Kenangan")

        // Left: Realistic frosted Gallery Drawer with actual photo cards lifting smoothly
        val drawer = RectF(u * 0.85f, u * 1.45f, w * 0.48f, h - u * 1.95f)
        drawSoftShadow(canvas, drawer, u * 0.24f, u * 0.20f, 0.55f * alpha, p)
        drawGlassPanel(canvas, drawer, u * 0.24f, alpha, accent, p)

        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.LEFT
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.24f
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawText("PILIH MEDIA GALERI", drawer.left + u * 0.34f, drawer.top + u * 0.48f, p)

        val gridPad = u * 0.28f
        val cellGap = u * 0.22f
        val cellW = (drawer.width() - gridPad * 2 - cellGap) * 0.5f
        val cellH = (drawer.height() - u * 0.92f - gridPad - cellGap) * 0.5f

        for (i in 0 until 4) {
            val col = i % 2
            val row = i / 2
            val cx0 = drawer.left + gridPad + col * (cellW + cellGap)
            val cy0 = drawer.top + u * 0.72f + row * (cellH + cellGap)
            val cardRect = RectF(cx0, cy0, cx0 + cellW, cy0 + cellH)
            val pop = easeOutBack(((localP - i * 0.08f) / 0.26f).coerceIn(0f, 1f))
            val isHighlighted = ((localP * 4f).toInt().coerceIn(0, 3)) == i

            canvas.save()
            val lift = if (isHighlighted) -u * 0.12f else 0f
            canvas.translate(0f, (1f - pop.coerceIn(0f, 1f)) * u * 0.5f + lift)
            val bmp = photos[i]
            if (bmp != null && !bmp.isRecycled) {
                drawRoundedPhoto(canvas, bmp, cardRect, u * 0.16f, alpha * pop.coerceIn(0f, 1f), null, p)
            } else {
                p.style = Paint.Style.FILL
                p.color = withAlpha(SURFACE_CARD, alpha)
                canvas.drawRoundRect(cardRect, u * 0.16f, u * 0.16f, p)
            }
            // Subtle bottom photo gradient & duration chip
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(cardRect.left, cardRect.bottom - u * 0.55f, cardRect.left, cardRect.bottom, intArrayOf(Color.TRANSPARENT, 0xCC000000.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(cardRect.left, cardRect.bottom - u * 0.6f, cardRect.right, cardRect.bottom, u * 0.16f, u * 0.16f, p)
            p.shader = null
            p.textSize = u * 0.17f
            p.textAlign = Paint.Align.LEFT
            p.color = withAlpha(TEXT_PRIMARY, alpha)
            canvas.drawText(names[i], cardRect.left + u * 0.14f, cardRect.bottom - u * 0.15f, p)
            p.textAlign = Paint.Align.RIGHT
            p.color = withAlpha(accent, alpha)
            canvas.drawText(durations[i], cardRect.right - u * 0.14f, cardRect.bottom - u * 0.15f, p)

            if (isHighlighted) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = u * 0.055f
                p.color = withAlpha(accent, alpha)
                canvas.drawRoundRect(cardRect, u * 0.16f, u * 0.16f, p)
            }
            canvas.restore()
        }

        // Right: Realistic Smartphone Bezel showing Live Morphing Aspect Ratio with Real Photos!
        val stage = ((localP * 4f).toInt()).coerceIn(0, 3)
        val stageP = (localP * 4f) - stage
        val ratios = floatArrayOf(9f / 16f, 4f / 5f, 1f, 16f / 9f)
        val ratioLabels = arrayOf("9:16 REELS", "4:5 FEED", "1:1 KOTAK", "16:9 YOUTUBE")
        val dimLabels = arrayOf("2160 × 3840", "2160 × 2700", "2160 × 2160", "3840 × 2160")
        val prevRatio = ratios[(stage - 1).coerceAtLeast(0)]
        val smoothRatio = lerp(prevRatio, ratios[stage], easeInOutCubic(stageP.coerceIn(0f, 1f)))

        val phoneCenterX = w * 0.73f
        val phoneCenterY = h * 0.46f
        val maxH = u * 4.55f
        val screenH = if (smoothRatio > 1.25f) maxH * 0.62f else maxH
        val screenW = (screenH * smoothRatio).coerceAtMost(u * 5.2f)
        val screenRect = RectF(phoneCenterX - screenW * 0.5f, phoneCenterY - screenH * 0.5f, phoneCenterX + screenW * 0.5f, phoneCenterY + screenH * 0.5f)
        val bezelPad = u * 0.16f
        val phoneRect = RectF(screenRect.left - bezelPad, screenRect.top - bezelPad, screenRect.right + bezelPad, screenRect.bottom + bezelPad)

        drawSoftShadow(canvas, phoneRect, u * 0.34f, u * 0.28f, 0.72f * alpha, p)
        // Metallic titanium phone body
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(phoneRect.left, phoneRect.top, phoneRect.right, phoneRect.bottom, intArrayOf(0xFF2B3242.toInt(), 0xFF0E1118.toInt(), 0xFF252C3B.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(phoneRect, u * 0.32f, u * 0.32f, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.03f
        p.color = withAlpha(0xFF64748B.toInt(), 0.75f * alpha)
        canvas.drawRoundRect(phoneRect, u * 0.32f, u * 0.32f, p)

        // Real photo preview inside the morphing phone screen!
        val activeBmp = photos[stage]
        if (activeBmp != null && !activeBmp.isRecycled) {
            drawRoundedPhoto(canvas, activeBmp, screenRect, u * 0.22f, alpha, null, p, panX = sin(tSec * 0.7f) * 0.04f)
        }
        // Subtle top glass reflection sheen across phone screen
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(screenRect.left, screenRect.top, screenRect.right, screenRect.centerY(), intArrayOf(withAlpha(TEXT_PRIMARY, 0.14f * alpha), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(screenRect, u * 0.22f, u * 0.22f, p)
        p.shader = null

        // Floating glass ratio readout pill under phone
        val pill = RectF(phoneCenterX - u * 1.95f, phoneRect.bottom + u * 0.18f, phoneCenterX + u * 1.95f, phoneRect.bottom + u * 0.74f)
        drawGlassPanel(canvas, pill, u * 0.28f, alpha, accent, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.23f
        p.color = withAlpha(accent, alpha)
        canvas.drawText("${ratioLabels[stage]}  •  ${dimLabels[stage]}", phoneCenterX, pill.centerY() + u * 0.08f, p)
    }

    // --- Bab 3: Real Video Monitor + Multi-Track Photo Filmstrip Slicing & Keyframe Curve ---
    private fun drawTimelineEditScene(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        localP: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        bank: TutorialMediaBank?,
        p: Paint,
    ) {
        // Top: Realistic studio preview monitor showing actual moving film footage
        val monRect = RectF(w * 0.24f, u * 1.25f, w * 0.76f, h * 0.50f)
        drawSoftShadow(canvas, monRect, u * 0.20f, u * 0.20f, 0.65f * alpha, p)
        val previewBmp = if (localP < 0.48f) bank?.vlog else bank?.reels
        if (previewBmp != null && !previewBmp.isRecycled) {
            // Smooth camera pan matching the live keyframe curve below!
            val kfPan = sin(localP * PI.toFloat() * 2.2f) * 0.06f
            drawRoundedPhoto(canvas, previewBmp, monRect, u * 0.18f, alpha, null, p, panX = kfPan)
        }
        // Subtle film frame border & live timecode HUD inside monitor
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.04f
        p.color = withAlpha(LINE_GLASS, alpha)
        canvas.drawRoundRect(monRect, u * 0.18f, u * 0.18f, p)

        // Live animated Keyframe Focus Crosshair tracking inside monitor
        val trackPtX = lerp(monRect.left + u * 1.2f, monRect.right - u * 1.2f, easeInOutCubic(localP))
        val trackPtY = monRect.centerY() - sin(localP * PI.toFloat() * 2f) * u * 0.45f
        p.strokeWidth = u * 0.03f
        p.color = withAlpha(accent, 0.85f * alpha)
        canvas.drawCircle(trackPtX, trackPtY, u * 0.28f, p)
        canvas.drawLine(trackPtX - u * 0.45f, trackPtY, trackPtX + u * 0.45f, trackPtY, p)
        canvas.drawLine(trackPtX, trackPtY - u * 0.45f, trackPtX, trackPtY + u * 0.45f, p)

        // Bottom: Realistic Dark NLE Timeline Deck with ACTUAL PHOTO FILMSTRIP TILES!
        val deck = RectF(u * 0.85f, h * 0.54f, w - u * 0.85f, h - u * 1.65f)
        drawGlassPanel(canvas, deck, u * 0.18f, alpha, accent, p)

        val railLeft = deck.left + u * 0.95f
        val railRight = deck.right - u * 0.30f
        val railW = railRight - railLeft
        val stripY = deck.top + u * 0.34f
        val stripH = u * 1.05f

        // Real slice split animating cleanly at 30%
        val splitP = easeOutCubic(((localP - 0.28f) / 0.24f).coerceIn(0f, 1f))
        val gap = splitP * u * 0.58f
        val cutX = railLeft + railW * 0.48f

        val seg1 = RectF(railLeft, stripY, cutX - gap * 0.5f, stripY + stripH)
        val seg2 = RectF(cutX + gap * 0.5f, stripY, railRight, stripY + stripH)
        drawTiledFilmstrip(canvas, bank?.vlog, seg1, u * 0.12f, accent, alpha, p)
        drawTiledFilmstrip(canvas, bank?.reels, seg2, u * 0.12f, 0xFF22D3EE.toInt(), alpha, p)

        // Track label pill
        p.style = Paint.Style.FILL
        p.color = withAlpha(0xFF22D3EE.toInt(), 0.25f * alpha)
        canvas.drawRoundRect(deck.left + u * 0.20f, stripY + u * 0.22f, railLeft - u * 0.16f, stripY + stripH - u * 0.22f, u * 0.08f, u * 0.08f, p)
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.22f
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawText("V1", deck.left + u * 0.50f, stripY + stripH * 0.56f, p)

        // Keyframe Bezier curve lane right below the photo filmstrip
        val kfTop = stripY + stripH + u * 0.22f
        val kfBot = deck.bottom - u * 0.20f
        val path = Path()
        val drawSteps = (36 * ((localP - 0.06f) / 0.78f).coerceIn(0f, 1f)).toInt().coerceAtLeast(2)
        for (i in 0..drawSteps) {
            val s = i / 36f
            val kx = lerp(railLeft, railRight, s)
            val ky = lerp(kfBot, kfTop, 0.5f + 0.40f * sin(s * PI.toFloat() * 2.4f - 0.5f))
            if (i == 0) path.moveTo(kx, ky) else path.lineTo(kx, ky)
        }
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.055f
        p.color = withAlpha(0xFF34D399.toInt(), alpha)
        canvas.drawPath(path, p)

        // Glowing playhead slicing laser
        val playX = if (localP < 0.30f) lerp(railLeft + u * 0.4f, cutX, localP / 0.30f)
        else lerp(cutX, railRight - u * 0.3f, (localP - 0.30f) / 0.70f)
        p.strokeWidth = u * 0.05f
        p.color = withAlpha(0xFFFFFFFF.toInt(), alpha)
        canvas.drawLine(playX, deck.top - u * 0.12f, playX, deck.bottom + u * 0.05f, p)
        p.style = Paint.Style.FILL
        p.color = withAlpha(accent, alpha)
        canvas.drawCircle(playX, deck.top - u * 0.12f, u * 0.13f, p)

        // Split light flash ripple
        if (localP in 0.26f..0.50f) {
            val rp = ((localP - 0.26f) / 0.24f).coerceIn(0f, 1f)
            p.style = Paint.Style.STROKE
            p.strokeWidth = u * 0.05f * (1f - rp)
            p.color = withAlpha(accent, (1f - rp) * alpha)
            canvas.drawCircle(cutX, stripY + stripH * 0.5f, u * (0.2f + rp * 1.4f), p)
        }
    }

    // --- Bab 4: REAL Photographic Color-Grading Split-Wipe + Glass Audio Mastering Rack ---
    private fun drawEffectsAudioScene(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        localP: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        bank: TutorialMediaBank?,
        p: Paint,
    ) {
        // Left 60%: REAL Big Sur coastal photo split-wipe (RAW LOG vs SINEMATIK TEAL-AMBER)!
        val photoCard = RectF(u * 0.85f, u * 1.38f, w * 0.62f, h - u * 1.85f)
        drawSoftShadow(canvas, photoCard, u * 0.22f, u * 0.22f, 0.68f * alpha, p)

        val clipPath = Path().apply { addRoundRect(photoCard, u * 0.22f, u * 0.22f, Path.Direction.CW) }
        val wipeP = 0.50f + 0.34f * sin(localP * PI.toFloat() * 2.2f - 0.7f)
        val wipeX = lerp(photoCard.left, photoCard.right, wipeP)

        val gradeBmp = bank?.vlog
        canvas.save()
        canvas.clipPath(clipPath)
        if (gradeBmp != null && !gradeBmp.isRecycled) {
            // Right half: Desaturated flat RAW LOG profile
            drawBitmapCover(canvas, gradeBmp, photoCard, panX = sin(tSec * 0.35f) * 0.02f, panY = 0f, zoom = 1.05f, alpha = alpha, colorFilter = bank?.rawLogFilter, p = p)
            // Left half: Rich Cinematic Teal-Amber color grade
            canvas.save()
            canvas.clipRect(photoCard.left, photoCard.top, wipeX, photoCard.bottom)
            drawBitmapCover(canvas, gradeBmp, photoCard, panX = sin(tSec * 0.35f) * 0.02f, panY = 0f, zoom = 1.05f, alpha = alpha, colorFilter = bank?.cinemaGradeFilter, p = p)
            canvas.restore()
        }
        // Chrome sliding divider line + handle knob
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.06f
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawLine(wipeX, photoCard.top, wipeX, photoCard.bottom, p)
        p.style = Paint.Style.FILL
        p.color = withAlpha(0xFF0D111A.toInt(), 0.90f * alpha)
        canvas.drawCircle(wipeX, photoCard.centerY(), u * 0.34f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.045f
        p.color = withAlpha(accent, alpha)
        canvas.drawCircle(wipeX, photoCard.centerY(), u * 0.34f, p)

        // Arrows inside knob
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.24f
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawText("↔", wipeX, photoCard.centerY() + u * 0.08f, p)

        // Labels
        drawSmallBadge(canvas, photoCard.left + u * 0.24f, photoCard.top + u * 0.24f, "TEAL-AMBER GRADE", accent, alpha, u, p)
        drawSmallBadge(canvas, photoCard.right - u * 1.95f, photoCard.top + u * 0.24f, "RAW ASLI", 0xFF94A3B8.toInt(), alpha, u, p)
        canvas.restore()

        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.035f
        p.color = withAlpha(accent, 0.65f * alpha)
        canvas.drawRoundRect(photoCard, u * 0.22f, u * 0.22f, p)

        // Right 34%: Frosted Glass Audio Mastering EQ & Stereo VU Meter Rack
        val rack = RectF(w * 0.65f, u * 1.38f, w - u * 0.85f, h - u * 1.85f)
        drawSoftShadow(canvas, rack, u * 0.22f, u * 0.20f, 0.62f * alpha, p)
        drawGlassPanel(canvas, rack, u * 0.22f, alpha, accent, p)

        // Mini podcast studio photo header inside rack
        bank?.podcast?.let { pod ->
            val hdr = RectF(rack.left + u * 0.22f, rack.top + u * 0.22f, rack.right - u * 0.22f, rack.top + u * 1.35f)
            drawRoundedPhoto(canvas, pod, hdr, u * 0.14f, alpha, null, p)
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(hdr.left, hdr.top, hdr.left, hdr.bottom, intArrayOf(0x33000000, 0xCC0D111A.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(hdr, u * 0.14f, u * 0.14f, p)
            p.shader = null
            p.textAlign = Paint.Align.LEFT
            p.textSize = u * 0.21f
            p.color = withAlpha(TEXT_PRIMARY, alpha)
            canvas.drawText("ISOLASI VOKAL & EQ", hdr.left + u * 0.18f, hdr.bottom - u * 0.20f, p)
        }

        // Bouncing 5-band glossy Mastering EQ sliders + peak hold dots
        val eqLabels = arrayOf("60", "250", "1K", "4K", "16K")
        val eqBaseY = rack.bottom - u * 1.05f
        val eqMaxH = rack.height() * 0.42f
        val colStep = (rack.width() - u * 0.60f) / 5f
        for (i in 0 until 5) {
            val lvl = 0.24f + 0.72f * abs(sin(tSec * (3.2f + i * 0.55f) + i * 1.1f))
            val barH = eqMaxH * lvl
            val bx = rack.left + u * 0.30f + i * colStep + colStep * 0.20f
            val bw = colStep * 0.60f
            p.style = Paint.Style.FILL
            p.color = withAlpha(0xFF1E293B.toInt(), alpha)
            canvas.drawRoundRect(bx, eqBaseY - eqMaxH, bx + bw, eqBaseY, u * 0.08f, u * 0.08f, p)
            p.shader = LinearGradient(bx, eqBaseY, bx, eqBaseY - barH, intArrayOf(withAlpha(accent, alpha), withAlpha(0xFF22D3EE.toInt(), alpha)), null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(bx, eqBaseY - barH, bx + bw, eqBaseY, u * 0.08f, u * 0.08f, p)
            p.shader = null
            // Peak dot
            p.color = withAlpha(0xFFF59E0B.toInt(), alpha)
            canvas.drawCircle(bx + bw * 0.5f, eqBaseY - barH - u * 0.12f, u * 0.055f, p)

            p.textAlign = Paint.Align.CENTER
            p.textSize = u * 0.17f
            p.color = withAlpha(TEXT_MUTED, alpha)
            canvas.drawText(eqLabels[i], bx + bw * 0.5f, eqBaseY + u * 0.30f, p)
        }

        // Stereo L/R live VU bars
        val vuY = rack.bottom - u * 0.42f
        val vuW = rack.width() - u * 0.60f
        val lv = 0.55f + 0.40f * abs(sin(tSec * 5.2f))
        val rv = 0.50f + 0.42f * abs(cos(tSec * 4.8f))
        p.color = withAlpha(0xFF1E293B.toInt(), alpha)
        canvas.drawRoundRect(rack.left + u * 0.30f, vuY - u * 0.12f, rack.left + u * 0.30f + vuW, vuY, u * 0.05f, u * 0.05f, p)
        canvas.drawRoundRect(rack.left + u * 0.30f, vuY + u * 0.08f, rack.left + u * 0.30f + vuW, vuY + u * 0.20f, u * 0.05f, u * 0.05f, p)
        p.color = withAlpha(0xFF34D399.toInt(), alpha)
        canvas.drawRoundRect(rack.left + u * 0.30f, vuY - u * 0.12f, rack.left + u * 0.30f + vuW * lv, vuY, u * 0.05f, u * 0.05f, p)
        canvas.drawRoundRect(rack.left + u * 0.30f, vuY + u * 0.08f, rack.left + u * 0.30f + vuW * rv, vuY + u * 0.20f, u * 0.05f, u * 0.05f, p)
    }

    // --- Bab 5: Fanning Photorealistic Template Deck + Synced Multi-Track Story Timeline ---
    private fun drawTemplatesStoryScene(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        localP: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        bank: TutorialMediaBank?,
        p: Paint,
    ) {
        val photos = listOf(bank?.reels, bank?.product, bank?.memory)
        val titles = arrayOf("Reels Ritme Cerita", "Cerita Produk", "Surat Masa Lalu")
        val moods = arrayOf("118 BPM • 3 Babak", "94 BPM • Rhodes", "74 BPM • Piano Felt")
        val cx = w * 0.5f
        val fanY = h * 0.34f
        val cardW = u * 2.75f
        val cardH = u * 3.15f

        val fanSpread = easeOutBack((localP / 0.35f).coerceIn(0f, 1f))
        val order = intArrayOf(0, 2, 1) // draw center card on top!
        for (i in order) {
            val offsetSlot = (i - 1).toFloat()
            val tx = cx + offsetSlot * u * 3.05f * fanSpread.coerceIn(0f, 1.05f)
            val ty = fanY + abs(offsetSlot) * u * 0.22f + sin(tSec * 2.0f + i) * u * 0.08f
            val rot = offsetSlot * 6.5f * fanSpread.coerceIn(0f, 1f)
            val rect = RectF(-cardW * 0.5f, -cardH * 0.5f, cardW * 0.5f, cardH * 0.5f)

            canvas.save()
            canvas.translate(tx, ty)
            canvas.rotate(rot)
            drawSoftShadow(canvas, rect, u * 0.20f, u * 0.22f, 0.65f * alpha, p)
            photos[i]?.let { bmp ->
                drawRoundedPhoto(canvas, bmp, rect, u * 0.20f, alpha, null, p)
            }
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(0f, rect.bottom - u * 1.15f, 0f, rect.bottom, intArrayOf(Color.TRANSPARENT, 0xE60B0E14.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawRoundRect(rect, u * 0.20f, u * 0.20f, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = u * (if (i == 1) 0.055f else 0.03f)
            p.color = withAlpha(if (i == 1) accent else TEXT_PRIMARY, (if (i == 1) 0.9f else 0.35f) * alpha)
            canvas.drawRoundRect(rect, u * 0.20f, u * 0.20f, p)

            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.LEFT
            p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            p.textSize = u * 0.24f
            p.color = withAlpha(TEXT_PRIMARY, alpha)
            canvas.drawText(titles[i], rect.left + u * 0.18f, rect.bottom - u * 0.44f, p)
            p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            p.textSize = u * 0.18f
            p.color = withAlpha(accent, alpha)
            canvas.drawText(moods[i], rect.left + u * 0.18f, rect.bottom - u * 0.18f, p)
            canvas.restore()
        }

        // Bottom glass storyboard bar showing Asymmetric Story Pacing + Reverb Music Arc
        val deck = RectF(u * 1.0f, h * 0.61f, w - u * 1.0f, h - u * 1.68f)
        drawGlassPanel(canvas, deck, u * 0.18f, alpha, accent, p)
        val railL = deck.left + u * 0.32f
        val railR = deck.right - u * 0.32f
        val railW = railR - railL
        val weights = floatArrayOf(0.18f, 0.24f, 0.20f, 0.38f)
        val labels = arrayOf("PEMBUKA", "BANGUN", "PUNCAK", "PENUTUP")
        val stripImgs = listOf(bank?.reels, bank?.vlog, bank?.product, bank?.memory)
        var x = railL
        for (k in weights.indices) {
            val sw = railW * weights[k] - u * 0.10f
            val r = RectF(x, deck.top + u * 0.20f, x + sw, deck.top + u * 0.78f)
            drawTiledFilmstrip(canvas, stripImgs[k], r, u * 0.09f, if (k == 2) accent else 0xFF38BDF8.toInt(), alpha, p)
            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.CENTER
            p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            p.textSize = u * 0.16f
            p.color = withAlpha(TEXT_PRIMARY, alpha)
            canvas.drawText(labels[k], r.centerX(), deck.bottom - u * 0.16f, p)
            x += sw + u * 0.10f
        }
    }

    // --- Bab 6: Ultra-Realistic 4K UHD Render Showcase over Real Montage ---
    private fun drawExport4kScene(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        localP: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        bank: TutorialMediaBank?,
        p: Paint,
    ) {
        val cx = w * 0.5f
        val cy = h * 0.43f

        // Frosted floating cinema export card
        val panel = RectF(cx - u * 4.5f, cy - u * 2.55f, cx + u * 4.5f, cy + u * 2.55f)
        drawSoftShadow(canvas, panel, u * 0.30f, u * 0.28f, 0.72f * alpha, p)
        drawGlassPanel(canvas, panel, u * 0.30f, alpha * 0.94f, accent, p)

        // Glowing progress ring
        val r = u * 1.48f
        val ring = RectF(cx - r, cy - r - u * 0.26f, cx + r, cy + r - u * 0.26f)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = u * 0.20f
        p.color = withAlpha(0xFF1E293B.toInt(), alpha)
        canvas.drawCircle(cx, ring.centerY(), r, p)

        val pct = easeInOutCubic(((localP - 0.06f) / 0.66f).coerceIn(0f, 1f))
        p.shader = LinearGradient(ring.left, ring.top, ring.right, ring.bottom, intArrayOf(0xFF22D3EE.toInt(), accent, 0xFF34D399.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawArc(ring, -90f, 360f * pct, false, p)
        p.shader = null

        val tipRad = Math.toRadians((-90f + 360f * pct).toDouble())
        val tx = cx + cos(tipRad).toFloat() * r
        val ty = ring.centerY() + sin(tipRad).toFloat() * r
        p.style = Paint.Style.FILL
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawCircle(tx, ty, u * 0.14f, p)

        // Crisp 4K UHD readout
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.88f
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawText("4K UHD", cx, ring.centerY() + u * 0.12f, p)
        p.textSize = u * 0.28f
        p.color = withAlpha(accent, alpha)
        canvas.drawText("${(pct * 100).toInt()}% • ${(pct * 1080).toInt()}/1080 frame", cx, ring.centerY() + u * 0.54f, p)

        // Spec badge row inside panel
        val chips = arrayOf("3840 × 2160", "H.264 / HEVC", "30 FPS", "MOVIES / DANTECUT")
        val cw = u * 1.98f
        val cg = u * 0.16f
        val csx = cx - (chips.size * cw + (chips.size - 1) * cg) * 0.5f
        val cyChip = panel.bottom - u * 0.86f
        for (i in chips.indices) {
            val cr = RectF(csx + i * (cw + cg), cyChip, csx + i * (cw + cg) + cw, cyChip + u * 0.54f)
            p.style = Paint.Style.FILL
            p.color = withAlpha(0xFF0D111A.toInt(), 0.82f * alpha)
            canvas.drawRoundRect(cr, u * 0.14f, u * 0.14f, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = u * 0.025f
            p.color = withAlpha(accent, 0.55f * alpha)
            canvas.drawRoundRect(cr, u * 0.14f, u * 0.14f, p)
            p.style = Paint.Style.FILL
            p.textSize = u * 0.16f
            p.color = withAlpha(TEXT_PRIMARY, alpha)
            canvas.drawText(chips[i], cr.centerX(), cr.centerY() + u * 0.06f, p)
        }

        // Subtle celebratory flare & golden spark embers at completion
        if (pct > 0.94f) {
            val bp = ((localP - 0.72f) / 0.28f).coerceIn(0f, 1f)
            for (s in 0 until 12) {
                val ang = (s / 12.0) * 2.0 * PI + tSec * 0.35
                val dist = r + u * 0.20f + bp * u * 1.35f
                p.color = withAlpha(if (s % 2 == 0) accent else 0xFF34D399.toInt(), (1f - bp * 0.82f) * alpha)
                canvas.drawCircle(cx + cos(ang).toFloat() * dist, ring.centerY() + sin(ang).toFloat() * dist, u * 0.075f, p)
            }
        }
    }

    // --- Cinema Atmosphere & Studio HUD ---
    private fun drawCinemaAtmosphere(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        tSec: Float,
        accent: Int,
        alpha: Float,
        p: Paint,
    ) {
        // Subtle 35mm optical vignette
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            w * 0.5f, h * 0.5f, maxOf(w, h) * 0.72f,
            intArrayOf(Color.TRANSPARENT, withAlpha(0xFF000000.toInt(), 0.45f)),
            floatArrayOf(0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null

        // Tiny subtle top-right live shimmer dot
        val pulse = 0.55f + 0.45f * sin(tSec * 4f)
        p.color = withAlpha(accent, pulse * alpha * 0.4f)
        canvas.drawCircle(w - u * 0.85f, u * 0.69f, u * 0.16f, p)
    }

    private fun drawStudioHud(
        canvas: Canvas,
        w: Float,
        h: Float,
        u: Float,
        chapter: TutorialChapter,
        clampedMs: Long,
        totalMs: Long,
        alpha: Float,
        accent: Int,
        p: Paint,
    ) {
        // Top-left studio badge
        val badge = RectF(u * 0.52f, u * 0.42f, u * 3.12f, u * 0.94f)
        drawGlassPanel(canvas, badge, u * 0.14f, 0.95f, accent, p)
        p.style = Paint.Style.FILL
        p.color = accent
        canvas.drawCircle(badge.left + u * 0.28f, badge.centerY(), u * 0.085f, p)
        p.textAlign = Paint.Align.LEFT
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.22f
        p.color = TEXT_PRIMARY
        canvas.drawText("DANTE CUT • 4K", badge.left + u * 0.48f, badge.centerY() + u * 0.08f, p)

        // Top-right chapter indicator
        val chap = RectF(w - u * 2.95f, u * 0.42f, w - u * 0.52f, u * 0.94f)
        drawGlassPanel(canvas, chap, u * 0.14f, 0.95f, accent, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.textSize = u * 0.21f
        p.color = accent
        canvas.drawText("BAB ${chapter.index + 1}/${TutorialGuideCatalog.chapters.size}  •  ${formatTimecode(clampedMs)}", chap.centerX(), chap.centerY() + u * 0.08f, p)

        // Bottom narrative scrim & crisp cinema subtitle
        p.shader = LinearGradient(0f, h - u * 2.0f, 0f, h, intArrayOf(Color.TRANSPARENT, 0xE605070A.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, h - u * 2.0f, w, h, p)
        p.shader = null

        p.textAlign = Paint.Align.LEFT
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.44f
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawText(chapter.title, u * 0.62f, h - u * 0.90f, p)

        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        p.textSize = u * 0.25f
        p.color = withAlpha(TEXT_MUTED, alpha)
        canvas.drawText(chapter.subtitle, u * 0.62f, h - u * 0.48f, p)

        // Progress bar
        val barH = u * 0.085f
        val barY = h - barH - u * 0.14f
        val barL = u * 0.62f
        val barR = w - u * 0.62f
        p.color = withAlpha(TEXT_PRIMARY, 0.22f)
        canvas.drawRoundRect(barL, barY, barR, barY + barH, barH, barH, p)
        val fillW = (barR - barL) * (clampedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
        p.color = accent
        canvas.drawRoundRect(barL, barY, barL + fillW, barY + barH, barH, barH, p)
    }

    // --- Photorealistic Helper Primitives ---

    private fun drawBitmapCover(
        canvas: Canvas,
        bmp: Bitmap,
        dest: RectF,
        panX: Float = 0f,
        panY: Float = 0f,
        zoom: Float = 1f,
        alpha: Float = 1f,
        colorFilter: ColorFilter? = null,
        p: Paint,
    ) {
        val bw = bmp.width.toFloat().coerceAtLeast(1f)
        val bh = bmp.height.toFloat().coerceAtLeast(1f)
        val dw = dest.width().coerceAtLeast(1f)
        val dh = dest.height().coerceAtLeast(1f)
        val scale = maxOf(dw / bw, dh / bh) * zoom.coerceAtLeast(1f)
        val srcW = (dw / scale).coerceIn(1f, bw)
        val srcH = (dh / scale).coerceIn(1f, bh)
        val maxOffX = (bw - srcW) * 0.5f
        val maxOffY = (bh - srcH) * 0.5f
        val left = (bw * 0.5f - srcW * 0.5f + maxOffX * panX.coerceIn(-1f, 1f)).toInt().coerceIn(0, (bw - srcW).toInt().coerceAtLeast(0))
        val top = (bh * 0.5f - srcH * 0.5f + maxOffY * panY.coerceIn(-1f, 1f)).toInt().coerceIn(0, (bh - srcH).toInt().coerceAtLeast(0))
        val src = Rect(left, top, (left + srcW.toInt()).coerceAtMost(bmp.width), (top + srcH.toInt()).coerceAtMost(bmp.height))
        val oldFilter = p.colorFilter
        val oldAlpha = p.alpha
        p.colorFilter = colorFilter
        p.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        canvas.drawBitmap(bmp, src, dest, p)
        p.colorFilter = oldFilter
        p.alpha = oldAlpha
    }

    private fun drawRoundedPhoto(
        canvas: Canvas,
        bmp: Bitmap,
        dest: RectF,
        radius: Float,
        alpha: Float,
        colorFilter: ColorFilter?,
        p: Paint,
        panX: Float = 0f,
    ) {
        canvas.save()
        val path = Path().apply { addRoundRect(dest, radius, radius, Path.Direction.CW) }
        canvas.clipPath(path)
        drawBitmapCover(canvas, bmp, dest, panX = panX, panY = 0f, zoom = 1.04f, alpha = alpha, colorFilter = colorFilter, p = p)
        canvas.restore()
    }

    private fun drawTiledFilmstrip(
        canvas: Canvas,
        bmp: Bitmap?,
        rect: RectF,
        radius: Float,
        accent: Int,
        alpha: Float,
        p: Paint,
    ) {
        if (rect.width() <= 6f) return
        canvas.save()
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.clipPath(path)
        if (bmp != null && !bmp.isRecycled) {
            val tileW = (rect.height() * 1.35f).coerceAtLeast(18f)
            var tx = rect.left
            var idx = 0
            while (tx < rect.right) {
                val tileRect = RectF(tx, rect.top, minOf(tx + tileW, rect.right), rect.bottom)
                drawBitmapCover(canvas, bmp, tileRect, panX = ((idx % 3) - 1) * 0.12f, panY = 0f, zoom = 1.08f, alpha = alpha, p = p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.5f
                p.color = withAlpha(0xFF000000.toInt(), 0.5f * alpha)
                canvas.drawRect(tileRect, p)
                tx += tileW
                idx++
            }
        } else {
            p.style = Paint.Style.FILL
            p.color = withAlpha(accent, 0.72f * alpha)
            canvas.drawRect(rect, p)
        }
        canvas.restore()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f
        p.color = withAlpha(accent, 0.90f * alpha)
        canvas.drawRoundRect(rect, radius, radius, p)
    }

    private fun drawGlassPanel(canvas: Canvas, r: RectF, radius: Float, alpha: Float, accent: Int, p: Paint) {
        p.style = Paint.Style.FILL
        p.color = withAlpha(SURFACE_GLASS, 0.88f * alpha)
        canvas.drawRoundRect(r, radius, radius, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f
        p.color = withAlpha(LINE_GLASS, 0.9f * alpha)
        canvas.drawRoundRect(r, radius, radius, p)
        // Top specular hairline edge
        p.color = withAlpha(accent, 0.35f * alpha)
        canvas.drawLine(r.left + radius, r.top + 1f, r.right - radius, r.top + 1f, p)
    }

    private fun drawSoftShadow(canvas: Canvas, r: RectF, radius: Float, spread: Float, alpha: Float, p: Paint) {
        p.style = Paint.Style.FILL
        p.color = withAlpha(0xFF000000.toInt(), 0.42f * alpha)
        canvas.drawRoundRect(r.left - spread * 0.25f, r.top + spread * 0.38f, r.right + spread * 0.25f, r.bottom + spread * 0.55f, radius, radius, p)
    }

    private fun drawSmallBadge(canvas: Canvas, x: Float, y: Float, text: String, accent: Int, alpha: Float, u: Float, p: Paint) {
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        p.textSize = u * 0.16f
        val tw = p.measureText(text)
        val rect = RectF(x, y, x + tw + u * 0.34f, y + u * 0.38f)
        p.style = Paint.Style.FILL
        p.color = withAlpha(0xFF090C12.toInt(), 0.82f * alpha)
        canvas.drawRoundRect(rect, u * 0.08f, u * 0.08f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = u * 0.02f
        p.color = withAlpha(accent, 0.7f * alpha)
        canvas.drawRoundRect(rect, u * 0.08f, u * 0.08f, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = withAlpha(TEXT_PRIMARY, alpha)
        canvas.drawText(text, rect.centerX(), rect.centerY() + u * 0.055f, p)
    }

    private fun formatTimecode(ms: Long): String {
        val s = (ms / 1000L).coerceAtLeast(0L)
        return String.format(java.util.Locale.US, "%02d:%02d", s / 60L, s % 60L)
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha.coerceIn(0f, 1f) * 255f).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun easeInCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * c
    }

    private fun easeInOutCubic(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return if (c < 0.5f) 4f * c * c * c else 1f - (-2f * c + 2f).pow(3) / 2f
    }

    private fun easeOutBack(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val c1 = 1.70158f
        val c3 = c1 + 1f
        return 1f + c3 * (c - 1f).pow(3) + c1 * (c - 1f).pow(2)
    }
}
