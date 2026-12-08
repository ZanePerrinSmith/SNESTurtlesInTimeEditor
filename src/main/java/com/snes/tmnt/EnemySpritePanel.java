package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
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
import javax.swing.JToggleButton;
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
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Views and edits the sprites of enemies and other stage objects: their frames' pieces, tile pixels and colours. */
public final class EnemySpritePanel extends JPanel implements PendingEditor {

	private enum Tool {MOVE, PAINT}

	/** Width and height of the frame view in pixels, and where the object's position (its feet) is drawn. */
	private static final int VIEW_W = 160, VIEW_H = 144, ORIGIN_X = 80, ORIGIN_Y = 120;
	private static final int[] ZOOMS = {2, 3, 4, 6};
	/** Sprite palette entries the game loads at stage start or on spawning, shown by default when an area's list lacks them. */
	private static final int[] DEFAULT_ENTRIES = {0x018CDC, 0x018CDF, 0x018C88};

	private final EditorModel model;
	private final JComboBox<EnemySprites.LayoutSet> setBox = new JComboBox<>();
	private final JComboBox<String> areaBox = new JComboBox<>();
	private final DefaultListModel<Integer> frameModel = new DefaultListModel<>();
	private final JList<Integer> frameList = new JList<>(frameModel);
	private final JComboBox<String> zoomBox = new JComboBox<>(new String[]{"2x", "3x", "4x", "6x"});
	private final JCheckBox outlines = new JCheckBox("Piece outlines", true);
	private final Canvas canvas = new Canvas();
	private final DefaultListModel<String> pieceModel = new DefaultListModel<>();
	private final JList<String> pieceList = new JList<>(pieceModel);
	private final JSpinner xSpin = new JSpinner(new SpinnerNumberModel(0, -128, 127, 1));
	private final JSpinner ySpin = new JSpinner(new SpinnerNumberModel(0, -128, 127, 1));
	private final JSpinner tileSpin = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
	private final JSpinner palSpin = new JSpinner(new SpinnerNumberModel(0, 0, 7, 1));
	private final JCheckBox table2 = new JCheckBox("Name table 2 (+256)");
	private final JCheckBox large = new JCheckBox("16x16");
	private final JCheckBox hFlip = new JCheckBox("H flip");
	private final JCheckBox vFlip = new JCheckBox("V flip");
	private final JLabel pieceLabel = new JLabel(" ");
	private final ColourGrid colourGrid = new ColourGrid();
	private final List<JComboBox<String>> paletteSources = new ArrayList<>();
	private final JSpinner red = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JSpinner green = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JSpinner blue = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JLabel colourLabel = new JLabel(" ");
	private final JLabel info = new JLabel(" ");
	private final History<Object[]> history = new History<>();

	private List<EnemySprites.LayoutSet> sets = List.of();
	private EnemySprites.LayoutSet set;
	private EnemySprites.Frames loaded, frames;
	private StageMaps.Area area;
	/** Sprite palette entries chosen per palette (file offsets; -1: the area's own colours). */
	private final int[] paletteEntry = new int[8];
	private PaletteSet overlay;
	private Tool tool = Tool.MOVE;
	private int piece = -1;
	private int colour = 1;
	private int selectedColour = 128 + 3 * 16 + 1;
	private int mergeColour = -1;
	private boolean filling;
	private boolean strokeStart;
	private Consumer<String> status = s -> {
	};
	private final JCheckBox namedOnly = new JCheckBox("Only named characters");
	/** The Character tab: name and stats of the object types drawn with this set. */
	private final JPanel castPanel = new JPanel();

	public EnemySpritePanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		bar.add(new JLabel("Sprite set:"));
		bar.add(setBox);
		namedOnly.setToolTipText("List only the sets identified as a character (the bosses, Splinter, the stage 1 Foot Soldier)");
		namedOnly.addActionListener(e -> {
			if (confirmLeave()) {
				int keep = set == null ? -1 : set.pointer;
				fillSetBox(keep);
				loadSet();
			} else {
				namedOnly.setSelected(!namedOnly.isSelected());
			}
		});
		bar.add(namedOnly);
		bar.add(new JLabel("Graphics and colours of:"));
		bar.add(areaBox);
		ButtonGroup g = new ButtonGroup();
		for (Tool t : Tool.values()) {
			JToggleButton b = new JToggleButton(t == Tool.MOVE ? "Move pieces" : "Paint pixels", t == tool);
			b.setToolTipText(t == Tool.MOVE ? "Click a piece to select it, drag to move it; arrow keys nudge it"
					: "Left-click or drag to paint the tile under the cursor; right-click picks a colour");
			b.addActionListener(e -> tool = t);
			g.add(b);
			bar.add(b);
		}
		bar.add(outlines);
		bar.add(new JLabel("Zoom:"));
		zoomBox.setSelectedIndex(2);
		bar.add(zoomBox);
		bar.add(button("Apply to ROM", e -> flush()));
		bar.add(button("Revert", e -> {
			history.clear();
			loadSet();
		}));
		setBox.addActionListener(e -> {
			if (!filling && confirmLeave()) {
				loadSet();
			}
		});
		areaBox.addActionListener(e -> {
			if (!filling && confirmLeave()) {
				loadArea();
			}
		});
		zoomBox.addActionListener(e -> canvas.revalidateSize());
		outlines.addActionListener(e -> canvas.repaint());

