package com.arenote.app

import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    private val body = "1milk\n0eggs\n0tea"

    @Test fun countsSurviveRoundTrip() {
        assertEquals(1, doneCount(checklist(body)))
        assertEquals(2, doneCount(checklist(setDone(body, 1, true))))
        assertEquals(body, checklist(body).joinToString("\n"))
    }

    @Test fun enterSplitsIntoUncheckedItems() {
        assertEquals("1mi\n0lk\n0eggs\n0tea", editItem(body, 0, "mi\r\nlk"))
    }

    @Test fun moveAndRemoveIgnoreBadIndexes() {
        assertEquals("0eggs\n1milk\n0tea", moveItem(body, 0, 1))
        assertEquals(body, moveItem(body, 0, -1))
        assertEquals(body, removeItem(body, 9))
        assertEquals("1milk\n0tea", removeItem(body, 1))
    }

    @Test fun emptyList() {
        assertEquals("", removeItem("0", 0))
        assertTrue(checklist("").isEmpty())
        assertEquals("0", addItem(""))
        assertTrue(Note(1, isChecklist = true, body = "").isBlank)
    }

    @Test fun mediaColumn() {
        assertEquals(listOf("a.jpg"), "a.jpg".mediaNames()) // old single-image notes
        assertEquals(listOf("a.jpg", "b.jpg"), "a.jpg\nb.jpg\n".mediaNames())
        assertTrue("".mediaNames().isEmpty())
        assertEquals(listOf("b.jpg"), unusedFiles(listOf("a.jpg", "b.jpg"), listOf("a.jpg\nc.jpg", "")))
    }

    @Test fun reminderRoundTripAndScheduling() {
        val future = 2_000_000_000_000L
        val record = ReminderRecord(42L, future, "Buy|groceries\nnow", isChecklist = true, done = false)
        val encoded = encodeReminder(record)
        val decoded = decodeReminder(42L, encoded)
        assertNotNull(decoded)
        assertEquals(42L, decoded!!.noteId)
        assertEquals(future, decoded.timeMillis)
        assertEquals("Buy groceries now", decoded.title)
        assertTrue(decoded.isChecklist)
        assertFalse(decoded.done)
        assertTrue(shouldScheduleReminder(decoded, 1_000_000_000_000L))
        assertFalse(shouldScheduleReminder(decoded, future + 1L))
        assertFalse(shouldScheduleReminder(decoded.copy(done = true), 1_000_000_000_000L))
        assertNull(decodeReminder(1L, "invalid"))
    }

    @Test fun labelHelpers() {
        assertEquals("Work", normalizeLabel("  Work\n"))
        assertEquals(listOf("Work"), toggleLabelInList(emptyList(), "Work"))
        assertTrue(toggleLabelInList(listOf("Work"), "work").isEmpty())
    }
}
