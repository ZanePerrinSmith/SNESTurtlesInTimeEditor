package com.snes.tmnt;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JToolBar;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import javax.swing.WindowConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

public final class MainWindow extends JFrame {

	/** Regions of uncompressed 4bpp tile data found by scanning the USA ROM; the rest of the ROM is compressed. */
	private record Region(String name, int start) {
		@Override
		public String toString() {
			return name;
		}
	}

	private static final Region[] REGIONS = {
			new Region("Turtle tiles  ($8A:8000)", 0x050000),
			new Region("Turtle tiles  ($91:8000)", 0x088000),
			new Region("Turtle tiles  ($93:8000)", 0x098000),
			new Region("Turtle tiles  ($97:8000)", 0x0B8000),
			new Region("Turtle tiles  ($99:8000)", 0x0C8000),
			new Region("Whole ROM  ($80:8000)", 0x000000),
	};

	private final Preferences prefs = Preferences.userNodeForPackage(MainWindow.class);
	private final EditorModel model = new EditorModel();
	private final TileSheetPanel sheet = new TileSheetPanel(model);
	private final PixelEditorPanel editor = new PixelEditorPanel(model);
	private final EditorModel spriteModel = new EditorModel();
	private final SpritePanel sprites = new SpritePanel(spriteModel);
	private final AnimationPanel animations = new AnimationPanel(spriteModel);
	private final CharacterPanel characters = new CharacterPanel(spriteModel, this::afterStructuralChange);
	private final SelectScreenPanel selectScreen = new SelectScreenPanel(spriteModel);
	private final HitBoxPanel hitBoxes = new HitBoxPanel(spriteModel);
	/** Stage maps are game-wide, so they always edit the ROM (the tile sheet's model), whichever character is selected. */
	private final MapPanel maps = new MapPanel(model);
	/** The title screen is game-wide too. */
	private final TitlePanel title = new TitlePanel(model);
	private final GraphicsPanel graphics = new GraphicsPanel(model);
	/** Enemy and object sprites and stats are game-wide too. */
	private final EnemySpritePanel enemySprites = new EnemySpritePanel(model);
	private final EnemyStatsPanel enemyStats = new EnemyStatsPanel(model);
	/** The tabs that show the ROM, in order (the tile sheet tab aside). */
	private final List<EditorTab> editorTabs = List.of(sprites, animations, characters, hitBoxes, selectScreen, maps, title,
			graphics, enemySprites, enemyStats);
	/** The tabs that keep edits until Apply, in the order saving writes them. */
	private final List<PendingEditor> pendingEditors = List.of(selectScreen, maps, title, enemySprites, graphics);
	private final javax.swing.JTabbedPane tabs = new javax.swing.JTabbedPane();
	private final JLabel status = new JLabel(" ");
	private final JTextField offsetField = new JTextField(8);
	private final JLabel snesLabel = new JLabel();
	private final JTextField paletteField = new JTextField("000000", 7);
	private final JSpinner columnsSpinner = new JSpinner(new SpinnerNumberModel(16, 1, 64, 1));
	private int[] clipboard;
	private int clipW, clipH;
	/** Added characters (not in the ROM yet), and the one every sprite tab is editing (null: the ROM). */
	private Roster roster;
	private Roster.Member editing;
	private final JComboBox<Object> editingBox = new JComboBox<>();
	private final JLabel editingNote = new JLabel();
	private boolean fillingEditingBox;

