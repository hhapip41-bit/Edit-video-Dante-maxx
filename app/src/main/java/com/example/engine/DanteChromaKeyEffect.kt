package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.SingleFrameGlShaderProgram
import com.example.data.model.safeParseColorInt
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Real OpenGL ES 2.0 Chroma Key (green/blue/custom color screen) effect for Media3.
 * Uses YCbCr chrominance distance with smoothstep feathering and spill suppression so
 * edges stay clean on both hardware video preview and exported MP4 overlays.
 */
@UnstableApi
class DanteChromaKeyEffect(
    private val enabled: Boolean,
    private val keyColorHex: String = "#00FF00",
    private val similarity: Float = 0.28f,
    private val smoothness: Float = 0.12f,
    private val spill: Float = 0.20f,
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = !enabled

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        val colorInt = safeParseColorInt(keyColorHex, Color.GREEN)
        val r = Color.red(colorInt) / 255f
        val g = Color.green(colorInt) / 255f
        val b = Color.blue(colorInt) / 255f
        return ChromaKeyShaderProgram(
            useHdr = useHdr,
            keyR = r,
            keyG = g,
            keyB = b,
            similarity = similarity.coerceIn(0.05f, 0.75f),
            smoothness = smoothness.coerceIn(0.01f, 0.45f),
            spill = spill.coerceIn(0f, 1f),
        )
    }

    companion object {
        /**
         * Fast CPU chroma-key helper for live photo overlay preview so users see accurate
         * green/blue screen cutout immediately on Compose Canvas before exporting.
         */
        fun applyToBitmap(
            src: Bitmap,
            keyColorHex: String,
            similarity: Float,
            smoothness: Float,
            spill: Float,
            maxSide: Int = 720,
        ): Bitmap {
            val scale = minOf(1f, maxSide.toFloat() / max(src.width, src.height).coerceAtLeast(1))
            val w = (src.width * scale).toInt().coerceAtLeast(1)
            val h = (src.height * scale).toInt().coerceAtLeast(1)
            val scaled = if (scale < 0.99f) Bitmap.createScaledBitmap(src, w, h, true) else (src.copy(Bitmap.Config.ARGB_8888, false) ?: return src)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val pixels = IntArray(w * h)
            scaled.getPixels(pixels, 0, w, 0, 0, w, h)
            if (scaled !== src && !scaled.isRecycled) scaled.recycle()

            val keyInt = safeParseColorInt(keyColorHex, Color.GREEN)
            val kr = Color.red(keyInt) / 255f
            val kg = Color.green(keyInt) / 255f
            val kb = Color.blue(keyInt) / 255f
            val useLuma = isNearAchromatic(kr, kg, kb)
            val keyY = 0.299f * kr + 0.587f * kg + 0.114f * kb
            val keyCb = -0.168736f * kr - 0.331264f * kg + 0.5f * kb
            val keyCr = 0.5f * kr - 0.418688f * kg - 0.081312f * kb

            val sim = similarity.coerceIn(0.05f, 0.75f)
            val sm = smoothness.coerceIn(0.01f, 0.45f)
            val sp = spill.coerceIn(0f, 1f)

            for (i in pixels.indices) {
                val p = pixels[i]
                val a = Color.alpha(p) / 255f
                var r = Color.red(p) / 255f
                var g = Color.green(p) / 255f
                var b = Color.blue(p) / 255f

                val y = 0.299f * r + 0.587f * g + 0.114f * b
                val cb = -0.168736f * r - 0.331264f * g + 0.5f * b
                val cr = 0.5f * r - 0.418688f * g - 0.081312f * b

                val dist = if (useLuma) {
                    val dr = r - kr
                    val dg = g - kg
                    val db = b - kb
                    sqrt(dr * dr + dg * dg + db * db) * 0.65f + abs(y - keyY) * 0.35f
                } else {
                    val dcb = cb - keyCb
                    val dcr = cr - keyCr
                    sqrt(dcb * dcb + dcr * dcr) * 1.45f
                }

                val t = ((dist - sim) / sm).coerceIn(0f, 1f)
                val mask = t * t * (3f - 2f * t)
                val finalAlpha = (a * mask).coerceIn(0f, 1f)

                if (sp > 0.001f && !useLuma && finalAlpha > 0.01f) {
                    val despill = (1f - t).coerceIn(0f, 1f) * sp
                    if (kg >= kr && kg >= kb) {
                        val maxRb = max(r, b)
                        if (g > maxRb) g -= (g - maxRb) * despill
                    } else if (kb >= kr && kb >= kg) {
                        val maxRg = max(r, g)
                        if (b > maxRg) b -= (b - maxRg) * despill
                    } else {
                        val maxGb = max(g, b)
                        if (r > maxGb) r -= (r - maxGb) * despill
                    }
                }

                pixels[i] = Color.argb(
                    (finalAlpha * 255f).toInt().coerceIn(0, 255),
                    (r * 255f).toInt().coerceIn(0, 255),
                    (g * 255f).toInt().coerceIn(0, 255),
                    (b * 255f).toInt().coerceIn(0, 255),
                )
            }
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            return out
        }

        private fun isNearAchromatic(r: Float, g: Float, b: Float): Boolean {
            val maxC = max(r, max(g, b))
            val minC = minOf(r, minOf(g, b))
            return (maxC - minC) < 0.16f
        }
    }
}

