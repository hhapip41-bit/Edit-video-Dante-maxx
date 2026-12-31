package com.example.engine

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.C
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.SingleFrameGlShaderProgram
import com.example.data.model.TransitionKind
import kotlin.math.PI
import kotlin.math.sin

/**
 * Custom OpenGL ES 2.0 Media3 transition shader for real rendered transitions in MP4 exports.
 * Works on both video and image EditedMediaItems with zero external libraries.
 *
 * Uses first-frame PTS anchoring so timing is accurate whether Media3 passes
 * clip-local timestamps or composition-global timestamps.
 */
@UnstableApi
class DanteTransitionEffect(
    private val inKind: TransitionKind,
    private val inDurationUs: Long,
    private val outKind: TransitionKind,
    private val outDurationUs: Long,
    private val clipDurationUs: Long,
    private val scaleKeyframes: List<Pair<Long, Float>> = emptyList(),
    private val opacityKeyframes: List<Pair<Long, Float>> = emptyList(),
    private val rotationKeyframes: List<Pair<Long, Float>> = emptyList(),
    private val baseScaleX: Float = 1f,
    private val baseOpacity: Float = 1f,
    private val baseRotation: Float = 0f,
    private val preserveAlpha: Boolean = false,
) : GlEffect {

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        inKind == TransitionKind.NONE &&
            outKind == TransitionKind.NONE &&
            scaleKeyframes.isEmpty() &&
            opacityKeyframes.isEmpty() &&
            rotationKeyframes.isEmpty()

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return TransitionShaderProgram(
            useHdr = useHdr,
            inKind = inKind,
            inDurationUs = inDurationUs.coerceIn(100_000L, (clipDurationUs / 2L).coerceAtLeast(100_000L)),
            outKind = outKind,
            outDurationUs = outDurationUs.coerceIn(100_000L, (clipDurationUs / 2L).coerceAtLeast(100_000L)),
            clipDurationUs = clipDurationUs.coerceAtLeast(200_000L),
            scaleKeyframes = scaleKeyframes.sortedBy { it.first },
            opacityKeyframes = opacityKeyframes.sortedBy { it.first },
            rotationKeyframes = rotationKeyframes.sortedBy { it.first },
            baseScaleX = baseScaleX.coerceAtLeast(0.1f),
            baseOpacity = baseOpacity.coerceIn(0.05f, 1f),
            baseRotation = baseRotation,
            preserveAlpha = preserveAlpha,
        )
    }
}

