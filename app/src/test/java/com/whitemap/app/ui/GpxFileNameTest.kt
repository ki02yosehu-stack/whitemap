package com.whitemap.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GpxFileNameTest {
    @Test
    fun usesMapNameWithoutCharactersFilesCannotHave() {
        assertEquals("whitemap-旅行.gpx", gpxFileName("旅行"))
        assertEquals("whitemap-夏_北海道.gpx", gpxFileName("夏/北海道"))
        assertEquals("whitemap-a_b.gpx", gpxFileName(" a : b "))
        assertEquals("whitemap-all.gpx", gpxFileName("///"))
        assertEquals("whitemap-all.gpx", gpxFileName(null))
    }
}
