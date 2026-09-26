package com.sideroca.shinian

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** 删除文字的「噼啪」声（进程级单例；140ms 节流，避免连删时机关枪） */
object BurnSound {

    private var pool: SoundPool? = null
    private var snd = 0
    private var last = 0L

    fun play(c: Context) {
        try {
            if (pool == null) {
                val sp = SoundPool.Builder()
                    .setMaxStreams(3)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .build()
                snd = sp.load(c.applicationContext, R.raw.burn_crackle, 1)
                pool = sp
            }
            val now = System.currentTimeMillis()
            if (now - last < 140) return
            last = now
            pool?.play(snd, 0.20f, 0.20f, 1, 0, 1f)
        } catch (e: Exception) {
        }
    }
}
