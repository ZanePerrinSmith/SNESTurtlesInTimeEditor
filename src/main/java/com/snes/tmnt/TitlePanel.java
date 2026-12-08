package com.snes.tmnt;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Consumer;

/**
 * Views and edits the title screen: the logo and skyline (BG2 map and tiles), "TURTLES IN TIME" (sprites), its colours,
 * and the menu text.
 */
public final class TitlePanel extends JPanel implements PendingEditor {

	private enum Tool {
		TILES("Paint tiles", "Left-click or drag to place the cell settings on the right; right-click to pick a cell up"),
		PIXELS("Paint pixels", "Left-click or drag to paint background pixels with the selected colour; right-click to pick a colour"),
		LOGO_PAINT("Paint logo", "Left-click or drag to paint the pixels of \"TURTLES IN TIME\" (sprites); right-click to pick a colour"),
		LOGO_MOVE("Move logo pieces", "Click a piece of \"TURTLES IN TIME\" to select it, then drag it or nudge it with the arrow keys");

		final String label, tip;

		Tool(String label, String tip) {
			this.label = label;
			this.tip = tip;
		}
	}

	private static final int[] ZOOMS = {1, 2, 3, 4};

	private final EditorModel model;
	private final JLabel info = new JLabel(" ");
	private final JCheckBox showText = new JCheckBox("Show text", true);
	private final JCheckBox grid = new JCheckBox("Tile grid");
	private final JCheckBox showLogo = new JCheckBox("Show logo sprites", true);
	private final JLabel pieceLabel = new JLabel(" ");
	private final JSpinner pieceX = new JSpinner(new SpinnerNumberModel(0, -255, 511, 1));
	private final JSpinner pieceY = new JSpinner(new SpinnerNumberModel(0, -255, 511, 1));
	private final JSpinner pieceTile = new JSpinner(new SpinnerNumberModel(0, 0, 511, 1));
	private final JSpinner piecePal = new JSpinner(new SpinnerNumberModel(7, 0, 7, 1));
	private final JCheckBox pieceLarge = new JCheckBox("16x16");
	private final JCheckBox pieceHFlip = new JCheckBox("H flip");
	private final JCheckBox pieceVFlip = new JCheckBox("V flip");
	private final PiecePixels piecePixels = new PiecePixels();
	private final LogoSwatches logoSwatches = new LogoSwatches();
	private final JComboBox<String> zoomBox = new JComboBox<>(new String[]{"1x", "2x", "3x", "4x"});
	private final Canvas canvas = new Canvas();
	private final JSpinner tileSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 1023, 1));
	private final JSpinner palSpinner = new JSpinner(new SpinnerNumberModel(2, 0, 7, 1));
	private final JCheckBox prio = new JCheckBox("Priority");
	private final JCheckBox hFlip = new JCheckBox("H flip");
	private final JCheckBox vFlip = new JCheckBox("V flip");
	private final JLabel cellLabel = new JLabel(" ");
	private final TilePicker tilePicker = new TilePicker();
	private final TilePixels tilePixels = new TilePixels();
	private final Swatches swatches = new Swatches();
	private final ColourGrid colourGrid = new ColourGrid();
	private final JLabel colourLabel = new JLabel(" ");
	private final JSpinner red = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JSpinner green = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JSpinner blue = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final DefaultListModel<TitleScreen.TextLine> textModel = new DefaultListModel<>();
	private final JList<TitleScreen.TextLine> textList = new JList<>(textModel);
	private final JTextField textField = new JTextField(22);
	private final JSpinner textColumn = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JSpinner textRow = new JSpinner(new SpinnerNumberModel(0, 0, 27, 1));
	private final JLabel textLabel = new JLabel(" ");
	private static final int LOGO_TAB = 1;
	private final JTabbedPane right = new JTabbedPane();
	private final History<Object> history = new History<>();
	private TitleScreen screen;
	private BufferedImage bgCache;
	/** Palette entry (palette * 16 + colour) of each pixel of {@link #bgCache}, for the selected-colour outline. */
	private int[] bgEntry;
	private Tool tool = Tool.TILES;
	/** Selected map cell (column, row), colour index for pixel painting, and selected CGRAM colour. */
	private int cellColumn, cellRow;
	private int colour = 1;
	private int selectedColour = 32;
	/** Selected logo piece, and where a drag of it started (mouse and piece positions). */
	private int piece = 0;
	private int dragX, dragY, dragPieceX, dragPieceY;
	private boolean filling;
	/** Set by a mouse press, so the first change of a stroke starts a new undo step and the drag adds to it. */
	private boolean strokeStart;
	/** The colour being changed with the spinners, so a run of spinner clicks is one undo step. */
	private int mergeColour = -1;
	private Consumer<String> status = s -> {
	};

	public TitlePanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		ButtonGroup g = new ButtonGroup();
		for (Tool t : Tool.values()) {
			JToggleButton b = new JToggleButton(t.label, t == tool);
			b.setToolTipText(t.tip);
			b.addActionListener(e -> {
				tool = t;
				if (t == Tool.LOGO_PAINT || t == Tool.LOGO_MOVE) {
					showLogo.setSelected(true);
					right.setSelectedIndex(LOGO_TAB);
				}
				canvas.requestFocusInWindow();
				canvas.repaint();
			});
			g.add(b);
			bar.add(b);
		}
		bar.add(showText);
		bar.add(showLogo);
		bar.add(grid);
		bar.add(new JLabel("Zoom:"));
		zoomBox.setSelectedIndex(1);
		bar.add(zoomBox);
		bar.add(button("Apply to ROM", e -> flush()));
		bar.add(button("Revert", e -> {
			history.clear();
			reload();
		}));
		showText.addActionListener(e -> canvas.repaint());
		showLogo.addActionListener(e -> canvas.repaint());
		grid.addActionListener(e -> canvas.repaint());
		zoomBox.addActionListener(e -> canvas.revalidateSize());

		right.addTab("Tiles", new JScrollPane(buildTileTab()));
		right.addTab("Logo", new JScrollPane(buildLogoTab()));
		right.addTab("Colours", new JScrollPane(buildColourTab()));
		right.addTab("Text", new JScrollPane(buildTextTab()));
		JScrollPane canvasScroll = new JScrollPane(canvas);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvasScroll, right);
		split.setResizeWeight(1);
		split.setDividerLocation(1060);

		info.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		add(bar, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
		add(info, BorderLayout.SOUTH);
	}

	private static JButton button(String text, java.awt.event.ActionListener l) {
		JButton b = new JButton(text);
		b.addActionListener(l);
		return b;
	}

	private static JPanel row(Component... cs) {
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		for (Component c : cs) {
			p.add(c);
		}
		p.setAlignmentX(LEFT_ALIGNMENT);
		return p;
	}

	private JComponent buildTileTab() {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.add(row(cellLabel));
		p.add(row(new JLabel("Tile"), tileSpinner, new JLabel("Palette"), palSpinner));
		p.add(row(prio, hFlip, vFlip, button("Set cell", e -> setCell(cellColumn, cellRow, cellWord(), true))));
		tileSpinner.addChangeListener(e -> {
			if (!filling) {
				tilePicker.repaint();
				tilePixels.repaint();
			}
		});
		palSpinner.addChangeListener(e -> {
			if (!filling) {
				tilePicker.repaint();
				tilePixels.repaint();
				repaintColours();
			}
		});
		JPanel pix = new JPanel(new BorderLayout(4, 4));
		pix.add(tilePixels, BorderLayout.CENTER);
		pix.add(swatches, BorderLayout.SOUTH);
		JPanel holder = row(pix);
		holder.setBorder(BorderFactory.createTitledBorder("Tile pixels (left: paint, right: pick colour)"));
		p.add(holder);
		JScrollPane picker = new JScrollPane(tilePicker);
		picker.setPreferredSize(new Dimension(300, 300));
		picker.setBorder(BorderFactory.createTitledBorder("Tiles (click to choose)"));
		picker.setAlignmentX(LEFT_ALIGNMENT);
		p.add(picker);
		p.add(Box.createVerticalGlue());
		return p;
	}

	private JComponent buildLogoTab() {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.add(row(pieceLabel));
		p.add(row(button("< Piece", e -> selectPiece(piece - 1)), button("Piece >", e -> selectPiece(piece + 1))));
		p.add(row(new JLabel("X"), pieceX, new JLabel("Y"), pieceY, button("Move", e -> movePiece((Integer) pieceX.getValue(),
				(Integer) pieceY.getValue(), true))));
		p.add(row(new JLabel("Tile"), pieceTile, new JLabel("Palette"), piecePal));
		p.add(row(pieceLarge, pieceHFlip, pieceVFlip, button("Apply to piece", e -> applyPiece())));
		JPanel pix = new JPanel(new BorderLayout(4, 4));
		pix.add(piecePixels, BorderLayout.CENTER);
		pix.add(logoSwatches, BorderLayout.SOUTH);
		JPanel holder = row(pix);
		holder.setBorder(BorderFactory.createTitledBorder("Piece pixels (left: paint, right: pick colour)"));
		p.add(holder);
		JLabel help = new JLabel("<html><div style='width:280px'>\"TURTLES IN TIME\" is four sprite objects: TURTLES, IN, TIME and the "
				+ "trademark sign. In the game each word slides up into place; they're shown here where they stop.<br><br>"
				+ "Pieces can be moved, retiled, recoloured, resized and flipped, but not added or removed, because the game's code "
				+ "points at each word's pieces. A sprite tile is shared by every piece that uses it.<br><br>"
				+ "The logo's colours are sprite palette 7 (row 15 on the Colours tab).</div></html>");
		p.add(row(help));
		p.add(Box.createVerticalGlue());
		return p;
	}

	private JComponent buildColourTab() {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		JPanel g = row(colourGrid);
		g.setBorder(BorderFactory.createTitledBorder("Palettes 0-7 (background), 8-15 (sprites)"));
		p.add(g);
		p.add(row(new JLabel("Red"), red, new JLabel("Green"), green, new JLabel("Blue"), blue, button("Choose...", e -> chooseColour())));
		p.add(row(colourLabel));
		javax.swing.event.ChangeListener l = e -> {
			if (!filling) {
				int bgr = (Integer) red.getValue() | (Integer) green.getValue() << 5 | (Integer) blue.getValue() << 10;
				setColour(selectedColour, bgr, true);
			}
		};
		red.addChangeListener(l);
		green.addChangeListener(l);
		blue.addChangeListener(l);
		p.add(Box.createVerticalGlue());
		return p;
	}

	private JComponent buildTextTab() {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		textList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		textList.setVisibleRowCount(8);
		JScrollPane ls = new JScrollPane(textList);
		ls.setAlignmentX(LEFT_ALIGNMENT);
		ls.setPreferredSize(new Dimension(300, 150));
		p.add(ls);
		p.add(row(new JLabel("Text"), textField, button("Set", e -> setText())));
		textField.addActionListener(e -> setText());
		p.add(row(new JLabel("Column"), textColumn, new JLabel("Row"), textRow, button("Move", e -> moveText())));
		p.add(row(textLabel));
		textList.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				updateTextControls();
				canvas.repaint();
			}
		});
		p.add(Box.createVerticalGlue());
		return p;
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	// --- loading ------------------------------------------------------------------------------------------------

	public void romLoaded() {
		history.clear();
		reload();
	}

	/** After an edit elsewhere (or undo of an Apply): reload unless there are pending title edits. */
	public void romChanged() {
		if (screen == null || !screen.modified()) {
			reload();
		}
	}

	private void reload() {
		Rom rom = model.rom();
		screen = null;
		if (TitleScreen.supports(rom)) {
			try {
				screen = TitleScreen.load(rom.data());
			} catch (RuntimeException ex) {
				info.setText("Could not read the title screen: " + ex.getMessage());
			}
		} else {
			info.setText(rom == null ? " " : "This ROM's title screen data doesn't match Turtles in Time (USA), so the title editor is off.");
		}
		int keep = Math.max(textList.getSelectedIndex(), 0);
		textModel.clear();
		if (screen != null) {
			for (TitleScreen.TextLine t : screen.text()) {
				textModel.addElement(t);
			}
			textList.setSelectedIndex(Math.min(keep, textModel.size() - 1));
		}
		mergeColour = -1;
		afterChange();
	}

	private void afterChange() {
		bgCache = null;
		canvas.revalidateSize();
		canvas.repaint();
		tilePicker.revalidateSize();
		tilePicker.repaint();
		tilePixels.repaint();
		repaintColours();
		colourGrid.repaint();
		textList.repaint();
		piecePixels.repaint();
		logoSwatches.repaint();
		updatePieceControls();
		updateCellLabel();
		updateColourControls();
		updateTextControls();
		updateInfo();
	}

	// --- editing ------------------------------------------------------------------------------------------------

	private boolean edit(Runnable change, String message, boolean newStep) {
		if (screen == null) {
			return false;
		}
		Object before = screen.snapshot();
		try {
			change.run();
		} catch (RuntimeException ex) {
			screen.restore(before);
			JOptionPane.showMessageDialog(this, ex.getMessage());
			return false;
		}
		if (newStep || !history.canUndo()) {
			history.record(before);
			strokeStart = false;
		}
		afterChange();
		model.fireChanged();
		if (message != null) {
			status.accept(message);
		}
		return true;
	}

	private int cellWord() {
		return ((Integer) tileSpinner.getValue() & 0x3FF) | ((Integer) palSpinner.getValue() & 7) << 10
				| (prio.isSelected() ? 0x2000 : 0) | (hFlip.isSelected() ? 0x4000 : 0) | (vFlip.isSelected() ? 0x8000 : 0);
	}

	private void setCell(int column, int row, int word, boolean newStep) {
		if (screen == null || screen.mapWord(column, row) == word) {
			return;
		}
		edit(() -> screen.setMapWord(column, row, word), null, newStep);
	}

	private void pickCell(int column, int row) {
		cellColumn = column;
		cellRow = row;
		int w = screen.mapWord(column, row);
		filling = true;
		tileSpinner.setValue(w & 0x3FF);
		palSpinner.setValue((w >> 10) & 7);
		prio.setSelected((w & 0x2000) != 0);
		hFlip.setSelected((w & 0x4000) != 0);
		vFlip.setSelected((w & 0x8000) != 0);
		filling = false;
		updateCellLabel();
		tilePicker.repaint();
		tilePixels.repaint();
		repaintColours();
		colourGrid.repaint();
		canvas.repaint();
	}

	private void paintPixel(int tile, int x, int y, boolean newStroke) {
		int[] px = new int[64];
		screen.tile(tile, px);
		if (px[y * 8 + x] == colour) {
			return;
		}
		if (!screen.tileEditable(tile)) {
			if (newStroke) {
				strokeStart = false;
				JOptionPane.showMessageDialog(this, "Tile " + tile + " isn't loaded by the title's graphics, so it can't be painted here.");
			}
			return;
		}
		edit(() -> screen.setTilePixel(tile, x, y, colour), null, newStroke);
	}

	private void setColour(int index, int bgr, boolean fromSpinner) {
		if (screen == null || screen.colour(index) == bgr) {
			return;
		}
		boolean newStep = !fromSpinner || mergeColour != index;
		if (edit(() -> screen.setColour(index, bgr), null, newStep)) {
			mergeColour = fromSpinner ? index : -1;
		} else {
			updateColourControls();
		}
	}

	private void chooseColour() {
		if (screen == null || !screen.colourEditable(selectedColour)) {
			return;
		}
		Color c = JColorChooser.showDialog(this, "Palette " + selectedColour / 16 + ", colour " + selectedColour % 16,
				new Color(screen.rgb(selectedColour)));
		if (c != null) {
			setColour(selectedColour, Palette.rgbToBgr(c.getRGB()), false);
		}
	}

	private void setText() {
		int i = textList.getSelectedIndex();
		if (screen == null || i < 0) {
			return;
		}
		String s = textField.getText();
		edit(() -> screen.setText(i, s), "Text changed", true);
	}

	private void moveText() {
		int i = textList.getSelectedIndex();
		if (screen == null || i < 0) {
			return;
		}
		int c = (Integer) textColumn.getValue(), r = (Integer) textRow.getValue();
		edit(() -> screen.setTextPosition(i, c, r), "Text moved", true);
	}

	private boolean hasLogo() {
		return screen != null && screen.logo() != null;
	}

	private void selectPiece(int p) {
		if (!hasLogo()) {
			return;
		}
		piece = Math.floorMod(p, screen.logoPieces());
		updatePieceControls();
		piecePixels.repaint();
		logoSwatches.repaint();
		canvas.repaint();
	}

	private void movePiece(int x, int y, boolean newStep) {
		if (!hasLogo() || (screen.pieceX(piece) == x && screen.pieceY(piece) == y)) {
			return;
		}
		int p = piece;
		edit(() -> screen.movePiece(p, x, y), null, newStep);
	}

	private void applyPiece() {
		if (!hasLogo()) {
			return;
		}
		int p = piece, t = (Integer) pieceTile.getValue(), pal = (Integer) piecePal.getValue();
		boolean l = pieceLarge.isSelected(), h = pieceHFlip.isSelected(), v = pieceVFlip.isSelected();
		edit(() -> screen.setPiece(p, t, pal, l, h, v), "Logo piece changed", true);
	}

	/** Paints the pixel of piece {@code p} at (dx, dy) within its square. */
	private void paintPiecePixel(int p, int dx, int dy, boolean newStroke) {
		int[] t = screen.pieceTilePixel(p, dx, dy);
		if (screen.piecePixel(p, dx, dy) == colour) {
			return;
		}
		if (!screen.spriteTileEditable(t[0])) {
			if (newStroke) {
				strokeStart = false;
				JOptionPane.showMessageDialog(this, "Sprite tile " + t[0] + " isn't loaded by the title's graphics, so it can't be painted here.");
			}
			return;
		}
		edit(() -> screen.setSpritePixel(t[0], t[1], t[2], colour), null, newStroke);
	}

	private void nudge(int dx, int dy) {
		if (hasLogo() && tool == Tool.LOGO_MOVE) {
			movePiece(screen.pieceX(piece) + dx, screen.pieceY(piece) + dy, true);
		}
	}

	public boolean modified() {
		return screen != null && screen.modified();
	}

	public boolean hasPendingEdits() {
		return screen != null && (history.canUndo() || screen.modified());
	}

	@Override
	public boolean canRedo() {
		return history.canRedo();
	}

	@Override
	public void step(boolean undo) {
		if (screen != null && history.step(undo, s -> {
			Object now = screen.snapshot();
			screen.restore(s);
			return now;
		})) {
			mergeColour = -1;
			afterChange();
			model.fireChanged();
		}
	}

	/** Writes pending title edits into the ROM. Returns false if that failed. */
	public boolean flush() {
		if (screen == null || !screen.modified()) {
			return true;
		}
		try {
			Rom rom = model.rom();
			boolean wasExpanded = Expansion.isExpanded(rom);
			model.applyWrites(screen::encode);
			history.clear();
			reload();
			status.accept("Title screen written to the ROM" + (!wasExpanded && Expansion.isExpanded(rom) ? " (ROM expanded to 2 MiB for room)" : ""));
			return true;
		} catch (RuntimeException e) {
			JOptionPane.showMessageDialog(this, "Could not write the title screen: " + e.getMessage());
			return false;
		}
	}

	// --- info ---------------------------------------------------------------------------------------------------

	private void updateCellLabel() {
		if (screen == null) {
			cellLabel.setText(" ");
			return;
		}
		int w = screen.mapWord(cellColumn, cellRow);
		cellLabel.setText(String.format("<html>Cell column %d, row %d: tile %d, palette %d%s<br>Tile %d: %s</html>", cellColumn, cellRow,
				w & 0x3FF, (w >> 10) & 7, (w & 0xC000) != 0 ? " (flipped)" : "", (Integer) tileSpinner.getValue(),
				wrap(screen.tileSource(model.rom().data(), (Integer) tileSpinner.getValue()))));
	}

	private void updateColourControls() {
		if (screen == null) {
			return;
		}
		int c = screen.colour(selectedColour);
		filling = true;
		red.setValue(c & 31);
		green.setValue(c >> 5 & 31);
		blue.setValue(c >> 10 & 31);
		filling = false;
		boolean ed = screen.colourEditable(selectedColour);
		red.setEnabled(ed);
		green.setEnabled(ed);
		blue.setEnabled(ed);
		colourLabel.setText(String.format("<html>Palette %d, colour %d%s: $%04X<br>%s</html>", selectedColour / 16 % 8, selectedColour % 16,
				selectedColour >= 128 ? " (sprites)" : "", c, wrap(screen.colourSource(selectedColour))));
	}

	private static String wrap(String s) {
		return s.replace("; ", ";<br>");
	}

	private void updateTextControls() {
		TitleScreen.TextLine t = textList.getSelectedValue();
		if (screen == null || t == null) {
			textLabel.setText(" ");
			return;
		}
		textField.setText(t.text().stripTrailing());
		filling = true;
		textColumn.setValue(t.column());
		textRow.setValue(t.row());
		filling = false;
		textLabel.setText("<html>Room for " + t.length() + " characters (shorter text is padded with spaces).<br>"
				+ "The font has A-Z, 0-9, space and , . \" ! ' - and © (type @ for it).<br>"
				+ "The menu cursor is drawn at fixed places, so moving the options leaves it where it was.</html>");
	}

	private void updatePieceControls() {
		if (!hasLogo()) {
			pieceLabel.setText(screen == null ? " " : "This ROM's \"TURTLES IN TIME\" isn't the expected layout, so it can't be edited.");
			return;
		}
		piece = Math.min(piece, screen.logoPieces() - 1);
		EnemySprites.Frames fr = screen.logo();
		int f = screen.logoFrameOf(piece), k = piece - fr.piece(f, 0);
		int tile = EnemySprites.drawnTile(fr, piece, false);
		filling = true;
		pieceX.setValue(screen.pieceX(piece));
		pieceY.setValue(screen.pieceY(piece));
		pieceTile.setValue(tile);
		piecePal.setValue(TitleScreen.piecePalette(fr, piece));
		pieceLarge.setSelected(EnemySprites.large(fr, piece));
		pieceHFlip.setSelected((fr.attr[piece] & 0x40) != 0);
		pieceVFlip.setSelected((fr.attr[piece] & 0x80) != 0);
		filling = false;
		pieceLabel.setText(String.format("<html>%s, piece %d of %d (%d of all %d; the first is drawn on top)<br>Tile %d: %s<br>%s</html>",
				TitleScreen.logoWord(f), k + 1, fr.counts[f], piece + 1, screen.logoPieces(), tile,
				wrap(screen.spriteTileSource(model.rom().data(), tile)), screen.logoSource()));
	}

	private void updateInfo() {
		if (screen == null) {
			return;
		}
		info.setText("<html>BG2 map: two screens, 64 x 28 cells. The yellow frame is what the title shows: the logo stays put and the "
				+ "skyline below it scrolls across both screens.<br>\"TURTLES IN TIME\" is sprites: edit it with Paint logo, Move logo pieces and the Logo tab. "
				+ (screen.modified() ? "<b>Edits not yet in the ROM: Apply to ROM (Save patch does it too).</b>" : "In the ROM.") + "</html>");
	}

	// --- drawing ------------------------------------------------------------------------------------------------

	private int zoom() {
		return ZOOMS[Math.max(zoomBox.getSelectedIndex(), 0)];
	}

	private BufferedImage background() {
		if (bgCache == null) {
			BufferedImage img = new BufferedImage(TitleScreen.MAP_COLUMNS * 8, TitleScreen.MAP_ROWS * 8, BufferedImage.TYPE_INT_RGB);
			int[] entry = new int[img.getWidth() * img.getHeight()];
			int[] px = new int[64];
			for (int r = 0; r < TitleScreen.MAP_ROWS; r++) {
				for (int c = 0; c < TitleScreen.MAP_COLUMNS; c++) {
					int w = screen.mapWord(c, r);
					screen.tile(w & 0x3FF, px);
					int pal = (w >> 10) & 7;
					for (int y = 0; y < 8; y++) {
						for (int x = 0; x < 8; x++) {
							int sx = (w & 0x4000) != 0 ? 7 - x : x, sy = (w & 0x8000) != 0 ? 7 - y : y;
							int ci = px[sy * 8 + sx];
							img.setRGB(c * 8 + x, r * 8 + y, screen.rgb(ci == 0 ? 0 : pal * 16 + ci));
							entry[(r * 8 + y) * img.getWidth() + c * 8 + x] = pal * 16 + ci;
						}
					}
				}
			}
			bgCache = img;
			bgEntry = entry;
		}
		return bgCache;
	}

	/** Repaints the swatches and every view that outlines the selected colour. */
	private void repaintColours() {
		swatches.repaint();
		logoSwatches.repaint();
		canvas.repaint();
		tilePixels.repaint();
		piecePixels.repaint();
	}

	/**
	 * Outlines the pixels in the selected colour: with the logo tools, the logo's pixels in the selected piece's
	 * palette; otherwise the background's pixels in the palette chosen under Tiles.
	 */
	private void outlineColour(Graphics2D g, int z) {
		if ((tool == Tool.LOGO_PAINT || tool == Tool.LOGO_MOVE) && hasLogo()) {
			if (!showLogo.isSelected()) {
				return;
			}
			EnemySprites.Frames fr = screen.logo();
			int[] entry = new int[256 * 256];
			java.util.Arrays.fill(entry, -1);
			for (int p = screen.logoPieces() - 1; p >= 0; p--) {
				int s = TitleScreen.pieceSize(fr, p), pal = TitleScreen.piecePalette(fr, p);
				for (int dy = 0; dy < s; dy++) {
					for (int dx = 0; dx < s; dx++) {
						int c = screen.piecePixel(p, dx, dy);
						int x = (screen.pieceX(p) + dx) & 0x1FF, y = (screen.pieceY(p) + dy) & 0xFF;
						if (c != 0 && x < 256) {
							entry[y * 256 + x] = pal * 16 + c;
						}
					}
				}
			}
			int sel = TitleScreen.piecePalette(fr, piece) * 16 + colour;
			ColourOutline.draw(g, 256, 256, 0, 0, z, (x, y) -> entry[y * 256 + x] == sel);
			return;
		}
		int[] entry = bgEntry;
		int w = bgCache.getWidth(), sel = (Integer) palSpinner.getValue() * 16 + colour;
		ColourOutline.draw(g, w, bgCache.getHeight(), 0, 0, z, (x, y) -> entry[y * w + x] == sel);
	}

	private void drawText(Graphics2D g, int z) {
		int[] px = new int[64];
		TitleScreen.TextLine sel = textList.getSelectedValue();
		for (TitleScreen.TextLine t : screen.text()) {
			for (int i = 0; i < t.length(); i++) {
				screen.fontTile(t.codes[i], px);
				int x0 = (t.column() + i) * 8, y0 = t.row() * 8;
				for (int y = 0; y < 8; y++) {
					for (int x = 0; x < 8; x++) {
						if (px[y * 8 + x] != 0) {
							g.setColor(new Color(screen.rgb(4 + px[y * 8 + x])));
							g.fillRect((x0 + x) * z, (y0 + y) * z, z, z);
						}
					}
				}
			}
			if (t == sel) {
				g.setColor(Color.CYAN);
				g.drawRect(t.column() * 8 * z - 1, t.row() * 8 * z - 1, t.length() * 8 * z + 1, 8 * z + 1);
			}
		}
	}

	/** "TURTLES IN TIME" as the game draws it, on a transparent 256x256 screen (the first piece on top). */
	private BufferedImage logoImage() {
		BufferedImage img = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
		EnemySprites.Frames fr = screen.logo();
		for (int p = screen.logoPieces() - 1; p >= 0; p--) {
			int s = TitleScreen.pieceSize(fr, p), pal = TitleScreen.piecePalette(fr, p);
			for (int dy = 0; dy < s; dy++) {
				for (int dx = 0; dx < s; dx++) {
					int c = screen.piecePixel(p, dx, dy);
					int x = (screen.pieceX(p) + dx) & 0x1FF, y = (screen.pieceY(p) + dy) & 0xFF;
					if (c != 0 && x < 256) {
						img.setRGB(x, y, 0xFF000000 | screen.rgb(128 + pal * 16 + c));
					}
				}
			}
		}
		return img;
	}

	private final class Canvas extends JComponent {
		private boolean dragging;

		Canvas() {
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					handle(e, true);
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					handle(e, false);
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
			setFocusable(true);
			int[][] keys = {{KeyEvent.VK_LEFT, -1, 0}, {KeyEvent.VK_RIGHT, 1, 0}, {KeyEvent.VK_UP, 0, -1}, {KeyEvent.VK_DOWN, 0, 1}};
			for (int[] k : keys) {
				String name = "nudge" + k[0];
				getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(k[0], 0), name);
				getActionMap().put(name, new AbstractAction() {
					@Override
					public void actionPerformed(ActionEvent e) {
						nudge(k[1], k[2]);
					}
				});
			}
		}

		void revalidateSize() {
			setPreferredSize(new Dimension(TitleScreen.MAP_COLUMNS * 8 * zoom(), TitleScreen.MAP_ROWS * 8 * zoom()));
			revalidate();
		}

		private void handle(MouseEvent e, boolean press) {
			if (screen == null) {
				return;
			}
			int z = zoom(), x = e.getX() / z, y = e.getY() / z;
			if (x < 0 || y < 0 || x >= TitleScreen.MAP_COLUMNS * 8 || y >= TitleScreen.MAP_ROWS * 8) {
				return;
			}
			int column = x / 8, row = y / 8;
			if (press) {
				strokeStart = true;
			}
			boolean right = SwingUtilities.isRightMouseButton(e);
			if (press) {
				requestFocusInWindow();
			}
			if (tool == Tool.LOGO_MOVE || tool == Tool.LOGO_PAINT) {
				handleLogo(x, y, press, right);
				return;
			}
			if (tool == Tool.TILES) {
				if (right) {
					if (press) {
						pickCell(column, row);
					}
				} else {
					cellColumn = column;
					cellRow = row;
					setCell(column, row, cellWord(), strokeStart);
					updateCellLabel();
					repaint();
				}
				return;
			}
			int w = screen.mapWord(column, row);
			int tx = (w & 0x4000) != 0 ? 7 - x % 8 : x % 8, ty = (w & 0x8000) != 0 ? 7 - y % 8 : y % 8;
			if (press) {
				pickCell(column, row);
			}
			if (right) {
				int[] px = new int[64];
				screen.tile(w & 0x3FF, px);
				colour = px[ty * 8 + tx];
				repaintColours();
				tilePixels.repaint();
			} else {
				paintPixel(w & 0x3FF, tx, ty, strokeStart);
			}
		}

		private void handleLogo(int x, int y, boolean press, boolean right) {
			if (!hasLogo()) {
				return;
			}
			if (tool == Tool.LOGO_MOVE) {
				if (press) {
					int p = screen.pieceAt(x, y);
					if (p < 0) {
						dragging = false;
						return;
					}
					selectPiece(p);
					dragging = true;
					dragX = x;
					dragY = y;
					dragPieceX = screen.pieceX(p);
					dragPieceY = screen.pieceY(p);
				} else if (dragging) {
					movePiece(dragPieceX + x - dragX, dragPieceY + y - dragY, strokeStart);
				}
				return;
			}
			int p = screen.pieceAt(x, y);
			if (p < 0) {
				return;
			}
			if (press) {
				selectPiece(p);
			}
			int dx = x - screen.pieceX(p), dy = y - screen.pieceY(p);
			if (right) {
				colour = screen.piecePixel(p, dx, dy);
				logoSwatches.repaint();
				repaintColours();
			} else {
				paintPiecePixel(p, dx, dy, strokeStart);
			}
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(Color.DARK_GRAY);
			g.fillRect(0, 0, getWidth(), getHeight());
			if (screen == null) {
				return;
			}
			int z = zoom();
			BufferedImage bg = background();
			g.drawImage(bg, 0, 0, bg.getWidth() * z, bg.getHeight() * z, null);
			if (grid.isSelected()) {
				g.setColor(new Color(255, 255, 255, 50));
				for (int c = 0; c <= TitleScreen.MAP_COLUMNS; c++) {
					g.drawLine(c * 8 * z, 0, c * 8 * z, bg.getHeight() * z);
				}
				for (int r = 0; r <= TitleScreen.MAP_ROWS; r++) {
					g.drawLine(0, r * 8 * z, bg.getWidth() * z, r * 8 * z);
				}
			}
			if (showText.isSelected()) {
				drawText(g, z);
			}
			if (tool != Tool.LOGO_PAINT && tool != Tool.LOGO_MOVE) {
				outlineColour(g, z);
			}
			if (showLogo.isSelected() && hasLogo()) {
				g.drawImage(logoImage(), 0, 0, 256 * z, 256 * z, null);
				if (tool == Tool.LOGO_MOVE || tool == Tool.LOGO_PAINT) {
					int s = TitleScreen.pieceSize(screen.logo(), piece);
					g.setColor(Color.CYAN);
					g.drawRect(screen.pieceX(piece) * z, screen.pieceY(piece) * z, s * z - 1, s * z - 1);
				}
			}
			if (tool == Tool.LOGO_PAINT || tool == Tool.LOGO_MOVE) {
				outlineColour(g, z);
			}
			g.setColor(Color.YELLOW);
			g.setStroke(new BasicStroke(1));
			g.drawRect(0, 0, 256 * z - 1, 224 * z - 1);
			g.setColor(Color.WHITE);
			g.drawRect(cellColumn * 8 * z, cellRow * 8 * z, 8 * z - 1, 8 * z - 1);
			g.setColor(Color.BLACK);
			g.drawRect(cellColumn * 8 * z - 1, cellRow * 8 * z - 1, 8 * z + 1, 8 * z + 1);
		}
	}

	/** The BG2 tiles (0-511) in the selected palette. */
	private final class TilePicker extends JComponent {
		private static final int PER_ROW = 16, Z = 2, TILES = 512;

		TilePicker() {
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int t = e.getY() / (8 * Z) * PER_ROW + e.getX() / (8 * Z);
					if (t >= 0 && t < TILES && e.getX() < PER_ROW * 8 * Z) {
						tileSpinner.setValue(t);
						updateCellLabel();
					}
				}
			});
			revalidateSize();
		}

		void revalidateSize() {
			setPreferredSize(new Dimension(PER_ROW * 8 * Z, TILES / PER_ROW * 8 * Z));
			revalidate();
		}

		@Override
		protected void paintComponent(Graphics g) {
			g.setColor(Color.DARK_GRAY);
			g.fillRect(0, 0, getWidth(), getHeight());
			if (screen == null) {
				return;
			}
			int pal = (Integer) palSpinner.getValue();
			int[] px = new int[64];
			for (int t = 0; t < TILES; t++) {
				screen.tile(t, px);
				int x0 = t % PER_ROW * 8 * Z, y0 = t / PER_ROW * 8 * Z;
				for (int i = 0; i < 64; i++) {
					g.setColor(new Color(screen.rgb(px[i] == 0 ? 0 : pal * 16 + px[i])));
					g.fillRect(x0 + i % 8 * Z, y0 + i / 8 * Z, Z, Z);
				}
				if (!screen.tileEditable(t)) {
					g.setColor(new Color(0, 0, 0, 140));
					g.fillRect(x0, y0, 8 * Z, 8 * Z);
				}
			}
			int s = (Integer) tileSpinner.getValue();
			if (s < TILES) {
				g.setColor(Color.YELLOW);
				g.drawRect(s % PER_ROW * 8 * Z, s / PER_ROW * 8 * Z, 8 * Z - 1, 8 * Z - 1);
			}
		}
	}

	/** The selected tile, large, for painting pixels in the selected palette. */
	private final class TilePixels extends JComponent {
		private static final int Z = 20;

		TilePixels() {
			setPreferredSize(new Dimension(8 * Z, 8 * Z));
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					handle(e, true);
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					handle(e, false);
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
		}

		private void handle(MouseEvent e, boolean press) {
			int x = e.getX() / Z, y = e.getY() / Z;
			if (screen == null || x < 0 || y < 0 || x > 7 || y > 7) {
				return;
			}
			int tile = (Integer) tileSpinner.getValue();
			if (press) {
				strokeStart = true;
			}
			if (SwingUtilities.isRightMouseButton(e)) {
				int[] px = new int[64];
				screen.tile(tile, px);
				colour = px[y * 8 + x];
				repaintColours();
			} else {
				paintPixel(tile, x, y, strokeStart);
			}
		}

		@Override
		protected void paintComponent(Graphics g) {
			if (screen == null) {
				return;
			}
			int pal = (Integer) palSpinner.getValue();
			int[] px = new int[64];
			screen.tile((Integer) tileSpinner.getValue(), px);
			for (int i = 0; i < 64; i++) {
				g.setColor(new Color(screen.rgb(px[i] == 0 ? 0 : pal * 16 + px[i])));
				g.fillRect(i % 8 * Z, i / 8 * Z, Z, Z);
			}
			int sel = colour;
			ColourOutline.draw((Graphics2D) g, 8, 8, 0, 0, Z, (x, y) -> px[y * 8 + x] == sel);
			g.setColor(new Color(255, 255, 255, 40));
			for (int i = 0; i <= 8; i++) {
				g.drawLine(i * Z, 0, i * Z, 8 * Z);
				g.drawLine(0, i * Z, 8 * Z, i * Z);
			}
		}
	}

	/** The selected palette's 16 colours: click to paint with one. */
	private final class Swatches extends JComponent {
		private static final int S = 18;

		Swatches() {
			setPreferredSize(new Dimension(16 * S, S));
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int i = e.getX() / S;
					if (i >= 0 && i < 16) {
						colour = i;
						repaintColours();
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g) {
			if (screen == null) {
				return;
			}
			int pal = (Integer) palSpinner.getValue();
			for (int i = 0; i < 16; i++) {
				g.setColor(new Color(screen.rgb(i == 0 ? 0 : pal * 16 + i)));
				g.fillRect(i * S, 0, S, S);
				if (i == colour) {
					g.setColor(Color.WHITE);
					g.drawRect(i * S, 0, S - 1, S - 1);
					g.setColor(Color.BLACK);
					g.drawRect(i * S + 1, 1, S - 3, S - 3);
				}
			}
		}
	}

	/** The selected logo piece, large, for painting its pixels in its palette. */
	private final class PiecePixels extends JComponent {
		private static final int SIDE = 192;

		PiecePixels() {
			setPreferredSize(new Dimension(SIDE, SIDE));
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					handle(e, true);
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					handle(e, false);
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
		}

		private int scale() {
			return SIDE / TitleScreen.pieceSize(screen.logo(), piece);
		}

		private void handle(MouseEvent e, boolean press) {
			if (!hasLogo()) {
				return;
			}
			int z = scale(), s = TitleScreen.pieceSize(screen.logo(), piece), x = e.getX() / z, y = e.getY() / z;
			if (x < 0 || y < 0 || x >= s || y >= s) {
				return;
			}
			if (press) {
				strokeStart = true;
			}
			if (SwingUtilities.isRightMouseButton(e)) {
				colour = screen.piecePixel(piece, x, y);
				logoSwatches.repaint();
				repaintColours();
			} else {
				paintPiecePixel(piece, x, y, strokeStart);
			}
		}

		@Override
		protected void paintComponent(Graphics g) {
			g.setColor(Color.DARK_GRAY);
			g.fillRect(0, 0, getWidth(), getHeight());
			if (!hasLogo()) {
				return;
			}
			EnemySprites.Frames fr = screen.logo();
			int s = TitleScreen.pieceSize(fr, piece), z = scale(), pal = TitleScreen.piecePalette(fr, piece);
			for (int y = 0; y < s; y++) {
				for (int x = 0; x < s; x++) {
					int c = screen.piecePixel(piece, x, y);
					g.setColor(new Color(screen.rgb(c == 0 ? 0 : 128 + pal * 16 + c)));
					g.fillRect(x * z, y * z, z, z);
				}
			}
			int sel = colour, p = piece;
			ColourOutline.draw((Graphics2D) g, s, s, 0, 0, z, (x, y) -> screen.piecePixel(p, x, y) == sel);
			g.setColor(new Color(255, 255, 255, 40));
			for (int i = 0; i <= s; i++) {
				g.drawLine(i * z, 0, i * z, s * z);
				g.drawLine(0, i * z, s * z, i * z);
			}
			if (s == 16) {
				g.setColor(new Color(255, 255, 255, 110));
				g.drawLine(8 * z, 0, 8 * z, s * z);
				g.drawLine(0, 8 * z, s * z, 8 * z);
			}
		}
	}

	/** The selected piece's sprite palette: click to paint with one of its colours. */
	private final class LogoSwatches extends JComponent {
		private static final int S = 18;

		LogoSwatches() {
			setPreferredSize(new Dimension(16 * S, S));
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int i = e.getX() / S;
					if (i >= 0 && i < 16) {
						colour = i;
						repaint();
						repaintColours();
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g) {
			if (!hasLogo()) {
				return;
			}
			int pal = TitleScreen.piecePalette(screen.logo(), piece);
			for (int i = 0; i < 16; i++) {
				g.setColor(new Color(screen.rgb(i == 0 ? 0 : 128 + pal * 16 + i)));
				g.fillRect(i * S, 0, S, S);
				if (i == colour) {
					g.setColor(Color.WHITE);
					g.drawRect(i * S, 0, S - 1, S - 1);
					g.setColor(Color.BLACK);
					g.drawRect(i * S + 1, 1, S - 3, S - 3);
				}
			}
		}
	}

	/** All 256 colours: click to select one for changing. Crossed out: not set by the title's palettes. */
	private final class ColourGrid extends JComponent {
		private static final int S = 18;

		ColourGrid() {
			setPreferredSize(new Dimension(16 * S, 16 * S));
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int c = e.getX() / S, r = e.getY() / S;
					if (screen != null && c >= 0 && c < 16 && r >= 0 && r < 16) {
						selectedColour = r * 16 + c;
						mergeColour = -1;
						updateColourControls();
						repaint();
						if (e.getClickCount() == 2) {
							chooseColour();
						}
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g) {
			if (screen == null) {
				return;
			}
			int usedPal = (Integer) palSpinner.getValue();
			for (int i = 0; i < 256; i++) {
				int x = i % 16 * S, y = i / 16 * S;
				g.setColor(new Color(screen.rgb(i)));
				g.fillRect(x, y, S, S);
				if (!screen.colourEditable(i)) {
					g.setColor(Color.GRAY);
					g.drawLine(x, y + S - 1, x + S - 1, y);
				}
			}
			g.setColor(Color.YELLOW);
			g.drawRect(0, usedPal * S, 16 * S - 1, S - 1);
			g.setColor(Color.WHITE);
			g.drawRect(selectedColour % 16 * S, selectedColour / 16 * S, S - 1, S - 1);
			g.setColor(Color.BLACK);
			g.drawRect(selectedColour % 16 * S + 1, selectedColour / 16 * S + 1, S - 3, S - 3);
		}
	}
}
