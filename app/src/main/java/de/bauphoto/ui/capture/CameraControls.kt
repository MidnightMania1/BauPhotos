package de.bauphoto.ui.capture

import java.util.Locale

/** Flash button state; TORCH = continuous light (shafts, videos). */
enum class FlashSetting(val label: String) {
    OFF("Blitz aus"), AUTO("Blitz automatisch"), ON("Blitz an"), TORCH("Dauerlicht");

    /** Next state on tap. A flash makes no sense for video, so there it only toggles the light. */
    fun next(videoMode: Boolean): FlashSetting =
        if (videoMode) {
            if (effective(true) == TORCH) OFF else TORCH
        } else {
            entries[(ordinal + 1) % entries.size]
        }

    /** What actually applies: in video mode AUTO/ON behave like OFF. */
    fun effective(videoMode: Boolean): FlashSetting = if (videoMode && (this == AUTO || this == ON)) OFF else this
}

/** "00:42", "1:02:05". */
fun formatDuration(ms: Long): String {
    val s = ms / 1000
    val (h, m, sec) = Triple(s / 3600, s % 3600 / 60, s % 60)
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%02d:%02d", m, sec)
}
