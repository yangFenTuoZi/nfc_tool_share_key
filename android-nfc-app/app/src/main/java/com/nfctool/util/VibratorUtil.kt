package com.nfctool.util

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi

interface VibratorFeedback {
    fun playDetectionFeedback()
    fun playErrorFeedback()
    fun release()
}

fun vibratorFeedback(context: Context): VibratorFeedback {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        NewVibratorFeedback(context)
    } else {
        LegacyVibratorFeedback(context)
    }
}

@RequiresApi(Build.VERSION_CODES.S)
class NewVibratorFeedback(
    context: Context
) : VibratorFeedback {
    private val vibratorManager =
        context.getSystemService(VibratorManager::class.java)

    private val vibrator = vibratorManager.defaultVibrator

    private val toneGenerator =
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)

    override fun playDetectionFeedback() {
        synchronized(this) {
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(
                        200,
                        VibrationEffect.DEFAULT_AMPLITUDE
                    )
                )
            }
        }

        toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
    }

    override fun playErrorFeedback() {
        synchronized(this) {
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(
                        longArrayOf(0, 200, 100, 200),
                        intArrayOf(
                            0,
                            VibrationEffect.DEFAULT_AMPLITUDE,
                            0,
                            VibrationEffect.DEFAULT_AMPLITUDE
                        ),
                        -1
                    )
                )
            }
        }

        toneGenerator.startTone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 300)
    }

    override fun release() {
        toneGenerator.release()
    }
}

@Suppress("DEPRECATION")
class LegacyVibratorFeedback(
    context: Context
) : VibratorFeedback {
    private val vibrator = context.getSystemService<Vibrator>(Vibrator::class.java)
    private var toneGenerator: ToneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100)

    override fun playDetectionFeedback() {
        synchronized(this) {
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(200)
            }
        }
        toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
    }

    override fun playErrorFeedback() {
        synchronized(this) {
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(longArrayOf(0, 200, 100, 200), -1)
            }
        }
        toneGenerator.startTone(ToneGenerator.TONE_CDMA_ABBR_ALERT, 300)
    }

    override fun release() {
        toneGenerator.release()
    }
}
