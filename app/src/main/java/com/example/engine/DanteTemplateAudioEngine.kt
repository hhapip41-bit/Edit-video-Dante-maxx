package com.example.engine

import com.example.data.model.TemplateMusicStyle
import com.example.data.model.TemplateSfxKind
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Pure on-device procedural DSP audio synthesizer generating warm, copyright-free,
 * broadcast-clean 16-bit 44.1 kHz stereo WAV music beds and organic transition SFX.
 *
 * Uses 4-stage musical arrangement arcs (Intro -> Build -> Peak/Chorus -> Outro resolve),
 * expressive multi-bar melody phrases, human velocity/timing swing, gentle low-pass warmth,
 * and stereo damped room/hall reverb reflections so tracks feel alive and emotional.
 */
object DanteTemplateAudioEngine {
    const val SAMPLE_RATE = 44_100
    private const val CHANNELS = 2
    private const val BITS_PER_SAMPLE = 16
    private const val TWO_PI = 2.0 * PI

    fun renderMusicTrackWav(
        style: TemplateMusicStyle,
        durationUs: Long,
        bpm: Int,
        outputFile: File,
    ): File {
        outputFile.parentFile?.mkdirs()
        val safeDurationSec = (durationUs / 1_000_000.0).coerceIn(1.5, 60.0)
        val totalFrames = (safeDurationSec * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE)
        val safeBpm = bpm.coerceIn(60, 160)
        val beatSec = 60.0 / safeBpm
        val barSec = beatSec * 4.0
        val fadeInFrames = (0.42 * SAMPLE_RATE).toInt().coerceAtMost(totalFrames / 4)
        val fadeOutFrames = (1.15 * SAMPLE_RATE).toInt().coerceAtMost(totalFrames / 3)

        val rng = Random(style.ordinal * 1009 + safeBpm)
        val left = FloatArray(totalFrames)
        val right = FloatArray(totalFrames)

        when (style) {
            TemplateMusicStyle.NONE -> Unit
            TemplateMusicStyle.UPBEAT_REELS -> synthUpbeatReels(left, right, beatSec, barSec, rng)
            TemplateMusicStyle.CINEMATIC_AMBIENT -> synthCinematicAmbient(left, right, beatSec, barSec)
            TemplateMusicStyle.LUXURY_GROOVE -> synthLuxuryGroove(left, right, beatSec, barSec, rng)
            TemplateMusicStyle.CYBER_BASS -> synthCyberBass(left, right, beatSec, barSec, rng)
            TemplateMusicStyle.NOSTALGIC_PIANO -> synthNostalgicPiano(left, right, beatSec, barSec)
            TemplateMusicStyle.PODCAST_BED -> synthPodcastBed(left, right, beatSec, barSec, rng)
        }

        if (style != TemplateMusicStyle.NONE) {
            val (wetMix, feedback, damping) = when (style) {
                TemplateMusicStyle.CINEMATIC_AMBIENT -> Triple(0.36f, 0.72f, 0.42f)
                TemplateMusicStyle.NOSTALGIC_PIANO -> Triple(0.30f, 0.66f, 0.46f)
                TemplateMusicStyle.CYBER_BASS -> Triple(0.22f, 0.56f, 0.38f)
                TemplateMusicStyle.LUXURY_GROOVE -> Triple(0.24f, 0.58f, 0.48f)
                TemplateMusicStyle.PODCAST_BED -> Triple(0.18f, 0.48f, 0.58f)
                else -> Triple(0.20f, 0.52f, 0.48f)
            }
            applyStereoWarmthLowPass(left, right, coeff = if (style == TemplateMusicStyle.PODCAST_BED) 0.14f else 0.32f)
            applyStereoRoomReverb(left, right, wetMix, feedback, damping)
        }

        // Smooth musical S-curve fade in/out + warm tape saturation limiter
        for (i in 0 until totalFrames) {
            var env = 1.0
            if (i < fadeInFrames) {
                val x = i.toDouble() / fadeInFrames.coerceAtLeast(1)
                env *= x * x * (3.0 - 2.0 * x)
            }
            val tail = totalFrames - 1 - i
            if (tail < fadeOutFrames) {
                val x = tail.toDouble() / fadeOutFrames.coerceAtLeast(1)
                env *= x * x * (3.0 - 2.0 * x)
            }
            left[i] = tanh(left[i] * 1.12 * env).toFloat() * 0.88f
            right[i] = tanh(right[i] * 1.12 * env).toFloat() * 0.88f
        }

        writeStereoWav(outputFile, left, right)
        return outputFile
    }

