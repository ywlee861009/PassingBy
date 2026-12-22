package com.kero.passingby.session

/** Only a direct offline tap replaces the last request. Never persist Play prices. */
data class PriceReminder(
    val productId: String? = null,
    val requestedAt: Long = 0L,
    val shownProducts: Set<String> = emptySet(),
) {
    fun request(id: String, now: Long): PriceReminder =
        if (id in shownProducts) this else copy(productId = id, requestedAt = now)

    fun expired(now: Long) = productId != null && (now - requestedAt) !in 0L until 7 * 24 * 60 * 60_000L

    fun clear() = PriceReminder(shownProducts = shownProducts)

    fun shown() = PriceReminder(shownProducts = shownProducts + requireNotNull(productId))
}
