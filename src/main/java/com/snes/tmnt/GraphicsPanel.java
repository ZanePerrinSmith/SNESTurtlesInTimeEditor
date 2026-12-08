package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Every compressed graphics stream the game loads into VRAM ({@link GraphicsStreams}), shown as tiles and painted
 * pixel by pixel. Edits stay in the tab until Apply to ROM (or File &gt; Save), which recompresses each changed stream
 * and moves it to the expanded ROM if it no longer fits.
 */
public final class GraphicsPanel extends JPanel implements PendingEditor {

	private enum Tool {
		PENCIL("Pencil"), FILL("Fill tile area"), PICKER("Picker");

		final String label;

		Tool(String label) {
			this.label = label;
		}
	}

	private enum Filter {
		ALL("All graphics"), STAGES("Stages"), SCREENS("Title and select screens"), OTHER("Other screens");

		final String label;

		Filter(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	/** A choice of colours to show the tiles with. */
	private record Source(String label, Supplier<int[]> rgb, int first) {
		Source(String label, Supplier<int[]> rgb) {
			this(label, rgb, -1);
		}

		@Override
		public String toString() {
			return label;
		}
	}

	private record Edit(GraphicsStreams.Stream stream, byte[] before) {
	}

	private final EditorModel model;
	private Consumer<String> status = s -> {
	};
	private List<GraphicsStreams.Stream> streams = new ArrayList<>();
	private GraphicsStreams.Stream current;
	private final Map<Integer, Integer> bppChoice = new HashMap<>();
	private final History<Edit> history = new History<>();
	private byte[] strokeBefore;
	private Tool tool = Tool.PENCIL;
	private int colour = 1;
	private int[] rgb = new int[256];
	private final Map<String, int[]> colourCache = new HashMap<>();

	private final DefaultListModel<GraphicsStreams.Stream> listModel = new DefaultListModel<>();
	private final JList<GraphicsStreams.Stream> list = new JList<>(listModel);
	private final JComboBox<Filter> filter = new JComboBox<>(Filter.values());
	private final JComboBox<String> format = new JComboBox<>(new String[]{"2 bpp (4 colours)", "4 bpp (16 colours)", "8 bpp (256 colours)"});
	private final JComboBox<Integer> columns = new JComboBox<>(new Integer[]{8, 16, 32});
	private final JComboBox<Integer> zoom = new JComboBox<>(new Integer[]{1, 2, 3, 4, 6, 8});
	private final JComboBox<Source> sources = new JComboBox<>();
	private final JSpinner row = new JSpinner(new SpinnerNumberModel(0, 0, 63, 1));
	private final JCheckBox grid = new JCheckBox("Grid", true);
	private final JLabel info = new JLabel(" ");
	private final JLabel streamInfo = new JLabel(" ");
	private final Canvas canvas = new Canvas();
	private final Swatches swatches = new Swatches();
	private boolean filling;

	public GraphicsPanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		ButtonGroup g = new ButtonGroup();
		for (Tool t : Tool.values()) {
			JToggleButton b = new JToggleButton(t.label, t == tool);
			b.addActionListener(e -> tool = t);
			g.add(b);
			bar.add(b);
		}
		bar.add(new JLabel(" Format:"));
		bar.add(format);
		bar.add(new JLabel("Columns:"));
		columns.setSelectedItem(16);
		bar.add(columns);
		bar.add(new JLabel("Zoom:"));
		zoom.setSelectedItem(3);
		bar.add(zoom);
		bar.add(grid);
		bar.add(button("Export PNG...", e -> exportPng()));
		bar.add(button("Import PNG...", e -> importPng()));
		bar.add(button("Apply to ROM", e -> flush()));
		bar.add(button("Revert", e -> {
			history.clear();
			reload();
		}));

		JPanel colourBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		colourBar.add(new JLabel("Colours:"));
		sources.setMaximumRowCount(30);
		colourBar.add(sources);
		colourBar.add(new JLabel("Palette:"));
		colourBar.add(row);
		colourBar.add(swatches);

		JPanel north = new JPanel(new BorderLayout());
		north.add(bar, BorderLayout.NORTH);
		north.add(colourBar, BorderLayout.SOUTH);

		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !filling) {
				select(list.getSelectedValue());
			}
		});
		JPanel left = new JPanel(new BorderLayout());
		left.add(filter, BorderLayout.NORTH);
		left.add(new JScrollPane(list), BorderLayout.CENTER);
		streamInfo.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
		left.add(streamInfo, BorderLayout.SOUTH);
		left.setPreferredSize(new Dimension(430, 400));
		filter.addActionListener(e -> fillList());

		format.addActionListener(e -> {
			if (current != null && !filling) {
				bppChoice.put(current.fileOffset, bpp());
				row.setValue(Math.min((Integer) row.getValue(), maxRow()));
				refresh();
			}
		});
		columns.addActionListener(e -> refresh());
		zoom.addActionListener(e -> refresh());
		grid.addActionListener(e -> canvas.repaint());
		sources.addActionListener(e -> {
			if (!filling) {
				// a palette entry: show the palette it sets
				Source src = (Source) sources.getSelectedItem();
				if (src != null && src.first() >= 0) {
					row.setValue(Math.min(src.first() / (bpp() == 2 ? 4 : 16), maxRow()));
				}
				loadColours();
			}
		});
		row.addChangeListener(e -> {
			colour = Math.min(colour, colours() - 1);
			canvas.repaint();
			swatches.repaint();
		});

		JScrollPane scroll = new JScrollPane(canvas);
		scroll.getVerticalScrollBar().setUnitIncrement(24);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, scroll);
		split.setDividerLocation(440);
		info.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		add(north, BorderLayout.NORTH);
		add(split, BorderLayout.CENTER);
		add(info, BorderLayout.SOUTH);
	}

	private static JButton button(String text, java.awt.event.ActionListener l) {
		JButton b = new JButton(text);
		b.addActionListener(l);
		return b;
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	// --- loading ----------------------------------------------------------------------------------------------------

	public void romLoaded() {
		history.clear();
		bppChoice.clear();
		reload();
	}

	/** After an edit elsewhere: reload unless there are pending edits here. */
	public void romChanged() {
		if (!modified()) {
			reload();
		}
	}

	private void reload() {
		Rom rom = model.rom();
		int keep = current == null ? -1 : current.fileOffset;
		streams = new ArrayList<>();
		current = null;
		colourCache.clear();
		if (rom != null && TurtleSprites.supports(rom)) {
			try {
				streams = GraphicsStreams.load(rom.data());
			} catch (RuntimeException ex) {
				info.setText("Could not read the graphics lists: " + ex.getMessage());
			}
		} else {
			info.setText(rom == null ? " " : "This ROM doesn't match Turtles in Time (USA), so the graphics editor is off.");
		}
		fillSources();
		fillList();
		for (int i = 0; i < listModel.size(); i++) {
			if (listModel.get(i).fileOffset == keep) {
				list.setSelectedIndex(i);
				list.ensureIndexIsVisible(i);
			}
		}
		if (list.getSelectedIndex() < 0 && !listModel.isEmpty()) {
			list.setSelectedIndex(0);
		}
	}

	private void fillList() {
		GraphicsStreams.Stream keep = current;
		filling = true;
		listModel.clear();
		Filter f = (Filter) filter.getSelectedItem();
		for (GraphicsStreams.Stream s : streams) {
			GraphicsStreams.Context c = s.context();
			int kind = c == null ? 0 : c.kind();
			boolean show = switch (f) {
				case ALL -> true;
				case STAGES -> kind == 1;
				case SCREENS -> kind == 2 || kind == 3 || s.where().contains("Select screen") || s.where().contains("Title");
				case OTHER -> kind == 0;
			};
			if (show) {
				listModel.addElement(s);
			}
		}
		filling = false;
		int i = keep == null ? -1 : listModel.indexOf(keep);
		if (i >= 0) {
			list.setSelectedIndex(i);
		} else if (!listModel.isEmpty()) {
			list.setSelectedIndex(0);
		} else {
			select(null);
		}
	}

	private void fillSources() {
		filling = true;
		sources.removeAllItems();
		Rom rom = model.rom();
		if (rom != null && !streams.isEmpty()) {
			byte[] d = rom.data();
			sources.addItem(new Source("Where it's loaded", () -> autoColours(d)));
			sources.addItem(new Source("Greys", () -> toRgb(GraphicsStreams.greys().cg())));
			sources.addItem(new Source("Title screen", () -> cached("title", () -> titleColours(d))));
			sources.addItem(new Source("Select screen portraits", () -> cached("select", () -> selectColours(d))));
			for (int s = 0; s < StageMaps.graphicsStages(); s++) {
				for (int a = 0; a < StageMaps.areaCount(d, s); a++) {
					int stage = s, area = a;
					sources.addItem(new Source(StageMaps.NAMES[s].replaceFirst(":.*", "") + ", area " + (a + 1),
							() -> cached("stage" + stage + "/" + area, () -> stageColours(d, stage, area))));
				}
			}
			for (GraphicsStreams.Colours c : GraphicsStreams.paletteEntries(d)) {
				int[] v = toRgb(c.cg());
				sources.addItem(new Source(c.name(), () -> v, c.first()));
			}
		}
		filling = false;
	}

	private int[] cached(String key, Supplier<int[]> make) {
		return colourCache.computeIfAbsent(key, k -> make.get());
	}

	private static int[] toRgb(int[] cg) {
		int[] out = new int[256];
		for (int i = 0; i < 256; i++) {
			out[i] = Palette.bgrToRgb(cg[i]);
		}
		return out;
	}

	private int[] autoColours(byte[] d) {
		GraphicsStreams.Context c = current == null ? null : current.context();
		if (c == null) {
			return toRgb(GraphicsStreams.greys().cg());
		}
		return switch (c.kind()) {
			case 1 -> cached("stage" + c.stage() + "/" + c.area(), () -> stageColours(d, c.stage(), c.area()));
			case 2 -> cached("title", () -> titleColours(d));
			case 3 -> cached("select", () -> selectColours(d));
			default -> toRgb(GraphicsStreams.greys().cg());
		};
	}

	private static int[] stageColours(byte[] d, int stage, int area) {
		StageMaps.Area a = StageMaps.load(d, stage, area);
		int[] cg = new int[256];
		for (int i = 0; i < 256; i++) {
			cg[i] = a.colour(i);
		}
		return toRgb(cg);
	}

	private static int[] titleColours(byte[] d) {
		TitleScreen t = TitleScreen.load(d);
		int[] out = new int[256];
		for (int i = 0; i < 256; i++) {
			out[i] = t.rgb(i);
		}
		return out;
	}

	/** The select screen's portraits use BG palettes 2-5, one per turtle. */
	private static int[] selectColours(byte[] d) {
		int[] out = toRgb(GraphicsStreams.greys().cg());
		for (TurtleSprites.Turtle t : TurtleSprites.Turtle.values()) {
			Palette p = SelectScreen.colourPalette(d, t);
			for (int i = 0; i < 16; i++) {
				out[(2 + t.ordinal()) * 16 + i] = p.rgb(i);
			}
		}
		return out;
	}

	private void select(GraphicsStreams.Stream s) {
		current = s;
		filling = true;
		if (s != null) {
			int bpp = bppChoice.getOrDefault(s.fileOffset, s.defaultBpp());
			format.setSelectedIndex(bpp == 2 ? 0 : bpp == 4 ? 1 : 2);
			GraphicsStreams.Context c = s.context();
			// sprites use palettes 8-15; stage and select screen graphics start at palette 2 (0 and 1 are the status bar's)
			int r = s.spriteArea() ? 8 : 0;
			if (c != null && (c.kind() == 1 || c.kind() == 3) && !s.spriteArea() && bpp == 4) {
				r = 2;
			}
			row.setValue(Math.min(r, maxRow()));
		}
		filling = false;
		loadColours();
		updateStreamInfo();
	}

	private void loadColours() {
		Source src = (Source) sources.getSelectedItem();
		rgb = src == null ? toRgb(GraphicsStreams.greys().cg()) : src.rgb().get();
		refresh();
	}

	private void updateStreamInfo() {
		if (current == null) {
			streamInfo.setText(" ");
			return;
		}
		StringBuilder sb = new StringBuilder("<html><div style='width:360px'>");
		sb.append(String.format("<b>Stream %s</b>: %,d bytes (%,d compressed)", GraphicsStreams.address(current.fileOffset), current.length(),
				KonamiLz.compressedSize(model.rom().data(), current.fileOffset)));
		sb.append("<br>Loaded by ").append(current.entries.size()).append(current.entries.size() == 1 ? " list entry" : " list entries").append(":");
		int shown = 0;
		for (GraphicsStreams.Entry e : current.entries) {
			if (shown++ == 8) {
				sb.append(" …");
				break;
			}
			sb.append(String.format(" %s (VRAM $%04X)", GraphicsStreams.address(e.offset()), e.vramWord()));
		}
		sb.append("<br>Used by: ").append(current.where());
		if (current.entries.size() > 1 || current.where().contains(",")) {
			sb.append("<br>Every screen that loads it changes when you paint it.");
		}
		sb.append("</div></html>");
		streamInfo.setText(sb.toString());
	}

	// --- view -------------------------------------------------------------------------------------------------------

	private int bpp() {
		return switch (format.getSelectedIndex()) {
			case 0 -> 2;
			case 2 -> 8;
			default -> 4;
		};
	}

	private int colours() {
		return 1 << bpp();
	}

	private int maxRow() {
		return switch (bpp()) {
			case 2 -> 63;
			case 8 -> 0;
			default -> 15;
		};
	}

	/** CGRAM index of colour {@code v} in the selected palette. */
	private int cgIndex(int v) {
		int r = Math.min((Integer) row.getValue(), maxRow());
		return switch (bpp()) {
			case 2 -> (r * 4 + v) & 0xFF;
			case 8 -> v & 0xFF;
			default -> (r * 16 + v) & 0xFF;
		};
	}

	private int tileCount() {
		return current == null ? 0 : current.length() / TileCodec.bytesPerTile(bpp());
	}

	private int cols() {
		return (Integer) columns.getSelectedItem();
	}

	private int scale() {
		return (Integer) zoom.getSelectedItem();
	}

	private void refresh() {
		canvas.revalidateSize();
		canvas.repaint();
		swatches.repaint();
	}

	/** Colour index of pixel (x, y) of the sheet, or -1 outside the tiles. */
	private int pixel(int x, int y) {
		int t = (y / 8) * cols() + x / 8;
		if (x < 0 || y < 0 || x >= cols() * 8 || t >= tileCount()) {
			return -1;
		}
		int[] px = new int[64];
		TileCodec.decode(current.data(), t * TileCodec.bytesPerTile(bpp()), bpp(), px);
		return px[(y & 7) * 8 + (x & 7)];
	}

	private boolean setPixel(int x, int y, int v) {
		int t = (y / 8) * cols() + x / 8;
		if (x < 0 || y < 0 || x >= cols() * 8 || t >= tileCount()) {
			return false;
		}
		int bpt = TileCodec.bytesPerTile(bpp());
		int[] px = new int[64];
		TileCodec.decode(current.data(), t * bpt, bpp(), px);
		if (px[(y & 7) * 8 + (x & 7)] == v) {
			return false;
		}
		px[(y & 7) * 8 + (x & 7)] = v;
		TileCodec.encode(px, bpp(), current.data(), t * bpt);
		return true;
	}

	/** Fills the area of one colour around (x, y), within its tile. */
	private void fill(int x, int y, int v) {
		int old = pixel(x, y);
		if (old < 0 || old == v) {
			return;
		}
		int tx = x & ~7, ty = y & ~7;
		Deque<int[]> todo = new ArrayDeque<>();
		todo.push(new int[]{x, y});
		while (!todo.isEmpty()) {
			int[] p = todo.pop();
			if (p[0] < tx || p[0] >= tx + 8 || p[1] < ty || p[1] >= ty + 8 || pixel(p[0], p[1]) != old) {
				continue;
			}
			setPixel(p[0], p[1], v);
			todo.push(new int[]{p[0] + 1, p[1]});
			todo.push(new int[]{p[0] - 1, p[1]});
			todo.push(new int[]{p[0], p[1] + 1});
			todo.push(new int[]{p[0], p[1] - 1});
		}
	}

	/** Colour index of every pixel of {@link #image()}, for the selected-colour outline (-1 past the last tile). */
	private int[] indices(int width, int height) {
		int cols = cols(), tiles = tileCount(), bpt = TileCodec.bytesPerTile(bpp());
		int[] out = new int[width * height], px = new int[64];
		java.util.Arrays.fill(out, -1);
		for (int t = 0; t < tiles; t++) {
			TileCodec.decode(current.data(), t * bpt, bpp(), px);
			int x0 = (t % cols) * 8, y0 = (t / cols) * 8;
			for (int i = 0; i < 64; i++) {
				out[(y0 + (i >> 3)) * width + x0 + (i & 7)] = px[i];
			}
		}
		return out;
	}

	private BufferedImage image() {
		int cols = cols(), tiles = tileCount();
		int rows = Math.max(1, (tiles + cols - 1) / cols);
		BufferedImage img = new BufferedImage(cols * 8, rows * 8, BufferedImage.TYPE_INT_RGB);
		int bpt = TileCodec.bytesPerTile(bpp());
		int[] px = new int[64];
		for (int t = 0; t < tiles; t++) {
			TileCodec.decode(current.data(), t * bpt, bpp(), px);
			int x0 = (t % cols) * 8, y0 = (t / cols) * 8;
			for (int i = 0; i < 64; i++) {
				img.setRGB(x0 + (i & 7), y0 + (i >> 3), rgb[cgIndex(px[i])]);
			}
		}
		return img;
	}

	private final class Canvas extends JComponent {
		Canvas() {
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					if (current == null) {
						return;
					}
					int x = e.getX() / scale(), y = e.getY() / scale();
					if (e.getButton() == MouseEvent.BUTTON3 || tool == Tool.PICKER) {
						int v = pixel(x, y);
						if (v >= 0) {
							colour = v;
							swatches.repaint();
							repaint();
						}
						return;
					}
					strokeBefore = current.data().clone();
					paint(x, y);
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					if (current != null && strokeBefore != null && tool == Tool.PENCIL) {
						paint(e.getX() / scale(), e.getY() / scale());
					}
				}

				@Override
				public void mouseReleased(MouseEvent e) {
					if (current != null && strokeBefore != null) {
						if (!java.util.Arrays.equals(strokeBefore, current.data())) {
							history.record(new Edit(current, strokeBefore));
							list.repaint();
							model.fireChanged();
						}
						strokeBefore = null;
					}
				}

				@Override
				public void mouseMoved(MouseEvent e) {
					if (current == null) {
						return;
					}
					int x = e.getX() / scale(), y = e.getY() / scale();
					int t = (y / 8) * cols() + x / 8;
					if (pixel(x, y) >= 0) {
						int at = t * TileCodec.bytesPerTile(bpp());
						info.setText(String.format("Tile %d (byte $%04X of the stream; VRAM word $%04X where the first entry loads it), colour %d",
								t, at, current.vramWord() + at / 2, pixel(x, y)));
					} else {
						info.setText(" ");
					}
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
		}

		private void paint(int x, int y) {
			if (tool == Tool.FILL) {
				fill(x, y, colour);
			} else {
				setPixel(x, y, colour);
			}
			repaint();
		}

		void revalidateSize() {
			int cols = cols(), tiles = tileCount();
			int rows = Math.max(1, (tiles + cols - 1) / cols);
			setPreferredSize(new Dimension(cols * 8 * scale(), rows * 8 * scale()));
			revalidate();
		}

		@Override
		protected void paintComponent(Graphics g) {
			g.setColor(Color.DARK_GRAY);
			g.fillRect(0, 0, getWidth(), getHeight());
			if (current == null) {
				return;
			}
			BufferedImage img = image();
			int s = scale();
			g.drawImage(img, 0, 0, img.getWidth() * s, img.getHeight() * s, null);
			if (s >= 2) {
				int w = img.getWidth(), sel = colour;
				int[] idx = indices(w, img.getHeight());
				ColourOutline.draw((java.awt.Graphics2D) g, w, img.getHeight(), 0, 0, s, (x, y) -> idx[y * w + x] == sel);
			}
			if (grid.isSelected() && s >= 2) {
				g.setColor(new Color(255, 255, 255, 50));
				for (int x = 0; x <= img.getWidth(); x += 8) {
					g.drawLine(x * s, 0, x * s, img.getHeight() * s);
				}
				for (int y = 0; y <= img.getHeight(); y += 8) {
					g.drawLine(0, y * s, img.getWidth() * s, y * s);
				}
			}
		}
	}

	/** The selected palette's colours; click one to paint with it (colour 0 is transparent in the game). */
	private final class Swatches extends JComponent {
		private static final int SIZE = 18;

		Swatches() {
			setPreferredSize(new Dimension(16 * SIZE + 2, SIZE + 2));
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int n = Math.min(colours(), 16);
					int per = colours() > 16 ? 16 : 1;
					int i = e.getX() / SIZE;
					if (i < n) {
						if (per == 16) {
							// 8 bpp: the strip shows the selected colour's row of 16
							colour = (colour & 0xF0) | i;
						} else {
							colour = i;
						}
						repaint();
						canvas.repaint();
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g) {
			int n = Math.min(colours(), 16);
			int base = colours() > 16 ? colour & 0xF0 : 0;
			for (int i = 0; i < n; i++) {
				g.setColor(new Color(rgb[cgIndex(base + i)]));
				g.fillRect(1 + i * SIZE, 1, SIZE - 2, SIZE - 2);
				if (base + i == colour) {
					g.setColor(Color.YELLOW);
					g.drawRect(i * SIZE, 0, SIZE - 1, SIZE - 1);
				}
			}
		}
	}

	// --- PNG --------------------------------------------------------------------------------------------------------

	/** The sheet as an indexed image in the selected palette's colours. */
	BufferedImage exportImage() {
		int cols = cols(), rows = Math.max(1, (tileCount() + cols - 1) / cols);
		return PngIO.image(cols * 8, rows * 8, colours(), c -> rgb[cgIndex(c)], this::pixel);
	}

	private void exportPng() {
		if (current == null) {
			return;
		}
		File f = PngIO.saveDialog(this, PngIO.folder(model.rom()), String.format("gfx_%06X.png", current.fileOffset));
		if (f == null) {
			return;
		}
		try {
			PngIO.write(exportImage(), f);
			status.accept("Exported " + f);
		} catch (IOException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	private void importPng() {
		if (current == null) {
			return;
		}
		File f = PngIO.openDialog(this, PngIO.folder(model.rom()));
		if (f == null) {
			return;
		}
		try {
			BufferedImage img = PngIO.read(f);
			String error = importImage(img);
			if (error != null) {
				JOptionPane.showMessageDialog(this, error);
				return;
			}
			status.accept("Imported " + f.getName() + " into " + GraphicsStreams.address(current.fileOffset)
					+ (PngIO.indexed(img) ? " (colour numbers kept)" : " (matched to the nearest colours of the selected palette)"));
		} catch (IOException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	/**
	 * Paints the sheet from an image of its size: an indexed image's colour numbers are kept, other images are matched
	 * to the nearest colour of the selected palette (transparent pixels become colour 0). Returns an error, or null.
	 */
	String importImage(BufferedImage img) {
		int cols = cols(), tiles = tileCount();
		int rows = Math.max(1, (tiles + cols - 1) / cols);
		if (img.getWidth() != cols * 8 || img.getHeight() != rows * 8) {
			return String.format("The image must be %dx%d, the sheet's size with %d columns (use Export PNG for a template).", cols * 8, rows * 8, cols);
		}
		byte[] before = current.data().clone();
		var colour = PngIO.colours(img, colours(), 1, colours() - 1, c -> rgb[cgIndex(c)]);
		for (int y = 0; y < img.getHeight(); y++) {
			for (int x = 0; x < img.getWidth(); x++) {
				setPixel(x, y, colour.applyAsInt(x, y));
			}
		}
		if (!java.util.Arrays.equals(before, current.data())) {
			history.record(new Edit(current, before));
		}
		list.repaint();
		canvas.repaint();
		model.fireChanged();
		return null;
	}

	// --- edits ------------------------------------------------------------------------------------------------------

	public boolean modified() {
		for (GraphicsStreams.Stream s : streams) {
			if (s.modified()) {
				return true;
			}
		}
		return false;
	}

	public boolean hasPendingEdits() {
		return history.canUndo() || modified();
	}

	@Override
	public boolean canRedo() {
		return history.canRedo();
	}

	@Override
	public void step(boolean undo) {
		Edit[] done = new Edit[1];
		if (!history.step(undo, e -> {
			done[0] = e;
			Edit now = new Edit(e.stream(), e.stream().data().clone());
			e.stream().setData(e.before());
			return now;
		})) {
			return;
		}
		if (done[0].stream() != current) {
			int i = listModel.indexOf(done[0].stream());
			if (i >= 0) {
				list.setSelectedIndex(i);
			}
		}
		list.repaint();
		canvas.repaint();
		model.fireChanged();
	}

	/** Writes pending edits into the ROM. Returns false if that failed. */
	public boolean flush() {
		if (!modified()) {
			return true;
		}
		try {
			Rom rom = model.rom();
			boolean wasExpanded = Expansion.isExpanded(rom);
			int changed = (int) streams.stream().filter(GraphicsStreams.Stream::modified).count();
			model.applyWrites(r -> GraphicsStreams.encode(r, streams));
			history.clear();
			reload();
			status.accept(changed + " graphics stream" + (changed == 1 ? "" : "s") + " written to the ROM"
					+ (!wasExpanded && Expansion.isExpanded(rom) ? " (ROM expanded to 2 MiB for room)" : ""));
			return true;
		} catch (RuntimeException e) {
			JOptionPane.showMessageDialog(this, "Could not write the graphics: " + e.getMessage());
			return false;
		}
	}
}