    fun renderSfxWav(
        kind: TemplateSfxKind,
        outputFile: File,
    ): File {
        outputFile.parentFile?.mkdirs()
        val durationSec = (kind.durationUs / 1_000_000.0).coerceIn(0.18, 1.6)
        val totalFrames = (durationSec * SAMPLE_RATE).toInt().coerceAtLeast(2400)
        val left = FloatArray(totalFrames)
        val right = FloatArray(totalFrames)
        val rng = Random(kind.ordinal * 419 + 73)

        when (kind) {
            TemplateSfxKind.NONE -> Unit
            TemplateSfxKind.WHOOSH -> synthWhoosh(left, right, rng)
            TemplateSfxKind.IMPACT -> synthImpact(left, right, rng)
            TemplateSfxKind.SHUTTER -> synthShutter(left, right, rng)
            TemplateSfxKind.FLASH_POP -> synthFlashPop(left, right, rng)
            TemplateSfxKind.CHIME -> synthChime(left, right)
            TemplateSfxKind.RISER -> synthRiser(left, right, rng)
        }

        if (kind != TemplateSfxKind.NONE && kind != TemplateSfxKind.SHUTTER) {
            applyStereoRoomReverb(
                left = left,
                right = right,
                wetMix = if (kind == TemplateSfxKind.CHIME || kind == TemplateSfxKind.IMPACT) 0.30f else 0.18f,
                feedback = 0.56f,
                damping = 0.48f,
            )
        }

        val microFade = (0.004 * SAMPLE_RATE).toInt().coerceAtLeast(16)
        for (i in 0 until totalFrames) {
            var env = 1.0
            if (i < microFade) env *= i.toDouble() / microFade
            val tail = totalFrames - 1 - i
            if (tail < microFade * 4) env *= tail.toDouble() / (microFade * 4).coerceAtLeast(1)
            left[i] = tanh(left[i] * 1.05 * env).toFloat() * 0.88f
            right[i] = tanh(right[i] * 1.05 * env).toFloat() * 0.88f
        }

        writeStereoWav(outputFile, left, right)
        return outputFile
    }

    // --- Musical Arc Envelope Helpers ---

    /**
     * Smooth 4-stage energy curve:
     * 0.00..0.18 Intro (warm sparse) -> 0.18..0.42 Build -> 0.42..0.82 Peak/Chorus -> 0.82..1.00 Outro resolve
     */
    private fun arcEnergy(p: Double): Double = when {
        p < 0.18 -> 0.38 + (p / 0.18) * 0.24
        p < 0.42 -> 0.62 + ((p - 0.18) / 0.24) * 0.38
        p < 0.82 -> 1.0
        else -> 1.0 - ((p - 0.82) / 0.18) * 0.58
    }

    private fun drumPresence(p: Double): Double = when {
        p < 0.12 -> 0.0
        p < 0.28 -> (p - 0.12) / 0.16
        p < 0.82 -> 1.0
        p < 0.90 -> 1.0 - ((p - 0.82) / 0.08)
        else -> 0.0
    }

    private fun melodyPresence(p: Double): Double = when {
        p < 0.20 -> 0.25 + (p / 0.20) * 0.25
        p < 0.40 -> 0.50 + ((p - 0.20) / 0.20) * 0.50
        p < 0.85 -> 1.0
        else -> 1.0 - ((p - 0.85) / 0.15) * 0.45
    }