	public MainWindow() {
		super("TMNT IV: Turtles in Time - Sprite Editor");
		setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
		addWindowListener(new WindowAdapter() {
			@Override
			public void windowClosing(WindowEvent e) {
				if (confirmDiscard()) {
					dispose();
					System.exit(0);
				}
			}
		});

		// Every tab reports its edits here, so this also keeps the title's unsaved mark (*) up to date for edits a
		// tab holds until Apply, which don't touch the ROM yet.
		Consumer<String> sink = s -> {
			status.setText(s.isEmpty() ? " " : s);
			refreshChrome();
		};
		sheet.setStatusSink(sink);
		editor.setStatusSink(sink);
		for (EditorTab t : editorTabs) {
			t.setStatusSink(sink);
		}
		characters.setRosterHost(new CharacterPanel.RosterHost() {
			@Override
			public Roster roster() {
				return roster;
			}

			@Override
			public Roster.Member editing() {
				return editing;
			}

			@Override
			public void edit(Roster.Member m) {
				MainWindow.this.edit(m);
			}

			@Override
			public void rosterChanged(Roster.Member removed) {
				MainWindow.this.rosterChanged(removed);
			}
		});

		setJMenuBar(buildMenu());

		JPanel right = new JPanel(new BorderLayout());
		right.add(editor, BorderLayout.CENTER);
		right.add(buildPaletteBox(), BorderLayout.SOUTH);

		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sheet, right);
		split.setResizeWeight(0.45);
		split.setDividerLocation(16 * 8 * 3 + 30);
		JPanel sheetTab = new JPanel(new BorderLayout());
		sheetTab.add(buildToolbar(), BorderLayout.NORTH);
		sheetTab.add(split, BorderLayout.CENTER);
		tabs.addTab("Sprites (on screen)", sprites);
		tabs.addTab("Animations", animations);
		tabs.addTab("Characters", characters);
		tabs.addTab("Hit boxes", hitBoxes);
		tabs.addTab("Select screen", selectScreen);
		tabs.addTab("Stage maps", maps);
		tabs.addTab("Title screen", title);
		tabs.addTab("All graphics", graphics);
		tabs.addTab("Enemy sprites", enemySprites);
		tabs.addTab("Enemy stats", enemyStats);
		tabs.addTab("Tile sheet (raw ROM)", sheetTab);
		tabs.addChangeListener(e -> {
			Component c = tabs.getSelectedComponent();
			animations.setActive(c == animations);
			hitBoxes.setActive(c == hitBoxes);
			if (c instanceof EditorTab t) {
				t.romChanged();
			} else {
				model.fireChanged();
			}
		});
		JPanel centre = new JPanel(new BorderLayout());
		centre.add(buildEditingBar(), BorderLayout.NORTH);
		centre.add(tabs, BorderLayout.CENTER);
		add(centre, BorderLayout.CENTER);

		status.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
		add(status, BorderLayout.SOUTH);

