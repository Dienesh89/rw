package com.example.wallpaper

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Generates crisp, lightweight tactile switch clicks (no external audio assets needed)
 * plus subtle haptic clicks when toggling the study desk lamp.
 */
class LampAudioFeedback(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val clickOnSamples: ShortArray = synthesizeSwitchClick(turningOn = true)
    private val clickOffSamples: ShortArray = synthesizeSwitchClick(turningOn = false)

    fun triggerToggleFeedback(turningOn: Boolean, playSound: Boolean) {
        triggerHaptic(turningOn)
        if (playSound) {
            scope.launch { playClick(turningOn) }
        }
    }

    private fun triggerHaptic(turningOn: Boolean) {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = appContext.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val duration = if (turningOn) 18L else 14L
                val amplitude = if (turningOn) 180 else 130
                vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(16L)
            }
        } catch (_: Throwable) {
            // Safe fallback if vibration is blocked by system policy
        }
    }

    private fun playClick(turningOn: Boolean) {
        val samples = if (turningOn) clickOnSamples else clickOffSamples
        var track: AudioTrack? = null
        try {
            val bufferBytes = samples.size * 2
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(samples, 0, samples.size)
            track.play()
            Thread.sleep(75L)
        } catch (_: Throwable) {
            // Ignore audio playback errors when device is muted or restricted
        } finally {
            try {
                track?.stop()
                track?.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun synthesizeSwitchClick(turningOn: Boolean): ShortArray {
        val count = (SAMPLE_RATE * 0.055f).toInt()
        val data = ShortArray(count)
        // Two tiny damped clicks emulate a classic physical rocker desk-lamp switch
        val primaryFreq = if (turningOn) 1950.0 else 1420.0
        val bodyFreq = if (turningOn) 480.0 else 360.0
        val secondOffset = (SAMPLE_RATE * 0.011f).toInt()

        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val snap1 = sin(2.0 * PI * primaryFreq * t) * exp(-t * 520.0) * 0.45
            val body1 = sin(2.0 * PI * bodyFreq * t) * exp(-t * 210.0) * 0.30
            var total = snap1 + body1

            if (i >= secondOffset) {
                val t2 = (i - secondOffset).toDouble() / SAMPLE_RATE
                val snap2 = sin(2.0 * PI * (primaryFreq * 1.25) * t2) * exp(-t2 * 640.0) * 0.28
                total += snap2
            }

            val sample = (total * Short.MAX_VALUE * 0.65).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            data[i] = sample.toShort()
        }
        return data
    }

    companion object {
        private const val SAMPLE_RATE = 22050
    }
}
