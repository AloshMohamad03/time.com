package com.smartalarm.wakeup

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

class SoundSynthesizer {
    @Volatile
    private var playing = false
    private var thread: Thread? = null
    private var audioTrack: AudioTrack? = null

    fun start(stage: AlarmStage) {
        stop()
        playing = true
        thread = Thread {
            val sampleRate = 22050
            val samples = when (stage) {
                AlarmStage.STAGE_1 -> buildStage1GentleChime(sampleRate)
                AlarmStage.STAGE_2 -> buildStage2UrgentBeep(sampleRate)
                AlarmStage.STAGE_3 -> buildStage3HarshSiren(sampleRate)
            }
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferSize = maxOf(minBuf, sampleRate)

            try {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufferSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                audioTrack = track
                track.play()

                while (playing) {
                    val written = track.write(samples, 0, samples.size)
                    if (written < 0) break
                }
            } catch (_: Exception) {
            } finally {
                releaseTrack()
            }
        }.apply {
            name = "AlarmSynth-${stage.number}"
            isDaemon = true
            start()
        }
    }

    fun stop() {
        playing = false
        thread?.interrupt()
        releaseTrack()
        thread = null
    }

    private fun releaseTrack() {
        try {
            audioTrack?.let {
                if (it.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    it.stop()
                }
                it.release()
            }
        } catch (_: Exception) {
        }
        audioTrack = null
    }

    private fun buildStage1GentleChime(sr: Int): ShortArray {
        val total = (sr * 3.0).toInt()
        val buf = ShortArray(total)
        val notes = doubleArrayOf(523.25, 659.25, 783.99)
        for (i in 0 until total) {
            val t = i.toDouble() / sr
            var sample = 0.0
            for (n in notes.indices) {
                val start = n * 0.45
                val dt = t - start
                if (dt in 0.0..1.4) {
                    val env = sin(minOf(dt / 0.05, 1.0) * (PI / 2.0)) * exp(-dt * 2.8)
                    val tone = sin(2.0 * PI * notes[n] * dt) * 0.75 +
                        sin(2.0 * PI * notes[n] * 2.0 * dt) * 0.25
                    sample += tone * env * 0.42
                }
            }
            buf[i] = (sample.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
        }
        return buf
    }

    private fun buildStage2UrgentBeep(sr: Int): ShortArray {
        val total = (sr * 1.2).toInt()
        val buf = ShortArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / sr
            val freq = when {
                t in 0.0..0.16 -> 880.0
                t in 0.22..0.38 -> 1108.73
                t in 0.44..0.60 -> 880.0
                else -> 0.0
            }
            val sample = if (freq > 0.0) {
                (sin(2.0 * PI * freq * t) * 0.7 + sin(2.0 * PI * freq * 2.0 * t) * 0.3) * 0.85
            } else 0.0
            buf[i] = (sample.coerceIn(-0.98, 0.98) * Short.MAX_VALUE).toInt().toShort()
        }
        return buf
    }

    private fun buildStage3HarshSiren(sr: Int): ShortArray {
        val total = (sr * 1.6).toInt()
        val buf = ShortArray(total)
        var phase = 0.0
        for (i in 0 until total) {
            val t = i.toDouble() / sr
            val cycle = t % 0.4
            val freq = if (cycle < 0.2) {
                2200.0 + (cycle / 0.2) * 700.0
            } else {
                2900.0 - ((cycle - 0.2) / 0.2) * 1100.0
            }
            if (t in 1.48..1.6) {
                buf[i] = 0
            } else {
                phase += 2.0 * PI * freq / sr
                val harsh = (sin(phase) + 0.45 * sin(phase * 3.0) + 0.25 * sin(phase * 5.0))
                    .coerceIn(-1.0, 1.0)
                buf[i] = (harsh * 0.95 * Short.MAX_VALUE).toInt().toShort()
            }
        }
        return buf
    }
}
