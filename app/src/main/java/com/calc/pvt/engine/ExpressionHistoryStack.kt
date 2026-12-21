package com.calc.pvt.engine

/**
 * Bounded 25-step Undo / Redo state stack for main calculator expression editing.
 * Pure Kotlin for deterministic unit testing and bundle serialization survival.
 */
class ExpressionHistoryStack(private val maxSteps: Int = DEFAULT_MAX_STEPS) {

    data class Snapshot(
        val expression: String,
        val justCommittedResult: Boolean
    )

    private val undoStack = ArrayDeque<Snapshot>(maxSteps)
    private val redoStack = ArrayDeque<Snapshot>(maxSteps)

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    val undoSize: Int
        get() = undoStack.size

    val redoSize: Int
        get() = redoStack.size

    /**
     * Records [before] right before applying a user mutation that results in [after].
     * Ignored when [before] equals [after]. Any real mutation clears the Redo stack.
     */
    fun recordTransition(before: Snapshot, after: Snapshot) {
        if (before == after) return
        if (undoStack.size >= maxSteps) {
            undoStack.removeFirst()
        }
        undoStack.addLast(before)
        redoStack.clear()
    }

    fun undo(current: Snapshot): Snapshot? {
        if (undoStack.isEmpty()) return null
        val previous = undoStack.removeLast()
        if (redoStack.size >= maxSteps) {
            redoStack.removeFirst()
        }
        redoStack.addLast(current)
        return previous
    }

    fun redo(current: Snapshot): Snapshot? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        if (undoStack.size >= maxSteps) {
            undoStack.removeFirst()
        }
        undoStack.addLast(current)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    fun exportUndoExpressions(): ArrayList<String> = ArrayList(undoStack.map { it.expression })
    fun exportUndoCommitted(): BooleanArray = BooleanArray(undoStack.size) { undoStack[it].justCommittedResult }

    fun exportRedoExpressions(): ArrayList<String> = ArrayList(redoStack.map { it.expression })
    fun exportRedoCommitted(): BooleanArray = BooleanArray(redoStack.size) { redoStack[it].justCommittedResult }

    fun restore(
        undoExpressions: List<String>?,
        undoCommitted: BooleanArray?,
        redoExpressions: List<String>?,
        redoCommitted: BooleanArray?
    ) {
        undoStack.clear()
        redoStack.clear()
        if (undoExpressions != null && undoCommitted != null) {
            val count = minOf(undoExpressions.size, undoCommitted.size)
            val start = (count - maxSteps).coerceAtLeast(0)
            for (i in start until count) {
                undoStack.addLast(Snapshot(undoExpressions[i], undoCommitted[i]))
            }
        }
        if (redoExpressions != null && redoCommitted != null) {
            val count = minOf(redoExpressions.size, redoCommitted.size)
            val start = (count - maxSteps).coerceAtLeast(0)
            for (i in start until count) {
                redoStack.addLast(Snapshot(redoExpressions[i], redoCommitted[i]))
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_STEPS = 25
    }
}
