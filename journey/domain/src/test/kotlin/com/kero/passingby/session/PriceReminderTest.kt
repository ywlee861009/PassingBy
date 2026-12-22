package com.kero.passingby.session

import org.junit.Assert.*
import org.junit.Test

class PriceReminderTest {
    @Test fun latestRequestWinsAndOnlyShownProductsAreSuppressed() {
        val saved = PriceReminder().request("first", 50).request("second", 100)
        assertEquals("second", saved.productId)
        val shown = saved.shown()
        assertNull(shown.productId)
        assertEquals(0L, shown.requestedAt)
        assertEquals(shown, shown.request("second", 200))
        val next = shown.request("first", 250)
        assertEquals("first", next.productId)
        assertEquals(shown, next.clear())
    }

    @Test fun timesOutSevenDaysAfterLastTapAndRejectsClockRollback() {
        val saved = PriceReminder().request("first", 50).request("first", 100)
        val week = 604_800_000L
        assertTrue(saved.expired(99))
        assertFalse(saved.expired(100))
        assertFalse(saved.expired(100 + week - 1))
        assertTrue(saved.expired(100 + week))
    }
}
