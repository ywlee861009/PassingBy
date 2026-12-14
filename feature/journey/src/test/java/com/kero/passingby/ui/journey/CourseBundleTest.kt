package com.kero.passingby.ui.journey

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CourseBundleTest {
    private val members = CourseBundle.members

    @Test fun packGrantsOnlyTheOriginalTenProductsOnPurchaseOrRestore() {
        assertEquals(10, members.size)
        assertEquals(members, CourseBundle.expand(setOf(CourseBundle.ID)))
        assertEquals(members + "future", CourseBundle.expand(setOf(CourseBundle.ID, "future")))
        assertEquals(setOf("course_portugal"), CourseBundle.expand(setOf("course_portugal")))
    }

    @Test fun hideUntilSnapshotAndWhenItemsAreMissingOwnedOrPending() {
        val none = emptySet<String>()
        assertTrue(CourseBundle.canOffer(true, members, none, none))
        assertFalse(CourseBundle.canOffer(false, members, none, none))
        assertFalse(CourseBundle.canOffer(true, members - members.first(), none, none))
        assertFalse(CourseBundle.canOffer(true, members, none, setOf(CourseBundle.ID)))
        for (member in members) {
            assertFalse(CourseBundle.canOffer(true, members, setOf(member), none))
            assertFalse(CourseBundle.canOffer(true, members, none, setOf(member)))
        }
    }
}
