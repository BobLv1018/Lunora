package com.lladlam.melox.playback.karaoke

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class KaraokeMix(
    val enabled: Boolean = false,
    val vocals: Int = 34,
    val backing: Int = 100,
    val preferNpu: Boolean = true,
) {
    fun normalized() = copy(vocals = vocals.coerceIn(0, 150), backing = backing.coerceIn(0, 150))
}

internal object Karaoke {
    private val mix = MutableStateFlow(KaraokeMix())
    val settings = mix.asStateFlow()
    private val message = MutableStateFlow("已关闭 · 原声直通")
    val status = message.asStateFlow()
    private lateinit var prefs: SharedPreferences
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val save = Runnable {
        val value = mix.value
        prefs.edit().putBoolean("enabled", value.enabled).putInt("vocals", value.vocals)
            .putInt("backing", value.backing).putBoolean("preferNpu", value.preferNpu).apply()
    }

    fun initialize(context: Context) {
        prefs = context.getSharedPreferences("lunora_karaoke", Context.MODE_PRIVATE)
        mix.value = KaraokeMix(prefs.getBoolean("enabled", false), prefs.getInt("vocals", 34),
            prefs.getInt("backing", 100), prefs.getBoolean("preferNpu", true)).normalized()
        idle()
    }

    fun update(value: KaraokeMix) {
        val before = mix.value
        val next = value.normalized()
        if (before == next) return
        mix.value = next
        val switching = before.enabled != next.enabled || before.preferNpu != next.preferNpu
        if (switching || before.vocals == before.backing || next.vocals == next.backing) idle()
        handler.removeCallbacks(save)
        if (switching) save.run() else handler.postDelayed(save, 200L)
    }

    fun idle() {
        val value = mix.value
        message.value = when {
            !value.enabled -> "已关闭 · 原声直通"
            value.vocals == value.backing -> "同等增益 · 无需分离"
            else -> "等待可处理的音频"
        }
    }

    fun report(value: KaraokeMix, detail: String) {
        if (value.enabled && mix.value == value) message.value = detail
    }
}
