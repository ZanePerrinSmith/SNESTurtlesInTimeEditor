package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/** Views and edits the turtle-select screen portraits. */
public final class SelectScreenPanel extends JPanel implements PendingEditor {

	private enum Tool {PENCIL, PICKER}

	private final EditorModel model;
	private final JComboBox<TurtleSprites.Turtle> turtle = new JComboBox<>(TurtleSprites.Turtle.values());
	private final JCheckBox allColour = new JCheckBox("All in colour");
	private final JCheckBox grid = new JCheckBox("Tile grid");
	private final JLabel info = new JLabel(" ");
	private final JPanel swatches = new JPanel(new GridLayout(1, 16, 2, 0));
	private final Canvas canvas = new Canvas();
	private SelectScreen screen;
	private Tool tool = Tool.PENCIL;
	private int colour = 4;
	private Consumer<String> status = s -> {
	};

	public SelectScreenPanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		bar.add(new JLabel("Portrait:"));
		bar.add(turtle);
		ButtonGroup g = new ButtonGroup();
		for (Tool t : Tool.values()) {
			JToggleButton b = new JToggleButton(t == Tool.PENCIL ? "Pencil" : "Picker", t == tool);
			b.addActionListener(e -> tool = t);
			g.add(b);
			bar.add(b);
		}
		bar.add(allColour);
		bar.add(grid);
		bar.add(button("Apply to ROM", e -> flush()));
		bar.add(button("Revert", e -> reload()));
		bar.add(button("Export PNG...", e -> exportPng()));
		bar.add(button("Import PNG...", e -> importPng()));
		turtle.addActionListener(e -> {
			fillSwatches();
			canvas.repaint();
		});
		allColour.addActionListener(e -> canvas.repaint());
		grid.addActionListener(e -> canvas.repaint());

