package com.calc.pvt.notes

/**
 * Immutable encrypted vault note entry.
 */
data class NoteItem(
    val id: String,
    val title: String,
    val body: String,
    val createdAt: Long,
    val updatedAt: Long
)