		model.addListener(this::refreshChrome);
		spriteModel.addListener(this::refreshChrome);
		java.awt.Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
		setSize(Math.min(1400, screen.width), Math.min(900, screen.height));
		setLocationRelativeTo(null);
		if (screen.width < 1400 || screen.height < 900) {
			setExtendedState(MAXIMIZED_BOTH);
		}
		refreshChrome();
	}

	// --- layout -----------------------------------------------------------------------------------------------

	private JMenuBar buildMenu() {
		JMenuBar bar = new JMenuBar();
		JMenu file = new JMenu("File");
		file.add(action("Open ROM...", KeyEvent.VK_O, e -> chooseRom()));
		file.add(action("Open patch...", 0, e -> choosePatch()));
		file.add(action("Save patch", KeyEvent.VK_S, e -> save(false)));
		file.add(action("Save patch as...", 0, e -> save(true)));
		file.add(action("Export patched ROM...", 0, e -> exportRom()));
		file.addSeparator();
		file.add(action("Tile sheet: export selection as PNG...", KeyEvent.VK_E, e -> sheetOnly(this::exportPng)));
		file.add(action("Tile sheet: import PNG into selection...", KeyEvent.VK_I, e -> sheetOnly(this::importPng)));
		file.addSeparator();
		file.add(action("Exit", 0, e -> dispatchEvent(new WindowEvent(this, WindowEvent.WINDOW_CLOSING))));
		bar.add(file);

		JMenu edit = new JMenu("Edit");
		edit.add(action("Undo", KeyEvent.VK_Z, e -> undoRedo(true)));
		edit.add(action("Redo", KeyEvent.VK_Y, e -> undoRedo(false)));
		edit.addSeparator();
		edit.add(action("Tile sheet: copy tiles", KeyEvent.VK_C, e -> sheetOnly(this::copy)));
		edit.add(action("Tile sheet: paste tiles", KeyEvent.VK_V, e -> sheetOnly(this::paste)));
		edit.add(action("Tile sheet: clear selection to colour 0", 0, e -> sheetOnly(() -> transform(px -> new int[px.length]))));
		edit.addSeparator();
		edit.add(action("Tile sheet: flip selection horizontally", KeyEvent.VK_H, e -> sheetOnly(() -> flip(true))));
		edit.add(action("Tile sheet: flip selection vertically", KeyEvent.VK_J, e -> sheetOnly(() -> flip(false))));
		bar.add(edit);

		JMenu view = new JMenu("View");
		JCheckBoxMenuItem grid = new JCheckBoxMenuItem("Grid", true);
		grid.addActionListener(e -> {
			sheet.setGrid(grid.isSelected());
			editor.setGrid(grid.isSelected());
		});
		view.add(grid);
		JMenu zoom = new JMenu("Sheet zoom");
		ButtonGroup zg = new ButtonGroup();
		for (int z = 1; z <= 6; z++) {
			int zz = z;
			javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem(z + "x", z == 3);
			item.addActionListener(e -> sheet.setZoom(zz));
			zg.add(item);
			zoom.add(item);
		}
		view.add(zoom);
		bar.add(view);

		JMenu help = new JMenu("Help");
		help.add(action("How to use...", 0, e -> showHelp()));
		bar.add(help);
		return bar;
	}

	/** "Editing: [character]" above the tabs: switches every sprite tab between the ROM and an added character. */
	private JComponent buildEditingBar() {
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
		bar.add(new JLabel("Editing:"));
		editingBox.setPrototypeDisplayValue("The four turtles (ROM)    ");
		editingBox.setToolTipText("Which character the Sprites, Animations, Characters, Hit boxes and Select screen tabs edit. "
				+ "Add characters in the Characters tab.");
		editingBox.addActionListener(e -> {
			if (!fillingEditingBox) {
				Object o = editingBox.getSelectedItem();
				edit(o instanceof Roster.Member m ? m : null);
			}
		});
		bar.add(editingBox);
		bar.add(editingNote);
		JButton manage = new JButton("Add or manage characters...");
		manage.addActionListener(e -> tabs.setSelectedComponent(characters));
		bar.add(manage);
		return bar;
	}

	private void fillEditingBox() {
		fillingEditingBox = true;
		editingBox.removeAllItems();
		editingBox.addItem("The four turtles (ROM)");
		if (roster != null) {
			roster.members().forEach(editingBox::addItem);
		}
		editingBox.setSelectedItem(editing != null ? editing : editingBox.getItemAt(0));
		editingBox.setEnabled(roster != null && TurtleSprites.supports(roster.rom()));
		fillingEditingBox = false;
		editingNote.setText(editing == null ? "" : String.format("<html>%s %s, in %s's slot: %s's entries in every tab are %s's. "
						+ "<i>Saved beside the ROM, not in it yet.</i></html>", editing.kind(), editing.name(), editing.slot().label(),
				editing.slot().label(), editing.name()));
	}

	/** Makes every sprite tab edit {@code m}'s copy of the game data (null: the ROM). */
	private void edit(Roster.Member m) {
		if (roster == null || m == editing) {
			fillEditingBox();
			return;
		}
		if (!selectScreen.flush()) {
			fillEditingBox();
			return;
		}
		if (editing != null) {
			roster.push(editing);
			editing.slot().setAlias(null);
		}
		editing = m;
		String notSynced = null;
		if (m != null) {
			notSynced = roster.sync(m);
			roster.pull(m);
			m.slot().setAlias(m.name());
		}
		spriteModel.switchTo(m != null ? m.image() : roster.rom());
		limitSpriteTabs(m != null ? m.slot() : null);
		fillEditingBox();
		afterStructuralChange();
		characters.romChanged();
		if (m != null) {
			status.setText("Editing " + m.name() + ": every tab shows it in place of " + m.slot().label() + "."
					+ (notSynced != null ? " Note: " + notSynced + "." : ""));
		} else {
			status.setText("Editing the four turtles in the ROM.");
		}
		refreshChrome();
	}

	/**
	 * While an added character is edited, the sprite tabs offer only its slot: its copy of the game data holds the
	 * other turtles too, but edits to them there would never reach the ROM.
	 */
	private void limitSpriteTabs(TurtleSprites.Turtle slot) {
		sprites.limitTo(slot);
		animations.limitTo(slot);
		hitBoxes.limitTo(slot);
		selectScreen.limitTo(slot);
	}

	private void rosterChanged(Roster.Member removed) {
		if (removed != null) {
			if (removed == editing) {
				edit(null);
			}
			spriteModel.forget(removed.image());
		} else if (editing != null) {
			editing.slot().setAlias(editing.name());
		}
		fillEditingBox();
		characters.romChanged();
		tabs.repaint();
		refreshChrome();
	}

	private JComponent buildToolbar() {
		JToolBar tb = new JToolBar();
		tb.setFloatable(false);

		JComboBox<Region> regions = new JComboBox<>(REGIONS);
		regions.setMaximumSize(regions.getPreferredSize());
		regions.addActionListener(e -> {
			Region r = (Region) regions.getSelectedItem();
			if (r != null && model.rom() != null) {
				model.setOffset(r.start());
				sheet.setTopRow(0);
			}
		});
		tb.add(new JLabel(" Region "));
		tb.add(regions);
		tb.addSeparator();

		tb.add(new JLabel("Offset $"));
		offsetField.addActionListener(e -> goToOffset());
		offsetField.setMaximumSize(offsetField.getPreferredSize());
		offsetField.setToolTipText("Hex file offset (050000) or SNES address (8A:8000); press Enter");
		tb.add(offsetField);
		tb.add(snesLabel);
		tb.add(small("-1", "Shift data by -1 byte", e -> model.setOffset(model.offset() - 1)));
		tb.add(small("+1", "Shift data by +1 byte", e -> model.setOffset(model.offset() + 1)));
		tb.add(small("-tile", "Shift data by one tile back", e -> model.setOffset(model.offset() - model.bytesPerTile())));
		tb.add(small("+tile", "Shift data by one tile forward", e -> model.setOffset(model.offset() + model.bytesPerTile())));
		tb.addSeparator();

		tb.add(new JLabel("Width "));
		columnsSpinner.addChangeListener(e -> model.setColumns((Integer) columnsSpinner.getValue()));
		columnsSpinner.setMaximumSize(columnsSpinner.getPreferredSize());
		tb.add(columnsSpinner);
		JComboBox<EditorModel.Arrangement> arr = new JComboBox<>(EditorModel.Arrangement.values());
		arr.setMaximumSize(arr.getPreferredSize());
		arr.addActionListener(e -> model.setArrangement((EditorModel.Arrangement) arr.getSelectedItem()));
		tb.add(arr);
		JComboBox<String> bpp = new JComboBox<>(new String[]{"4bpp (sprites)", "2bpp"});
		bpp.setMaximumSize(bpp.getPreferredSize());
		bpp.addActionListener(e -> model.setBpp(bpp.getSelectedIndex() == 0 ? 4 : 2));
		tb.add(bpp);
		tb.addSeparator();

		ButtonGroup tools = new ButtonGroup();
		for (PixelEditorPanel.Tool t : PixelEditorPanel.Tool.values()) {
			JToggleButton b = new JToggleButton(t.name().charAt(0) + t.name().substring(1).toLowerCase(),
					t == PixelEditorPanel.Tool.PENCIL);
			b.addActionListener(e -> editor.setTool(t));
			tools.add(b);
			tb.add(b);
		}
		return tb;
	}

	private JComponent buildPaletteBox() {
		JPanel box = new JPanel();
		box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
		box.setBorder(BorderFactory.createTitledBorder("Palette"));

		JPanel swatches = new JPanel(new FlowLayout(FlowLayout.LEFT));
		swatches.add(new PalettePanel(model));
		box.add(swatches);

		JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JComboBox<String> presets = new JComboBox<>(new String[]{"Contrast", "Grayscale"});
		presets.addActionListener(e -> model.setPalette(presets.getSelectedIndex() == 0 ? Palette.contrast() : Palette.grayscale()));
		row1.add(new JLabel("Preset"));
		row1.add(presets);
		row1.add(button("Load palette file...", e -> loadPaletteFile()));
		row1.add(button("Save palette file...", e -> savePaletteFile()));
		box.add(row1);

		JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT));
		row2.add(new JLabel("ROM palette at $"));
		paletteField.addActionListener(e -> readPaletteFromRom(0));
		row2.add(paletteField);
		row2.add(button("Read", e -> readPaletteFromRom(0)));
		row2.add(button("<", e -> readPaletteFromRom(-32)));
		row2.add(button(">", e -> readPaletteFromRom(32)));
		row2.add(button("Find next", e -> findNextPalette()));
		row2.add(button("Write to ROM", e -> writePaletteToRom()));
		box.add(row2);
		box.add(Box.createVerticalStrut(2));
		return box;
	}

	private Action action(String name, int key, Consumer<ActionEvent> run) {
		AbstractAction a = new AbstractAction(name) {
			@Override
			public void actionPerformed(ActionEvent e) {
				run.accept(e);
			}
		};
		if (key != 0) {
			a.putValue(Action.ACCELERATOR_KEY, KeyStroke.getKeyStroke(key, InputEvent.CTRL_DOWN_MASK));
		}
		return a;
	}

	private static JButton button(String text, Consumer<ActionEvent> run) {
		JButton b = new JButton(text);
		b.addActionListener(run::accept);
		return b;
	}

	private static JButton small(String text, String tip, Consumer<ActionEvent> run) {
		JButton b = button(text, run);
		b.setToolTipText(tip);
		b.setFocusable(false);
		return b;
	}

	private boolean unsaved() {
		return model.rom() != null && (model.rom().isDirty() || pendingEditors.stream().anyMatch(PendingEditor::modified)
				|| (roster != null && roster.isDirty()));
	}

	private void refreshChrome() {
		Rom rom = model.rom();
		String name = rom == null ? "" : " - " + rom.path().getFileName() + " + " + rom.patch().getFileName() + (unsaved() ? " *" : "")
				+ (editing != null ? " - editing " + editing.name() : "");
		setTitle("TMNT IV: Turtles in Time - Sprite Editor" + name);
		if (!offsetField.isFocusOwner()) {
			offsetField.setText(String.format("%06X", model.offset()));
		}
		snesLabel.setText("  " + Rom.snesAddress(model.offset()) + "  ");
		if (!columnsSpinner.getValue().equals(model.columns())) {
			columnsSpinner.setValue(model.columns());
		}
	}

	// --- ROM --------------------------------------------------------------------------------------------------

	public void openRom(Path path) {
		try {
			Rom rom = Rom.load(path);
			Path patch = Rom.existingPatch(path);
			String patchNote = "";
			if (patch != null) {
				try {
					rom.applyPatch(patch);
					patchNote = ", patch " + patch.getFileName() + " applied";
				} catch (IOException | RuntimeException ex) {
					JOptionPane.showMessageDialog(this, "Could not apply the patch " + patch.getFileName() + ":\n" + ex.getMessage()
							+ "\nThe ROM opens without it. Save patch would overwrite it; use Save patch as... to keep it.");
				}
			}
			reload(rom);
			String msg = String.format("Loaded %s: \"%s\", %d KiB, checksum %s%s", path.getFileName(), rom.internalTitle(),
					rom.length() / 1024, rom.checksumValid() ? "OK" : "does not match header",
					roster.isEmpty() ? "" : ", " + roster.members().size() + " added character(s)") + patchNote;
			status.setText(msg);
			if (!rom.internalTitle().startsWith("T.M.N.T. 4")) {
				JOptionPane.showMessageDialog(this, "This does not look like Turtles in Time (internal title \""
						+ rom.internalTitle() + "\").\nThe viewer still works, but the region presets will not match.");
			}
		} catch (IOException ex) {
			error("Could not open ROM", ex);
		}
	}

	/** Shows this ROM (its patch already applied) in every tab, with the added characters saved beside it. */
	private void reload(Rom rom) {
		Path path = rom.path();
		if (editing != null) {
			editing.slot().setAlias(null);
		}
		editing = null;
		Roster loaded;
		try {
			loaded = Roster.load(rom);
		} catch (IOException | RuntimeException ex) {
			loaded = new Roster(rom);
			JOptionPane.showMessageDialog(this, "Could not read the added characters in " + Roster.file(path).getFileName()
					+ ":\n" + ex.getMessage() + "\nThe ROM opens without them; saving will replace that file.");
		}
		roster = loaded;
		// Shared drawings copied between a character and the ROM (or another character) aren't edits in that data's
		// history, so both histories over it forget those bytes.
		roster.setSyncListener((target, ranges) -> {
			spriteModel.forgetBytes(target, ranges);
			model.forgetBytes(target, ranges);
		});
		model.setRom(rom);
		spriteModel.setRom(rom);
		limitSpriteTabs(null);
		sprites.romLoaded();
		animations.romChanged();
		characters.romChanged();
		hitBoxes.romChanged();
		selectScreen.romLoaded();
		maps.romLoaded();
		title.romLoaded();
		graphics.romLoaded();
		enemySprites.romLoaded();
		enemyStats.romLoaded();
		model.setOffset(REGIONS[0].start());
		prefs.put("lastRom", path.toString());
		fillEditingBox();
	}

	private boolean spritesActive() {
		Component c = tabs.getSelectedComponent();
		return c == sprites || c == animations || c == characters || c == selectScreen || c == hitBoxes;
	}

	private void afterStructuralChange() {
		sprites.romLoaded();
		animations.romChanged();
		selectScreen.romChanged();
		hitBoxes.romChanged();
		model.fireChanged();
	}

	private void sheetOnly(Runnable r) {
		if (spritesActive()) {
			status.setText("That command works on the Tile sheet tab. In the Sprites tab use the Export/Import PNG buttons.");
		} else {
			r.run();
		}
	}

	/**
	 * Ctrl+Z / Ctrl+Y: a tab with edits not yet applied undoes those; otherwise the ROM's history is undone (the
	 * sprite tabs' own, for the data being edited) and the tab reloads.
	 */
	private void undoRedo(boolean undo) {
		Component tab = tabs.getSelectedComponent();
		if (tab instanceof PendingEditor p && (p.hasPendingEdits() || (!undo && p.canRedo()))) {
			p.step(undo);
			return;
		}
		boolean sprite = spritesActive();
		EditorModel m = sprite ? spriteModel : model;
		if (undo) {
			m.undo();
		} else {
			m.redo();
		}
		if (sprite) {
			sprites.romChanged();
			animations.romChanged();
			characters.romChanged();
			selectScreen.romChanged();
			hitBoxes.romChanged();
		} else if (tab instanceof EditorTab t) {
			t.romChanged();
		}
	}

	public Path lastRom() {
		String p = prefs.get("lastRom", null);
		return p == null ? null : Path.of(p);
	}

	private void chooseRom() {
		if (!confirmDiscard()) {
			return;
		}
		JFileChooser fc = chooser("SNES ROM (*.sfc, *.smc)", "sfc", "smc");
		if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
			openRom(fc.getSelectedFile().toPath());
		}
	}

	private void save(boolean as) {
		Rom rom = model.rom();
		if (rom == null || !flushAll()) {
			return;
		}
		Path target = rom.patch();
		if (as) {
			JFileChooser fc = chooser("Patch (*.bps, *.ips)", "bps", "ips");
			fc.setSelectedFile(rom.patch().toFile());
			if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
				return;
			}
			target = withExtension(fc.getSelectedFile().toPath(), "bps", "ips");
		}
		try {
			rom.savePatch(target);
			roster.save(rom.path());
			String auto = target.equals(Rom.defaultPatch(rom.path()))
					? " (emulators that soft-patch apply it when they load " + rom.path().getFileName() + ")"
					: " (opening the ROM applies only " + Rom.defaultPatch(rom.path()).getFileName() + "; use Open patch... for this one)";
			status.setText("Saved the edits as " + target + auto + "; the ROM file is unchanged"
					+ (roster.isEmpty() ? "" : ". Added characters saved in " + Roster.file(rom.path()).getFileName()));
			model.fireChanged();
		} catch (IOException | RuntimeException ex) {
			error("Could not save the patch", ex);
		}
	}

	/**
	 * Writes every tab's pending edits into the ROM, and the added character being edited back into its copy, so a
	 * patch or exported ROM has all of them. Returns false if a tab couldn't write its edits.
	 */
	private boolean flushAll() {
		for (PendingEditor p : pendingEditors) {
			if (!p.flush()) {
				return false;
			}
		}
		if (editing != null) {
			roster.push(editing);
		}
		return true;
	}

	/** Applies a patch chosen by the user to the ROM as opened, replacing the edits in memory. */
	private void choosePatch() {
		Rom rom = model.rom();
		if (rom == null || !confirmDiscard()) {
			return;
		}
		JFileChooser fc = chooser("Patch (*.bps, *.ips)", "bps", "ips");
		if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		Path p = fc.getSelectedFile().toPath();
		try {
			Rom fresh = Rom.load(rom.path());
			fresh.applyPatch(p);
			Path keep = rom.path();
			reload(fresh);
			status.setText("Applied " + p + " to " + keep.getFileName() + "; Save patch writes to it");
		} catch (IOException | RuntimeException ex) {
			error("Could not apply the patch", ex);
		}
	}

	/** Writes a patched copy of the ROM to a new file; never the ROM being edited. */
	private void exportRom() {
		Rom rom = model.rom();
		if (rom == null || !flushAll()) {
			return;
		}
		JFileChooser fc = chooser("SNES ROM (*.sfc, *.smc)", "sfc", "smc");
		String n = rom.path().getFileName().toString();
		fc.setSelectedFile(rom.path().resolveSibling(n.replaceFirst("(\\.[^.]*)?$", " (edited)$1")).toFile());
		if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		Path target = withExtension(fc.getSelectedFile().toPath(), "sfc", "smc");
		try {
			rom.exportRom(target);
			status.setText("Wrote a patched copy to " + target + "; the ROM file is unchanged"
					+ (unsaved() ? " and the edits aren't saved to the patch yet" : ""));
		} catch (IOException | RuntimeException ex) {
			error("Could not export the ROM", ex);
		}
	}

	/** The path, with the first extension added if it has none of these. */
	private static Path withExtension(Path p, String... ext) {
		String n = p.getFileName().toString().toLowerCase();
		for (String e : ext) {
			if (n.endsWith("." + e)) {
				return p;
			}
		}
		return p.resolveSibling(p.getFileName() + "." + ext[0]);
	}

	private boolean confirmDiscard() {
		if (!unsaved()) {
			return true;
		}
		int r = JOptionPane.showConfirmDialog(this, "Save the changes to the patch first?", "Unsaved changes",
				JOptionPane.YES_NO_CANCEL_OPTION);
		if (r == JOptionPane.YES_OPTION) {
			save(false);
			return !unsaved();
		}
		return r == JOptionPane.NO_OPTION;
	}

	private void goToOffset() {
		String t = offsetField.getText().trim().replace("$", "").replace("0x", "");
		try {
			if (t.contains(":")) {
				String[] p = t.split(":");
				model.setOffset(Rom.fileOffset(Integer.parseInt(p[0], 16) << 16 | Integer.parseInt(p[1], 16)));
			} else {
				model.setOffset(Integer.parseInt(t, 16));
			}
			sheet.setTopRow(0);
		} catch (NumberFormatException ex) {
			status.setText("Enter a hex file offset (e.g. 050000) or a SNES address (e.g. 8A:8000)");
		}
	}

	// --- tile operations --------------------------------------------------------------------------------------

	private void transform(java.util.function.UnaryOperator<int[]> op) {
		if (model.rom() == null) {
			return;
		}
		Rectangle sel = model.selection();
		model.snapshot(sel);
		model.writeRegion(sel, op.apply(model.readRegion(sel)));
	}

	private void flip(boolean horizontal) {
		Rectangle sel = model.selection();
		int w = sel.width * 8, h = sel.height * 8;
		transform(px -> {
			int[] out = new int[px.length];
			for (int y = 0; y < h; y++) {
				for (int x = 0; x < w; x++) {
					int sx = horizontal ? w - 1 - x : x, sy = horizontal ? y : h - 1 - y;
					out[y * w + x] = px[sy * w + sx];
				}
			}
			return out;
		});
	}

	private void copy() {
		if (model.rom() == null) {
			return;
		}
		Rectangle sel = model.selection();
		clipboard = model.readRegion(sel);
		clipW = sel.width * 8;
		clipH = sel.height * 8;
		status.setText("Copied " + sel.width + "x" + sel.height + " tiles");
	}

	private void paste() {
		if (clipboard == null) {
			return;
		}
		Rectangle sel = model.selection();
		int w = sel.width * 8, h = sel.height * 8;
		transform(px -> {
			for (int y = 0; y < Math.min(h, clipH); y++) {
				for (int x = 0; x < Math.min(w, clipW); x++) {
					px[y * w + x] = clipboard[y * clipW + x];
				}
			}
			return px;
		});
	}

	private void exportPng() {
		if (model.rom() == null) {
			return;
		}
		Rectangle sel = model.selection();
		int w = sel.width * 8;
		int[] px = model.readRegion(sel);
		BufferedImage img = PngIO.image(w, sel.height * 8, model.colorCount(), this::sheetRgb, (x, y) -> px[y * w + x]);
		int off = Math.max(0, model.tileOffset(sel.x, sel.y));
		File f = PngIO.saveDialog(this, PngIO.folder(model.rom()), String.format("tiles_%06X_%dx%d.png", off, sel.width, sel.height));
		if (f == null) {
			return;
		}
		try {
			PngIO.write(img, f);
			status.setText("Exported " + f);
		} catch (IOException ex) {
			error("Could not export PNG", ex);
		}
	}

	/** Colour i of the tile sheet's palette; past its 16 colours (8 bits per pixel), black. */
	private int sheetRgb(int i) {
		return i < 16 ? model.palette().rgb(i) : 0;
	}

	private void importPng() {
		if (model.rom() == null) {
			return;
		}
		File f = PngIO.openDialog(this, PngIO.folder(model.rom()));
		if (f == null) {
			return;
		}
		try {
			BufferedImage img = PngIO.read(f);
			Rectangle sel = model.selection();
			int w = sel.width * 8, h = sel.height * 8;
			int count = model.colorCount();
			var colour = PngIO.colours(img, count, 0, Math.min(count, 16) - 1, this::sheetRgb);
			transform(px -> {
				for (int y = 0; y < Math.min(h, img.getHeight()); y++) {
					for (int x = 0; x < Math.min(w, img.getWidth()); x++) {
						px[y * w + x] = colour.applyAsInt(x, y);
					}
				}
				return px;
			});
			status.setText((PngIO.indexed(img) ? "Imported indexed PNG (colour indices kept)" : "Imported PNG (colours matched to palette)")
					+ (img.getWidth() != w || img.getHeight() != h
					? String.format("; image is %dx%d, selection is %dx%d", img.getWidth(), img.getHeight(), w, h) : ""));
		} catch (IOException ex) {
			error("Could not import PNG", ex);
		}
	}

	// --- palettes ---------------------------------------------------------------------------------------------

	private int paletteOffset() {
		try {
			return Integer.parseInt(paletteField.getText().trim().replace("$", ""), 16);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private void readPaletteFromRom(int delta) {
		if (model.rom() == null) {
			return;
		}
		int off = Math.clamp(paletteOffset() + delta, 0, model.rom().length() - 32);
		paletteField.setText(String.format("%06X", off));
		Palette p = new Palette();
		p.read(model.rom().data(), off);
		model.setPalette(p);
		status.setText(String.format("Palette read from file $%06X (SNES %s)", off, Rom.snesAddress(off)));
	}

	private void findNextPalette() {
		if (model.rom() == null) {
			return;
		}
		byte[] d = model.rom().data();
		for (int off = paletteOffset() + 2; off + 32 <= d.length; off += 2) {
			if (Palette.looksLikePalette(d, off)) {
				paletteField.setText(String.format("%06X", off));
				readPaletteFromRom(0);
				return;
			}
		}
		status.setText("No more palette-like data found");
	}

	private void writePaletteToRom() {
		if (model.rom() == null) {
			return;
		}
		int off = Math.clamp(paletteOffset(), 0, model.rom().length() - 32);
		int ok = JOptionPane.showConfirmDialog(this, String.format(
				"Overwrite 32 bytes at file $%06X (SNES %s) with this palette?%nOnly do this if that address really holds a palette.",
				off, Rom.snesAddress(off)), "Write palette", JOptionPane.OK_CANCEL_OPTION);
		if (ok == JOptionPane.OK_OPTION) {
			model.group(() -> {
				model.snapshotRanges(new int[]{off}, 32);
				model.palette().write(model.rom().data(), off);
			});
			model.romEdited();
		}
	}

	/**
	 * Accepts: 32 bytes (one SNES palette), 512 bytes (a full CGRAM dump, e.g. from an emulator debugger),
	 * other BGR555 binaries, or 48/768-byte RGB .pal files.
	 */
	private void loadPaletteFile() {
		JFileChooser fc = chooser("Palette / CGRAM dump (*.pal, *.bin, *.cgram)", "pal", "bin", "cgram", "dmp");
		if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		try {
			byte[] b = Files.readAllBytes(fc.getSelectedFile().toPath());
			Palette p = new Palette();
			if (b.length == 48 || b.length == 768) {
				int row = b.length == 768 ? askRow(16, 8) : 0;
				if (row < 0) {
					return;
				}
				for (int i = 0; i < 16; i++) {
					int o = (row * 16 + i) * 3;
					p.setBgr(i, Palette.rgbToBgr((b[o] & 255) << 16 | (b[o + 1] & 255) << 8 | (b[o + 2] & 255)));
				}
			} else {
				int rows = Math.max(1, b.length / 32);
				int row = rows > 1 ? askRow(rows, rows >= 16 ? 8 : 0) : 0;
				if (row < 0) {
					return;
				}
				p.read(b, row * 32);
			}
			model.setPalette(p);
		} catch (IOException ex) {
			error("Could not load palette", ex);
		}
	}

	private int askRow(int rows, int def) {
		Object[] options = new Object[rows];
		for (int i = 0; i < rows; i++) {
			options[i] = i + (rows == 16 && i >= 8 ? " (sprite palette " + (i - 8) + ")" : "");
		}
		Object pick = JOptionPane.showInputDialog(this, "Which 16-colour row?", "Palette row",
				JOptionPane.QUESTION_MESSAGE, null, options, options[Math.min(def, rows - 1)]);
		if (pick == null) {
			return -1;
		}
		for (int i = 0; i < rows; i++) {
			if (options[i].equals(pick)) {
				return i;
			}
		}
		return -1;
	}

	private void savePaletteFile() {
		JFileChooser fc = chooser("SNES palette, 32 bytes (*.pal)", "pal");
		if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
			return;
		}
		byte[] b = new byte[32];
		model.palette().write(b, 0);
		try {
			File f = fc.getSelectedFile();
			if (!f.getName().contains(".")) {
				f = new File(f.getPath() + ".pal");
			}
			Files.write(f.toPath(), b);
		} catch (IOException ex) {
			error("Could not save palette", ex);
		}
	}

	// --- misc -------------------------------------------------------------------------------------------------

	private JFileChooser chooser(String desc, String... ext) {
		JFileChooser fc = new JFileChooser(model.rom() == null ? null : model.rom().path().getParent().toFile());
		fc.setFileFilter(new FileNameExtensionFilter(desc, ext));
		return fc;
	}

	private void error(String what, Exception ex) {
		JOptionPane.showMessageDialog(this, what + ":\n" + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
	}

	private void showHelp() {
		JOptionPane.showMessageDialog(this, """
				Left: the ROM decoded as 8x8 SNES tiles. Drag to select a block of tiles.
				Right: zoomed editor for the selection. Left-click paints, right-click picks a colour.

				Region: jumps to areas of uncompressed 4bpp graphics found in this ROM.
				Other areas of the ROM are compressed and show as noise.
				Offset / -1 / +1 / tile: line the data up if it looks scrambled.
				Width and arrangement: how tiles are laid out. Sprite frames are stored as pieces,
				so try 16x16 block mode and different widths until a frame lines up.

				Colours: sprites in ROM carry no colours of their own. Use a preset, read 32 bytes from a
				ROM offset, or load a CGRAM dump (512 bytes) saved from an emulator's palette viewer
				while the character is on screen; pick rows 8-15 for sprite palettes.

				PNG export/import works on the selection. Indexed PNGs keep their colour numbers.
				The ROM file is never written. Save patch saves the edits as a BPS patch named like the ROM
				(name.bps beside name.sfc), which Mesen, Snes9x and bsnes apply when they load the ROM.
				Opening the ROM applies that patch again. Save patch as... can write IPS instead.
				Export patched ROM writes a patched copy to another file.
				""", "How to use", JOptionPane.INFORMATION_MESSAGE);
	}
}