@UnstableApi
private class ChromaKeyShaderProgram(
    useHdr: Boolean,
    private val keyR: Float,
    private val keyG: Float,
    private val keyB: Float,
    private val similarity: Float,
    private val smoothness: Float,
    private val spill: Float,
) : SingleFrameGlShaderProgram(useHdr) {

    private var program: GlProgram? = null

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        if (program == null) {
            try {
                program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                    )
                }
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val glProgram = program ?: return
        val maxC = max(keyR, max(keyG, keyB))
        val minC = minOf(keyR, minOf(keyG, keyB))
        val isAchromatic = if ((maxC - minC) < 0.16f) 1f else 0f
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatsUniform("uKeyColor", floatArrayOf(keyR, keyG, keyB))
            glProgram.setFloatUniform("uSimilarity", similarity)
            glProgram.setFloatUniform("uSmoothness", smoothness)
            glProgram.setFloatUniform("uSpill", spill)
            glProgram.setFloatUniform("uIsAchromatic", isAchromatic)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            program?.delete()
            program = null
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(
                    aFramePosition.x * 0.5 + 0.5,
                    aFramePosition.y * 0.5 + 0.5
                );
            }
        """

        private const val FRAGMENT_SHADER = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D uTexSampler;
            uniform vec3 uKeyColor;
            uniform float uSimilarity;
            uniform float uSmoothness;
            uniform float uSpill;
            uniform float uIsAchromatic;
            varying vec2 vTexSamplingCoord;

            vec3 rgbToYCbCr(vec3 c) {
                float y  =  0.2990 * c.r + 0.5870 * c.g + 0.1140 * c.b;
                float cb = -0.1687 * c.r - 0.3313 * c.g + 0.5000 * c.b;
                float cr =  0.5000 * c.r - 0.4187 * c.g - 0.0813 * c.b;
                return vec3(y, cb, cr);
            }

            void main() {
                vec4 src = texture2D(uTexSampler, vTexSamplingCoord);
                vec3 ycc = rgbToYCbCr(src.rgb);
                vec3 keyYcc = rgbToYCbCr(uKeyColor);

                float distChroma = length(ycc.yz - keyYcc.yz) * 1.45;
                float distRgb = length(src.rgb - uKeyColor) * 0.65 + abs(ycc.x - keyYcc.x) * 0.35;
                float dist = mix(distChroma, distRgb, uIsAchromatic);

                float mask = smoothstep(uSimilarity, uSimilarity + max(uSmoothness, 0.01), dist);
                vec3 rgb = src.rgb;

                if (uSpill > 0.001 && uIsAchromatic < 0.5) {
                    float despill = (1.0 - mask) * uSpill;
                    if (uKeyColor.g >= uKeyColor.r && uKeyColor.g >= uKeyColor.b) {
                        float maxRb = max(rgb.r, rgb.b);
                        if (rgb.g > maxRb) rgb.g -= (rgb.g - maxRb) * despill;
                    } else if (uKeyColor.b >= uKeyColor.r && uKeyColor.b >= uKeyColor.g) {
                        float maxRg = max(rgb.r, rgb.g);
                        if (rgb.b > maxRg) rgb.b -= (rgb.b - maxRg) * despill;
                    } else {
                        float maxGb = max(rgb.g, rgb.b);
                        if (rgb.r > maxGb) rgb.r -= (rgb.r - maxGb) * despill;
                    }
                }

                float finalAlpha = src.a * mask;
                gl_FragColor = vec4(rgb * finalAlpha, finalAlpha);
            }
        """
    }
}