    private fun smoothStep(edge0: Double, edge1: Double, x: Double): Double {
        val t = ((x - edge0) / (edge1 - edge0).coerceAtLeast(1e-6)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    // --- Music styles (Warm, Human, Expressive) ---

    private fun synthUpbeatReels(
        left: FloatArray,
        right: FloatArray,
        beatSec: Double,
        barSec: Double,
        rng: Random,
    ) {
        // Uplifting sunlit pop progression: Fmaj7 - G6 - Em7 - Am9 (more emotional than plain C-G-Am-F)
        val chords = arrayOf(
            doubleArrayOf(174.61, 220.00, 261.63, 329.63), // Fmaj7
            doubleArrayOf(196.00, 246.94, 293.66, 329.63), // G6
            doubleArrayOf(164.81, 196.00, 246.94, 293.66), // Em7
            doubleArrayOf(110.00, 196.00, 246.94, 261.63), // Am9
        )
        val bassRoots = doubleArrayOf(87.31, 98.00, 82.41, 55.00)
        // Expressive 4-bar top melody phrases (notes in Hz; 0 = breathing rest)
        val melody = arrayOf(
            doubleArrayOf(523.25, 0.0, 587.33, 659.25, 587.33, 0.0, 523.25, 440.00),
            doubleArrayOf(493.88, 0.0, 587.33, 783.99, 659.25, 0.0, 587.33, 0.0),
            doubleArrayOf(493.88, 523.25, 587.33, 659.25, 0.0, 587.33, 493.88, 392.00),
            doubleArrayOf(440.00, 0.0, 523.25, 659.25, 523.25, 0.0, 440.00, 0.0),
        )
        val total = left.size.toDouble()
        var prevNoise = 0.0
        var hatLpL = 0.0
        var hatLpR = 0.0

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i / total
            val energy = arcEnergy(p)
            val drums = drumPresence(p)
            val melMix = melodyPresence(p)
            val barIdx = if (p > 0.88) 0 else ((t / barSec).toInt() % chords.size) // resolve to warm Fmaj7
            val beatIndex = (t / beatSec).toInt()
            val kt = t % beatSec
            val eighthSec = beatSec * 0.5
            val stepIdx = (t / eighthSec).toInt() % 8
            val swingOffset = if (stepIdx % 2 == 1) 0.014 else 0.0
            val nt = ((t - swingOffset).coerceAtLeast(0.0)) % eighthSec
            val sidechain = 1.0 - 0.34 * drums * exp(-kt * 10.5)

            // Warm punchy kick (human downbeat accent)
            val accent = if (beatIndex % 4 == 0) 1.0 else 0.88
            val kickFreq = 49.0 + 118.0 * exp(-kt * 26.0)
            val kick = sin(TWO_PI * kickFreq * kt) * exp(-kt * 11.0) * 0.48 * drums * accent

            // Soft organic shaker/hi-hat + warm clap on 2 & 4
            val n = rng.nextDouble(-1.0, 1.0)
            val hp = n - prevNoise
            prevNoise = n
            val ht = (t + beatSec * 0.48) % beatSec
            val hatEnv = exp(-ht * 40.0) * 0.095 * drums * (0.7 + 0.3 * energy)
            hatLpL = hatLpL * 0.42 + hp * hatEnv
            hatLpR = hatLpR * 0.50 + hp * hatEnv * 0.88
            val clapEnv = if (beatIndex % 2 == 1 && p > 0.22) exp(-kt * 20.0) * 0.14 * drums else 0.0
            val clap = hp * clapEnv

            // Warm sub/electric bass
            val bf = bassRoots[barIdx]
            val bassEnv = exp(-kt * 4.2) * (1.0 - exp(-kt * 90.0))
            val bass = (sin(TWO_PI * bf * t) + 0.24 * sin(TWO_PI * bf * 2.0 * t)) * bassEnv * 0.28 * energy

            // Lush electric piano chord bed with gentle stereo chorus
            val chord = chords[barIdx]
            val padSwell = 0.62 + 0.38 * sin(PI * ((t % barSec) / barSec))
            val chordEnv = (0.35 + 0.65 * padSwell) * sidechain * energy * 0.25
            var chL = 0.0
            var chR = 0.0
            for (k in chord.indices) {
                val f = chord[k]
                val det = 0.28 + k * 0.07
                val vL = sin(TWO_PI * (f - det) * t) + 0.18 * sin(TWO_PI * f * 2.0 * t)
                val vR = sin(TWO_PI * (f + det) * t) + 0.16 * sin(TWO_PI * f * 2.0 * t)
                val panL = 0.55 + 0.35 * ((chord.size - k).toDouble() / chord.size)
                val panR = 0.55 + 0.35 * ((k + 1).toDouble() / chord.size)
                chL += vL * panL
                chR += vR * panR
            }
            chL = (chL / chord.size) * chordEnv
            chR = (chR / chord.size) * chordEnv

            // Singing warm pluck/bell lead melody
            val mf = melody[barIdx][stepIdx]
            var mL = 0.0
            var mR = 0.0
            if (mf > 0.0) {
                val vel = 0.72 + 0.28 * sin(stepIdx * 0.9)
                val env = exp(-nt * 4.6) * (1.0 - exp(-nt * 110.0)) * 0.19 * vel * melMix
                val vibrato = 1.0 + 0.0022 * sin(TWO_PI * 5.2 * t)
                val tone = sin(TWO_PI * mf * vibrato * nt) + 0.25 * sin(TWO_PI * mf * 2.0 * nt) * exp(-nt * 7.0)
                mL = tone * env * (0.68 + 0.22 * sin(stepIdx.toDouble()))
                mR = tone * env * (0.68 - 0.22 * sin(stepIdx.toDouble()))
            }

            left[i] = (kick + bass + clap + hatLpL + chL + mL).toFloat()
            right[i] = (kick + bass + clap * 0.92 + hatLpR + chR + mR).toFloat()
        }
    }

    private fun synthCinematicAmbient(
        left: FloatArray,
        right: FloatArray,
        beatSec: Double,
        barSec: Double,
    ) {
        // Widescreen emotional progression: Am9 - Fmaj7 - Cmaj9 - Gsus4
        val chords = arrayOf(
            doubleArrayOf(110.00, 164.81, 220.00, 246.94, 261.63, 329.63),
            doubleArrayOf(87.31, 130.81, 174.61, 220.00, 261.63, 329.63),
            doubleArrayOf(130.81, 196.00, 261.63, 293.66, 329.63, 392.00),
            doubleArrayOf(98.00, 146.83, 196.00, 261.63, 293.66, 392.00),
        )
        // High emotional string/bell motif unfolding across the film arc
        val motif = arrayOf(
            doubleArrayOf(659.25, 0.0, 587.33, 523.25),
            doubleArrayOf(523.25, 440.00, 0.0, 523.25),
            doubleArrayOf(659.25, 783.99, 659.25, 587.33),
            doubleArrayOf(587.33, 0.0, 493.88, 523.25),
        )
        val total = left.size.toDouble()

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i / total
            val energy = arcEnergy(p)
            val barIdx = if (p > 0.87) 2 else ((t / barSec).toInt() % chords.size) // warm Cmaj9 resolve
            val barPos = (t % barSec) / barSec
            val breath = 0.58 + 0.42 * sin(PI * barPos)
            val chord = chords[barIdx]

            // Lush detuned string ensemble pad
            var padL = 0.0
            var padR = 0.0
            for (k in chord.indices) {
                val f = chord[k]
                val det = 0.26 + k * 0.09
                val vibr = 1.0 + 0.0018 * sin(TWO_PI * (0.45 + k * 0.07) * t)
                val sL = sin(TWO_PI * (f - det) * vibr * t) + 0.22 * sin(TWO_PI * f * 2.0 * t)
                val sR = sin(TWO_PI * (f + det) * vibr * t) + 0.20 * sin(TWO_PI * f * 2.0 * t)
                padL += sL
                padR += sR
            }
            val padGain = (0.38 / chord.size) * breath * (0.45 + 0.55 * energy)
            padL *= padGain
            padR *= padGain

            // Deep cinematic heartbeat pulse growing only into the peak
            val pulseGate = smoothStep(0.18, 0.44, p) * (1.0 - smoothStep(0.80, 0.94, p))
            val pulseT = t % (beatSec * 2.0)
            val sub = sin(TWO_PI * 55.0 * t) * exp(-pulseT * 3.4) * (1.0 - exp(-pulseT * 60.0)) * 0.30 * pulseGate

            // Sparse emotional felt-bell motif
            val noteIdx = (t / beatSec).toInt() % 4
            val nt = t % beatSec
            val mf = motif[barIdx][noteIdx]
            var leadL = 0.0
            var leadR = 0.0
            if (mf > 0.0) {
                val lEnv = exp(-nt * 2.2) * (1.0 - exp(-nt * 45.0)) * 0.16 * melodyPresence(p)
                val tone = sin(TWO_PI * mf * nt) + 0.18 * sin(TWO_PI * mf * 2.0 * nt) * exp(-nt * 4.5)
                leadL = tone * lEnv * 0.80
                leadR = tone * lEnv * 1.0
            }

            // Warm subtle octave shimmer air
            val shimmer = sin(TWO_PI * chord.last() * 2.0 * t) * (0.028 + 0.022 * sin(TWO_PI * 0.18 * t)) * energy

            left[i] = (padL + sub + leadL + shimmer).toFloat()
            right[i] = (padR + sub + leadR + shimmer * 0.85).toFloat()
        }
    }

