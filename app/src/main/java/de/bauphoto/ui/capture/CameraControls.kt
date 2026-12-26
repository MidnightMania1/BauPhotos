package de.bauphoto.ui.capture

import java.util.Locale
import kotlin.math.roundToInt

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

/** Zoom buttons the camera supports; the lowest stop is the wide camera's own minimum (e.g. 0,6×) if it has one. */
fun zoomStops(min: Float, max: Float): List<Float> {
    val wide = if (min <= 0.6f) listOf(min) else emptyList()
    return wide + listOf(1f, 2f, 5f).filter { it in min..max }
}

/** "0,5×", "1×", "2,4×". */
fun formatZoom(r: Float): String {
    val tenths = (r * 10).roundToInt()
    return (if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10},${tenths % 10}") + "×"
}

/** "00:42", "1:02:05". */
fun formatDuration(ms: Long): String {
    val s = ms / 1000
    val (h, m, sec) = Triple(s / 3600, s % 3600 / 60, s % 60)
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%02d:%02d", m, sec)
}
