package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Stage map editor: which screen each map position shows, which 32x32 block each screen cell holds, and which tiles
 * (with palette and flips) make up each block. Edits are kept here until Apply to ROM (or Save).
 */
public final class MapPanel extends JPanel implements PendingEditor {

	private final EditorModel model;
	private final JComboBox<String> stageBox = new JComboBox<>(StageMaps.NAMES);
	private final JComboBox<String> areaBox = new JComboBox<>();
	private final JComboBox<StageMaps.Layer> layerBox = new JComboBox<>(StageMaps.Layer.values());
	private final JComboBox<String> zoomBox = new JComboBox<>(new String[]{"1x", "2x", "3x", "4x", "6x"});
	private final JComboBox<String> toolBox = new JComboBox<>(new String[]{"Paint blocks", "Paint pixels"});
	private final TilePixels tilePixels = new TilePixels();
	private final Swatches swatches = new Swatches();
	private final JLabel tileLabel = new JLabel(" ");
	private final PaletteGrid paletteGrid = new PaletteGrid();
	private final JSpinner redSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JSpinner greenSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JSpinner blueSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JLabel colourLabel = new JLabel(" ");
	private final JComboBox<String> p1Turtle = new JComboBox<>(StageMaps.STATUS_TURTLES);
	private final JComboBox<String> p2Turtle = new JComboBox<>(StageMaps.STATUS_TURTLES);
	private final javax.swing.JTabbedPane rightTabs = new javax.swing.JTabbedPane();
	private final JComboBox<ColourCycles.Effect> effectBox = new JComboBox<>();
	private final JSpinner speedSpinner = new JSpinner(new SpinnerNumberModel(1, 1, 256, 1));
	private final JSpinner stepsSpinner = new JSpinner(new SpinnerNumberModel(2, 2, ColourCycles.RED_ENTRIES, 1));
	private final JSpinner firstSpinner = new JSpinner(new SpinnerNumberModel(0, 0, ColourCycles.RED_ENTRIES - 1, 1));
	private final JSpinner levelSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 31, 1));
	private final JCheckBox preview = new JCheckBox("Preview");
	private final RedStrip redStrip = new RedStrip();
	private final JLabel animLabel = new JLabel(" ");
	private final JPanel flickerRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
	private final JPanel redRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
	private final javax.swing.Timer animTimer = new javax.swing.Timer(1000 / 60, e -> animationTick());
	private int animFrames;
	private int animShown;
	/** Red level table entry selected in the strip. */
	private int selectedEntry;
	private boolean syncingAnim;
	private StageMaps.Area animArea;
	/** BG colour being edited in the Colours panel (palette*16 + colour). */
	private int editColour = 33;
	/** Colour whose spinner changes are merged into the last undo step, or -1. */
	private int mergeColour = -1;
	private boolean syncingColour;
	private final JCheckBox grid = new JCheckBox("Grid", true);
	private final JCheckBox behind = new JCheckBox("Back layer behind", true);
	private final MapCanvas canvas = new MapCanvas();
	private final DefaultBlockList blocks = new DefaultBlockList();
	private final BlockEditor blockEditor = new BlockEditor();
	private final TilePicker tilePicker = new TilePicker();
	private final JLabel info = new JLabel(" ");
	private final JLabel positionLabel = new JLabel();
	private final JSpinner screenSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 255, 1));
	private final JSpinner tileSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 1023, 1));
	private final JSpinner palSpinner = new JSpinner(new SpinnerNumberModel(0, 0, 7, 1));
	private final JCheckBox hFlip = new JCheckBox("Flip H");
	private final JCheckBox vFlip = new JCheckBox("Flip V");
	private final JCheckBox prio = new JCheckBox("In front of sprites");
	private final History<Object> history = new History<>();
	private final Map<Integer, BufferedImage> blockCache = new HashMap<>();
	private final Map<Integer, BufferedImage> backCache = new HashMap<>();
	private Consumer<String> status = s -> {
	};
	private StageMaps.Area area;
	private boolean enabled;
	private boolean filling;
	private int position = 0;
	private int selectedBlock = 0;
	private int selectedCell = 0;
	private int colour = 1;
	/** Palette used for the swatches and the tile pixel view. */
	private int pixelPalette = 0;

	public MapPanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;

		JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
		top.add(new JLabel("Stage"));
		top.add(stageBox);
		top.add(new JLabel("Area"));
		areaBox.setPrototypeDisplayValue("Area 10  ");
		top.add(areaBox);
		top.add(new JLabel("Layer"));
		top.add(layerBox);
		toolBox.setToolTipText("Paint blocks: click the map to place the selected block. Paint pixels: click or drag to paint the "
				+ "selected colour into the tiles under the cursor (right-click picks a colour). Zoom in for pixel work.");
		toolBox.addActionListener(e -> {
			if (toolBox.getSelectedIndex() == 1 && zoomBox.getSelectedIndex() < 2) {
				zoomBox.setSelectedIndex(3);
			}
		});
		top.add(toolBox);
		top.add(zoomBox);
		top.add(grid);
		top.add(behind);
		JButton apply = new JButton("Apply to ROM");
		apply.addActionListener(e -> flush());
		top.add(apply);
		JButton revert = new JButton("Revert");
		revert.addActionListener(e -> {
			if (area != null && area.modified() && JOptionPane.showConfirmDialog(this, "Discard the map edits not yet in the ROM?",
					"Revert", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
				loadArea();
			}
		});
		top.add(revert);
		add(top, BorderLayout.NORTH);

		stageBox.addActionListener(e -> {
			if (filling) {
				return;
			}
			if (confirmLeave()) {
				fillAreas();
				loadArea();
			} else {
				showLoadedArea();
			}
		});
		areaBox.addActionListener(e -> {
			if (filling) {
				return;
			}
			if (confirmLeave()) {
				loadArea();
			} else {
				showLoadedArea();
			}
		});
		layerBox.addActionListener(e -> {
			if (!filling) {
				layerChanged();
			}
		});
		zoomBox.setSelectedIndex(1);
		zoomBox.addActionListener(e -> canvas.revalidateSize());
		grid.addActionListener(e -> canvas.repaint());
		behind.addActionListener(e -> canvas.repaint());

		JScrollPane mapScroll = new JScrollPane(canvas);
		mapScroll.getHorizontalScrollBar().setUnitIncrement(32);
		JPanel centre = new JPanel(new BorderLayout());
		centre.add(mapScroll, BorderLayout.CENTER);
		info.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
		centre.add(info, BorderLayout.SOUTH);

		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, centre, buildTools());
		split.setResizeWeight(0.55);
		split.setDividerLocation(420);
		add(split, BorderLayout.CENTER);
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	private JComponent buildTools() {
		JPanel tools = new JPanel(new BorderLayout());

		// Map position + blocks list (left)
		JPanel left = new JPanel(new BorderLayout());
		JPanel pos = new JPanel();
		pos.setLayout(new BoxLayout(pos, BoxLayout.Y_AXIS));
		pos.setBorder(BorderFactory.createTitledBorder("Map position"));
		JPanel r1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		r1.add(positionLabel);
		r1.add(new JLabel("screen"));
		r1.add(screenSpinner);
		JButton setScreen = new JButton("Set");
		setScreen.setToolTipText("Show this screen at the selected map position (click a position in the map).");
		setScreen.addActionListener(e -> edit(() -> area.setMapScreen(layer(), position, (Integer) screenSpinner.getValue()),
				"Map position " + (position + 1) + " now shows screen " + screenSpinner.getValue()));
		r1.add(setScreen);
		pos.add(r1);
		JPanel r2 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton addScreen = new JButton("New screen from this one");
		addScreen.setToolTipText("Copies the screen at this position into a new screen and shows the copy here, "
				+ "so painting it doesn't change other positions that use the same screen.");
		addScreen.addActionListener(e -> edit(() -> {
			int s = area.addScreen(layer(), area.map(layer())[position]);
			area.setMapScreen(layer(), position, s);
		}, "Added a screen at map position " + (position + 1)));
		r2.add(addScreen);
		pos.add(r2);
		left.add(pos, BorderLayout.NORTH);

		JPanel blockBox = new JPanel(new BorderLayout());
		blockBox.setBorder(BorderFactory.createTitledBorder("Blocks (click one, then click the map to paint it; right-click the map to pick)"));
		blocks.list.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && blocks.list.getSelectedValue() != null) {
				selectedBlock = blocks.list.getSelectedValue();
				selectedCell = Math.min(selectedCell, 15);
				blockEditor.repaint();
				updateCellControls();
				updateInfo();
			}
		});
		blockBox.add(new JScrollPane(blocks.list), BorderLayout.CENTER);
		JButton addBlock = new JButton("New block from selected");
		addBlock.setToolTipText("Copies the selected block into a new block, so editing it doesn't change the original.");
		addBlock.addActionListener(e -> {
			int[] n = {0};
			edit(() -> n[0] = area.addBlock(layer(), selectedBlock), null);
			if (n[0] > 0) {
				selectedBlock = n[0];
				blocks.fill();
				status.accept("Added block " + n[0]);
			}
		});
		JPanel bb = new JPanel(new FlowLayout(FlowLayout.LEFT));
		bb.add(addBlock);
		blockBox.add(bb, BorderLayout.SOUTH);
		left.add(blockBox, BorderLayout.CENTER);

		// Block editor (middle)
		JPanel mid = new JPanel(new BorderLayout());
		mid.setBorder(BorderFactory.createTitledBorder("Selected block (click a tile) and that tile's pixels (left-click paints, right-click picks a colour)"));
		JPanel be = new JPanel(new FlowLayout(FlowLayout.LEFT));
		be.add(blockEditor);
		be.add(tilePixels);
		mid.add(be, BorderLayout.NORTH);
		JPanel cell = new JPanel();
		cell.setLayout(new BoxLayout(cell, BoxLayout.Y_AXIS));
		JPanel sw = new JPanel(new FlowLayout(FlowLayout.LEFT));
		sw.add(swatches);
		sw.add(tileLabel);
		cell.add(sw);
		JPanel c1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		c1.add(new JLabel("Tile"));
		c1.add(tileSpinner);
		c1.add(new JLabel("Palette"));
		c1.add(palSpinner);
		cell.add(c1);
		JPanel c2 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		c2.add(hFlip);
		c2.add(vFlip);
		c2.add(prio);
		cell.add(c2);
		JPanel c3 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton setCell = new JButton("Apply to tile");
		setCell.addActionListener(e -> applyCell());
		c3.add(setCell);
		cell.add(c3);
		mid.add(cell, BorderLayout.CENTER);
		palSpinner.addChangeListener(e -> tilePicker.repaint());

		// Tile picker (right)
		JPanel right = new JPanel(new BorderLayout());
		JScrollPane tp = new JScrollPane(tilePicker);
		tp.getVerticalScrollBar().setUnitIncrement(16);
		JPanel tiles = new JPanel(new BorderLayout());
		tiles.setBorder(BorderFactory.createTitledBorder("Stage tiles (click to use in the selected tile; shown in the chosen palette)"));
		tiles.add(tp, BorderLayout.CENTER);
		JPanel colours = new JPanel();
		colours.setLayout(new BoxLayout(colours, BoxLayout.Y_AXIS));
		colours.add(left(buildColours()));
		colours.add(left(buildAnimation()));
		JPanel coloursTop = new JPanel(new BorderLayout());
		coloursTop.add(colours, BorderLayout.NORTH);
		JScrollPane cs = new JScrollPane(coloursTop);
		cs.setBorder(BorderFactory.createEmptyBorder());
		cs.getVerticalScrollBar().setUnitIncrement(16);
		rightTabs.addTab("Stage tiles", tiles);
		rightTabs.addTab("Colours and animation", cs);
		right.add(rightTabs, BorderLayout.CENTER);

		JSplitPane a = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, mid);
		a.setDividerLocation(380);
		JSplitPane b = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, a, right);
		b.setDividerLocation(720);
		tools.add(b, BorderLayout.CENTER);
		return tools;
	}

	private JComponent buildColours() {
		JPanel p = new JPanel(new BorderLayout(6, 0));
		p.setBorder(BorderFactory.createTitledBorder("Colours (the stage's 8 BG palettes; click one to edit it)"));
		p.add(paletteGrid, BorderLayout.WEST);
		JPanel c = new JPanel();
		c.setLayout(new BoxLayout(c, BoxLayout.Y_AXIS));
		JPanel rgb = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		rgb.add(new JLabel("Red"));
		rgb.add(redSpinner);
		rgb.add(new JLabel("Green"));
		rgb.add(greenSpinner);
		rgb.add(new JLabel("Blue"));
		rgb.add(blueSpinner);
		JButton choose = new JButton("Choose...");
		choose.setToolTipText("Pick the colour from a colour chooser (rounded to the SNES's 32 levels per channel).");
		choose.addActionListener(e -> {
			if (!usable()) {
				return;
			}
			Color picked = JColorChooser.showDialog(this, "Palette " + editColour / 16 + ", colour " + editColour % 16,
					new Color(area.rgb(editColour)));
			if (picked != null) {
				mergeColour = -1;
				setColour(picked.getRed() * 31 / 255 | (picked.getGreen() * 31 / 255) << 5 | (picked.getBlue() * 31 / 255) << 10);
			}
		});
		rgb.add(choose);
		rgb.setAlignmentX(LEFT_ALIGNMENT);
		c.add(rgb);
		JPanel st = new JPanel();
		st.setLayout(new BoxLayout(st, BoxLayout.Y_AXIS));
		JLabel sl = new JLabel("Status bar (palettes 0, 1):");
		sl.setBorder(BorderFactory.createEmptyBorder(4, 4, 0, 0));
		st.add(left(sl));
		for (int i = 0; i < 2; i++) {
			JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
			row.add(new JLabel("player " + (i + 1)));
			row.add(i == 0 ? p1Turtle : p2Turtle);
			st.add(left(row));
		}
		st.setAlignmentX(LEFT_ALIGNMENT);
		st.setToolTipText("Palettes 0 and 1 are the players' status bars; each turtle has its own version. "
				+ "Choose which turtles' versions to show and edit.");
		p2Turtle.setSelectedIndex(1);
		java.awt.event.ActionListener turtles = e -> {
			if (area != null) {
				area.setStatusTurtles(p1Turtle.getSelectedIndex(), p2Turtle.getSelectedIndex());
				blockCache.clear();
				backCache.clear();
				blocks.refresh();
				canvas.repaint();
				blockEditor.repaint();
				tilePicker.repaint();
				tilePixels.repaint();
				repaintColours();
				mergeColour = -1;
				updateColourControls();
			}
		};
		p1Turtle.addActionListener(turtles);
		p2Turtle.addActionListener(turtles);
		c.add(st);
		colourLabel.setBorder(BorderFactory.createEmptyBorder(2, 2, 0, 0));
		p.add(colourLabel, BorderLayout.SOUTH);
		p.add(c, BorderLayout.CENTER);
		for (JSpinner sp : new JSpinner[]{redSpinner, greenSpinner, blueSpinner}) {
			sp.setToolTipText("0-31: the SNES has 32 levels per channel");
			sp.addChangeListener(e -> {
				if (!syncingColour) {
					setColour((Integer) redSpinner.getValue() | (Integer) greenSpinner.getValue() << 5
							| (Integer) blueSpinner.getValue() << 10);
				}
			});
		}
		return p;
	}

	private JComponent buildAnimation() {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setBorder(BorderFactory.createTitledBorder("Colour animation (colours with a dot in the grid are animated)"));
		JPanel r1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		r1.add(effectBox);
		r1.add(new JLabel("a step every"));
		r1.add(speedSpinner);
		r1.add(new JLabel("frames"));
		preview.setToolTipText("Play the animation on the map and in the colour grid (60 frames a second, as in the game).");
		r1.add(preview);
		p.add(left(r1));
		flickerRow.add(new JLabel("Steps"));
		flickerRow.add(stepsSpinner);
		flickerRow.add(new JLabel("Selected colour's first red entry"));
		flickerRow.add(firstSpinner);
		p.add(left(flickerRow));
		redRow.add(redStrip);
		redRow.add(new JLabel("Red level"));
		redRow.add(levelSpinner);
		p.add(left(redRow));
		animLabel.setBorder(BorderFactory.createEmptyBorder(0, 4, 2, 0));
		p.add(left(animLabel));
		effectBox.addActionListener(e -> {
			if (!syncingAnim) {
				updateAnimationControls();
			}
		});
		speedSpinner.setToolTipText("Frames between steps. A rotation runs every 1, 2, 4 ... 128 frames.");
		speedSpinner.addChangeListener(e -> {
			ColourCycles.Effect ef = effect();
			if (!syncingAnim && ef != null) {
				int v = (Integer) speedSpinner.getValue();
				if (ef.kind == ColourCycles.Kind.ROTATE) {
					// round to a power of two in the direction of the change
					int old = area.cycles().period(ef);
					v = v > old ? Math.min(128, Integer.highestOneBit(v - 1) << 1) : Integer.highestOneBit(v);
				}
				int frames = v;
				editAnimation(() -> area.cycles().setPeriod(ef, frames), ef.name + " speed: a step every " + frames + " frames");
			}
		});
		stepsSpinner.setToolTipText("How many red levels the flicker goes through (it goes back and forth).");
		stepsSpinner.addChangeListener(e -> {
			ColourCycles.Effect ef = effect();
			if (!syncingAnim && ef != null) {
				int v = (Integer) stepsSpinner.getValue();
				editAnimation(() -> area.cycles().setSteps(ef, v), "Flicker steps: " + v);
			}
		});
		firstSpinner.setToolTipText("The red level table entry the selected colour starts at; it uses this entry and the next ones.");
		firstSpinner.addChangeListener(e -> {
			ColourCycles.Effect ef = effect();
			int i = flickerIndex(ef);
			if (!syncingAnim && i >= 0) {
				int v = (Integer) firstSpinner.getValue();
				editAnimation(() -> area.cycles().setFirstEntry(ef, i, v), "Colour's first red entry: " + v);
			}
		});
		levelSpinner.setToolTipText("Red level (0-31) of the entry selected in the strip.");
		levelSpinner.addChangeListener(e -> {
			if (!syncingAnim && effect() != null && effect().kind == ColourCycles.Kind.FLICKER) {
				int v = (Integer) levelSpinner.getValue(), entry = selectedEntry;
				editAnimation(() -> area.cycles().setRedLevel(entry, v), "Red level entry " + entry + ": " + v);
			}
		});
		preview.addActionListener(e -> {
			if (preview.isSelected()) {
				animFrames = 0;
				animTimer.start();
			} else {
				animTimer.stop();
				if (area != null) {
					area.setAnimationTime(-1);
					coloursShownChanged();
				}
			}
		});
		return p;
	}

	private static JComponent left(JComponent c) {
		c.setAlignmentX(LEFT_ALIGNMENT);
		return c;
	}

	private ColourCycles.Effect effect() {
		return (ColourCycles.Effect) effectBox.getSelectedItem();
	}

	/** The selected colour's place in a flicker, or -1. */
	private int flickerIndex(ColourCycles.Effect ef) {
		if (ef == null || ef.kind != ColourCycles.Kind.FLICKER || area == null) {
			return -1;
		}
		int[] c = area.cycles().colours(ef);
		for (int i = 0; i < c.length; i++) {
			if (c[i] == editColour) {
				return i;
			}
		}
		return -1;
	}

	private void editAnimation(Runnable change, String message) {
		edit(() -> {
			change.run();
			area.animationChanged();
		}, message);
		updateAnimationControls();
	}

	private void animationTick() {
		if (area == null) {
			return;
		}
		animFrames++;
		area.setAnimationTime(animFrames);
		int sig = 0;
		for (int i = 0; i < 128; i++) {
			sig = sig * 31 + area.rgb(i);
		}
		if (sig != animShown) {
			animShown = sig;
			coloursShownChanged();
		}
	}

	/** Redraws everything drawn in the stage's colours. */
	private void coloursShownChanged() {
		blockCache.clear();
		backCache.clear();
		blocks.refresh();
		canvas.repaint();
		blockEditor.repaint();
		tilePicker.repaint();
		tilePixels.repaint();
		repaintColours();
		paletteGrid.repaint();
	}

	private void updateAnimationControls() {
		syncingAnim = true;
		try {
			if (area != animArea) {
				animArea = area;
				effectBox.removeAllItems();
				if (area != null) {
					for (ColourCycles.Effect ef : area.colourEffects()) {
						effectBox.addItem(ef);
					}
				}
				if (area != null && preview.isSelected()) {
					area.setAnimationTime(animFrames);
				}
			}
			if (area != null) {
				ColourCycles.Effect of = area.effectOf(editColour);
				if (of != null && of != effect()) {
					effectBox.setSelectedItem(of);
				}
			}
			ColourCycles.Effect ef = effect();
			boolean any = ef != null && area != null;
			boolean flicker = any && ef.kind == ColourCycles.Kind.FLICKER;
			effectBox.setEnabled(any);
			speedSpinner.setEnabled(any);
			flickerRow.setVisible(flicker);
			redRow.setVisible(flicker);
			if (!any) {
				animLabel.setText(area == null ? " " : "This area has no colour animation.");
				return;
			}
			ColourCycles.State c = area.cycles();
			speedSpinner.setValue(c.period(ef));
			StringBuilder cols = new StringBuilder();
			for (int i : c.colours(ef)) {
				cols.append(cols.length() == 0 ? "" : ", ").append(i / 16).append('/').append(i % 16);
			}
			List<String> used = area.effectUsedBy(model.rom().data(), ef);
			String text = (ef.kind == ColourCycles.Kind.ROTATE
					? "Moves colours " + cols + " (palette/colour) along by one<br>each step; edit their colours above."
					: "Sets the red level of colours " + cols + "<br>from the red level table; green and blue come from the palette.")
					+ "<br>Runs " + ef.when + ".<br>Used in " + (used.size() > 8 ? used.size() + " areas" : String.join(", ", used)) + ".";
			if (flicker) {
				stepsSpinner.setValue(c.steps(ef));
				int i = flickerIndex(ef);
				firstSpinner.setEnabled(i >= 0);
				firstSpinner.setValue(c.firstEntry(ef, Math.max(i, 0)));
				levelSpinner.setValue(c.redLevel(selectedEntry));
				text += "<br>The red level table ($01:A4DF) is shared by every stage's flicker."
						+ (i < 0 ? "<br>Click one of its colours in the grid to see which entries it uses." : "");
			}
			animLabel.setText("<html>" + text + "</html>");
			redStrip.repaint();
		} finally {
			syncingAnim = false;
		}
	}

	/** The 20 red levels of the shared table; the selected colour's entries are outlined. Click one to edit it. */
	private final class RedStrip extends JComponent {
		private static final int S = 15;

		RedStrip() {
			setPreferredSize(new Dimension(ColourCycles.RED_ENTRIES * S + 1, S + 12));
			setToolTipText("Red level table entries 0-19. Click one to edit its level.");
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int i = e.getX() / S;
					if (i >= 0 && i < ColourCycles.RED_ENTRIES && area != null) {
						selectedEntry = i;
						updateAnimationControls();
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			ColourCycles.Effect ef = effect();
			if (area == null || ef == null || ef.kind != ColourCycles.Kind.FLICKER) {
				return;
			}
			ColourCycles.State c = area.cycles();
			int idx = flickerIndex(ef);
			int base = area.colour(idx >= 0 ? editColour : c.colours(ef)[0]);
			int first = idx >= 0 ? c.firstEntry(ef, idx) : -1, steps = c.steps(ef);
			g.setFont(g.getFont().deriveFont(9f));
			for (int i = 0; i < ColourCycles.RED_ENTRIES; i++) {
				int col = (base & 0x7FE0) | (c.redLevel(i) & 31);
				g.setColor(new Color((col & 31) * 255 / 31, (col >> 5 & 31) * 255 / 31, (col >> 10 & 31) * 255 / 31));
				g.fillRect(i * S, 0, S, S);
				if (i >= first && i < first + steps) {
					g.setColor(Color.YELLOW);
					g.drawRect(i * S, 0, S - 1, S - 1);
				}
				if (i == selectedEntry) {
					g.setColor(Color.CYAN);
					g.setStroke(new BasicStroke(2));
					g.drawRect(i * S + 1, 1, S - 3, S - 3);
					g.setStroke(new BasicStroke(1));
				}
				g.setColor(getForeground());
				g.drawString(String.valueOf(c.redLevel(i) & 31), i * S + 1, S + 10);
			}
		}
	}

	/** Sets the colour being edited; repeated changes to the same colour (spinner clicks) are one undo step. */
	private void setColour(int bgr) {
		if (!usable() || area.colour(editColour) == bgr) {
			return;
		}
		if (!area.colourEditable(editColour)) {
			JOptionPane.showMessageDialog(this, "Palette " + editColour / 16 + ", colour " + editColour % 16
					+ " isn't set by this area's palettes (it's loaded some other way), so it can't be changed here.");
			updateColourControls();
			return;
		}
		Object before = area.snapshot();
		try {
			area.setColour(editColour, bgr);
		} catch (RuntimeException ex) {
			JOptionPane.showMessageDialog(this, ex.getMessage());
			updateColourControls();
			return;
		}
		if (mergeColour != editColour || !history.canUndo()) {
			history.record(before);
		}
		mergeColour = editColour;
		afterEdit();
		mergeColour = editColour;
	}

	private void selectColour(int index) {
		editColour = index & 0x7F;
		mergeColour = -1;
		updateColourControls();
		updateAnimationControls();
	}

	private void updateColourControls() {
		paletteGrid.repaint();
		if (!usable()) {
			colourLabel.setText(" ");
			return;
		}
		int c = area.colour(editColour);
		syncingColour = true;
		redSpinner.setValue(c & 31);
		greenSpinner.setValue(c >> 5 & 31);
		blueSpinner.setValue(c >> 10 & 31);
		syncingColour = false;
		boolean ok = area.colourEditable(editColour);
		for (JSpinner sp : new JSpinner[]{redSpinner, greenSpinner, blueSpinner}) {
			sp.setEnabled(ok);
		}
		List<String> shared = ok ? area.colourSharedWith(model.rom().data(), editColour) : List.of();
		colourLabel.setText(String.format("<html>Palette %d, colour %d: $%04X%s.<br>%s.%s</html>", editColour / 16,
				editColour % 16, c, editColour % 16 == 0 && editColour != 0 ? " (colour 0 is see-through)" : "",
				capitalise(area.colourSource(editColour)),
				shared.isEmpty() ? "" : "<br>Also loaded by (and changed in): " + String.join(", ", shared)));
	}

	private static String capitalise(String s) {
		return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	// --- loading ------------------------------------------------------------------------------------------------

	public void romLoaded() {
		Rom rom = model.rom();
		enabled = StageMaps.supports(rom);
		history.clear();
		area = null;
		if (enabled) {
			filling = true;
			stageBox.setSelectedIndex(0);
			filling = false;
			fillAreas();
			loadArea();
		} else {
			info.setText(rom == null ? " " : "This ROM's stage tables don't match Turtles in Time (USA), so the map view is off.");
			canvas.revalidateSize();
		}
	}

	/** After an edit elsewhere (or undo of an Apply): reload unless there are pending map edits. */
	public void romChanged() {
		if (!enabled) {
			romLoaded();
			return;
		}
		if (area == null || !area.modified()) {
			loadArea();
		}
	}

	private void fillAreas() {
		filling = true;
		areaBox.removeAllItems();
		int n = StageMaps.areaCount(model.rom().data(), stageBox.getSelectedIndex());
		for (int i = 1; i <= n; i++) {
			areaBox.addItem("Area " + i);
		}
		filling = false;
	}

	/** Sets the stage and area boxes back to the area being edited (after the user cancels leaving it). */
	private void showLoadedArea() {
		filling = true;
		stageBox.setSelectedIndex(loadedStage);
		fillAreas();
		filling = true;
		areaBox.setSelectedIndex(loadedArea);
		filling = false;
	}

	private void loadArea() {
		if (!enabled || areaBox.getSelectedIndex() < 0) {
			return;
		}
		try {
			area = StageMaps.load(model.rom().data(), stageBox.getSelectedIndex(), areaBox.getSelectedIndex());
			loadedStage = stageBox.getSelectedIndex();
			loadedArea = areaBox.getSelectedIndex();
			area.setStatusTurtles(p1Turtle.getSelectedIndex(), p2Turtle.getSelectedIndex());
		} catch (RuntimeException ex) {
			area = null;
			info.setText("Could not read this stage: " + ex.getMessage());
			canvas.revalidateSize();
			return;
		}
		history.clear();
		mergeColour = -1;
		updateColourControls();
		updateAnimationControls();
		if (!area.has(layer())) {
			for (StageMaps.Layer l : StageMaps.Layer.values()) {
				if (area.has(l)) {
					filling = true;
					layerBox.setSelectedItem(l);
					filling = false;
					break;
				}
			}
		}
		layerChanged();
	}

	private void layerChanged() {
		blockCache.clear();
		backCache.clear();
		position = 0;
		selectedBlock = 0;
		selectedCell = 0;
		blocks.fill();
		canvas.revalidateSize();
		blockEditor.repaint();
		tilePicker.revalidateSize();
		updateCellControls();
		updatePosition();
		updateInfo();
	}

	private StageMaps.Layer layer() {
		return (StageMaps.Layer) layerBox.getSelectedItem();
	}

	private boolean usable() {
		return enabled && area != null && area.has(layer());
	}

	/** The stage and area indexes of {@code area}, the one being edited. */
	private int loadedStage, loadedArea;

	private boolean confirmLeave() {
		if (area == null || !area.modified()) {
			return true;
		}
		int r = JOptionPane.showConfirmDialog(this, "Write this area's map edits to the ROM first?", "Map edits",
				JOptionPane.YES_NO_CANCEL_OPTION);
		if (r == JOptionPane.YES_OPTION) {
			return flush();
		}
		return r == JOptionPane.NO_OPTION;
	}

	// --- editing ------------------------------------------------------------------------------------------------

	private void edit(Runnable change, String message) {
		if (!usable()) {
			return;
		}
		Object before = area.snapshot();
		try {
			change.run();
		} catch (RuntimeException ex) {
			area.restore(before);
			JOptionPane.showMessageDialog(this, ex.getMessage());
			return;
		}
		history.record(before);
		afterEdit();
		if (message != null) {
			status.accept(message);
		}
	}

	private void afterEdit() {
		blockCache.clear();
		backCache.clear();
		blocks.refresh();
		canvas.revalidateSize();
		blockEditor.repaint();
		tilePicker.repaint();
		tilePixels.repaint();
		updateCellControls();
		updatePosition();
		updateInfo();
		updateColourControls();
		updateAnimationControls();
		mergeColour = -1;
		model.fireChanged();
	}

	/** True if this area has edits not yet written to the ROM. */
	public boolean modified() {
		return area != null && area.modified();
	}

	/** True if there are map edits not yet in the ROM, so Ctrl+Z should undo here. */
	public boolean hasPendingEdits() {
		return area != null && (history.canUndo() || area.modified());
	}

	@Override
	public boolean canRedo() {
		return history.canRedo();
	}

	@Override
	public void step(boolean undo) {
		if (area != null && history.step(undo, s -> {
			Object now = area.snapshot();
			area.restore(s);
			return now;
		})) {
			mergeColour = -1;
			afterEdit();
		}
	}

	private void paintCell(int pos, int cell) {
		int screen = area.map(layer())[pos];
		if (area.screenBlock(layer(), screen, cell) == selectedBlock) {
			return;
		}
		edit(() -> area.setScreenBlock(layer(), screen, cell, selectedBlock), null);
	}

	/** Paints one pixel; a mouse press starts a new undo step, drags add to it. */
	private void paintPixel(int tile, int x, int y, boolean newStroke) {
		if (!usable()) {
			return;
		}
		int[] px = new int[64];
		area.tile(tile, px);
		if (px[y * 8 + x] == colour) {
			return;
		}
		if (!area.tileEditable(tile)) {
			if (newStroke) {
				JOptionPane.showMessageDialog(this, "Tile " + tile + " isn't loaded by this area's graphics, so it can't be painted here.");
			}
			return;
		}
		if (newStroke || !history.canUndo()) {
			history.record(area.snapshot());
		}
		area.setTilePixel(tile, x, y, colour);
		afterEdit();
	}

	private void applyCell() {
		if (!usable()) {
			return;
		}
		int w = ((Integer) tileSpinner.getValue() & 0x3FF) | ((Integer) palSpinner.getValue() & 7) << 10
				| (prio.isSelected() ? 0x2000 : 0) | (hFlip.isSelected() ? 0x4000 : 0) | (vFlip.isSelected() ? 0x8000 : 0);
		int shared = area.screensUsing(layer(), selectedBlock).size();
		edit(() -> area.setBlockWord(layer(), selectedBlock, selectedCell, w),
				"Block " + selectedBlock + " changed" + (shared > 1 ? " (used by " + shared + " screens)" : ""));
	}

	/** Writes pending map edits into the ROM. Returns false if that failed. */
	public boolean flush() {
		if (area == null || !area.modified()) {
			return true;
		}
		try {
			Rom rom = model.rom();
			boolean wasExpanded = Expansion.isExpanded(rom);
			model.applyWrites(area::encode);
			int keepPos = position, keepBlock = selectedBlock;
			StageMaps.Layer keepLayer = layer();
			loadArea();
			layerBox.setSelectedItem(keepLayer);
			position = keepPos;
			selectedBlock = keepBlock;
			afterEdit();
			status.accept("Stage map written to the ROM" + (!wasExpanded && Expansion.isExpanded(rom) ? " (ROM expanded to 2 MiB for room)" : ""));
			return true;
		} catch (RuntimeException e) {
			JOptionPane.showMessageDialog(this, "Could not write the stage map: " + e.getMessage());
			return false;
		}
	}

	// --- info ---------------------------------------------------------------------------------------------------

	private void updatePosition() {
		if (!usable()) {
			positionLabel.setText("Position -");
			return;
		}
		int[] m = area.map(layer());
		position = Math.min(position, m.length - 1);
		positionLabel.setText("Position " + (position + 1) + " of " + m.length + ":");
		((SpinnerNumberModel) screenSpinner.getModel()).setMaximum(area.screenCount(layer()) - 1);
		screenSpinner.setValue(m[position]);
	}

	private void updateCellControls() {
		if (!usable()) {
			return;
		}
		int w = area.blockWord(layer(), selectedBlock, selectedCell);
		pixelPalette = (w >> 10) & 7;
		tileLabel.setText("<html>Tile " + (w & 0x3FF) + ", palette " + pixelPalette
				+ ((w & 0xC000) != 0 ? " (drawn flipped; shown here as stored)" : "") + "<br>"
				+ area.tileSource(w) + "</html>");
		tilePixels.repaint();
		repaintColours();
		paletteGrid.repaint();
		tileSpinner.setValue(w & 0x3FF);
		palSpinner.setValue((w >> 10) & 7);
		prio.setSelected((w & 0x2000) != 0);
		hFlip.setSelected((w & 0x4000) != 0);
		vFlip.setSelected((w & 0x8000) != 0);
	}

	private void updateInfo() {
		if (!enabled || area == null) {
			return;
		}
		if (!area.has(layer())) {
			info.setText("<html>This area's " + layer().label.toLowerCase() + " isn't stored the usual way (or is empty), so it can't be edited here yet.</html>");
			return;
		}
		int screen = area.map(layer())[position];
		List<Integer> where = area.positionsOf(layer(), screen);
		List<Integer> using = area.screensUsing(layer(), selectedBlock);
		List<String> shared = area.sharedWith(model.rom().data());
		info.setText(String.format("<html>%d positions, %d screens, %d blocks. Position %d shows screen %d%s. Block %d is used by %s.%s%s<br>%s</html>",
				area.map(layer()).length, area.screenCount(layer()) - 1, area.blockCount(layer()), position + 1, screen,
				where.size() > 1 ? " (also at positions " + plusOne(where, position) + ": painting it changes those too)" : "",
				selectedBlock, using.isEmpty() ? "no screen" : "screens " + using,
				area.mirrorOf(layer(), selectedBlock) >= 0 ? " It's a mirror image of block " + area.mirrorOf(layer(), selectedBlock) + "." : "",
				(shared.isEmpty() ? "" : " Areas " + shared + " use the same screens and blocks.") + tileShared(),
				area.modified() ? "<b>Edits not yet in the ROM: Apply to ROM (Save patch does it too).</b>" : "In the ROM."));
	}

	private String tileShared() {
		int w = area.blockWord(layer(), selectedBlock, selectedCell);
		List<String> t = area.tileSharedWith(model.rom().data(), w);
		return t.isEmpty() ? "" : " Tile " + (w & 0x3FF) + "'s graphics are also loaded by " + t + ".";
	}

	private static String plusOne(List<Integer> l, int except) {
		return l.stream().filter(i -> i != except).map(i -> String.valueOf(i + 1)).toList().toString();
	}

	// --- drawing ------------------------------------------------------------------------------------------------

	private int zoom() {
		return new int[]{1, 2, 3, 4, 6}[Math.max(0, zoomBox.getSelectedIndex())];
	}

	/** Repaints the swatches and the views that outline the selected colour. */
	private void repaintColours() {
		swatches.repaint();
		tilePixels.repaint();
		canvas.repaint();
	}

	/** Palette entry (palette * 16 + colour) of each pixel of a block, flips applied, as {@link StageMaps} draws it. */
	private int[] blockEntries(StageMaps.Layer l, int block) {
		int[] out = new int[1024], px = new int[64];
		for (int cell = 0; cell < 16; cell++) {
			int w = area.blockWord(l, block, cell);
			area.tile(w, px);
			int pal = (w >> 10) & 7;
			boolean hf = (w & 0x4000) != 0, vf = (w & 0x8000) != 0;
			for (int y = 0; y < 8; y++) {
				for (int x = 0; x < 8; x++) {
					out[((cell >> 2) * 8 + y) * 32 + (cell & 3) * 8 + x] = pal * 16 + px[(vf ? 7 - y : y) * 8 + (hf ? 7 - x : x)];
				}
			}
		}
		return out;
	}

	private BufferedImage blockImage(StageMaps.Layer l, int block, Map<Integer, BufferedImage> cache) {
		return cache.computeIfAbsent(block, b -> {
			int[] px = new int[1024];
			area.drawBlock(l, b, px);
			BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0, 0, 32, 32, px, 0, 32);
			return img;
		});
	}

	private final class MapCanvas extends JComponent {
		MapCanvas() {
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

		void revalidateSize() {
			int n = usable() ? area.map(layer()).length : 1;
			setPreferredSize(new Dimension(n * 256 * zoom(), 256 * zoom()));
			revalidate();
			repaint();
		}

		private void handle(MouseEvent e, boolean press) {
			if (!usable()) {
				return;
			}
			int z = zoom();
			int x = e.getX() / z, y = e.getY() / z;
			int[] map = area.map(layer());
			int pos = x / 256;
			if (pos < 0 || pos >= map.length || y < 0 || y >= 256) {
				return;
			}
			int cell = (y / 32) * 8 + (x % 256) / 32;
			if (press && pos != position) {
				position = pos;
				updatePosition();
			}
			if (toolBox.getSelectedIndex() == 1) {
				int block = area.screenBlock(layer(), map[pos], cell);
				int bx = x % 32, by = y % 32;
				int bc = (by / 8) * 4 + bx / 8;
				int w = area.blockWord(layer(), block, bc);
				int tx = (w & 0x4000) != 0 ? 7 - bx % 8 : bx % 8, ty = (w & 0x8000) != 0 ? 7 - by % 8 : by % 8;
				if (press || selectedBlock != block || selectedCell != bc) {
					selectedBlock = block;
					selectedCell = bc;
					pixelPalette = (w >> 10) & 7;
					blocks.select(block);
					updateCellControls();
				}
				if (SwingUtilities.isRightMouseButton(e)) {
					int[] px = new int[64];
					area.tile(w, px);
					colour = px[ty * 8 + tx];
					repaintColours();
					tilePixels.repaint();
				} else if (SwingUtilities.isLeftMouseButton(e)) {
					paintPixel(w & 0x3FF, tx, ty, press);
				}
				updateInfo();
				return;
			}
			if (SwingUtilities.isRightMouseButton(e)) {
				selectedBlock = area.screenBlock(layer(), map[pos], cell);
				blocks.select(selectedBlock);
				blockEditor.repaint();
				updateCellControls();
			} else if (SwingUtilities.isLeftMouseButton(e)) {
				paintCell(pos, cell);
			}
			updateInfo();
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(40, 0, 40));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (!usable()) {
				return;
			}
			int z = zoom();
			int[] map = area.map(layer());
			java.awt.Rectangle clip = g.getClipBounds();
			StageMaps.Layer back = StageMaps.Layer.BACK;
			boolean drawBack = behind.isSelected() && layer() == StageMaps.Layer.PLAYFIELD && area.has(back);
			int[] backMap = drawBack ? area.map(back) : null;
			for (int p = 0; p < map.length; p++) {
				int sx = p * 256 * z;
				if (clip != null && (sx > clip.x + clip.width || sx + 256 * z < clip.x)) {
					continue;
				}
				for (int c = 0; c < 64; c++) {
					int bx = sx + (c % 8) * 32 * z, by = (c / 8) * 32 * z;
					if (drawBack && p < backMap.length) {
						g.drawImage(blockImage(back, area.screenBlock(back, backMap[p], c), backCache), bx, by, 32 * z, 32 * z, null);
					}
					g.drawImage(blockImage(layer(), area.screenBlock(layer(), map[p], c), blockCache), bx, by, 32 * z, 32 * z, null);
				}
			}
			// Pixels of the edited layer in the paint colour of the selected tile's palette, screen by screen.
			if (z >= 2) {
				int sel = pixelPalette * 16 + colour;
				for (int p = 0; p < map.length; p++) {
					int sx = p * 256 * z;
					if (clip != null && (sx > clip.x + clip.width || sx + 256 * z < clip.x)) {
						continue;
					}
					int[] entry = new int[256 * 256];
					for (int c = 0; c < 64; c++) {
						int[] b = blockEntries(layer(), area.screenBlock(layer(), map[p], c));
						int bx = (c % 8) * 32, by = (c / 8) * 32;
						for (int y = 0; y < 32; y++) {
							System.arraycopy(b, y * 32, entry, (by + y) * 256 + bx, 32);
						}
					}
					ColourOutline.draw(g, 256, 256, sx, 0, z, (x, y) -> entry[y * 256 + x] == sel);
				}
			}
			if (grid.isSelected()) {
				g.setColor(new Color(255, 255, 255, 50));
				for (int x = 0; x < map.length * 256; x += 32) {
					g.drawLine(x * z, 0, x * z, 256 * z);
				}
				for (int y = 0; y <= 256; y += 32) {
					g.drawLine(0, y * z, map.length * 256 * z, y * z);
				}
				g.setColor(new Color(255, 255, 0, 160));
				g.setStroke(new BasicStroke(2));
				for (int p = 0; p <= map.length; p++) {
					g.drawLine(p * 256 * z, 0, p * 256 * z, 256 * z);
				}
				g.setColor(Color.YELLOW);
				for (int p = 0; p < map.length; p++) {
					g.drawString((p + 1) + ": screen " + map[p], p * 256 * z + 4, 12);
				}
			}
			g.setColor(Color.CYAN);
			g.setStroke(new BasicStroke(3));
			g.drawRect(position * 256 * z + 1, 1, 256 * z - 2, 256 * z - 2);
		}
	}

	/** List of the layer's blocks as thumbnails. */
	private final class DefaultBlockList {
		final javax.swing.DefaultListModel<Integer> listModel = new javax.swing.DefaultListModel<>();
		final JList<Integer> list = new JList<>(listModel);

		DefaultBlockList() {
			list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
			list.setLayoutOrientation(JList.HORIZONTAL_WRAP);
			list.setVisibleRowCount(-1);
			list.setFixedCellWidth(70);
			list.setFixedCellHeight(82);
			list.setBackground(new Color(40, 0, 40));
			list.setForeground(Color.WHITE);
			list.setCellRenderer(new DefaultListCellRenderer() {
				@Override
				public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus) {
					JLabel c = (JLabel) super.getListCellRendererComponent(l, value, index, sel, focus);
					if (!sel) {
						c.setBackground(l.getBackground());
						c.setForeground(l.getForeground());
					}
					int b = (Integer) value;
					c.setText(String.valueOf(b));
					c.setIcon(new ImageIcon(blockImage(layer(), b, blockCache).getScaledInstance(64, 64, java.awt.Image.SCALE_FAST)));
					c.setHorizontalTextPosition(JLabel.CENTER);
					c.setVerticalTextPosition(JLabel.BOTTOM);
					c.setHorizontalAlignment(JLabel.CENTER);
					return c;
				}
			});
		}

		void fill() {
			listModel.clear();
			if (usable()) {
				for (int b = 0; b < area.blockCount(layer()); b++) {
					listModel.addElement(b);
				}
			}
			select(selectedBlock);
		}

		void refresh() {
			if (usable() && listModel.size() != area.blockCount(layer())) {
				fill();
			} else {
				list.repaint();
			}
		}

		void select(int b) {
			if (b >= 0 && b < listModel.size()) {
				list.setSelectedIndex(b);
				list.ensureIndexIsVisible(b);
			}
		}
	}

	/** The selected block, 4x zoom; click a tile to edit it. */
	private final class BlockEditor extends JComponent {
		BlockEditor() {
			setPreferredSize(new Dimension(130, 130));
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					if (!usable()) {
						return;
					}
					int cx = Math.min(3, e.getX() / 32), cy = Math.min(3, e.getY() / 32);
					selectedCell = cy * 4 + cx;
					updateCellControls();
					repaint();
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(40, 0, 40));
			g.fillRect(0, 0, 128, 128);
			if (!usable()) {
				return;
			}
			g.drawImage(blockImage(layer(), selectedBlock, blockCache), 0, 0, 128, 128, null);
			g.setColor(new Color(255, 255, 255, 70));
			for (int i = 0; i <= 4; i++) {
				g.drawLine(i * 32, 0, i * 32, 128);
				g.drawLine(0, i * 32, 128, i * 32);
			}
			g.setColor(Color.CYAN);
			g.setStroke(new BasicStroke(2));
			g.drawRect((selectedCell % 4) * 32, (selectedCell / 4) * 32, 32, 32);
		}
	}

	/** The selected block tile's pixels, 16x; left-click paints the selected colour, right-click picks. */
	private final class TilePixels extends JComponent {
		private static final int Z = 16;

		TilePixels() {
			setPreferredSize(new Dimension(8 * Z + 2, 8 * Z + 2));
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
			if (!usable()) {
				return;
			}
			int x = e.getX() / Z, y = e.getY() / Z;
			if (x < 0 || x > 7 || y < 0 || y > 7) {
				return;
			}
			int tile = area.blockWord(layer(), selectedBlock, selectedCell) & 0x3FF;
			if (SwingUtilities.isRightMouseButton(e)) {
				int[] px = new int[64];
				area.tile(tile, px);
				colour = px[y * 8 + x];
				repaintColours();
			} else if (SwingUtilities.isLeftMouseButton(e)) {
				paintPixel(tile, x, y, press);
			}
		}

		@Override
		protected void paintComponent(Graphics g) {
			g.setColor(new Color(40, 0, 40));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (!usable()) {
				return;
			}
			int[] px = new int[64];
			area.tile(area.blockWord(layer(), selectedBlock, selectedCell), px);
			for (int i = 0; i < 64; i++) {
				if (px[i] != 0) {
					g.setColor(new Color(area.rgb(pixelPalette * 16 + px[i])));
					g.fillRect((i % 8) * Z, (i / 8) * Z, Z, Z);
				}
			}
			int sel = colour;
			ColourOutline.draw((Graphics2D) g, 8, 8, 0, 0, Z, (x, y) -> px[y * 8 + x] == sel);
			g.setColor(new Color(255, 255, 255, 50));
			for (int i = 0; i <= 8; i++) {
				g.drawLine(i * Z, 0, i * Z, 8 * Z);
				g.drawLine(0, i * Z, 8 * Z, i * Z);
			}
		}
	}

	/** The 16 colours of the tile's palette; click one to paint with it. Colour 0 is transparent. */
	private final class Swatches extends JComponent {
		private static final int S = 18;

		Swatches() {
			setPreferredSize(new Dimension(8 * S + 2, 2 * S + 2));
			setAlignmentX(LEFT_ALIGNMENT);
			setToolTipText("Colours of this tile's palette. Colour 0 is see-through.");
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int c = (e.getY() / S) * 8 + e.getX() / S;
					if (c >= 0 && c < 16) {
						colour = c;
						repaintColours();
						selectColour(pixelPalette * 16 + c);
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g) {
			if (!usable()) {
				return;
			}
			for (int c = 0; c < 16; c++) {
				int x = (c % 8) * S, y = (c / 8) * S;
				if (c == 0) {
					g.setColor(Color.WHITE);
					g.fillRect(x, y, S, S);
					g.setColor(Color.RED);
					g.drawLine(x, y + S, x + S, y);
				} else {
					g.setColor(new Color(area.rgb(pixelPalette * 16 + c)));
					g.fillRect(x, y, S, S);
				}
				if (c == colour) {
					g.setColor(Color.CYAN);
					((Graphics2D) g).setStroke(new BasicStroke(2));
					g.drawRect(x + 1, y + 1, S - 2, S - 2);
					((Graphics2D) g).setStroke(new BasicStroke(1));
				}
			}
		}
	}

	/** The 8 BG palettes, one row each; click a colour to edit it (and, in the tile's palette, to paint with it). */
	private final class PaletteGrid extends JComponent {
		private static final int S = 16;

		PaletteGrid() {
			setPreferredSize(new Dimension(16 * S + 1, 8 * S + 1));
			setToolTipText("Click a colour to edit it. Colours that this area's palettes don't set are crossed out.");
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int c = e.getX() / S, r = e.getY() / S;
					if (usable() && c < 16 && r < 8) {
						if (r == pixelPalette) {
							colour = c;
							repaintColours();
						}
						selectColour(r * 16 + c);
					}
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(40, 0, 40));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (!usable()) {
				return;
			}
			for (int i = 0; i < 128; i++) {
				int x = (i % 16) * S, y = (i / 16) * S;
				g.setColor(new Color(area.rgb(i)));
				g.fillRect(x, y, S, S);
				if (!area.colourEditable(i)) {
					g.setColor(new Color(128, 128, 128, 160));
					g.drawLine(x + 2, y + S - 3, x + S - 3, y + 2);
				}
				if (area.effectOf(i) != null) {
					g.setColor(Color.WHITE);
					g.fillOval(x + S - 6, y + 1, 5, 5);
					g.setColor(Color.BLACK);
					g.drawOval(x + S - 6, y + 1, 5, 5);
				}
			}
			g.setColor(Color.CYAN);
			g.setStroke(new BasicStroke(2));
			g.drawRect((editColour % 16) * S + 1, (editColour / 16) * S + 1, S - 2, S - 2);
			g.setColor(Color.YELLOW);
			g.setStroke(new BasicStroke(1));
			g.drawRect(0, pixelPalette * S, 16 * S, S);
		}
	}

	/** The stage's 1024 BG tiles, 16 per row at 2x; click one to put it in the selected tile slot. */
	private final class TilePicker extends JComponent {
		private static final int Z = 2;
		private static final int PER_ROW = 16;

		TilePicker() {
			addMouseListener(new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					int t = (e.getY() / (8 * Z)) * PER_ROW + e.getX() / (8 * Z);
					if (usable() && e.getX() < PER_ROW * 8 * Z && t < 1024) {
						tileSpinner.setValue(t);
						applyCell();
					}
				}
			});
		}

		void revalidateSize() {
			setPreferredSize(new Dimension(PER_ROW * 8 * Z, 1024 / PER_ROW * 8 * Z));
			revalidate();
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g) {
			g.setColor(new Color(40, 0, 40));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (!usable()) {
				return;
			}
			int pal = (Integer) palSpinner.getValue();
			java.awt.Rectangle clip = g.getClipBounds();
			int[] px = new int[64];
			BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
			for (int t = 0; t < 1024; t++) {
				int x = (t % PER_ROW) * 8 * Z, y = (t / PER_ROW) * 8 * Z;
				if (clip != null && (y > clip.y + clip.height || y + 8 * Z < clip.y)) {
					continue;
				}
				area.tile(t, px);
				for (int i = 0; i < 64; i++) {
					img.setRGB(i % 8, i / 8, px[i] == 0 ? 0 : 0xFF000000 | area.rgb(pal * 16 + px[i]));
				}
				g.drawImage(img, x, y, 8 * Z, 8 * Z, null);
			}
			if ((Integer) tileSpinner.getValue() < 1024) {
				int t = (Integer) tileSpinner.getValue();
				g.setColor(Color.CYAN);
				g.drawRect((t % PER_ROW) * 8 * Z, (t / PER_ROW) * 8 * Z, 8 * Z - 1, 8 * Z - 1);
			}
		}
	}
}
