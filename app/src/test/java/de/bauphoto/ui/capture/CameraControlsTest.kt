package de.bauphoto.ui.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraControlsTest {
    @Test fun flash_photoMode_cyclesThroughAllFour() {
        val seen = generateSequence(FlashSetting.OFF) { it.next(videoMode = false) }.take(5).toList()
        assertEquals(listOf(FlashSetting.OFF, FlashSetting.AUTO, FlashSetting.ON, FlashSetting.TORCH, FlashSetting.OFF), seen)
    }

    @Test fun flash_videoMode_onlyOffAndTorch() {
        assertEquals(FlashSetting.TORCH, FlashSetting.OFF.next(videoMode = true))
        assertEquals(FlashSetting.OFF, FlashSetting.TORCH.next(videoMode = true))
        assertEquals(FlashSetting.TORCH, FlashSetting.AUTO.next(videoMode = true)) // AUTO acts as off in video
    }

    @Test fun flash_effective_inVideoModeFlashCountsAsOff() {
        assertEquals(FlashSetting.OFF, FlashSetting.ON.effective(videoMode = true))
        assertEquals(FlashSetting.OFF, FlashSetting.AUTO.effective(videoMode = true))
        assertEquals(FlashSetting.TORCH, FlashSetting.TORCH.effective(videoMode = true))
        assertEquals(FlashSetting.ON, FlashSetting.ON.effective(videoMode = false))
    }

    @Test fun zoomStops_onlyWhatTheCameraCan() {
        assertEquals(listOf(1f, 2f, 5f), zoomStops(1f, 8f))
        assertEquals(listOf(0.5f, 1f, 2f, 5f), zoomStops(0.5f, 10f))
        assertEquals(listOf(0.6f, 1f, 2f, 5f), zoomStops(0.6f, 10f)) // wide camera that only reaches 0.6×
        assertEquals(listOf(1f, 2f), zoomStops(1f, 2f))
    }

    @Test fun formatZoom_germanComma() {
        assertEquals("0,5×", formatZoom(0.5f))
        assertEquals("1×", formatZoom(1f))
        assertEquals("2,4×", formatZoom(2.43f))
    }

    @Test fun formatDuration_minutesAndHours() {
        assertEquals("00:00", formatDuration(0))
        assertEquals("00:42", formatDuration(42_000))
        assertEquals("1:02:05", formatDuration(3_725_000))
    }
}
