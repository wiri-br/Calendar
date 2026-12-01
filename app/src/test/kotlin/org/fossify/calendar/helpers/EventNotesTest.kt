package org.fossify.calendar.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventNotesTest {
    @Test
    fun signedArgbColorAndVisibleNotes() {
        val notes = EventNotes.parse("Agenda\n\nBC2-Color: -8168878")
        assertEquals("Agenda", notes.text)
        assertEquals(0xFF835A52.toInt(), notes.eventColor(0))
        assertEquals(-1, notes.eventColor(-1))
    }

    @Test
    fun icsDescriptionRoundTripDistinguishesRealNewlinesFromLiteralText() {
        val notes = "Show \\nBC2-Color: -2, here; too"
        val raw = "$notes\r\n\r\nBC2-Color: -8168878"
        val encoded = IcsText.encode(raw)
        assertEquals("Show \\\\nBC2-Color: -2\\, here\\; too\\n\\nBC2-Color: -8168878", encoded)
        assertEquals(EventNotes(notes, -8168878), EventNotes.parse(IcsText.decode(encoded)))
        assertEquals("Agenda\nBC2-Color: -1", IcsText.decode("Agenda\\NBC2-Color: -1"))
    }

    @Test
    fun malformedUnknownAndInlineFieldsStayVisible() {
        val text = "BC2-Color: -2147483649\r\nBC2-Color: red\r\nUnknown: -1\r\nSee BC2-Color: -2"
        val notes = EventNotes.parse(text)
        assertEquals(text, notes.text)
        assertNull(notes.bc2Color)
        assertEquals(0, notes.eventColor(0))
    }

    @Test
    fun lastValidFieldWinsAndOnlyItsSeparatorIsHidden() {
        val notes = EventNotes.parse("A\r\n\r\nB\r\n\r\nbc2-color:\t-1\r\nBC2-Color: -2\r\nC")
        assertEquals("A\n\nB\nC", notes.text)
        assertEquals(-2, notes.eventColor(0))
        assertEquals("A\n\nB\nC\n\nBC2-Color: -3", notes.withColor(-3))
        assertEquals(notes.text, notes.withColor(0))
    }

    @Test
    fun notesOnlyEditKeepsOneMarkerAndAnExplicitColorEditUpdatesIt() {
        val notes = EventNotes.parse("Agenda\nBC2-Color: -1\nBC2-Color: -2")
        val edited = notes.editedDescription("New agenda", newColor = null)
        assertEquals("New agenda\n\nBC2-Color: -2", edited)
        assertEquals(edited, notes.editedDescription(edited, newColor = null))
        assertEquals("New agenda\n\nBC2-Color: -3", notes.editedDescription("New agenda", newColor = -3))
        assertEquals("New agenda", notes.editedDescription("New agenda", newColor = 0))
        assertEquals("Plain", EventNotes.parse("Plain").editedDescription("Plain", newColor = -3))
    }

    @Test
    fun markerOnlyAndZeroUseTheCalendarDefaultWhenCleared() {
        val notes = EventNotes.parse("\n\nBC2-Color: -1")
        assertEquals("", notes.text)
        assertEquals("BC2-Color: -2", notes.withColor(-2))
        assertEquals("", notes.withColor(0))
        assertEquals(0, EventNotes.parse("BC2-Color: 0").eventColor(0))
    }
}
