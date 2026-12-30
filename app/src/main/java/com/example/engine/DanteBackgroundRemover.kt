package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max

/**
 * On-device photo background removal powered by ML Kit Selfie Segmentation.
 * Runs 100% locally without uploading user images or requiring an API key.
 */
object DanteBackgroundRemover {
    private const val MAX_DIMENSION_PX = 1440

    suspend fun removeBackground(context: Context, sourceUriString: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap = loadSafeBitmap(context, Uri.parse(sourceUriString))
                    ?: error("Gagal membuka gambar untuk hapus latar.")

                val options = SelfieSegmenterOptions.Builder()
                    .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
                    .enableRawSizeMask()
                    .build()
                val segmenter = Segmentation.getClient(options)
                var cutout: Bitmap? = null
                try {
                    val inputImage = InputImage.fromBitmap(bitmap, 0)
                    val mask = awaitMask(segmenter, inputImage)
                    cutout = applyFeatheredMask(bitmap, mask)

                    val mediaDir = File(context.filesDir, "dante_media").apply { mkdirs() }
                    val outFile = File(mediaDir, "cutout_${UUID.randomUUID()}.png")
                    try {
                        FileOutputStream(outFile).use { stream ->
                            cutout.compress(Bitmap.CompressFormat.PNG, 95, stream)
                        }
                    } catch (e: Exception) {
                        runCatching { outFile.delete() }
                        throw e
                    }
                    outFile
                } finally {
                    if (cutout != null && cutout !== bitmap && !cutout.isRecycled) cutout.recycle()
                    if (!bitmap.isRecycled) bitmap.recycle()
                    runCatching { segmenter.close() }
                }
            }
        }

    private suspend fun awaitMask(
        segmenter: com.google.mlkit.vision.segmentation.Segmenter,
        image: InputImage,
    ): SegmentationMask = suspendCancellableCoroutine { cont ->
        segmenter.process(image)
            .addOnSuccessListener { mask ->
                if (cont.isActive) cont.resume(mask)
            }
            .addOnFailureListener { e ->
                if (cont.isActive) cont.resumeWithException(e)
            }
    }

    private fun applyFeatheredMask(source: Bitmap, mask: SegmentationMask): Bitmap {
        val w = source.width
        val h = source.height
        val maskW = mask.width
        val maskH = mask.height
        val buffer = mask.buffer
        buffer.rewind()
        val expectedBytes = maskW * maskH * 4
        if (maskW <= 0 || maskH <= 0 || buffer.remaining() < expectedBytes) {
            error("Mask segmentasi tidak valid.")
        }

        val maskData = FloatArray(maskW * maskH)
        for (i in maskData.indices) {
            maskData[i] = buffer.float
        }

        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val outPixels = IntArray(w * h)

        for (y in 0 until h) {
            val my = (y.toFloat() / h * (maskH - 1)).coerceIn(0f, (maskH - 1).toFloat())
            val y0 = my.toInt()
            val y1 = (y0 + 1).coerceAtMost(maskH - 1)
            val wy = my - y0

            for (x in 0 until w) {
                val mx = (x.toFloat() / w * (maskW - 1)).coerceIn(0f, (maskW - 1).toFloat())
                val x0 = mx.toInt()
                val x1 = (x0 + 1).coerceAtMost(maskW - 1)
                val wx = mx - x0

                val c00 = maskData[y0 * maskW + x0]
                val c10 = maskData[y0 * maskW + x1]
                val c01 = maskData[y1 * maskW + x0]
                val c11 = maskData[y1 * maskW + x1]
                val conf = (c00 * (1f - wx) + c10 * wx) * (1f - wy) +
                    (c01 * (1f - wx) + c11 * wx) * wy

                // Soft smoothstep feathering prevents jagged cutout edges
                val alphaFactor = smoothstep(0.32f, 0.72f, conf)
                val p = srcPixels[y * w + x]
                val a = ((Color.alpha(p) * alphaFactor).toInt()).coerceIn(0, 255)
                outPixels[y * w + x] = Color.argb(a, Color.red(p), Color.green(p), Color.blue(p))
            }
        }

        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        result.setPixels(outPixels, 0, w, 0, 0, w, h)
        return result
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun loadSafeBitmap(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_DIMENSION_PX) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = openUriStream(context, uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: return null

        val rotation = readExifRotation(context, uri)
        if (rotation == 0f) return decoded
        val matrix = Matrix().apply { postRotate(rotation) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun openUriStream(context: Context, uri: Uri) =
        if (uri.scheme == "file" && uri.path != null) {
            File(uri.path!!).inputStream()
        } else {
            context.contentResolver.openInputStream(uri)
        }

    private fun readExifRotation(context: Context, uri: Uri): Float = runCatching {
        openUriStream(context, uri)?.use { input ->
            val exif = ExifInterface(input)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } ?: 0f
    }.getOrDefault(0f)
}
