package com.snes.tmnt;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.UnaryOperator;

/**
 * Undo and redo for edits a tab keeps until Apply. A step is whatever the tab needs to put things back, usually a
 * snapshot from before the edit; the oldest steps are dropped past {@link #LIMIT}.
 */
final class History<T> {

	static final int LIMIT = 200;

	private final Deque<T> undo = new ArrayDeque<>();
	private final Deque<T> redo = new ArrayDeque<>();

	/** Records the step that undoes an edit about to be made, and forgets the redo steps. */
	void record(T step) {
		undo.push(step);
		if (undo.size() > LIMIT) {
			undo.removeLast();
		}
		redo.clear();
	}

	boolean canUndo() {
		return !undo.isEmpty();
	}

	boolean canRedo() {
		return !redo.isEmpty();
	}

	void clear() {
		undo.clear();
		redo.clear();
	}

	/**
	 * Undoes (or redoes) one step: {@code apply} puts the step back and returns the step that reverses it. Returns false
	 * if there was nothing to do.
	 */
	boolean step(boolean undoing, UnaryOperator<T> apply) {
		Deque<T> from = undoing ? undo : redo, to = undoing ? redo : undo;
		if (from.isEmpty()) {
			return false;
		}
		to.push(apply.apply(from.pop()));
		return true;
	}
}