@UnstableApi
private class TransitionShaderProgram(
    useHdr: Boolean,
    private val inKind: TransitionKind,
    private val inDurationUs: Long,
    private val outKind: TransitionKind,
    private val outDurationUs: Long,
    private val clipDurationUs: Long,
    private val scaleKeyframes: List<Pair<Long, Float>>,
    private val opacityKeyframes: List<Pair<Long, Float>>,
    private val rotationKeyframes: List<Pair<Long, Float>>,
    private val baseScaleX: Float,
    private val baseOpacity: Float,
    private val baseRotation: Float,
    private val preserveAlpha: Boolean,
) : SingleFrameGlShaderProgram(useHdr) {

    private var program: GlProgram? = null
    private var firstPtsUs: Long = C.TIME_UNSET
    private var frameAspect: Float = 1f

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
        frameAspect = if (inputHeight > 0) inputWidth.toFloat() / inputHeight.toFloat() else 1f
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val glProgram = program ?: return
        if (firstPtsUs == C.TIME_UNSET) {
            firstPtsUs = presentationTimeUs
        }
        val localUs = (presentationTimeUs - firstPtsUs).coerceAtLeast(0L)

        var activeKind = TransitionKind.NONE
        var progress = 1f // 1 = fully visible (no effect)
        var isEntering = true

        if (inKind != TransitionKind.NONE && localUs < inDurationUs) {
            activeKind = inKind
            progress = (localUs.toFloat() / inDurationUs.toFloat()).coerceIn(0f, 1f)
            isEntering = true
        } else if (outKind != TransitionKind.NONE && localUs > clipDurationUs - outDurationUs) {
            activeKind = outKind
            val elapsedOut = (localUs - (clipDurationUs - outDurationUs)).coerceIn(0L, outDurationUs)
            progress = 1f - (elapsedOut.toFloat() / outDurationUs.toFloat()).coerceIn(0f, 1f)
            isEntering = false
        }

        val eased = easeOutCubic(progress)
        var alpha = 1f
        var flash = 0f
        var shiftX = 0f
        var zoom = 1f

        when (activeKind) {
            TransitionKind.NONE -> Unit
            TransitionKind.FADE, TransitionKind.DISSOLVE -> {
                alpha = eased
            }
            TransitionKind.FLASH -> {
                flash = sin((1f - progress) * PI).toFloat().coerceIn(0f, 1f) * 0.92f
                alpha = 0.25f + 0.75f * eased
            }
            TransitionKind.SLIDE_LEFT -> {
                val offset = (1f - eased) * 0.35f
                shiftX = if (isEntering) offset else -offset
                alpha = 0.15f + 0.85f * eased
            }
            TransitionKind.SLIDE_RIGHT -> {
                val offset = (1f - eased) * 0.35f
                shiftX = if (isEntering) -offset else offset
                alpha = 0.15f + 0.85f * eased
            }
            TransitionKind.ZOOM_IN -> {
                zoom = 1f + (1f - eased) * 0.22f
                alpha = 0.2f + 0.8f * eased
            }
        }

        val kfZoom = if (scaleKeyframes.isNotEmpty()) {
            (evaluateKeyframe(scaleKeyframes, localUs, baseScaleX) / baseScaleX).coerceIn(0.2f, 4f)
        } else {
            1f
        }
        zoom *= kfZoom

        val kfAlpha = if (opacityKeyframes.isNotEmpty()) {
            (evaluateKeyframe(opacityKeyframes, localUs, baseOpacity) / baseOpacity).coerceIn(0f, 1.5f)
        } else {
            1f
        }
        alpha = (alpha * kfAlpha).coerceIn(0f, 1f)

        val deltaRotDeg = if (rotationKeyframes.isNotEmpty()) {
            evaluateKeyframe(rotationKeyframes, localUs, baseRotation) - baseRotation
        } else {
            0f
        }
        val deltaRotRad = (deltaRotDeg * PI / 180.0).toFloat()

        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatUniform("uAlpha", alpha)
            glProgram.setFloatUniform("uFlash", flash)
            glProgram.setFloatUniform("uShiftX", shiftX)
            glProgram.setFloatUniform("uZoom", zoom)
            glProgram.setFloatUniform("uRotRad", deltaRotRad)
            glProgram.setFloatUniform("uAspect", frameAspect)
            glProgram.setFloatUniform("uPreserveAlpha", if (preserveAlpha) 1f else 0f)
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun flush() {
        super.flush()
        firstPtsUs = C.TIME_UNSET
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

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun evaluateKeyframe(points: List<Pair<Long, Float>>, localUs: Long, fallback: Float): Float {
        if (points.isEmpty()) return fallback
        if (localUs <= points.first().first) return points.first().second
        if (localUs >= points.last().first) return points.last().second
        for (i in 0 until points.size - 1) {
            val (t0, v0) = points[i]
            val (t1, v1) = points[i + 1]
            if (localUs in t0..t1) {
                val span = (t1 - t0).coerceAtLeast(1L).toFloat()
                val p = ((localUs - t0).toFloat() / span).coerceIn(0f, 1f)
                return v0 + (v1 - v0) * p
            }
        }
        return fallback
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
            uniform float uAlpha;
            uniform float uFlash;
            uniform float uShiftX;
            uniform float uZoom;
            uniform float uRotRad;
            uniform float uAspect;
            uniform float uPreserveAlpha;
            varying vec2 vTexSamplingCoord;
            void main() {
                vec2 centered = (vTexSamplingCoord - vec2(0.5)) / max(uZoom, 0.001);
                if (abs(uRotRad) > 0.0005) {
                    float c = cos(-uRotRad);
                    float s = sin(-uRotRad);
                    vec2 scaled = vec2(centered.x * uAspect, centered.y);
                    scaled = vec2(scaled.x * c - scaled.y * s, scaled.x * s + scaled.y * c);
                    centered = vec2(scaled.x / max(uAspect, 0.001), scaled.y);
                }
                vec2 uv = centered + vec2(0.5);
                uv.x += uShiftX;
                if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                    float outA = mix(1.0, 0.0, uPreserveAlpha);
                    gl_FragColor = vec4(vec3(uFlash) * outA, outA);
                    return;
                }
                vec4 src = texture2D(uTexSampler, uv);
                float outA = mix(1.0, src.a * uAlpha, uPreserveAlpha);
                vec3 faded = src.rgb * uAlpha;
                vec3 flashTarget = vec3(mix(1.0, src.a * uAlpha, uPreserveAlpha));
                vec3 flashed = mix(faded, flashTarget, uFlash);
                gl_FragColor = vec4(flashed, outA);
            }
        """
    }
}
