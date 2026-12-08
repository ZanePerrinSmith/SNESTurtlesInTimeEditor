package com.snes.tmnt;

import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.nio.file.Files;
import java.nio.file.Path;

/** Sprite viewer/editor for Teenage Mutant Ninja Turtles IV: Turtles in Time (SNES). Optional argument: ROM path. */
public final class Main {

	private Main() {
	}

	public static void main(String[] args) {
		SwingUtilities.invokeLater(() -> {
			try {
				UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
			} catch (Exception ignored) {
				// Keep the default look and feel.
			}
			MainWindow window = new MainWindow();
			window.setVisible(true);
			Path rom = args.length > 0 ? Path.of(args[0]) : window.lastRom();
			if (rom != null && Files.isRegularFile(rom)) {
				window.openRom(rom);
			}
		});
	}
}
