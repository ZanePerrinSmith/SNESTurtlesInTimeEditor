package com.snes.tmnt;

import java.util.function.Consumer;

/** A tab of the main window: it shows part of the ROM, reloads when the ROM changes, and reports to the status bar. */
interface EditorTab {

	/** Reloads what the tab shows from the ROM (after an edit elsewhere, an undo, or switching to the tab). */
	void romChanged();

	void setStatusSink(Consumer<String> status);

	/**
	 * Replaces a combo box's items, keeping the selected one if it's still there (else the first). The new model holds
	 * a selection from the start, so a listener never sees an empty box.
	 */
	static <T> void setItems(javax.swing.JComboBox<T> box, java.util.List<? extends T> items) {
		Object keep = box.getSelectedItem();
		javax.swing.DefaultComboBoxModel<T> m = new javax.swing.DefaultComboBoxModel<>();
		for (T t : items) {
			m.addElement(t);
		}
		m.setSelectedItem(items.contains(keep) ? keep : items.isEmpty() ? null : items.getFirst());
		box.setModel(m);
	}

	/** The four turtles, or only {@code slot} while an added character in that slot is edited. */
	static java.util.List<TurtleSprites.Turtle> turtles(TurtleSprites.Turtle slot) {
		return slot == null ? java.util.List.of(TurtleSprites.Turtle.values()) : java.util.List.of(slot);
	}
}