		frameList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		frameList.setCellRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
				JLabel c = (JLabel) super.getListCellRendererComponent(l, value, index, sel, focus);
				int f = (Integer) value;
				c.setText("Frame " + f + " (" + frames.counts[f] + " pieces)");
				c.setIcon(new ImageIcon(render(f, 1, false, -1).getScaledInstance(VIEW_W / 2, VIEW_H / 2, java.awt.Image.SCALE_FAST)));
				return c;
			}
		});
		frameList.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				piece = -1;
				fillPieces();
				canvas.repaint();
				updateInfo();
			}
		});
		JScrollPane frameScroll = new JScrollPane(frameList);
		frameScroll.setPreferredSize(new Dimension(260, 400));

		JTabbedPane right = new JTabbedPane();
		right.addTab("Pieces", new JScrollPane(top(buildPieceTab())));
		right.addTab("Colours", new JScrollPane(top(buildColourTab())));
		castPanel.setLayout(new BoxLayout(castPanel, BoxLayout.Y_AXIS));
		right.addTab("Character", new JScrollPane(top(castPanel)));

		JPanel centre = new JPanel(new BorderLayout());
		centre.add(new JScrollPane(canvas), BorderLayout.CENTER);
		JSplitPane inner = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, frameScroll, centre);
		inner.setDividerLocation(270);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, inner, right);
		split.setResizeWeight(1);
		split.setDividerLocation(1080);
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

	/** Keeps a column of rows at its preferred height instead of spreading it over the tab. */
	private static JComponent top(JComponent c) {
		JPanel p = new JPanel(new BorderLayout());
		p.add(c, BorderLayout.NORTH);
		return p;
	}

	private static String entryAddress(int fileOffset) {
		return String.format("$%02X:%04X", fileOffset / 0x8000, 0x8000 | (fileOffset & 0x7FFF));
	}

	/** At most {@code n} items, then how many more. */
	static String shortList(List<String> l, int n) {
		return l.size() <= n ? String.join(", ", l) : String.join(", ", l.subList(0, n)) + " and " + (l.size() - n) + " more";
	}

	private static JPanel row(Component... cs) {
		JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		for (Component c : cs) {
			p.add(c);
		}
		p.setAlignmentX(LEFT_ALIGNMENT);
		return p;
	}

	private JComponent buildPieceTab() {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		pieceList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		pieceList.setVisibleRowCount(10);
		JScrollPane ps = new JScrollPane(pieceList);
		ps.setAlignmentX(LEFT_ALIGNMENT);
		ps.setPreferredSize(new Dimension(320, 190));
		p.add(ps);
		p.add(row(new JLabel("X"), xSpin, new JLabel("Y"), ySpin));
		p.add(row(new JLabel("Tile"), tileSpin, table2));
		p.add(row(new JLabel("Palette"), palSpin, large));
		p.add(row(hFlip, vFlip));
		p.add(row(pieceLabel));
		pieceList.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !filling) {
				piece = pieceList.getSelectedIndex();
				updatePieceControls();
				canvas.repaint();
			}
		});
		javax.swing.event.ChangeListener l = e -> applyPiece();
		for (JSpinner s : new JSpinner[]{xSpin, ySpin, tileSpin, palSpin}) {
			s.addChangeListener(l);
		}
		for (JCheckBox c : new JCheckBox[]{table2, large, hFlip, vFlip}) {
			c.addActionListener(e -> applyPiece());
		}
		p.add(Box.createVerticalGlue());
		return p;
	}

	private JComponent buildColourTab() {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		JPanel g = row(colourGrid);
		g.setBorder(BorderFactory.createTitledBorder("Sprite palettes 0-7 (click a colour)"));
		p.add(g);
		p.add(row(new JLabel("Red"), red, new JLabel("Green"), green, new JLabel("Blue"), blue, button("Choose...", e -> chooseColour())));
		p.add(row(colourLabel));
		JPanel src = new JPanel();
		src.setLayout(new BoxLayout(src, BoxLayout.Y_AXIS));
		src.setBorder(BorderFactory.createTitledBorder("Where each palette's colours come from"));
		src.setAlignmentX(LEFT_ALIGNMENT);
		for (int i = 0; i < 8; i++) {
			JComboBox<String> c = new JComboBox<>();
			int pal = i;
			c.addActionListener(e -> {
				if (!filling) {
					choosePaletteSource(pal, c.getSelectedIndex());
				}
			});
			paletteSources.add(c);
			src.add(row(new JLabel("Palette " + i), c));
		}
		p.add(src);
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

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	// --- loading ------------------------------------------------------------------------------------------------

	public void romLoaded() {
		history.clear();
		Rom rom = model.rom();
		sets = StageMaps.supports(rom) ? EnemySprites.sets(rom.data()) : List.of();
		fillSetBox(-1);
		if (sets.isEmpty()) {
			set = null;
			info.setText(rom == null ? " " : "This ROM's stage tables don't match Turtles in Time (USA), so the enemy sprites are off.");
			canvas.repaint();
			return;
		}
		loadSet();
	}

	/** Fills the set list (all sets, or only the named ones) and selects the set with this pointer, else the first. */
	private void fillSetBox(int keepPointer) {
		fillSetBox(keepPointer, 0);
	}

	/** As above; if no set has that pointer (an edit moved it), selects the item at {@code fallback}. */
	private void fillSetBox(int keepPointer, int fallback) {
		filling = true;
		setBox.removeAllItems();
		int select = -1;
		for (EnemySprites.LayoutSet s : sets) {
			if (!namedOnly.isSelected() || EnemyTypes.characterOfSet(s) != null) {
				if (s.pointer == keepPointer) {
					select = setBox.getItemCount();
				}
				setBox.addItem(s);
			}
		}
		if (setBox.getItemCount() > 0) {
			setBox.setSelectedIndex(select >= 0 ? select : Math.min(Math.max(fallback, 0), setBox.getItemCount() - 1));
		}
		filling = false;
	}

	/** Rebuilds the Character tab for the current set. */
	private void fillCast() {
		castPanel.removeAll();
		EnemyTypes.Cast c = set == null ? null : EnemyTypes.characterOfSet(set);
		if (c == null) {
			castPanel.add(new JLabel("<html><body style='width:240px'>This set isn't identified as a character yet. "
					+ "Stats of every object type are on the Enemy stats tab.</body></html>"));
		} else {
			castPanel.add(new JLabel("<html><b>" + c.name() + "</b></html>"));
			if (c.types().length == 0) {
				castPanel.add(new JLabel("<html><body style='width:240px'>Its object type isn't known yet "
						+ "(identified from the drawings only).</body></html>"));
			}
			boolean on = EnemyTypes.supports(model.rom());
			for (int t : c.types()) {
				JPanel box = new JPanel(new java.awt.GridLayout(0, 2, 4, 2));
				box.setBorder(BorderFactory.createTitledBorder(String.format("%s (type $%03X)", EnemyTypes.name(t), t)));
				for (EnemyTypes.Field f : new EnemyTypes.Field[]{EnemyTypes.Field.HEALTH, EnemyTypes.Field.DAMAGE,
						EnemyTypes.Field.STRENGTH, EnemyTypes.Field.EFFECT}) {
					int v = on ? EnemyTypes.get(model.rom().data(), t, f) : 0;
					JSpinner sp = new JSpinner(new SpinnerNumberModel(v, 0, EnemyTypes.max(f), 1));
					sp.setEnabled(on);
					sp.setToolTipText(f.tip);
					sp.addChangeListener(e -> setStat(t, f, (Integer) sp.getValue()));
					JLabel l = new JLabel(f.label + ":");
					l.setToolTipText(f.tip);
					box.add(l);
					box.add(sp);
				}
				box.setAlignmentX(0);
				castPanel.add(box);
			}
			castPanel.add(new JLabel("<html><body style='width:240px'>Stats are written to the ROM straight away "
					+ "(Edit > Undo takes them back once no piece or pixel edit is pending); the other fields are on the Enemy stats tab.</body></html>"));
		}
		castPanel.revalidate();
		castPanel.repaint();
	}

	private void setStat(int type, EnemyTypes.Field f, int value) {
		byte[] d = model.rom().data();
		if (EnemyTypes.get(d, type, f) == value) {
			return;
		}
		model.snapshotRanges(new int[]{EnemyTypes.offset(type) + f.offset}, 1);
		EnemyTypes.set(d, type, f, value);
		model.romEdited();
		status.accept(String.format("%s (type $%03X): %s set to %d", EnemyTypes.name(type), type, f.label.toLowerCase(), value));
	}

	/** After an edit elsewhere (or undo of an Apply): reload unless there are pending edits here. */
	public void romChanged() {
		if (set == null) {
			romLoaded();
		} else if (!modified()) {
			int keep = set.pointer, keepIndex = setBox.getSelectedIndex();
			sets = EnemySprites.sets(model.rom().data());
			fillSetBox(keep, keepIndex);
			reloadKeepingView();
		}
		if (set != null) {
			fillCast();
		}
	}

	private void loadSet() {
		set = (EnemySprites.LayoutSet) setBox.getSelectedItem();
		if (set == null) {
			return;
		}
		filling = true;
		areaBox.removeAllItems();
		for (String u : set.users) {
			areaBox.addItem("Stage " + u.replace("/", ", area "));
		}
		filling = false;
		history.clear();
		loaded = EnemySprites.decode(model.rom().data(), set);
		frames = new EnemySprites.Frames(loaded);
		frameModel.clear();
		for (int i = 0; i < frames.frames(); i++) {
			frameModel.addElement(i);
		}
		loadArea();
		frameList.setSelectedIndex(0);
		fillCast();
	}

	private void reloadKeepingView() {
		int f = Math.max(frameList.getSelectedIndex(), 0), a = Math.max(areaBox.getSelectedIndex(), 0), pc = piece;
		set = (EnemySprites.LayoutSet) setBox.getSelectedItem();
		loaded = EnemySprites.decode(model.rom().data(), set);
		frames = new EnemySprites.Frames(loaded);
		filling = true;
		areaBox.setSelectedIndex(Math.min(a, areaBox.getItemCount() - 1));
		filling = false;
		loadArea();
		frameList.setSelectedIndex(Math.min(f, frameModel.size() - 1));
		piece = pc;
		fillPieces();
	}

	/** The area box index of the area being shown, restored when the user cancels leaving it. */
	private int loadedArea;

	private void loadArea() {
		int i = Math.max(areaBox.getSelectedIndex(), 0);
		loadedArea = i;
		int[] sa = set.usersAt.get(Math.min(i, set.usersAt.size() - 1));
		byte[] d = model.rom().data();
		area = StageMaps.load(d, sa[0], sa[1]);
		for (int p = 0; p < 8; p++) {
			paletteEntry[p] = area.colourEditable(128 + 16 * p + 1) ? -1 : defaultEntry(d, p);
		}
		buildOverlay();
		fillPaletteSources();
		afterChange();
	}

	private static int defaultEntry(byte[] d, int p) {
		List<Integer> l = PaletteSet.spriteEntries(d, p);
		for (int e : DEFAULT_ENTRIES) {
			if (l.contains(Rom.fileOffset(e))) {
				return Rom.fileOffset(e);
			}
		}
		return -2;
	}

	private void buildOverlay() {
		List<Integer> entries = new ArrayList<>();
		for (int e : paletteEntry) {
			if (e >= 0) {
				entries.add(e);
			}
		}
		overlay = new PaletteSet(model.rom().data(), entries);
	}

	private void fillPaletteSources() {
		byte[] d = model.rom().data();
		filling = true;
		for (int p = 0; p < 8; p++) {
			JComboBox<String> c = paletteSources.get(p);
			c.removeAllItems();
			c.addItem(area.colourEditable(128 + 16 * p + 1) ? "This area's palette list" : "Not loaded by this area's list (blank)");
			int sel = 0;
			for (int e : PaletteSet.spriteEntries(d, p)) {
				int y = (d[e] & 0xFF) | (d[e + 1] & 0xFF) << 8;
				c.addItem(String.format("Entry %s (record $09:%04X)", entryAddress(e), y));
				if (e == paletteEntry[p]) {
					sel = c.getItemCount() - 1;
				}
			}
			c.setSelectedIndex(sel);
		}
		filling = false;
	}

	private void choosePaletteSource(int p, int index) {
		if (overlay != null && overlay.modified()) {
			JOptionPane.showMessageDialog(this, "Apply or undo the colour edits first.");
			fillPaletteSources();
			return;
		}
		List<Integer> l = PaletteSet.spriteEntries(model.rom().data(), p);
		paletteEntry[p] = index <= 0 ? (area.colourEditable(128 + 16 * p + 1) ? -1 : -2) : l.get(index - 1);
		buildOverlay();
		afterChange();
	}

	private boolean confirmLeave() {
		if (!modified()) {
			return true;
		}
		int r = JOptionPane.showConfirmDialog(this, "Write these sprite edits to the ROM first?", "Sprite edits", JOptionPane.YES_NO_CANCEL_OPTION);
		if (r == JOptionPane.YES_OPTION) {
			return flush();
		}
		if (r == JOptionPane.NO_OPTION) {
			// Discard every pending edit, the piece edits too: changing the area alone doesn't reload the frames.
			frames = new EnemySprites.Frames(loaded);
			history.clear();
			fillPieces();
			return true;
		}
		filling = true;
		setBox.setSelectedItem(set);
		areaBox.setSelectedIndex(loadedArea);
		filling = false;
		return false;
	}

	// --- colours ------------------------------------------------------------------------------------------------

	/** CGRAM colour (SNES BGR) shown for {@code index}: a chosen entry's record, else the area's palettes. */
	private int bgr(int index) {
		if (index >= 128 && overlay.sets(index)) {
			return overlay.colour(index);
		}
		return area.colour(index);
	}

	private int rgb(int index) {
		int c = bgr(index);
		return (c & 31) * 255 / 31 << 16 | (c >> 5 & 31) * 255 / 31 << 8 | (c >> 10 & 31) * 255 / 31;
	}

	private boolean colourEditable(int index) {
		return index >= 128 && (overlay.sets(index) || area.colourEditable(index));
	}

	private void setColour(int index, int bgr, boolean fromSpinner) {
		if (area == null || bgr(index) == bgr) {
			return;
		}
		boolean newStep = !fromSpinner || mergeColour != index;
		boolean ok = edit(() -> {
			if (overlay.sets(index)) {
				overlay.setColour(index, bgr);
			} else {
				area.setColour(index, bgr);
			}
		}, null, newStep);
		mergeColour = ok && fromSpinner ? index : -1;
		if (!ok) {
			updateColourControls();
		}
	}

	private void chooseColour() {
		if (area == null || !colourEditable(selectedColour)) {
			return;
		}
		Color c = JColorChooser.showDialog(this, "Sprite palette " + (selectedColour - 128) / 16 + ", colour " + selectedColour % 16,
				new Color(rgb(selectedColour)));
		if (c != null) {
			setColour(selectedColour, Palette.rgbToBgr(c.getRGB()), false);
		}
	}

	// --- editing ------------------------------------------------------------------------------------------------

	private Object[] snapshot() {
		return new Object[]{new EnemySprites.Frames(frames), area.snapshot(), overlay.snapshot()};
	}

	private void restore(Object[] s) {
		frames = new EnemySprites.Frames((EnemySprites.Frames) s[0]);
		area.restore(s[1]);
		overlay.restore((int[][]) s[2]);
	}

	private boolean edit(Runnable change, String message, boolean newStep) {
		if (area == null) {
			return false;
		}
		Object[] before = snapshot();
		try {
			change.run();
		} catch (RuntimeException ex) {
			restore(before);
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

	private int frame() {
		return Math.max(frameList.getSelectedIndex(), 0);
	}

	private void applyPiece() {
		if (filling || area == null || piece < 0) {
			return;
		}
		int p = frames.piece(frame(), piece);
		int x = (Integer) xSpin.getValue(), y = (Integer) ySpin.getValue(), t = (Integer) tileSpin.getValue();
		int a = (frames.attr[p] & 0x20) | (table2.isSelected() ? 1 : 0) | ((Integer) palSpin.getValue() & 7) << 1
				| (large.isSelected() ? 0x10 : 0) | (hFlip.isSelected() ? 0x40 : 0) | (vFlip.isSelected() ? 0x80 : 0);
		if (frames.x[p] == x && frames.y[p] == y && frames.tile[p] == t && frames.attr[p] == a) {
			return;
		}
		edit(() -> {
			frames.x[p] = x;
			frames.y[p] = y;
			frames.tile[p] = t;
			frames.attr[p] = a;
		}, null, true);
	}

	private void movePiece(int dx, int dy, boolean newStep) {
		if (piece < 0) {
			return;
		}
		int p = frames.piece(frame(), piece);
		int x = Math.max(-128, Math.min(127, frames.x[p] + dx)), y = Math.max(-128, Math.min(127, frames.y[p] + dy));
		if (x == frames.x[p] && y == frames.y[p]) {
			return;
		}
		edit(() -> {
			frames.x[p] = x;
			frames.y[p] = y;
		}, null, newStep);
	}

	/** The piece (index within the frame) shown at frame pixel (fx, fy): the top one that isn't transparent there, else the top one covering it. */
	private int pieceAt(int fx, int fy) {
		int f = frame(), found = -1;
		int[] t = new int[64];
		for (int k = 0; k < frames.counts[f]; k++) {
			int p = frames.piece(f, k);
			int sz = EnemySprites.large(frames, p) ? 16 : 8;
			int px = fx - (ORIGIN_X + frames.x[p]), py = fy - (ORIGIN_Y + frames.y[p]);
			if (px < 0 || py < 0 || px >= sz || py >= sz) {
				continue;
			}
			int[] cell = pixelOf(p, px, py);
			area.spriteTile(cell[0], t);
			if (t[cell[2] * 8 + cell[1]] != 0) {
				return k;
			}
			if (found < 0) {
				found = k;
			}
		}
		return found;
	}

	private void paintAt(int fx, int fy, boolean right) {
		int k = pieceAt(fx, fy);
		if (k >= 0) {
			int p = frames.piece(frame(), k);
			int[] cell = pixelOf(p, fx - (ORIGIN_X + frames.x[p]), fy - (ORIGIN_Y + frames.y[p]));
			int[] tilePx = new int[64];
			area.spriteTile(cell[0], tilePx);
			int c = tilePx[cell[2] * 8 + cell[1]];
			if (right) {
				colour = c;
				colourGrid.repaint();
				canvas.repaint();
				return;
			}
			if (c == colour) {
				return;
			}
			if (!area.spriteTileEditable(cell[0])) {
				if (strokeStart) {
					strokeStart = false;
					JOptionPane.showMessageDialog(this, "Sprite tile " + cell[0] + " isn't loaded by this area's graphics list, so it can't be painted here.");
				}
				return;
			}
			edit(() -> area.setSpriteTilePixel(cell[0], cell[1], cell[2], colour), null, strokeStart);
		}
	}

	/** The tile name and pixel (x, y) within it for pixel (px, py) of piece {@code p}, as drawn (flips applied). */
	private int[] pixelOf(int p, int px, int py) {
		int sz = EnemySprites.large(frames, p) ? 16 : 8;
		if ((frames.attr[p] & 0x40) != 0) {
			px = sz - 1 - px;
		}
		if ((frames.attr[p] & 0x80) != 0) {
			py = sz - 1 - py;
		}
		int name = (EnemySprites.drawnTile(frames, p, set.shifted) + px / 8 + 16 * (py / 8)) & 0x1FF;
		return new int[]{name, px % 8, py % 8};
	}

	public boolean modified() {
		return frames != null && (!frames.sameAs(loaded) || area.modified() || overlay.modified());
	}

	public boolean hasPendingEdits() {
		return frames != null && (history.canUndo() || modified());
	}

	@Override
	public boolean canRedo() {
		return history.canRedo();
	}

	@Override
	public void step(boolean undo) {
		if (area != null && history.step(undo, s -> {
			Object[] now = snapshot();
			restore(s);
			return now;
		})) {
			mergeColour = -1;
			afterChange();
			model.fireChanged();
		}
	}

	/** Writes pending sprite edits into the ROM. Returns false if that failed. */
	public boolean flush() {
		if (!modified()) {
			return true;
		}
		try {
			Rom rom = model.rom();
			boolean wasExpanded = Expansion.isExpanded(rom);
			model.applyWrites(r -> {
				List<StageMaps.Write> writes = new ArrayList<>();
				if (!frames.sameAs(loaded)) {
					writes.addAll(EnemySprites.encode(r, set, frames));
				}
				writes.addAll(area.encode(r));
				StageMaps.Area.encodePalettes(r.data(), overlay.records, writes);
				return writes;
			});
			history.clear();
			int keepIndex = setBox.getSelectedIndex();
			sets = EnemySprites.sets(rom.data());
			fillSetBox(set.pointer, keepIndex);
			reloadKeepingView();
			status.accept("Sprite edits written to the ROM" + (!wasExpanded && Expansion.isExpanded(rom) ? " (ROM expanded to 2 MiB for room)" : ""));
			return true;
		} catch (RuntimeException e) {
			JOptionPane.showMessageDialog(this, "Could not write the sprite edits: " + e.getMessage());
			return false;
		}
	}

	// --- display ------------------------------------------------------------------------------------------------

	private void afterChange() {
		canvas.revalidateSize();
		canvas.repaint();
		frameList.repaint();
		colourGrid.repaint();
		fillPieces();
		updateColourControls();
		updateInfo();
	}

	private void fillPieces() {
		if (frames == null) {
			return;
		}
		filling = true;
		pieceModel.clear();
		int f = frame();
		for (int k = 0; k < frames.counts[f]; k++) {
			int p = frames.piece(f, k);
			pieceModel.addElement(String.format("%d: x %d, y %d, tile %d, palette %d%s%s%s", k, frames.x[p], frames.y[p],
					EnemySprites.drawnTile(frames, p, false), (frames.attr[p] >> 1) & 7, EnemySprites.large(frames, p) ? ", 16x16" : "",
					(frames.attr[p] & 0x40) != 0 ? ", H" : "", (frames.attr[p] & 0x80) != 0 ? ", V" : ""));
		}
		if (piece >= frames.counts[f]) {
			piece = -1;
		}
		pieceList.setSelectedIndex(piece);
		filling = false;
		updatePieceControls();
	}

	private void updatePieceControls() {
		boolean on = piece >= 0 && frames != null;
		for (JComponent c : new JComponent[]{xSpin, ySpin, tileSpin, palSpin, table2, large, hFlip, vFlip}) {
			c.setEnabled(on);
		}
		if (!on) {
			pieceLabel.setText("<html>Click a piece in the frame or the list.<br>The first piece is drawn on top.</html>");
			return;
		}
		int p = frames.piece(frame(), piece);
		filling = true;
		xSpin.setValue(frames.x[p]);
		ySpin.setValue(frames.y[p]);
		tileSpin.setValue(frames.tile[p]);
		palSpin.setValue((frames.attr[p] >> 1) & 7);
		table2.setSelected((frames.attr[p] & 1) != 0);
		large.setSelected(EnemySprites.large(frames, p));
		hFlip.setSelected((frames.attr[p] & 0x40) != 0);
		vFlip.setSelected((frames.attr[p] & 0x80) != 0);
		filling = false;
		int name = EnemySprites.drawnTile(frames, p, set.shifted);
		pieceLabel.setText("<html>Drawn with sprite tile " + name + (EnemySprites.large(frames, p) ? " (and the 3 next to and below it)" : "")
				+ ", palette " + EnemySprites.drawnPalette(frames, p, set.shifted)
				+ (set.shifted ? " (this set is loaded shifted: tiles below 96 move up 48, and palette bit 0 is set)" : "")
				+ ".<br>Tile " + name + ": " + area.spriteTileSource(model.rom().data(), name).replace("; ", ";<br>") + "</html>");
	}

	private void updateColourControls() {
		if (area == null) {
			return;
		}
		int c = bgr(selectedColour);
		filling = true;
		red.setValue(c & 31);
		green.setValue(c >> 5 & 31);
		blue.setValue(c >> 10 & 31);
		filling = false;
		boolean ed = colourEditable(selectedColour);
		red.setEnabled(ed);
		green.setEnabled(ed);
		blue.setEnabled(ed);
		String where;
		if (selectedColour % 16 == 0) {
			where = "transparent";
		} else if (overlay.sets(selectedColour)) {
			StageMaps.PalRecord r = overlay.recordOf(selectedColour);
			where = String.format("record $09:%04X (entry %s)%s", r.pointer, entryAddress(r.entry),
					overlay.inRun(selectedColour) ? ", stored as a run of zeros" : "");
		} else if (area.colourEditable(selectedColour)) {
			where = area.colourSource(selectedColour);
		} else {
			where = "not set by the palettes chosen below";
		}
		colourLabel.setText(String.format("<html>Sprite palette %d, colour %d: $%04X<br>%s</html>", (selectedColour - 128) / 16,
				selectedColour % 16, c, where));
	}

	private void updateInfo() {
		if (set == null || frames == null) {
			return;
		}
		int f = frame();
		info.setText(String.format("<html>Set $%06X: %d frames, %d pieces. Frame %d is built at $7E:%04X (objects point at it there). "
						+ "Loaded by stages/areas %s.<br>Pieces can be moved, retiled, recoloured and flipped, but not added or removed (the frames' "
						+ "WRAM addresses are fixed). %s</html>", set.pointer, frames.frames(), frames.x.length, f, EnemySprites.wramOf(set, frames, f),
				shortList(set.users, 8), modified() ? "<b>Edits not yet in the ROM: Apply to ROM (Save patch does it too).</b>" : "In the ROM."));
	}

	private int zoom() {
		return ZOOMS[Math.max(zoomBox.getSelectedIndex(), 0)];
	}

	/** Draws frame {@code f} at zoom {@code z}; marks piece {@code sel} if outlines are on. */
	private BufferedImage render(int f, int z, boolean marks, int sel) {
		BufferedImage img = new BufferedImage(VIEW_W * z, VIEW_H * z, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(new Color(0x30, 0x30, 0x40));
		g.fillRect(0, 0, img.getWidth(), img.getHeight());
		if (area == null) {
			g.dispose();
			return img;
		}
		int[] px = new int[64];
		// Palette entry drawn at each view pixel (-1: nothing), for the selected-colour outline.
		int[] entry = new int[VIEW_W * VIEW_H];
		java.util.Arrays.fill(entry, -1);
		for (int k = frames.counts[f] - 1; k >= 0; k--) {
			int p = frames.piece(f, k);
			int sz = EnemySprites.large(frames, p) ? 16 : 8, pal = EnemySprites.drawnPalette(frames, p, set.shifted);
			for (int ty = 0; ty < sz; ty += 8) {
				for (int tx = 0; tx < sz; tx += 8) {
					area.spriteTile(pixelOf(p, tx, ty)[0], px);
					for (int py = ty; py < ty + 8; py++) {
						for (int pxx = tx; pxx < tx + 8; pxx++) {
							int[] cell = pixelOf(p, pxx, py);
							int c = px[cell[2] * 8 + cell[1]];
							if (c != 0) {
								g.setColor(new Color(rgb(128 + pal * 16 + c)));
								int vx = ORIGIN_X + frames.x[p] + pxx, vy = ORIGIN_Y + frames.y[p] + py;
								g.fillRect(vx * z, vy * z, z, z);
								if (vx >= 0 && vy >= 0 && vx < VIEW_W && vy < VIEW_H) {
									entry[vy * VIEW_W + vx] = 128 + pal * 16 + c;
								}
							}
						}
					}
				}
			}
		}
		if (marks) {
			// The paint colour in the palette selected in the colour grid.
			int selEntry = selectedColour / 16 * 16 + colour;
			ColourOutline.draw(g, VIEW_W, VIEW_H, 0, 0, z, (x, y) -> entry[y * VIEW_W + x] == selEntry);
			g.setColor(new Color(255, 255, 255, 120));
			g.drawLine((ORIGIN_X - 4) * z, ORIGIN_Y * z, (ORIGIN_X + 4) * z, ORIGIN_Y * z);
			g.drawLine(ORIGIN_X * z, (ORIGIN_Y - 4) * z, ORIGIN_X * z, (ORIGIN_Y + 4) * z);
			for (int k = 0; k < frames.counts[f]; k++) {
				int p = frames.piece(f, k);
				int sz = EnemySprites.large(frames, p) ? 16 : 8;
				if (k == sel) {
					g.setColor(Color.YELLOW);
					g.setStroke(new BasicStroke(2));
				} else if (outlines.isSelected()) {
					g.setColor(new Color(0, 255, 255, 90));
					g.setStroke(new BasicStroke(1));
				} else {
					continue;
				}
				g.drawRect((ORIGIN_X + frames.x[p]) * z, (ORIGIN_Y + frames.y[p]) * z, sz * z - 1, sz * z - 1);
			}
		}
		g.dispose();
		return img;
	}

	private final class Canvas extends JComponent {
		private int lastX, lastY;

		Canvas() {
			setFocusable(true);
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					requestFocusInWindow();
					handle(e, true);
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					handle(e, false);
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
			addKeyListener(new KeyAdapter() {
				@Override
				public void keyPressed(KeyEvent e) {
					int dx = e.getKeyCode() == KeyEvent.VK_LEFT ? -1 : e.getKeyCode() == KeyEvent.VK_RIGHT ? 1 : 0;
					int dy = e.getKeyCode() == KeyEvent.VK_UP ? -1 : e.getKeyCode() == KeyEvent.VK_DOWN ? 1 : 0;
					if (dx != 0 || dy != 0) {
						movePiece(dx, dy, true);
						e.consume();
					}
				}
			});
		}

		void revalidateSize() {
			setPreferredSize(new Dimension(VIEW_W * zoom(), VIEW_H * zoom()));
			revalidate();
		}

		private void handle(MouseEvent e, boolean press) {
			if (area == null || frames == null) {
				return;
			}
			int z = zoom(), fx = e.getX() / z, fy = e.getY() / z;
			if (press) {
				strokeStart = true;
			}
			if (tool == Tool.PAINT) {
				paintAt(fx, fy, SwingUtilities.isRightMouseButton(e));
				return;
			}
			if (press) {
				piece = pieceAt(fx, fy);
				lastX = fx;
				lastY = fy;
				fillPieces();
				repaint();
				return;
			}
			if (piece >= 0 && (fx != lastX || fy != lastY)) {
				movePiece(fx - lastX, fy - lastY, strokeStart);
				lastX = fx;
				lastY = fy;
			}
		}

		@Override
		protected void paintComponent(Graphics g) {
			g.setColor(Color.DARK_GRAY);
			g.fillRect(0, 0, getWidth(), getHeight());
			if (frames != null) {
				g.drawImage(render(frame(), zoom(), true, piece), 0, 0, null);
			}
		}
	}

	/** The 8 sprite palettes: click a colour to select it (and paint with it). Crossed out: can't be changed here. */
	private final class ColourGrid extends JComponent {
		private static final int S = 18;

		ColourGrid() {
			setPreferredSize(new Dimension(16 * S, 8 * S));
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int c = e.getX() / S, r = e.getY() / S;
					if (area != null && c >= 0 && c < 16 && r >= 0 && r < 8) {
						selectedColour = 128 + r * 16 + c;
						colour = c;
						mergeColour = -1;
						updateColourControls();
						repaint();
						canvas.repaint();
						if (e.getClickCount() == 2) {
							chooseColour();
						}
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g) {
			if (area == null) {
				return;
			}
			for (int i = 0; i < 128; i++) {
				int x = i % 16 * S, y = i / 16 * S;
				g.setColor(new Color(rgb(128 + i)));
				g.fillRect(x, y, S, S);
				if (!colourEditable(128 + i) || i % 16 == 0) {
					g.setColor(Color.GRAY);
					g.drawLine(x, y + S - 1, x + S - 1, y);
				}
			}
			int s = selectedColour - 128;
			g.setColor(Color.WHITE);
			g.drawRect(s % 16 * S, s / 16 * S, S - 1, S - 1);
			g.setColor(Color.BLACK);
			g.drawRect(s % 16 * S + 1, s / 16 * S + 1, S - 3, S - 3);
		}
	}
}
