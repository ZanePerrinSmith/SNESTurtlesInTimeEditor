package com.snes.tmnt;

/**
 * A tab that keeps its edits until they're applied (Apply, Save patch or Export), because writing them can move data
 * in the ROM. Saving writes every such tab's edits first, and unwritten edits count as unsaved.
 */
interface PendingEditor extends EditorTab {

	/** True if there are edits not yet written into the ROM. */
	boolean modified();

	/** Writes the pending edits into the ROM. Returns false if that failed (the tab has said why). */
	boolean flush();

	/** True if Ctrl+Z belongs to this tab's own history rather than the ROM's. */
	default boolean hasPendingEdits() {
		return false;
	}

	/**
	 * True if this tab's own history has a step to redo. Ctrl+Y redoes it even when undoing left nothing pending (so
	 * {@link #hasPendingEdits} is false).
	 */
	default boolean canRedo() {
		return false;
	}

	/** Undoes (or redoes) one step of this tab's own history. */
	default void step(boolean undo) {
	}
}
