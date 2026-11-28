package de.bauphoto.ui.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class FormatDistanceTest {
    @Test fun meters() = assertEquals("85 m", formatDistance(85.4))
    @Test fun kilometers_germanDecimal() = assertEquals("1,2 km", formatDistance(1234.0))
    @Test fun unknown() = assertEquals("", formatDistance(null))
}
