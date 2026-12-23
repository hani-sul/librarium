package com.hanisul.librarium

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool

enum class Sound(val res: Int) {
    SHELF_MOVE(R.raw.shelf_move), SHELF_STOP(R.raw.shelf_stop), WINDOW(R.raw.window), WINDOW_CLOSE(R.raw.window_close), GEAR(R.raw.gear),
    LAMP_ON(R.raw.lamp_on), LAMP_OFF(R.raw.lamp_off), COVER(R.raw.cover), ASH(R.raw.ash), TICK(R.raw.tick),
    CROW(R.raw.crow), WINGS(R.raw.wings),
}

/** Short effects. Never asks for audio focus, so music keeps playing; silent whenever the phone is. */
class SoundBox(context: Context) {
    var enabled = true
    private val audio = context.getSystemService(AudioManager::class.java)
    private val pool = SoundPool.Builder().setMaxStreams(5).setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val ids = Sound.entries.associateWith { pool.load(context, it.res, 1) }

    private fun start(sound: Sound, volume: Float, repeat: Int): Int =
        if (enabled && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) pool.play(ids.getValue(sound), volume, volume, 1, repeat, 1f) else 0

    fun play(sound: Sound, volume: Float = 1f) { start(sound, volume, 0) }

    /** A sound that goes on until it is stopped, for as long as something moves. */
    inner class Loop internal constructor(private val stream: Int) {
        fun set(volume: Float, rate: Float = 1f) {
            if (stream == 0) return
            pool.setVolume(stream, volume, volume)
            pool.setRate(stream, rate)
        }
        fun stop() { if (stream != 0) pool.stop(stream) }
    }

    fun loop(sound: Sound, volume: Float = 0f) = Loop(start(sound, volume, -1))
}