		JPanel pal = new JPanel(new BorderLayout());
		pal.setBorder(BorderFactory.createTitledBorder("Portrait palette (click to paint with, double-click to change)"));
		JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT));
		row.add(swatches);
		row.add(button("Silhouette colour...", e -> editSilhouette()));
		pal.add(row, BorderLayout.CENTER);
		JPanel south = new JPanel(new BorderLayout());
		info.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		south.add(info, BorderLayout.NORTH);
		south.add(pal, BorderLayout.CENTER);

		add(bar, BorderLayout.NORTH);
		add(canvas, BorderLayout.CENTER);
		add(south, BorderLayout.SOUTH);
	}

	private static JButton button(String text, java.awt.event.ActionListener l) {
		JButton b = new JButton(text);
		b.addActionListener(l);
		return b;
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	/** Called when a ROM is opened: discards any pending edits. */
	public void romLoaded() {
		reload();
	}

	/** Reloads from the ROM unless there are edits not yet applied. */
	public void romChanged() {
		if (screen == null || !screen.modified()) {
			reload();
		} else {
			fillSwatches();
			canvas.repaint();
		}
	}

	private void reload() {
		Rom rom = model.rom();
		screen = rom != null && TurtleSprites.supports(rom) ? SelectScreen.load(rom.data()) : null;
		fillSwatches();
		updateInfo();
		canvas.repaint();
	}

	private TurtleSprites.Turtle current() {
		return (TurtleSprites.Turtle) turtle.getSelectedItem();
	}

	private Palette palette(TurtleSprites.Turtle t) {
		return SelectScreen.colourPalette(model.rom().data(), t);
	}

	private void fillSwatches() {
		swatches.removeAll();
		if (screen == null) {
			swatches.revalidate();
			return;
		}
		Palette p = palette(current());
		for (int i = 0; i < 16; i++) {
			int idx = i;
			JComponent s = new JComponent() {
				@Override
				protected void paintComponent(Graphics g) {
					g.setColor(new Color(p.rgb(idx)));
					g.fillRect(0, 0, getWidth(), getHeight());
					if (idx == 0) {
						g.setColor(Color.GRAY);
						g.drawLine(0, getHeight(), getWidth(), 0);
					}
					if (idx == colour) {
						g.setColor(Color.WHITE);
						g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
						g.setColor(Color.BLACK);
						g.drawRect(1, 1, getWidth() - 3, getHeight() - 3);
					}
				}
			};
			s.setPreferredSize(new Dimension(26, 26));
			s.setToolTipText(idx == 0 ? "0: transparent" : idx == 1 || idx == 15 ? idx + ": black (fixed by the game)" : idx + ": double-click to change");
			s.addMouseListener(new MouseAdapter() {
				@Override
				public void mouseClicked(MouseEvent e) {
					colour = idx;
					if (e.getClickCount() == 2 && idx >= 2 && idx <= 14) {
						editColour(idx);
					}
					swatches.repaint();
					canvas.repaint();
				}
			});
			swatches.add(s);
		}
		swatches.revalidate();
		swatches.repaint();
	}

	private void editColour(int idx) {
		TurtleSprites.Turtle t = current();
		Palette p = palette(t);
		Color c = JColorChooser.showDialog(this, t + " portrait colour " + idx, new Color(p.rgb(idx)));
		if (c == null) {
			return;
		}
		p.setBgr(idx, Palette.rgbToBgr(c.getRGB()));
		model.snapshotRanges(new int[]{SelectScreen.colourPaletteOffset(t)}, 26);
		SelectScreen.writeColourPalette(model.rom().data(), t, p);
		model.romEdited();
		fillSwatches();
		canvas.repaint();
		status.accept("Changed " + t + "'s portrait colour " + idx);
	}

	private void editSilhouette() {
		if (screen == null) {
			return;
		}
		TurtleSprites.Turtle t = current();
		Color c = JColorChooser.showDialog(this, t + " silhouette (shown when not selected)",
				new Color(Palette.bgrToRgb(SelectScreen.silhouette(model.rom().data(), t))));
		if (c == null) {
			return;
		}
		model.snapshotRanges(new int[]{SelectScreen.silhouetteOffset(t)}, 30);
		SelectScreen.writeSilhouette(model.rom().data(), t, Palette.rgbToBgr(c.getRGB()));
		model.romEdited();
		canvas.repaint();
		status.accept("Changed " + t + "'s silhouette colour");
	}

	private void updateInfo() {
		if (screen == null) {
			info.setText(model.rom() == null ? " " : "The select screen's data doesn't match Turtles in Time (USA).");
			return;
		}
		info.setText(String.format("<html>Each portrait is a 64-pixel column. Painting an empty spot gives that cell a new tile "
						+ "(%d of %d tiles used). %s</html>", screen.tileCount(), SelectScreen.MAX_TILES,
				screen.modified() ? "<b>Edits not yet in the ROM: Apply to ROM (Save patch does it too).</b>" : "In the ROM."));
	}

	/** True if there are edits not yet written into the ROM. */
	public boolean modified() {
		return screen != null && screen.modified();
	}

	/** Writes pending edits into the ROM. Returns false if that failed. */
	public boolean flush() {
		if (screen == null || !screen.modified()) {
			return true;
		}
		try {
			Rom rom = model.rom();
			boolean wasExpanded = Expansion.isExpanded(rom);
			model.applyWrites(screen::encode);
			screen = SelectScreen.load(rom.data());
			updateInfo();
			canvas.repaint();
			status.accept("Select screen written to the ROM" + (!wasExpanded && Expansion.isExpanded(rom) ? " (ROM expanded to 2 MiB for room)" : ""));
			return true;
		} catch (RuntimeException e) {
			JOptionPane.showMessageDialog(this, "Could not write the select screen: " + e.getMessage());
			return false;
		}
	}

	private int rgbAt(int x, int y, byte[] d) {
		int v = screen.pixel(x, y);
		if (v == 0) {
			return 0x000000;
		}
		int row = screen.paletteAt(x, y);
		if (row < 2 || row > 5) {
			return 0x505050;
		}
		TurtleSprites.Turtle t = TurtleSprites.Turtle.values()[row - 2];
		if (allColour.isSelected() || t == current()) {
			return SelectScreen.colourPalette(d, t).rgb(v);
		}
		return Palette.bgrToRgb(SelectScreen.silhouette(d, t));
	}

	private void exportPng() {
		if (screen == null) {
			return;
		}
		TurtleSprites.Turtle t = current();
		int x0 = 64 * t.ordinal();
		BufferedImage img = PngIO.image(64, SelectScreen.HEIGHT, 16, palette(t)::rgb,
				(x, y) -> screen.paletteAt(x0 + x, y) == 2 + t.ordinal() ? screen.pixel(x0 + x, y) : 0);
		File f = PngIO.saveDialog(this, PngIO.folder(model.rom()), "portrait_" + t + ".png");
		if (f == null) {
			return;
		}
		try {
			PngIO.write(img, f);
			status.accept("Exported " + f);
		} catch (IOException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	private void importPng() {
		if (screen == null) {
			return;
		}
		File f = PngIO.openDialog(this, PngIO.folder(model.rom()));
		if (f == null) {
			return;
		}
		try {
			BufferedImage img = PngIO.read(f);
			if (img.getWidth() != 64 || img.getHeight() != SelectScreen.HEIGHT) {
				JOptionPane.showMessageDialog(this, "The image must be 64x" + SelectScreen.HEIGHT + " (use Export PNG for a template).");
				return;
			}
			TurtleSprites.Turtle t = current();
			var colour = PngIO.colours(img, 16, 1, 15, palette(t)::rgb);
			int x0 = 64 * t.ordinal(), skipped = 0, full = 0;
			for (int y = 0; y < img.getHeight(); y++) {
				for (int x = 0; x < 64; x++) {
					int v = colour.applyAsInt(x, y);
					if (!screen.editable(x0 + x, y, t)) {
						skipped += v != 0 ? 1 : 0;
					} else if (!screen.setPixel(x0 + x, y, v, t)) {
						full++;
					}
				}
			}
			afterEdit();
			status.accept("Imported " + f.getName() + (skipped > 0 ? "; " + skipped + " pixels fell on another portrait's tiles and were skipped" : "")
					+ (full > 0 ? "; ran out of tiles for " + full + " pixels" : ""));
		} catch (IOException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	private void afterEdit() {
		updateInfo();
		canvas.repaint();
	}

	private final class Canvas extends JComponent {
		private int scale = 1, ox, oy;

		Canvas() {
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					act(e);
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					act(e);
				}

				@Override
				public void mouseReleased(MouseEvent e) {
					afterEdit();
				}

				@Override
				public void mouseMoved(MouseEvent e) {
					int x = (e.getX() - ox) / scale, y = (e.getY() - oy) / scale;
					if (screen != null && x >= 0 && y >= 0 && x < SelectScreen.WIDTH && y < SelectScreen.HEIGHT) {
						setToolTipText(String.format("(%d, %d) colour %d%s", x, y, screen.pixel(x, y),
								screen.editable(x, y, current()) ? "" : ", another portrait's tile"));
					}
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
		}

		private void act(MouseEvent e) {
			if (screen == null) {
				return;
			}
			int x = Math.floorDiv(e.getX() - ox, scale), y = Math.floorDiv(e.getY() - oy, scale);
			if (x < 0 || y < 0 || x >= SelectScreen.WIDTH || y >= SelectScreen.HEIGHT) {
				return;
			}
			if (tool == Tool.PICKER || javax.swing.SwingUtilities.isRightMouseButton(e)) {
				colour = screen.pixel(x, y);
				swatches.repaint();
				repaint();
				return;
			}
			if (screen.setPixel(x, y, colour, current())) {
				repaint();
			} else if (!screen.editable(x, y, current())) {
				status.accept("That spot belongs to another portrait");
			} else {
				status.accept("No tiles left (" + SelectScreen.MAX_TILES + ")");
			}
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(0x2B2B2B));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (screen == null) {
				return;
			}
			byte[] d = model.rom().data();
			scale = Math.max(1, Math.min(getWidth() / SelectScreen.WIDTH, getHeight() / SelectScreen.HEIGHT));
			ox = (getWidth() - SelectScreen.WIDTH * scale) / 2;
			oy = (getHeight() - SelectScreen.HEIGHT * scale) / 2;
			BufferedImage img = new BufferedImage(SelectScreen.WIDTH, SelectScreen.HEIGHT, BufferedImage.TYPE_INT_RGB);
			for (int y = 0; y < SelectScreen.HEIGHT; y++) {
				for (int x = 0; x < SelectScreen.WIDTH; x++) {
					img.setRGB(x, y, rgbAt(x, y, d));
				}
			}
			g.drawImage(img, ox, oy, SelectScreen.WIDTH * scale, SelectScreen.HEIGHT * scale, null);
			int x0 = ox + 64 * current().ordinal() * scale;
			// The swatches show the current portrait's palette, so only its column is matched.
			int left = 64 * current().ordinal(), sel = colour;
			ColourOutline.draw(g, 64, SelectScreen.HEIGHT, x0, oy, scale, (x, y) -> screen.pixel(left + x, y) == sel);
			g.setColor(new Color(255, 255, 255, 90));
			g.drawRect(x0, oy, 64 * scale - 1, SelectScreen.HEIGHT * scale - 1);
			if (grid.isSelected() && scale >= 2) {
				g.setColor(new Color(255, 255, 255, 40));
				for (int i = 0; i <= 32; i++) {
					g.drawLine(ox + i * 8 * scale, oy, ox + i * 8 * scale, oy + SelectScreen.HEIGHT * scale);
				}
				for (int i = 0; i <= 28; i++) {
					g.drawLine(ox, oy + i * 8 * scale, ox + SelectScreen.WIDTH * scale, oy + i * 8 * scale);
				}
			}
		}
	}

	/** Shows {@code t}'s entries (used when switching to an added character in that turtle's slot). */
	/** Offers only {@code slot} while an added character in that slot is edited; null offers all four turtles. */
	public void limitTo(TurtleSprites.Turtle slot) {
		EditorTab.setItems(turtle, EditorTab.turtles(slot));
	}
}
