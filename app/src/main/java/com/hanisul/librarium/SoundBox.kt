package com.hanisul.librarium

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool

enum class Sound(val res: Int) {
    SHELF(R.raw.shelf), WINDOW(R.raw.window), GEAR(R.raw.gear), LAMP(R.raw.lamp), COVER(R.raw.cover)
}

/** Short effects. Never asks for audio focus, so music keeps playing; silent whenever the phone is. */
class SoundBox(context: Context) {
    var enabled = true
    private val audio = context.getSystemService(AudioManager::class.java)
    private val pool = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val ids = Sound.entries.associateWith { pool.load(context, it.res, 1) }

    fun play(sound: Sound) {
        if (enabled && audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) pool.play(ids.getValue(sound), 1f, 1f, 1, 0, 1f)
    }
}
