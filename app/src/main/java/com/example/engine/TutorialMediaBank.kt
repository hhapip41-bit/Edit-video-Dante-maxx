package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import com.example.R

/**
 * Decodes and caches the app's real high-resolution studio photography once so
 * DanteMotionGraphicsRenderer can composite photorealistic 60fps previews and
 * 4K UHD MP4 frames with zero per-frame allocations.
 */
class TutorialMediaBank private constructor(
    val heroStudio: Bitmap?,
    val appIcon: Bitmap?,
    val reels: Bitmap?,
    val vlog: Bitmap?,
    val product: Bitmap?,
    val memory: Bitmap?,
    val podcast: Bitmap?,
) {
    /** Flat desaturated "RAW LOG" profile filter for realistic before/after color grading demos. */
    val rawLogFilter: ColorMatrixColorFilter = ColorMatrixColorFilter(
        ColorMatrix().apply {
            setSaturation(0.22f)
            val c = 0.78f
            val lift = 24f
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, lift,
                        0f, c, 0f, 0f, lift,
                        0f, 0f, c, 0f, lift,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
    )

    /** Rich cinematic Teal & Amber film look for the graded side of the split-wipe. */
    val cinemaGradeFilter: ColorMatrixColorFilter = ColorMatrixColorFilter(
        ColorMatrix().apply {
            setSaturation(1.24f)
            val c = 1.14f
            val t = (1f - c) * 128f
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c * 1.06f, 0f, 0f, 0f, t + 6f,
                        0f, c * 1.01f, 0f, 0f, t + 1f,
                        0f, 0f, c * 1.09f, 0f, t + 4f,
                        0f, 0f, 0f, 1f, 0f,
                    )
                )
            )
        }
    )

    /** Soft darkened studio backdrop tint to maintain high foreground readability. */
    val darkBackdropFilter: ColorMatrixColorFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                0.38f, 0f, 0f, 0f, -8f,
                0f, 0.40f, 0f, 0f, -8f,
                0f, 0f, 0.46f, 0f, -4f,
                0f, 0f, 0f, 1f, 0f,
            )
        )
    )

    fun allScenePhotos(): List<Bitmap> =
        listOfNotNull(reels, vlog, product, memory, podcast)

    fun release() {
        listOfNotNull(heroStudio, appIcon, reels, vlog, product, memory, podcast).forEach { bmp ->
            runCatching {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }
    }

    companion object {
        fun load(context: Context, maxSidePx: Int = 1280): TutorialMediaBank {
            val res = context.resources
            return TutorialMediaBank(
                heroStudio = decodeSampled(res, R.drawable.hero_dantecut_studio_1798491810544, maxSidePx),
                appIcon = decodeSampled(res, R.drawable.ic_dantecut_icon_1798491798032, 320),
                reels = decodeSampled(res, R.drawable.img_tpl_reels, maxSidePx),
                vlog = decodeSampled(res, R.drawable.img_tpl_vlog, maxSidePx),
                product = decodeSampled(res, R.drawable.img_tpl_product, maxSidePx),
                memory = decodeSampled(res, R.drawable.img_tpl_memory, maxSidePx),
                podcast = decodeSampled(res, R.drawable.img_tpl_podcast, maxSidePx),
            )
        }

        private fun decodeSampled(res: android.content.res.Resources, resId: Int, maxSidePx: Int): Bitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeResource(res, resId, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return@runCatching null
            var sample = 1
            while ((w / sample) > maxSidePx || (h / sample) > maxSidePx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeResource(res, resId, opts)
        }.getOrNull()
    }
}
