package com.vabotham.core

/** Bounded compensating Undo/Redo stack cleared on mode/account switch. */
class UndoStack<L>(private val maxEntries: Int = 50) {
    data class Entry<L>(
        val label: L,
        val undo: suspend () -> Unit,
        val redo: suspend () -> Unit,
    )

    private val undoList = ArrayDeque<Entry<L>>()
    private val redoList = ArrayDeque<Entry<L>>()

    val canUndo: Boolean get() = undoList.isNotEmpty()
    val canRedo: Boolean get() = redoList.isNotEmpty()

    fun push(entry: Entry<L>) {
        if (undoList.size >= maxEntries) undoList.removeFirst()
        undoList.addLast(entry)
        redoList.clear()
    }

    suspend fun undoLast(): L? {
        val entry = takeUndo() ?: return null
        try {
            entry.undo()
        } catch (t: Throwable) {
            restoreUndo(entry)
            throw t
        }
        completeUndo(entry)
        return entry.label
    }

    suspend fun redoLast(): L? {
        val entry = takeRedo() ?: return null
        try {
            entry.redo()
        } catch (t: Throwable) {
            restoreRedo(entry)
            throw t
        }
        completeRedo(entry)
        return entry.label
    }

    fun takeUndo(): Entry<L>? {
        val entry = undoList.lastOrNull() ?: return null
        undoList.removeLastOrNull()
        return entry
    }

    fun restoreUndo(entry: Entry<L>) {
        undoList.addLast(entry)
    }

    fun completeUndo(entry: Entry<L>) {
        redoList.addLast(entry)
    }

    fun takeRedo(): Entry<L>? {
        val entry = redoList.lastOrNull() ?: return null
        redoList.removeLastOrNull()
        return entry
    }

    fun restoreRedo(entry: Entry<L>) {
        redoList.addLast(entry)
    }

    fun completeRedo(entry: Entry<L>) {
        if (undoList.size >= maxEntries) undoList.removeFirst()
        undoList.addLast(entry)
    }

    fun clear() {
        undoList.clear()
        redoList.clear()
    }
}
