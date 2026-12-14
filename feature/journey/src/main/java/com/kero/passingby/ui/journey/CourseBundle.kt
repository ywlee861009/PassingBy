package com.kero.passingby.ui.journey

/** The contents of a purchased pack must not change when new routes are released. */
internal object CourseBundle {
    const val ID = "course_bundle_10"
    val members = setOf(
        "course_korea_jeolla", "course_korea_gangneung", "course_china_north", "course_china_south",
        "course_portugal", "course_france", "course_usa_pacific_coast", "course_usa_grand_canyon",
        "course_india_darjeeling", "course_india_pamban",
    )

    fun expand(products: Set<String>): Set<String> =
        if (ID in products) products - ID + members else products

    fun canOffer(checked: Boolean, available: Set<String>, owned: Set<String>, pending: Set<String>): Boolean =
        checked && available.containsAll(members) && ID !in pending && members.none { it in owned || it in pending }
}
