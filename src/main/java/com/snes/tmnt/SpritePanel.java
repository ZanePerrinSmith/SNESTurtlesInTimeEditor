package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Shows the turtles' animation frames assembled as they appear on screen, and lets you paint on them. Every pixel
 * maps back to the tile in ROM it came from, so edits go straight into the ROM.
 */
public final class SpritePanel extends JPanel implements EditorTab {

	private enum PaletteSource {
		AUTO("Palette: the frame's turtle"), LEO("Palette: Leonardo"), MIKE("Palette: Michelangelo"),
		DON("Palette: Donatello"), RAPH("Palette: Raphael"), CUSTOM("Palette: custom (edited)");

		private final String label;

		PaletteSource(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	private static final int THUMB = 56;
	/** Filter entry listing the source sprites: body drawings several turtles share, one entry each. */
	private static final String SOURCES = "Source sprites (bodies shared by turtles)";

	private final EditorModel model;
	private final DefaultListModel<Integer> listModel = new DefaultListModel<>();
	private final JList<Integer> list = new JList<>(listModel);
	private final Map<Integer, ImageIcon> thumbs = new HashMap<>();
	private final Canvas canvas = new Canvas();
	private final JLabel info = new JLabel(" ");
	private final JComboBox<Object> filter = new JComboBox<>();
	/** The only turtle listed while an added character is edited, or null. */
	private TurtleSprites.Turtle only;
	private final JComboBox<PaletteSource> paletteSource = new JComboBox<>(PaletteSource.values());
	private final JCheckBox showPieces = new JCheckBox("Piece outlines");
	private final JCheckBox showShared = new JCheckBox("Shared tiles", true);
	private final JCheckBox showGrid = new JCheckBox("Pixel grid", true);
	private final JComboBox<String> lock = new JComboBox<>(new String[]{"Paint: whole frame", "Paint: weapon only", "Paint: body only"});
	private final Timer player;
	private PixelEditorPanel.Tool tool = PixelEditorPanel.Tool.PENCIL;
	private boolean moveMode;
	private int selectedPiece = -1;
	private FrameImage image;
	private Palette effects = Palette.grayscale();
	private Palette applied;
	private Consumer<String> status = s -> {
	};
	private boolean enabled;
	/** In source mode: the frames using each listed drawing, keyed by the frame shown for it. */
	private Map<Integer, List<Integer>> sources = Map.of();

	public SpritePanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;

		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setLayoutOrientation(JList.HORIZONTAL_WRAP);
		list.setVisibleRowCount(-1);
		list.setFixedCellWidth(THUMB + 8);
		list.setFixedCellHeight(THUMB + 20);
		list.setCellRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
				JLabel c = (JLabel) super.getListCellRendererComponent(l, value, index, sel, focus);
				int frame = (Integer) value;
				List<Integer> users = sourceMode() ? sources.get(frame) : null;
				c.setText(users == null ? String.valueOf(frame) : "src " + frame + " ×" + users.size());
				c.setIcon(thumb(frame));
				c.setHorizontalTextPosition(JLabel.CENTER);
				c.setVerticalTextPosition(JLabel.BOTTOM);
				c.setHorizontalAlignment(JLabel.CENTER);
				return c;
			}
		});
		list.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				loadFrame();
			}
		});

		fillFilter();
		filter.setToolTipText("Source sprites: drawings the turtles share (for example the standing body). "
				+ "Each is listed once; painting it changes every frame that uses it. Weapons aren't shown.");
		filter.addActionListener(e -> fillList());

		JPanel left = new JPanel(new BorderLayout());
		left.add(filter, BorderLayout.NORTH);
		JScrollPane scroll = new JScrollPane(list);
		scroll.getVerticalScrollBar().setUnitIncrement(24);
		left.add(scroll, BorderLayout.CENTER);
		left.setPreferredSize(new Dimension(4 * (THUMB + 8) + 24, 400));

		JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		tools.add(button("< Prev", e -> step(-1)));
		tools.add(button("Next >", e -> step(1)));
		JToggleButton play = new JToggleButton("Play");
		tools.add(play);
		ButtonGroup g = new ButtonGroup();
		for (PixelEditorPanel.Tool t : PixelEditorPanel.Tool.values()) {
			JToggleButton b = new JToggleButton(t.name().charAt(0) + t.name().substring(1).toLowerCase(), t == tool);
			b.addActionListener(e -> {
				tool = t;
				moveMode = false;
				canvas.repaint();
			});
			g.add(b);
			tools.add(b);
		}
		JToggleButton move = new JToggleButton("Move piece");
		move.setToolTipText("Click a piece to select it, drag to move it. Arrow keys nudge it by one pixel.");
		move.addActionListener(e -> {
			moveMode = true;
			canvas.repaint();
		});
		g.add(move);
		tools.add(move);
		for (JCheckBox c : new JCheckBox[]{showPieces, showShared, showGrid}) {
			c.addActionListener(e -> canvas.repaint());
			tools.add(c);
		}
		JPanel tools2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		tools2.add(new JLabel("Selected piece:"));
		tools2.add(button("Flip H", e -> pieceAttr(0x40)));
		tools2.add(button("Flip V", e -> pieceAttr(0x80)));
		tools2.add(button("Delete piece", e -> deletePiece()));
		tools2.add(button("Add 8x8 piece", e -> addPiece()));
		lock.setToolTipText("Weapon only: paint the weapon (and the hand holding it) without touching the body. "
				+ "The weapon's tiles belong to this turtle alone; the body's are shared with the other turtles.");
		lock.addActionListener(e -> {
			if (image != null) {
				image.lock = currentLock();
			}
			canvas.repaint();
		});
		tools2.add(lock);
		tools2.add(new JLabel("   Frame:"));
		tools2.add(button("Duplicate frame", e -> duplicateFrame()));
		tools2.add(button("Export PNG...", e -> exportPng()));
		tools2.add(button("Import PNG...", e -> importPng()));
		player = new Timer(1000 / 8, e -> step(1));
		play.addActionListener(e -> {
			if (play.isSelected()) {
				player.start();
			} else {
				player.stop();
			}
		});

		JPanel palBox = new JPanel(new BorderLayout());
		palBox.setBorder(BorderFactory.createTitledBorder("Palette"));
		JPanel sw = new JPanel(new FlowLayout(FlowLayout.LEFT));
		sw.add(new PalettePanel(model));
		palBox.add(sw, BorderLayout.CENTER);
		JPanel palButtons = new JPanel(new FlowLayout(FlowLayout.LEFT));
		paletteSource.addActionListener(e -> applyPaletteSource());
		palButtons.add(paletteSource);
		palButtons.add(button("Write palette to ROM", e -> writePalette()));
		palBox.add(palButtons, BorderLayout.SOUTH);

		JPanel center = new JPanel(new BorderLayout());
		JPanel toolRows = new JPanel(new java.awt.GridLayout(2, 1));
		toolRows.add(tools);
		toolRows.add(tools2);
		center.add(toolRows, BorderLayout.NORTH);
		center.add(canvas, BorderLayout.CENTER);
		JPanel south = new JPanel(new BorderLayout());
		info.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		south.add(info, BorderLayout.NORTH);
		south.add(palBox, BorderLayout.CENTER);
		center.add(south, BorderLayout.SOUTH);

		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, center);
		split.setResizeWeight(0.0);
		left.setMinimumSize(new Dimension(4 * (THUMB + 8) + 24, 200));
		center.setMinimumSize(new Dimension(300, 200));
		add(split, BorderLayout.CENTER);

		model.addListener(this::onModelChanged);
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	/** Called when a ROM is opened. */
	public void romLoaded() {
		Rom rom = model.rom();
		enabled = rom != null && TurtleSprites.supports(rom);
		thumbs.clear();
		image = null;
		if (enabled) {
			effects = TurtleSprites.effectsPalette(rom.data());
		}
		fillList();
		if (!enabled) {
			info.setText(rom == null ? " " : "This ROM's sprite tables don't match Turtles in Time (USA), so the sprite view is off.");
		}
	}

	/** Called after edits made elsewhere (tile sheet, undo). */
	public void romChanged() {
		thumbs.clear();
		if (enabled) {
			effects = TurtleSprites.effectsPalette(model.rom().data());
			recompose();
		}
		list.repaint();
	}

	private void onModelChanged() {
		// A swatch was edited by hand: keep the edit when moving between frames.
		if (enabled && applied != null && model.palette() != applied && paletteSource.getSelectedItem() != PaletteSource.CUSTOM) {
			applied = model.palette();
			paletteSource.setSelectedItem(PaletteSource.CUSTOM);
		}
		canvas.repaint();
	}

	private void fillList() {
		Integer keep = list.getSelectedValue();
		listModel.clear();
		if (!enabled) {
			canvas.repaint();
			return;
		}
		Object sel = filter.getSelectedItem();
		byte[] d = model.rom().data();
		sources = new HashMap<>();
		if (sel == SOURCES) {
			for (List<Integer> group : TurtleSprites.sharedBodies(d)) {
				sources.put(group.get(0), group);
				listModel.addElement(group.get(0));
			}
		}
		for (int i = 0, n = sel == SOURCES ? 0 : TurtleSprites.frameCount(d); i < n; i++) {
			if (sel instanceof WeaponFilter wf) {
				if (TurtleSprites.owner(d, i) == wf.turtle() && TurtleSprites.frame(d, i).chunk2() != null) {
					listModel.addElement(i);
				}
			} else if (!(sel instanceof TurtleSprites.Turtle t) || TurtleSprites.owner(d, i) == t) {
				listModel.addElement(i);
			}
		}
		int idx = keep == null ? 0 : Math.max(0, listModel.indexOf(keep));
		if (!listModel.isEmpty()) {
			list.setSelectedIndex(idx);
			list.ensureIndexIsVisible(idx);
		}
	}

	private void step(int d) {
		if (listModel.isEmpty()) {
			return;
		}
		int i = Math.floorMod(list.getSelectedIndex() + d, listModel.size());
		list.setSelectedIndex(i);
		list.ensureIndexIsVisible(i);
	}

	private void loadFrame() {
		selectedPiece = -1;
		recompose();
		applyPaletteSource();
		updateInfo();
	}

	private boolean sourceMode() {
		return filter.getSelectedItem() == SOURCES;
	}

	private void updateInfo() {
		List<Integer> users = image == null ? null : sources.get(image.frame.index());
		if (sourceMode() && users != null) {
			byte[] d = model.rom().data();
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < users.size(); i++) {
				int f = users.get(i);
				sb.append(i == 0 ? "" : ", ").append(f).append(" (").append(TurtleSprites.owner(d, f)).append(')');
			}
			TurtleSprites.Chunk c = image.frame.chunk1();
			info.setText(String.format("<html>Source sprite: %d tiles at $%06X, used by frames %s.<br>"
							+ "Painting it changes all of them. Weapons are drawn separately and aren't shown; edit them in a turtle's frames. "
							+ "Shown with frame %d's piece layout; to move pieces, open a turtle's frame.</html>",
					c.size() / 32, c.fileOffset(), sb, image.frame.index()));
			return;
		}
		if (image != null) {
			TurtleSprites.Frame f = image.frame;
			List<Integer> sharing = TurtleSprites.framesSharingGraphics(model.rom().data(), f);
			List<Integer> sameLayout = TurtleSprites.framesSharingLayout(model.rom().data(), f);
			String c2 = f.chunk2() == null ? "" : String.format(" + %d tiles at $%06X", f.chunk2().size() / 32, f.chunk2().fileOffset());
			info.setText(String.format("<html>Frame %d (%s): %d pieces, %dx%d px. Tiles: %d at $%06X%s. Layout at $%06X.%s</html>",
					f.index(), f.turtle(), f.pieces().size(), image.width, image.height, f.chunk1().size() / 32,
					f.chunk1().fileOffset(), c2, f.layoutOffset(),
					(sharing.isEmpty() ? "" : "<br>Same graphics as frame(s) " + abbreviate(sharing) + ": pixel edits change those too.")
							+ (sameLayout.isEmpty() ? "" : "<br>Same piece layout as frame(s) " + abbreviate(sameLayout) + ": moving pieces changes those too.")));
		}
	}

	private static String abbreviate(List<Integer> l) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < l.size() && i < 12; i++) {
			sb.append(i == 0 ? "" : ", ").append(l.get(i));
		}
		return l.size() > 12 ? sb + " and " + (l.size() - 12) + " more" : sb.toString();
	}

	private FrameImage.Lock currentLock() {
		return FrameImage.Lock.values()[lock.getSelectedIndex()];
	}

	private record WeaponFilter(TurtleSprites.Turtle turtle) {
		@Override
		public String toString() {
			return turtle + ": frames with a weapon";
		}
	}

	private void recompose() {
		Integer f = list.getSelectedValue();
		boolean src = sourceMode();
		image = (!enabled || f == null) ? null : FrameImage.compose(model.rom().data(), TurtleSprites.frame(model.rom().data(), f), src);
		if (image != null) {
			image.lock = src ? FrameImage.Lock.ALL : currentLock();
		}
		canvas.repaint();
	}

	private void applyPaletteSource() {
		if (!enabled || image == null) {
			return;
		}
		PaletteSource src = (PaletteSource) paletteSource.getSelectedItem();
		TurtleSprites.Turtle t = switch (src) {
			case LEO -> TurtleSprites.Turtle.LEONARDO;
			case MIKE -> TurtleSprites.Turtle.MICHELANGELO;
			case DON -> TurtleSprites.Turtle.DONATELLO;
			case RAPH -> TurtleSprites.Turtle.RAPHAEL;
			case CUSTOM -> null;
			default -> image.frame.turtle();
		};
		if (t != null) {
			applied = TurtleSprites.turtlePalette(model.rom().data(), t);
			model.setPalette(applied);
		}
	}

	private TurtleSprites.Turtle paletteTurtle() {
		return switch ((PaletteSource) paletteSource.getSelectedItem()) {
			case LEO -> TurtleSprites.Turtle.LEONARDO;
			case MIKE -> TurtleSprites.Turtle.MICHELANGELO;
			case DON -> TurtleSprites.Turtle.DONATELLO;
			case RAPH -> TurtleSprites.Turtle.RAPHAEL;
			default -> image == null ? null : image.frame.turtle();
		};
	}

	private void writePalette() {
		TurtleSprites.Turtle t = paletteTurtle();
		if (!enabled || t == null) {
			return;
		}
		int ok = JOptionPane.showConfirmDialog(this, String.format(
						"Write colours 2-14 of this palette to %s's palette in the ROM (file $%06X)?%n"
								+ "Colours 0, 1 and 15 are fixed by the game and are not stored.", t, t.paletteOffset),
				"Write palette", JOptionPane.OK_CANCEL_OPTION);
		if (ok == JOptionPane.OK_OPTION) {
			model.snapshotRanges(new int[]{t.paletteOffset}, 26);
			TurtleSprites.writeTurtlePalette(model.rom().data(), t, model.palette());
			model.romEdited();
			status.accept("Wrote " + t + "'s palette");
		}
	}

	private ImageIcon thumb(int frame) {
		boolean src = sourceMode();
		return thumbs.computeIfAbsent(src ? -1 - frame : frame, k -> {
			int f = frame;
			byte[] d = model.rom().data();
			FrameImage img = FrameImage.compose(d, TurtleSprites.frame(d, f), src);
			Palette pal = TurtleSprites.turtlePalette(d, TurtleSprites.owner(d, f));
			BufferedImage full = toImage(img, pal, false);
			double s = Math.min(1.0, Math.min((double) THUMB / img.width, (double) THUMB / img.height));
			BufferedImage out = new BufferedImage(THUMB, THUMB, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = out.createGraphics();
			int w = (int) Math.round(img.width * s), h = (int) Math.round(img.height * s);
			g.drawImage(full, (THUMB - w) / 2, THUMB - h, w, h, null);
			g.dispose();
			return new ImageIcon(out);
		});
	}

	private BufferedImage toImage(FrameImage img, Palette pal, boolean shared) {
		BufferedImage out = new BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_ARGB);
		for (int i = 0; i < img.color.length; i++) {
			int v = img.color[i];
			if (v > 0) {
				Palette p = img.palette[i] == 2 ? effects : pal;
				out.setRGB(i % img.width, i / img.width, 0xFF000000 | p.rgb(v));
			} else if (v == FrameImage.SHARED && shared) {
				out.setRGB(i % img.width, i / img.width, 0x80FF00FF);
			}
		}
		return out;
	}

	// --- PNG ----------------------------------------------------------------------------------------------------

	private void exportPng() {
		if (image == null) {
			return;
		}
		BufferedImage out = PngIO.image(image.width, image.height, 16, model.palette()::rgb,
				(x, y) -> image.color[y * image.width + x]);
		File f = PngIO.saveDialog(this, PngIO.folder(model.rom()),
				String.format("frame_%03d_%s.png", image.frame.index(), image.frame.turtle()));
		if (f == null) {
			return;
		}
		try {
			PngIO.write(out, f);
			status.accept("Exported " + f + " (" + image.width + "x" + image.height + ", colour 0 transparent)");
		} catch (IOException ex) {
			JOptionPane.showMessageDialog(this, "Could not export: " + ex.getMessage());
		}
	}

	private void importPng() {
		if (image == null) {
			return;
		}
		File f = PngIO.openDialog(this, PngIO.folder(model.rom()));
		if (f == null) {
			return;
		}
		try {
			BufferedImage in = PngIO.read(f);
			if (in.getWidth() != image.width || in.getHeight() != image.height) {
				int ok = JOptionPane.showConfirmDialog(this, String.format(
						"The image is %dx%d but this frame is %dx%d. Import the overlapping part anyway?",
						in.getWidth(), in.getHeight(), image.width, image.height), "Size differs", JOptionPane.OK_CANCEL_OPTION);
				if (ok != JOptionPane.OK_OPTION) {
					return;
				}
			}
			var colour = PngIO.colours(in, 16, 1, 15, model.palette()::rgb);
			model.snapshotRanges(image.tileOffsets(), 32);
			byte[] d = model.rom().data();
			int skipped = 0;
			for (int y = 0; y < Math.min(in.getHeight(), image.height); y++) {
				for (int x = 0; x < Math.min(in.getWidth(), image.width); x++) {
					int v = colour.applyAsInt(x, y);
					if (image.editable(x, y)) {
						image.write(d, x, y, v);
					} else if (v != 0) {
						skipped++;
					}
				}
			}
			edited();
			status.accept("Imported " + f.getName()
					+ (skipped > 0 ? "; " + skipped + " pixels fell outside the frame's pieces and were skipped" : ""));
		} catch (IOException ex) {
			JOptionPane.showMessageDialog(this, "Could not import: " + ex.getMessage());
		}
	}

	private static JButton button(String text, java.awt.event.ActionListener l) {
		JButton b = new JButton(text);
		b.addActionListener(l);
		return b;
	}

	// --- piece tools ----------------------------------------------------------------------------------------------

	private boolean notInSourceMode() {
		if (sourceMode()) {
			status.accept("Source sprites are for painting. To move, add or copy pieces, open one of the turtles' frames.");
			return false;
		}
		return true;
	}

	private boolean pieceSelected() {
		if (!notInSourceMode()) {
			return false;
		}
		if (image == null || selectedPiece < 0 || selectedPiece >= image.frame.pieces().size()) {
			status.accept("Select a piece first: choose Move piece and click on the frame.");
			return false;
		}
		return true;
	}

	private void snapshotLayout() {
		TurtleSprites.Frame f = image.frame;
		model.snapshotRanges(new int[]{f.layoutOffset()}, 1 + f.pieces().size() * 4);
	}

	private void pieceAttr(int mask) {
		if (!pieceSelected()) {
			return;
		}
		snapshotLayout();
		CharacterTools.toggleAttr(model.rom().data(), image.frame, selectedPiece, mask);
		edited();
	}

	private void nudge(int dx, int dy) {
		if (!pieceSelected()) {
			return;
		}
		TurtleSprites.Piece p = image.frame.pieces().get(selectedPiece);
		snapshotLayout();
		CharacterTools.movePiece(model.rom().data(), image.frame, selectedPiece, p.x() + dx, p.y() + dy);
		edited();
	}

	private void deletePiece() {
		if (!pieceSelected()) {
			return;
		}
		try {
			snapshotLayout();
			CharacterTools.deletePiece(model.rom().data(), image.frame, selectedPiece);
			selectedPiece = -1;
			edited();
		} catch (IllegalStateException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	private void addPiece() {
		if (image == null || !notInSourceMode()) {
			return;
		}
		Rom rom = model.rom();
		String msg = String.format("Add an 8x8 piece with a new blank tile to frame %d?%n%n"
						+ "The frame gets its own copy of its tiles and piece layout, so this changes only this frame.%n"
						+ "Room for new layouts is small (%d bytes, about %d more pieces in total).%s",
				image.frame.index(), Expansion.bank08BytesFree(rom), Expansion.bank08BytesFree(rom) / 5,
				Expansion.isExpanded(rom) ? "" : "%nThe ROM will be expanded to 2 MiB first. This can't be undone; use Save As to keep the original.");
		if (JOptionPane.showConfirmDialog(this, msg, "Add piece", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
			return;
		}
		try {
			selectedPiece = CharacterTools.addPiece(rom, image.frame, 0, -8);
			thumbs.clear();
			recompose();
			model.romEdited();
			list.repaint();
			updateInfo();
			status.accept("Added piece " + selectedPiece + ". Paint its tile, and use Move piece to place it.");
		} catch (IllegalStateException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	private void duplicateFrame() {
		if (image == null || !notInSourceMode()) {
			return;
		}
		Rom rom = model.rom();
		TurtleSprites.Frame src = image.frame;
		Object owner = JOptionPane.showInputDialog(this, String.format(
						"Add frame %d as a copy of frame %d.%n%n"
								+ "The new frame gets its own copy of the tiles, so painting it leaves frame %d alone.%n"
								+ "It shares frame %d's piece layout (no room is used in bank $08), so moving its pieces moves both.%n"
								+ "Use it in an animation from the Animations tab.%s%n%nWhose frame is it?",
						TurtleSprites.frameCount(rom.data()), src.index(), src.index(), src.index(),
						FrameTables.isMoved(rom.data()) ? ""
								: "\n\nFirst the ROM is expanded to 2 MiB (if needed) and the frame tables are moved to make room. "
								+ "This can't be undone; use Save As to keep the original."),
				"Duplicate frame", JOptionPane.QUESTION_MESSAGE, null, EditorTab.turtles(only).toArray(), only != null ? only : src.turtle());
		if (owner == null) {
			return;
		}
		try {
			int n = FrameTables.duplicate(rom, src.index(), (TurtleSprites.Turtle) owner);
			model.romEdited();
			thumbs.clear();
			filter.setSelectedIndex(0);
			fillList();
			int idx = listModel.indexOf(n);
			if (idx >= 0) {
				list.setSelectedIndex(idx);
				list.ensureIndexIsVisible(idx);
			}
			status.accept("Added frame " + n + " (copy of " + src.index() + ")");
		} catch (IllegalStateException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	private void edited() {
		thumbs.clear();
		recompose();
		model.romEdited();
		list.repaint();
	}

	// --- editing canvas -----------------------------------------------------------------------------------------

	private final class Canvas extends JComponent {
		private int lastX = -1, lastY = -1;
		private java.awt.Point lockedOrigin;
		private int lockedScale;
		private int pressX, pressY, pieceX, pieceY;

		Canvas() {
			setPreferredSize(new Dimension(500, 400));
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					requestFocusInWindow();
					if (moveMode) {
						if (notInSourceMode()) {
							pressPiece(e);
						}
						return;
					}
					int[] p = pixel(e);
					if (p == null) {
						return;
					}
					if (SwingUtilities.isRightMouseButton(e) || tool == PixelEditorPanel.Tool.PICKER) {
						int v = image.color[p[1] * image.width + p[0]];
						if (v >= 0) {
							model.setCurrentColor(v);
						}
						return;
					}
					model.snapshotRanges(image.tileOffsets(), 32);
					if (tool == PixelEditorPanel.Tool.FILL) {
						fill(p[0], p[1]);
					} else {
						paint(p[0], p[1]);
						lastX = p[0];
						lastY = p[1];
					}
					edited();
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					if (moveMode) {
						dragPiece(e);
						return;
					}
					int[] p = pixel(e);
					report(p);
					if (p == null || lastX < 0 || tool != PixelEditorPanel.Tool.PENCIL || SwingUtilities.isRightMouseButton(e)) {
						return;
					}
					line(lastX, lastY, p[0], p[1]);
					lastX = p[0];
					lastY = p[1];
					edited();
				}

				@Override
				public void mouseReleased(MouseEvent e) {
					lastX = lastY = -1;
					lockedOrigin = null;
				}

				@Override
				public void mouseMoved(MouseEvent e) {
					report(pixel(e));
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
			setFocusable(true);
			addKeyListener(new java.awt.event.KeyAdapter() {
				@Override
				public void keyPressed(java.awt.event.KeyEvent e) {
					if (!moveMode) {
						return;
					}
					switch (e.getKeyCode()) {
						case java.awt.event.KeyEvent.VK_LEFT -> nudge(-1, 0);
						case java.awt.event.KeyEvent.VK_RIGHT -> nudge(1, 0);
						case java.awt.event.KeyEvent.VK_UP -> nudge(0, -1);
						case java.awt.event.KeyEvent.VK_DOWN -> nudge(0, 1);
						case java.awt.event.KeyEvent.VK_DELETE -> deletePiece();
						default -> {
						}
					}
				}
			});
		}

		private void pressPiece(MouseEvent e) {
			int[] p = pixel(e);
			selectedPiece = -1;
			if (p != null) {
				int fx = p[0] - image.originX, fy = p[1] - image.originY;
				List<TurtleSprites.Piece> pieces = image.frame.pieces();
				for (int k = 0; k < pieces.size(); k++) {
					TurtleSprites.Piece q = pieces.get(k);
					if (fx >= q.x() && fy >= q.y() && fx < q.x() + q.size() && fy < q.y() + q.size()) {
						selectedPiece = k;
						break;
					}
				}
			}
			if (selectedPiece >= 0) {
				TurtleSprites.Piece q = image.frame.pieces().get(selectedPiece);
				lockedScale = scale();
				lockedOrigin = new java.awt.Point(ox() + image.originX * lockedScale, oy() + image.originY * lockedScale);
				pressX = e.getX();
				pressY = e.getY();
				pieceX = q.x();
				pieceY = q.y();
				snapshotLayout();
				status.accept(String.format("Piece %d: %dx%d at %d,%d, tile %d%s, palette %d%s", selectedPiece, q.size(), q.size(),
						q.x(), q.y(), q.tile(), q.shared() ? " (shared)" : "", q.palette(),
						(q.hFlip() ? ", flipped H" : "") + (q.vFlip() ? ", flipped V" : "")));
			}
			repaint();
		}

		private void dragPiece(MouseEvent e) {
			if (lockedOrigin == null || selectedPiece < 0) {
				return;
			}
			int nx = pieceX + Math.round((e.getX() - pressX) / (float) lockedScale);
			int ny = pieceY + Math.round((e.getY() - pressY) / (float) lockedScale);
			TurtleSprites.Piece q = image.frame.pieces().get(selectedPiece);
			if (nx != q.x() || ny != q.y()) {
				CharacterTools.movePiece(model.rom().data(), image.frame, selectedPiece, nx, ny);
				edited();
			}
		}

		private int scale() {
			if (lockedOrigin != null) {
				return lockedScale;
			}
			if (image == null) {
				return 1;
			}
			return Math.max(1, Math.min((getWidth() - 20) / image.width, (getHeight() - 20) / image.height));
		}

		private int ox() {
			return lockedOrigin != null ? lockedOrigin.x - image.originX * lockedScale : (getWidth() - image.width * scale()) / 2;
		}

		private int oy() {
			return lockedOrigin != null ? lockedOrigin.y - image.originY * lockedScale : (getHeight() - image.height * scale()) / 2;
		}

		private int[] pixel(MouseEvent e) {
			if (image == null) {
				return null;
			}
			int s = scale();
			int x = Math.floorDiv(e.getX() - ox(), s), y = Math.floorDiv(e.getY() - oy(), s);
			return x < 0 || y < 0 || x >= image.width || y >= image.height ? null : new int[]{x, y};
		}

		private void report(int[] p) {
			if (p == null || image == null) {
				return;
			}
			int i = p[1] * image.width + p[0];
			int v = image.color[i];
			String what = v == FrameImage.EMPTY ? "no sprite piece here (not editable)"
					: v == FrameImage.SHARED ? "shared tile (shadow/dust, not part of this frame's graphics)"
					: String.format("colour %d, piece %d, tile byte $%06X (SNES %s)", v, image.pieceIndex[i],
					image.srcOffset[i], Rom.snesAddress(image.srcOffset[i]));
			status.accept(String.format("x %d, y %d: %s", p[0] - image.originX, p[1] - image.originY, what));
		}

		private void paint(int x, int y) {
			if (image.editable(x, y)) {
				image.write(model.rom().data(), x, y, model.currentColor());
			}
		}

		private void line(int x0, int y0, int x1, int y1) {
			int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
			int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
			while (true) {
				paint(x0, y0);
				if (x0 == x1 && y0 == y1) {
					return;
				}
				int e2 = 2 * err;
				if (e2 >= dy) {
					err += dy;
					x0 += sx;
				}
				if (e2 <= dx) {
					err += dx;
					y0 += sy;
				}
			}
		}

		private void fill(int x, int y) {
			if (!image.editable(x, y)) {
				return;
			}
			int w = image.width, h = image.height;
			int target = image.color[y * w + x], color = model.currentColor();
			if (target == color) {
				return;
			}
			boolean[] seen = new boolean[w * h];
			ArrayDeque<int[]> q = new ArrayDeque<>();
			q.add(new int[]{x, y});
			while (!q.isEmpty()) {
				int[] p = q.poll();
				int i = p[1] * w + p[0];
				if (p[0] < 0 || p[1] < 0 || p[0] >= w || p[1] >= h || seen[i]) {
					continue;
				}
				seen[i] = true;
				if (!image.editable(p[0], p[1]) || image.color[i] != target) {
					continue;
				}
				paint(p[0], p[1]);
				q.add(new int[]{p[0] + 1, p[1]});
				q.add(new int[]{p[0] - 1, p[1]});
				q.add(new int[]{p[0], p[1] + 1});
				q.add(new int[]{p[0], p[1] - 1});
			}
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(0x2B2B2B));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (image == null) {
				g.setColor(Color.LIGHT_GRAY);
				g.drawString(enabled ? "Pick a frame on the left." : "Open the Turtles in Time (USA) ROM to see its sprites.", 20, 30);
				return;
			}
			int s = scale(), ox = ox(), oy = oy(), w = image.width;
			Palette pal = model.palette();
			for (int i = 0; i < image.color.length; i++) {
				int x = i % w, y = i / w, v = image.color[i];
				Color c;
				if (v == FrameImage.EMPTY) {
					c = ((x / 4 + y / 4) & 1) == 0 ? new Color(0x3A3A3A) : new Color(0x353535);
				} else if (v == FrameImage.SHARED) {
					c = showShared.isSelected() ? new Color(0x8A4A8A) : new Color(0x3A3A3A);
				} else if (v == 0) {
					c = ((x + y) & 1) == 0 ? new Color(0x5A5A5A) : new Color(0x666666);
				} else {
					c = new Color(image.palette[i] == 2 ? effects.rgb(v) : pal.rgb(v));
				}
				if (image.lock != FrameImage.Lock.ALL && v > 0 && !image.editable(x, y)) {
					c = new Color((c.getRed() + 0x2B * 3) / 4, (c.getGreen() + 0x2B * 3) / 4, (c.getBlue() + 0x2B * 3) / 4);
				}
				g.setColor(c);
				g.fillRect(ox + x * s, oy + y * s, s, s);
			}
			if (showGrid.isSelected() && s >= 6) {
				g.setColor(new Color(0, 0, 0, 50));
				for (int x = 0; x <= w; x++) {
					g.drawLine(ox + x * s, oy, ox + x * s, oy + image.height * s);
				}
				for (int y = 0; y <= image.height; y++) {
					g.drawLine(ox, oy + y * s, ox + w * s, oy + y * s);
				}
			}
			// Pixels in the selected colour (the turtle's own palette, not the shared effects palette).
			int sel = model.currentColor();
			FrameImage im = image;
			ColourOutline.draw(g, w, image.height, ox, oy, s,
					(x, y) -> im.color[y * w + x] == sel && im.palette[y * w + x] != 2);
			if (showPieces.isSelected()) {
				g.setStroke(new BasicStroke(1.5f));
				for (TurtleSprites.Piece p : image.frame.pieces()) {
					g.setColor(p.shared() ? new Color(255, 0, 255, 160) : new Color(255, 255, 0, 140));
					g.drawRect(ox + (p.x() + image.originX) * s, oy + (p.y() + image.originY) * s, p.size() * s, p.size() * s);
				}
			}
			if (selectedPiece >= 0 && selectedPiece < image.frame.pieces().size()) {
				TurtleSprites.Piece p = image.frame.pieces().get(selectedPiece);
				g.setStroke(new BasicStroke(2f));
				g.setColor(new Color(0, 230, 255));
				g.drawRect(ox + (p.x() + image.originX) * s, oy + (p.y() + image.originY) * s, p.size() * s, p.size() * s);
			}
			// The object's position (usually between the feet).
			int cx = ox + image.originX * s, cy = oy + image.originY * s;
			g.setColor(new Color(0, 220, 255, 180));
			g.drawLine(cx - 6, cy, cx + 6, cy);
			g.drawLine(cx, cy - 6, cx, cy + 6);
		}
	}

	/** Shows {@code t}'s entries (used when switching to an added character in that turtle's slot). */
	/**
	 * Lists only {@code slot}'s frames (and the source sprites) while an added character in that slot is edited, so
	 * the other turtles can't be painted in its copy of the game data by mistake; null lists all four turtles.
	 */
	public void limitTo(TurtleSprites.Turtle slot) {
		only = slot;
		fillFilter();
		if (slot != null) {
			filter.setSelectedItem(slot);
		}
		fillList();
	}

	private void fillFilter() {
		List<Object> items = new ArrayList<>();
		if (only == null) {
			items.add("All frames");
		}
		items.addAll(EditorTab.turtles(only));
		for (TurtleSprites.Turtle t : EditorTab.turtles(only)) {
			items.add(new WeaponFilter(t));
		}
		items.add(SOURCES);
		EditorTab.setItems(filter, items);
	}
}