    private fun synthLuxuryGroove(
        left: FloatArray,
        right: FloatArray,
        beatSec: Double,
        barSec: Double,
        rng: Random,
    ) {
        // Silky Neo-Soul Rhodes 9th chords: Dm9 - G13 - Cmaj9 - Am11
        val chords = arrayOf(
            doubleArrayOf(146.83, 220.00, 261.63, 329.63),
            doubleArrayOf(196.00, 246.94, 329.63, 349.23),
            doubleArrayOf(130.81, 196.00, 246.94, 293.66),
            doubleArrayOf(110.00, 164.81, 196.00, 293.66),
        )
        val total = left.size.toDouble()
        var prevN = 0.0
        var shLp = 0.0

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i / total
            val energy = arcEnergy(p)
            val drums = drumPresence(p)
            val barIdx = if (p > 0.88) 2 else ((t / barSec).toInt() % chords.size) // warm Cmaj9 resolve
            val bt = t % (beatSec * 2.0)
            val chord = chords[barIdx]

            // Velvet Rhodes with stereo panning & warm tine bell attack
            val env = exp(-bt * 1.15) * (1.0 - exp(-bt * 85.0)) * 0.34 * (0.6 + 0.4 * energy)
            val tremL = 0.90 + 0.10 * sin(TWO_PI * 3.8 * t)
            val tremR = 0.90 - 0.10 * sin(TWO_PI * 3.8 * t)
            var epL = 0.0
            var epR = 0.0
            for (k in chord.indices) {
                val f = chord[k]
                val tine = 0.16 * sin(TWO_PI * f * 2.0 * bt) * exp(-bt * 4.5)
                val tone = sin(TWO_PI * f * t) + tine
                epL += tone * (if (k % 2 == 0) 1.0 else 0.72)
                epR += tone * (if (k % 2 == 0) 0.72 else 1.0)
            }
            epL = (epL / chord.size) * env * tremL
            epR = (epR / chord.size) * env * tremR

            // Intimate brushed kick & silky swung shaker
            val kt = t % beatSec
            val kick = sin(TWO_PI * (46.0 + 62.0 * exp(-kt * 18.0)) * kt) * exp(-kt * 9.5) * 0.28 * drums
            val n = rng.nextDouble(-1.0, 1.0)
            val hp = n - prevN
            prevN = n
            val shT = ((t - 0.012).coerceAtLeast(0.0)) % (beatSec * 0.5)
            shLp = shLp * 0.60 + hp * exp(-shT * 34.0) * 0.055 * drums

            // Round warm upright-style bass
            val bass = (sin(TWO_PI * (chord[0] * 0.5) * t) + 0.14 * sin(TWO_PI * chord[0] * t)) *
                exp(-bt * 1.8) * (1.0 - exp(-bt * 65.0)) * 0.24 * energy

            // Delicate Rhodes top shimmer note during chorus
            val topF = chord.last() * 2.0
            val topNote = sin(TWO_PI * topF * t) * exp(-((t + beatSec * 0.5) % beatSec) * 3.8) * 0.065 * melodyPresence(p)

            left[i] = (epL + kick + bass + shLp + topNote * 0.85).toFloat()
            right[i] = (epR + kick + bass + shLp * 0.78 + topNote).toFloat()
        }
    }

    private fun synthCyberBass(
        left: FloatArray,
        right: FloatArray,
        beatSec: Double,
        barSec: Double,
        rng: Random,
    ) {
        // Atmospheric night-drive synthwave (Em - C - G - D) with emotional lift
        val roots = doubleArrayOf(82.41, 65.41, 98.00, 73.42)
        val arpSteps = intArrayOf(0, 7, 12, 15, 12, 7, 10, 7)
        val total = left.size.toDouble()
        var prevN = 0.0
        var bassLp = 0.0

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i / total
            val energy = arcEnergy(p)
            val drums = drumPresence(p)
            val barIdx = if (p > 0.88) 0 else ((t / barSec).toInt() % roots.size)
            val root = roots[barIdx]
            val sixteenth = beatSec * 0.25
            val stepIdx = (t / sixteenth).toInt() % arpSteps.size
            val st = t % sixteenth

            // Warm filtered analog bass (not harsh buzzing saw)
            val rawSaw = sin(TWO_PI * root * t) + 0.42 * sin(TWO_PI * root * 2.0 * t) + 0.18 * sin(TWO_PI * root * 3.0 * t)
            val cutoff = 0.14 + 0.26 * energy
            bassLp += cutoff * (rawSaw - bassLp)
            val bass = bassLp * exp(-st * 6.8) * 0.30 * (0.55 + 0.45 * energy)

            // Wide shimmering neon arpeggio opening during build -> peak
            val af = root * 4.0 * 2.0.pow(arpSteps[stepIdx] / 12.0)
            val arp = (sin(TWO_PI * af * t) + 0.20 * sin(TWO_PI * af * 2.0 * t)) *
                exp(-st * 11.5) * 0.12 * melodyPresence(p)

            // Dark wide atmospheric pad underneath
            val pad = (sin(TWO_PI * root * 2.0 * t) + sin(TWO_PI * root * 3.0 * t) * 0.5) * 0.08 * energy

            // Heavy clean kick & gated atmospheric snare
            val kt = t % beatSec
            val kick = sin(TWO_PI * (44.0 + 145.0 * exp(-kt * 28.0)) * kt) * exp(-kt * 10.5) * 0.52 * drums
            val n = rng.nextDouble(-1.0, 1.0)
            val hp = n - prevN
            prevN = n
            val beatIdx = (t / beatSec).toInt()
            val snare = if (beatIdx % 2 == 1 && p > 0.20) {
                (hp * 0.55 + sin(TWO_PI * 185.0 * kt) * 0.45) * exp(-kt * 13.5) * 0.22 * drums
            } else {
                0.0
            }

            val pan = 0.5 + 0.32 * sin(stepIdx * 0.85)
            left[i] = (kick + bass + pad + snare + arp * pan).toFloat()
            right[i] = (kick + bass + pad * 0.94 + snare + arp * (1.0 - pan * 0.65)).toFloat()
        }
    }

    private fun synthNostalgicPiano(
        left: FloatArray,
        right: FloatArray,
        beatSec: Double,
        barSec: Double,
    ) {
        // Tender intimate felt piano (Fmaj7 - C/E - Dm7 - Bbmaj7) with breathing rubato melody
        val arps = arrayOf(
            doubleArrayOf(174.61, 220.00, 261.63, 329.63, 261.63, 349.23, 329.63, 220.00),
            doubleArrayOf(164.81, 196.00, 261.63, 329.63, 261.63, 392.00, 329.63, 196.00),
            doubleArrayOf(146.83, 220.00, 293.66, 349.23, 293.66, 329.63, 261.63, 220.00),
            doubleArrayOf(116.54, 174.61, 233.08, 293.66, 261.63, 349.23, 293.66, 233.08),
        )
        val upperMelody = arrayOf(
            doubleArrayOf(523.25, 0.0, 440.00, 0.0),
            doubleArrayOf(493.88, 0.0, 523.25, 0.0),
            doubleArrayOf(587.33, 523.25, 440.00, 0.0),
            doubleArrayOf(466.16, 0.0, 440.00, 392.00),
        )
        val noteDur = beatSec * 0.5
        val total = left.size.toDouble()

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i / total
            val energy = arcEnergy(p)
            val barIdx = if (p > 0.86) 0 else ((t / barSec).toInt() % arps.size)
            val seq = arps[barIdx]
            val noteIdx = (t / noteDur).toInt() % seq.size
            // Subtle organic human micro-rubato offset
            val rubato = 0.009 * sin(noteIdx * 1.7 + barIdx * 0.8)
            val nt = (t + rubato).coerceAtLeast(0.0) % noteDur
            val f = seq[noteIdx]
            val vel = (0.72 + 0.28 * sin(noteIdx * 0.85)) * (0.65 + 0.35 * energy)
            // Felt piano timbre: soft warm attack + damped upper harmonics
            val piano = (sin(TWO_PI * f * nt) +
                0.20 * sin(TWO_PI * f * 2.0 * nt) * exp(-nt * 3.8) +
                0.06 * sin(TWO_PI * f * 3.0 * nt) * exp(-nt * 7.5)) *
                exp(-nt * 2.05) * (1.0 - exp(-nt * 78.0)) * 0.38 * vel

            // Tender upper right-hand melody emerging after the intro
            val melIdx = (t / beatSec).toInt() % 4
            val mt = t % beatSec
            val mf = upperMelody[barIdx][melIdx]
            val melTone = if (mf > 0.0) {
                (sin(TWO_PI * mf * mt) + 0.16 * sin(TWO_PI * mf * 2.0 * mt) * exp(-mt * 4.0)) *
                    exp(-mt * 1.8) * (1.0 - exp(-mt * 65.0)) * 0.22 * melodyPresence(p)
            } else {
                0.0
            }

            // Warm cello-like sustained root undertone
            val barT = t % barSec
            val cello = (sin(TWO_PI * (seq[0] * 0.5) * t) + 0.18 * sin(TWO_PI * seq[0] * t)) *
                exp(-barT * 0.42) * (0.20 * energy)

            // Realistic piano keyboard stereo image: lower notes slightly left, melody slightly right
            val keyPan = ((f - 120.0) / 300.0).coerceIn(0.0, 1.0)
            val panL = 0.88 - keyPan * 0.32
            val panR = 0.56 + keyPan * 0.32

            left[i] = (piano * panL + melTone * 0.58 + cello * 0.96).toFloat()
            right[i] = (piano * panR + melTone * 0.92 + cello * 0.86).toFloat()
        }
    }

    private fun synthPodcastBed(
        left: FloatArray,
        right: FloatArray,
        beatSec: Double,
        barSec: Double,
        rng: Random,
    ) {
        // Warm acoustic coffee-shop bed carved away from human vocal mid-range (1k–3kHz)
        val chords = arrayOf(
            doubleArrayOf(130.81, 196.00, 246.94),
            doubleArrayOf(110.00, 164.81, 220.00),
            doubleArrayOf(146.83, 220.00, 261.63),
            doubleArrayOf(98.00, 146.83, 196.00),
        )
        val total = left.size.toDouble()
        var prevN = 0.0
        var tickLp = 0.0

        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i / total
            val energy = arcEnergy(p)
            val barIdx = if (p > 0.88) 0 else ((t / barSec).toInt() % chords.size)
            val chord = chords[barIdx]
            val bt = t % (beatSec * 2.0)
            var padL = 0.0
            var padR = 0.0
            for (k in chord.indices) {
                val f = chord[k]
                padL += sin(TWO_PI * (f - 0.18) * t)
                padR += sin(TWO_PI * (f + 0.18) * t)
            }
            val swell = 0.68 + 0.32 * sin(PI * (bt / (beatSec * 2.0)))
            padL = (padL / chord.size) * 0.22 * swell * energy
            padR = (padR / chord.size) * 0.22 * swell * energy

            val bass = sin(TWO_PI * (chord[0] * 0.5) * t) * 0.18 * energy
            val n = rng.nextDouble(-1.0, 1.0)
            tickLp = tickLp * 0.7 + (n - prevN) * exp(-(t % beatSec) * 44.0) * 0.032 * drumPresence(p)
            prevN = n
            left[i] = (padL + bass + tickLp).toFloat()
            right[i] = (padR + bass + tickLp * 0.82).toFloat()
        }
    }

    // --- Organic Stereo Space & Warmth Processors ---

    private fun applyStereoWarmthLowPass(left: FloatArray, right: FloatArray, coeff: Float) {
        var lpL = 0f
        var lpR = 0f
        for (i in left.indices) {
            lpL += coeff * (left[i] - lpL)
            lpR += coeff * (right[i] - lpR)
            left[i] = lpL
            right[i] = lpR
        }
    }

    /**
     * Lightweight stereo Schroeder-inspired room/hall reverb with cross-fed prime-length
     * delay taps and damped feedback so instruments breathe in a warm natural space.
     */
    private fun applyStereoRoomReverb(
        left: FloatArray,
        right: FloatArray,
        wetMix: Float,
        feedback: Float,
        damping: Float,
    ) {
        val dL1 = FloatArray(1553) // ~35 ms
        val dL2 = FloatArray(2203) // ~50 ms
        val dR1 = FloatArray(1747) // ~40 ms
        val dR2 = FloatArray(2521) // ~57 ms
        var iL1 = 0
        var iL2 = 0
        var iR1 = 0
        var iR2 = 0
        var lpL = 0f
        var lpR = 0f
        val dryMix = 1f - wetMix * 0.42f

        for (i in left.indices) {
            val inL = left[i]
            val inR = right[i]
            val oL = (dL1[iL1] + dL2[iL2]) * 0.5f
            val oR = (dR1[iR1] + dR2[iR2]) * 0.5f
            lpL = lpL * damping + oL * (1f - damping)
            lpR = lpR * damping + oR * (1f - damping)

            // Cross-feed slightly between L/R for lush natural stereo width
            dL1[iL1] = inL + (lpL * 0.80f + lpR * 0.20f) * feedback
            dL2[iL2] = inL * 0.7f + lpL * (feedback * 0.92f)
            dR1[iR1] = inR + (lpR * 0.80f + lpL * 0.20f) * feedback
            dR2[iR2] = inR * 0.7f + lpR * (feedback * 0.92f)

            iL1 = (iL1 + 1) % dL1.size
            iL2 = (iL2 + 1) % dL2.size
            iR1 = (iR1 + 1) % dR1.size
            iR2 = (iR2 + 1) % dR2.size

            left[i] = inL * dryMix + oL * wetMix
            right[i] = inR * dryMix + oR * wetMix
        }
    }

    // --- Organic Transition & Emotional Accent SFX ---

    private fun synthWhoosh(left: FloatArray, right: FloatArray, rng: Random) {
        var lpL = 0.0
        var lpR = 0.0
        val total = left.size.toDouble()
        for (i in left.indices) {
            val p = i / total
            val env = sin(PI * p.pow(0.82)).pow(1.25)
            // Smooth airy sweep passing naturally across the stereo field
            val cutoff = 0.025 + 0.30 * sin(PI * p)
            val nL = rng.nextDouble(-1.0, 1.0)
            val nR = rng.nextDouble(-1.0, 1.0)
            lpL += cutoff * (nL - lpL)
            lpR += cutoff * (nR - lpR)
            val subAir = sin(TWO_PI * (72.0 + 95.0 * sin(PI * p)) * (i.toDouble() / SAMPLE_RATE)) * 0.16 * env
            val panL = 1.0 - p * 0.58
            val panR = 0.42 + p * 0.58
            left[i] = ((lpL * 0.86 * panL + subAir) * env).toFloat()
            right[i] = ((lpR * 0.86 * panR + subAir) * env).toFloat()
        }
    }

    private fun synthImpact(left: FloatArray, right: FloatArray, rng: Random) {
        var lp = 0.0
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val attack = 1.0 - exp(-t * 180.0)
            val freq = 36.0 + 115.0 * exp(-t * 15.0)
            val sub = sin(TWO_PI * freq * t) * exp(-t * 3.8) * 0.78 * attack
            val n = rng.nextDouble(-1.0, 1.0)
            lp = lp * 0.84 + n * 0.16
            val thump = lp * exp(-t * 15.0) * 0.45 * attack
            left[i] = (sub + thump).toFloat()
            right[i] = (sub + thump * 0.94).toFloat()
        }
    }

    private fun synthShutter(left: FloatArray, right: FloatArray, rng: Random) {
        var lp = 0.0
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val n = rng.nextDouble(-1.0, 1.0)
            lp = lp * 0.45 + n * 0.55
            val click1 = exp(-t * 160.0) * 0.72
            val click2 = if (t > 0.048) exp(-(t - 0.048) * 130.0) * 0.55 else 0.0
            val body = sin(TWO_PI * 360.0 * t) * (click1 + click2) * 0.24
            val v = (lp * (click1 + click2) * 0.55 + body).toFloat()
            left[i] = v
            right[i] = v * 0.95f
        }
    }

    private fun synthFlashPop(left: FloatArray, right: FloatArray, rng: Random) {
        var lp = 0.0
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            val attack = 1.0 - exp(-t * 220.0)
            val n = rng.nextDouble(-1.0, 1.0)
            lp = lp * 0.62 + n * 0.38
            val pop = sin(TWO_PI * (190.0 + 720.0 * exp(-t * 45.0)) * t) * exp(-t * 20.0) * 0.48 * attack
            val shimmer = (sin(TWO_PI * 1318.5 * t) + 0.4 * sin(TWO_PI * 1975.5 * t)) * exp(-t * 10.0) * 0.16 * attack
            val air = lp * exp(-t * 48.0) * 0.38 * attack
            left[i] = (pop + shimmer + air).toFloat()
            right[i] = (pop + shimmer * 0.9 + air).toFloat()
        }
    }

    private fun synthChime(left: FloatArray, right: FloatArray) {
        // Warm major-9th glass bell arpeggio
        val freqs = doubleArrayOf(523.25, 659.25, 783.99, 987.77)
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            var sL = 0.0
            var sR = 0.0
            for (k in freqs.indices) {
                val delay = k * 0.055
                if (t >= delay) {
                    val lt = t - delay
                    val env = exp(-lt * 4.2) * (1.0 - exp(-lt * 140.0))
                    val tone = sin(TWO_PI * freqs[k] * lt) + 0.18 * sin(TWO_PI * freqs[k] * 2.0 * lt) * exp(-lt * 6.0)
                    val pan = k.toDouble() / (freqs.size - 1)
                    sL += tone * env * (0.28 * (1.0 - pan * 0.55))
                    sR += tone * env * (0.28 * (0.45 + pan * 0.55))
                }
            }
            left[i] = sL.toFloat()
            right[i] = sR.toFloat()
        }
    }

    private fun synthRiser(left: FloatArray, right: FloatArray, rng: Random) {
        var lp = 0.0
        var phase = 0.0
        val total = left.size.toDouble()
        for (i in left.indices) {
            val p = i / total
            val env = p.pow(1.65) * (1.0 - exp(-(1.0 - p) * 24.0))
            val freq = 95.0 + 760.0 * p.pow(1.9)
            phase += TWO_PI * freq / SAMPLE_RATE
            val tone = (sin(phase) + 0.25 * sin(phase * 2.0)) * 0.30
            val n = rng.nextDouble(-1.0, 1.0)
            lp += (0.03 + 0.32 * p) * (n - lp)
            val air = lp * 0.58
            left[i] = ((tone + air) * env * 0.78).toFloat()
            right[i] = ((tone * 0.94 + air) * env * 0.78).toFloat()
        }
    }

    private fun writeStereoWav(file: File, left: FloatArray, right: FloatArray) {
        val frames = left.size
        val dataSize = frames * CHANNELS * (BITS_PER_SAMPLE / 8)
        val byteRate = SAMPLE_RATE * CHANNELS * (BITS_PER_SAMPLE / 8)
        val blockAlign = CHANNELS * (BITS_PER_SAMPLE / 8)

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort())
            putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(BITS_PER_SAMPLE.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }

        val chunk = ByteArray(frames * 4)
        val buf = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val l = (left[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            val r = (right[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            buf.putShort(l)
            buf.putShort(r)
        }

        BufferedOutputStream(FileOutputStream(file)).use { out ->
            out.write(header.array())
            out.write(chunk)
        }
    }
}
