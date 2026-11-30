package com.kero.passingby.session

data class CourseRecommendationExposure(val completedJourneys: Int, val shownAtMillis: Long) {
    fun isEligibleAfter(previous: CourseRecommendationExposure?): Boolean {
        if (completedJourneys < 1) return false
        if (previous == null) return true
        return completedJourneys - previous.completedJourneys >= COMPLETIONS_BETWEEN_RECOMMENDATIONS &&
            shownAtMillis - previous.shownAtMillis >= COOLDOWN_MILLIS
    }

    private companion object {
        const val COMPLETIONS_BETWEEN_RECOMMENDATIONS = 3
        const val COOLDOWN_MILLIS = 7 * 24 * 60 * 60 * 1000L
    }
}
