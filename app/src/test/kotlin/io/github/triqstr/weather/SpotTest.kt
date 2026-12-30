package io.github.triqstr.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** Tests for the chosen spot, which is a ZIP code or a map position. */
class SpotTest {

    @Test
    fun `a ZIP code must be exactly five digits`() {
        assertTrue(isValidZip("44114"))
        assertTrue(isValidZip("02108"))
        assertFalse(isValidZip(""))
        assertFalse(isValidZip("4411"))
        assertFalse(isValidZip("441145"))
        assertFalse(isValidZip("4411A"))
    }

    @Test
    fun `an exact location is rounded before it is used`() {
        assertEquals("41.51,-81.70", spotAt(41.506789, -81.699123))
    }

    @Test
    fun `a location works on phones that write numbers with a comma`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals(Position(41.51, -81.70), positionIn(spotAt(41.506789, -81.699123)))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `a ZIP code is not mistaken for a location`() {
        assertNull(positionIn("44114"))
        assertNull(positionIn(""))
        assertFalse(isValidZip("41.51,-81.70"))
    }
}
