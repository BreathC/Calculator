package com.calc.pvt.history

/**
 * Immutable calculation history entry persisted via [HistoryRepository].
 */
data class HistoryEntry(
    val id: String,
    val expression: String,
    val formattedResult: String,
    val rawResult: String,
    val timestamp: Long,
    val isPinned: Boolean = false,
    val pinnedAt: Long = 0L
)
