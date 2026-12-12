package de.bauphoto.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteSearchTest {
    private fun s(name: String, q: String, address: String? = null) = searchScore(name, address, q)

    @Test fun partialWord_matches() = assertTrue(s("Hauptstr 12", "haupt") > 0)

    @Test fun caseAndUmlauts_ignored() {
        assertTrue(s("Weg 3, München", "munchen") > 0)
        assertTrue(s("Weg 3, München", "MUENCHEN") > 0)
        assertTrue(s("Große Straße 1", "strasse") > 0)
    }

    @Test fun moreMatchingWords_rankHigher() = assertTrue(s("Hauptstr 12", "haupt 12") > s("Hauptstr 5", "haupt 12"))

    @Test fun nameStart_beforeWordMiddle() = assertTrue(s("Straße 1", "str") > s("Hauptstr 1", "str"))

    @Test fun exactName_onTop() = assertTrue(s("Weg 3", "weg 3") > s("Weg 3a", "weg 3"))

    @Test fun noMatch_isZero() = assertEquals(0, s("Hauptstr 12", "bahnhof"))

    @Test fun addressMatches_butLowerThanName() {
        val viaAddress = s("Baustelle 2026", "haupt", address = "Hauptstr 12, Ulm")
        assertTrue(viaAddress > 0)
        assertTrue(s("Hauptstr 12", "haupt") > viaAddress)
    }
}
