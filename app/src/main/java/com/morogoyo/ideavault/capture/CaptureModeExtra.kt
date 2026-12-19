package com.morogoyo.ideavault.capture

object CaptureModeExtra {
    const val KEY = "capture_mode"
    const val TEXT = "text"
    const val STYLUS = "stylus"
    const val VOICE = "voice"

    fun normalize(raw: String?): String = when (raw?.lowercase()) {
        VOICE -> VOICE
        STYLUS -> STYLUS
        else -> TEXT
    }
}
