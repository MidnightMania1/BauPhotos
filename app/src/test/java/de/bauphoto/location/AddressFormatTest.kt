package de.bauphoto.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressFormatTest {
    @Test fun full() = assertEquals("Hauptstr 12, München", formatAddress("Hauptstr", "12", "München"))
    @Test fun withoutNumber() = assertEquals("Hauptstr, München", formatAddress("Hauptstr", null, "München"))
    @Test fun onlyCity() = assertEquals("München", formatAddress(null, "12", "München"))
    @Test fun streetOnly() = assertEquals("Hauptstr 12", formatAddress("Hauptstr", "12", null))
    @Test fun blanksTreatedAsMissing() = assertEquals("München", formatAddress(" ", "", "München"))
    @Test fun nothing() = assertNull(formatAddress(null, null, null))
}
