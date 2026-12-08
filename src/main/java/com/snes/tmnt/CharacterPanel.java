package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.util.List;
import java.util.function.Consumer;

/** Characters: the roster of added characters, ROM expansion, separating a turtle's graphics, weapons, stats, names. */
public final class CharacterPanel extends JPanel implements EditorTab {

	/** The window's side of the roster: which character every tab is editing. */
	public interface RosterHost {
		Roster roster();

		/** The added character being edited, or null for the ROM (the four turtles). */
		Roster.Member editing();

		/** Makes every tab edit {@code m} (null: the ROM). */
		void edit(Roster.Member m);

		/** Call after adding, renaming or removing a character. */
		void rosterChanged(Roster.Member removed);
	}

	private final EditorModel model;
	/** Fits the viewport's width, so long text wraps and grids shrink instead of scrolling sideways. */
	private final JPanel content = new WidthTrackingPanel();
	private final Runnable afterStructuralChange;
	private Consumer<String> status = s -> {
	};
	private RosterHost host;

	public CharacterPanel(EditorModel model, Runnable afterStructuralChange) {
		super(new BorderLayout());
		this.model = model;
		this.afterStructuralChange = afterStructuralChange;
		content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
		add(new JScrollPane(content), BorderLayout.CENTER);
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	public void setRosterHost(RosterHost host) {
		this.host = host;
	}

	/** True if {@code t}'s rows are shown: all four for the ROM, only the slot's while editing an added character. */
	private boolean visible(TurtleSprites.Turtle t) {
		Roster.Member m = host == null ? null : host.editing();
		return m == null || m.slot() == t;
	}

	private TurtleSprites.Turtle[] visibleTurtles() {
		return java.util.Arrays.stream(TurtleSprites.Turtle.values()).filter(this::visible).toArray(TurtleSprites.Turtle[]::new);
	}

	public void romChanged() {
		content.removeAll();
		Rom rom = model.rom();
		if (rom == null || !TurtleSprites.supports(rom)) {
			content.add(new JLabel("  Open the Turtles in Time (USA) ROM."));
			revalidate();
			repaint();
			return;
		}
		if (host != null) {
			content.add(rosterBox());
		}
		content.add(expansionBox(rom));
		content.add(slotsBox(rom));
		content.add(weaponsBox(rom));
		content.add(statsBox(rom));
		content.add(namesBox(rom));
		content.add(laterBox());
		content.add(Box.createVerticalGlue());
		revalidate();
		repaint();
	}

	private JPanel box(String title) {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(6, 6, 0, 6),
				BorderFactory.createTitledBorder(title)));
		p.setAlignmentX(LEFT_ALIGNMENT);
		return p;
	}

	private static JPanel row() {
		JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT));
		r.setAlignmentX(LEFT_ALIGNMENT);
		return r;
	}

	private JPanel expansionBox(Rom rom) {
		JPanel p = box("ROM space");
		JPanel r = row();
		if (Expansion.isExpanded(rom)) {
			r.add(new JLabel(String.format("Expanded to 2 MiB. %,d bytes free for graphics; %d bytes free in bank $08 for new piece layouts.",
					Expansion.bytesFree(rom), Expansion.bank08BytesFree(rom))));
		} else {
			r.add(new JLabel("The ROM is 1 MiB and nearly full. Separate graphics and new pieces need it expanded to 2 MiB."));
			JButton b = new JButton("Expand to 2 MiB");
			b.addActionListener(e -> structural("Expand the ROM to 2 MiB?", () -> {
				Expansion.expand(rom);
				status.accept("ROM expanded to 2 MiB");
			}));
			r.add(b);
		}
		p.add(r);
		return p;
	}

	private JPanel slotsBox(Rom rom) {
		JPanel p = box("Playable characters");
		JPanel info = row();
		info.add(new JLabel("<html><body style='width: 820px'>All four slots draw some frames from the same graphics (for example, the standing pose). "
				+ "To turn a slot into a new character, first give it its own graphics, then redraw its frames in the Sprites tab, "
				+ "recolour it, and rename it below.</html>"));
		p.add(info);
		byte[] d = rom.data();
		for (TurtleSprites.Turtle t : visibleTurtles()) {
			JPanel r = row();
			int shared = CharacterTools.sharedChunkCount(d, t);
			int added = FrameTables.framesOf(d, t).size() - (t.lastFrame - t.firstFrame + 1);
			r.add(new JLabel(String.format("%-13s frames %d-%d%s: ", t, t.firstFrame, t.lastFrame,
					added > 0 ? " + " + added + " added" : "")));
			r.add(new JLabel(shared == 0 ? "has its own graphics" : shared + " frames share graphics with other turtles"));
			if (shared > 0) {
				JButton b = new JButton("Give " + t + " own graphics");
				b.addActionListener(e -> structural(String.format(
						"Copy the graphics %s shares with the other turtles into the expanded ROM?%n"
								+ "The ROM is expanded to 2 MiB first if needed. This can't be undone; use Save As to keep the original.", t), () -> {
					int n = CharacterTools.giveOwnGraphics(rom, t);
					status.accept(t + " now has its own graphics (" + n + " tile blocks copied)");
				}));
				r.add(b);
			}
			p.add(r);
		}
		JPanel note = row();
		note.add(new JLabel("<html><body style='width: 820px'><i>A few generic frames (shell spin, being thrown: 9-12, 102-105) are numbered in Leonardo's range "
				+ "and used by everyone.</i></html>"));
		p.add(note);
		return p;
	}

	private JPanel weaponsBox(Rom rom) {
		JPanel p = box("Weapons");
		JPanel info = row();
		info.add(new JLabel("<html><body style='width: 820px'>To redraw a weapon, use the Sprites tab: the <i>frames with a weapon</i> filter and <b>Paint: weapon only</b> "
				+ "work where the weapon is drawn separately from the body (poses all turtles share). In a turtle's own poses "
				+ "(standing, walking, its attacks) the weapon is part of the drawing, so paint the whole frame. "
				+ "Weapon colours share the palette with the body: blades and sai use the greys (12-14); nunchucks and bo the shell browns (5-8).<br><br>"
				+ "To give a turtle another turtle's weapon, it takes on that turtle's animations and poses, coloured with its own palette. "
				+ "It also takes that turtle's attack reach, hit sounds, special attack and throw range. "
				+ "Its health, stats and name stay its own.</html>"));
		p.add(info);
		TurtleSprites.Turtle[] turtles = TurtleSprites.Turtle.values();
		for (TurtleSprites.Turtle to : visibleTurtles()) {
			JPanel r = row();
			r.add(new JLabel("Give " + to + " the weapon and moves of "));
			javax.swing.JComboBox<TurtleSprites.Turtle> from = new javax.swing.JComboBox<>();
			from.setPrototypeDisplayValue(TurtleSprites.Turtle.MICHELANGELO);
			for (TurtleSprites.Turtle t : turtles) {
				if (t != to) {
					from.addItem(t);
				}
			}
			r.add(from);
			JButton b = new JButton("Apply");
			b.addActionListener(e -> {
				TurtleSprites.Turtle src = (TurtleSprites.Turtle) from.getSelectedItem();
				byte[] d = model.rom().data();
				List<Movesets.Group> groups = Movesets.groups(d);
				if (JOptionPane.showConfirmDialog(this, String.format(
						"%s will use %s's animations and poses (%d table entries), coloured with %s's palette.%n"
								+ "%s's own frames stay in the ROM but are no longer used.%n%n"
								+ "Undo (Ctrl+Z) reverses this. To switch back later, keep a copy of the ROM (Save As).",
						to, src, groups.size(), to, to), "Weapon and moves", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
					return;
				}
				model.snapshotRanges(Movesets.touched(groups, to), 2);
				Movesets.copy(d, groups, src, to);
				model.romEdited();
				afterStructuralChange.run();
				romChanged();
				status.accept(to + " now has " + src + "'s weapon and moves");
			});
			r.add(b);
			p.add(r);
		}
		return p;
	}

	/** The manual's five power ratings (pages 10-13), each as the numbers the game uses. */
	private JPanel statsBox(Rom rom) {
		JPanel p = box("Power ratings");
		JPanel info = row();
		info.add(new JLabel("<html><body style='width: 820px'>The manual rates each turtle from 1 to 8 for normal attack, rush attack, "
				+ "special technique, defense and speed. These are the numbers behind those ratings. Damage is what one hit takes off an "
				+ "enemy's health (the stage 1 Foot Soldier has 16). Hover a row for what it is. "
				+ "Animation speeds are edited per move in the Animations tab, and reach in the Hit boxes tab.</html>"));
		p.add(info);
		TurtleSprites.Turtle[] turtles = visibleTurtles();
		byte[] d = rom.data();

		JPanel normal = category(turtles, "Normal attack", Power.MANUAL_NORMAL);
		moveRows(normal, turtles, d, Power.NORMAL);
		p.add(normal);

		JPanel rush = category(turtles, "Rush attack", Power.MANUAL_RUSH);
		moveRows(rush, turtles, d, Power.RUSH);
		p.add(rush);

		JPanel special = category(turtles, "Special technique", Power.MANUAL_SPECIAL);
		moveRows(special, turtles, d, Power.SPECIAL);
		statRow(special, turtles, d, CharacterStats.STATS.get(1));
		p.add(special);

		JPanel defense = category(turtles, "Defense", Power.MANUAL_DEFENSE);
		statRow(defense, turtles, d, CharacterStats.STATS.get(0));
		statRow(defense, turtles, d, CharacterStats.STATS.get(2));
		takenRow(defense, turtles, d);
		p.add(defense);

		JPanel speed = category(turtles, "Speed", Power.MANUAL_SPEED);
		speedRow(speed, turtles, d);
		p.add(speed);

		JPanel other = category(turtles, "Other attacks (not identified yet)", null);
		moveRows(other, turtles, d, Power.OTHER);
		p.add(other);

		JPanel note = row();
		note.add(new JLabel("<html><body style='width: 820px'><i>Defense: in the game every turtle takes the same damage from a hit, so the "
				+ "manual's defense rating is max health (16 per point) and landing damage; damage taken is the editor's addition. "
				+ "Dashing is 3 pixels per frame for every turtle ($01:94D3).</i></html>"));
		p.add(note);
		return p;
	}

	/** A sub-box with a header row (turtle names) and the manual's ratings, if any; rows go in its grid. */
	private JPanel category(TurtleSprites.Turtle[] turtles, String title, int[] manual) {
		JPanel grid = new JPanel(new GridLayout(0, turtles.length + 2, 6, 4));
		grid.setAlignmentX(LEFT_ALIGNMENT);
		grid.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0),
				BorderFactory.createTitledBorder(title)));
		grid.add(new JLabel());
		for (TurtleSprites.Turtle t : turtles) {
			grid.add(new JLabel(t.toString()));
		}
		grid.add(new JLabel());
		if (manual != null) {
			JLabel l = new JLabel("Manual's rating (1-8)");
			l.setToolTipText("The bar in the manual's power rating chart, pages 10-13. For reference only: the game doesn't store it.");
			grid.add(l);
			for (TurtleSprites.Turtle t : turtles) {
				grid.add(new JLabel("<html><i>" + manual[t.ordinal()] + "</i></html>"));
			}
			grid.add(new JLabel());
		}
		return grid;
	}

	private void moveRows(JPanel grid, TurtleSprites.Turtle[] turtles, byte[] d, List<Power.Move> moves) {
		for (Power.Move m : moves) {
			int[] values = new int[turtles.length];
			for (TurtleSprites.Turtle t : turtles) {
				values[idx(turtles, t)] = Power.damage(d, m, t);
			}
			String help = String.format("%s Damage table $01:%04X, move base $%02X.", m.help(), Power.DAMAGE, m.base());
			intRow(grid, turtles, m.label() + " damage", help, values, 0, 255, (data, t, v) -> {
				model.snapshotRanges(new int[]{m.fileOffset(t)}, 1);
				Power.setDamage(data, m, t, v);
			});
		}
	}

	private void statRow(JPanel grid, TurtleSprites.Turtle[] turtles, byte[] d, CharacterStats.Stat s) {
		int[] values = new int[turtles.length];
		for (TurtleSprites.Turtle t : turtles) {
			values[idx(turtles, t)] = Math.clamp(CharacterStats.read(d, s, t), s.min(), s.max());
		}
		intRow(grid, turtles, s.label(), s.help(), values, s.min(), s.max(), (data, t, v) -> {
			model.snapshotRanges(CharacterStats.touched(s, t), 2);
			CharacterStats.write(data, s, t, v);
		});
	}

	private interface Writer {
		void write(byte[] data, TurtleSprites.Turtle t, int value);
	}

	private void intRow(JPanel grid, TurtleSprites.Turtle[] turtles, String label, String help, int[] values, int min, int max, Writer w) {
		JLabel name = new JLabel(label);
		name.setToolTipText(help);
		grid.add(name);
		JSpinner[] spinners = new JSpinner[turtles.length];
		for (int i = 0; i < turtles.length; i++) {
			spinners[i] = new JSpinner(new SpinnerNumberModel(values[i], min, max, 1));
			spinners[i].setToolTipText(help);
			grid.add(spinners[i]);
		}
		JButton b = new JButton("Apply");
		b.addActionListener(e -> {
			byte[] data = model.rom().data();
			if (!model.group(() -> {
				for (TurtleSprites.Turtle t : turtles) {
					w.write(data, t, (Integer) spinners[idx(turtles, t)].getValue());
				}
			})) {
				status.accept("No change to " + label.toLowerCase());
				return;
			}
			model.romEdited();
			status.accept("Updated " + label.toLowerCase());
		});
		grid.add(b);
	}

	private void takenRow(JPanel grid, TurtleSprites.Turtle[] turtles, byte[] d) {
		String help = "<html>Multiplies the damage this turtle takes from every hit, in steps of 1/16 (rounded to the nearest point): "
				+ "0.5 halves it, 0 makes the turtle invulnerable, 1 is the game's own.<br>The game has no such setting; the first change "
				+ "routes the health loss ($00:DD06, and the quarter-damage case at $00:CAA0) through a helper in bank $00 ($00:FF00). "
				+ "Landing damage isn't multiplied.</html>";
		JLabel name = new JLabel("Damage taken (×)");
		name.setToolTipText(help);
		grid.add(name);
		double max = Power.MAX_TAKEN / (double) Power.TAKEN_ONE;
		JSpinner[] spinners = new JSpinner[turtles.length];
		for (int i = 0; i < turtles.length; i++) {
			double v = Power.damageTaken(d, turtles[i]) / (double) Power.TAKEN_ONE;
			spinners[i] = new JSpinner(new SpinnerNumberModel(v, 0.0, max, 1.0 / Power.TAKEN_ONE));
			spinners[i].setEditor(new JSpinner.NumberEditor(spinners[i], "0.00##"));
			spinners[i].setToolTipText(help);
			grid.add(spinners[i]);
		}
		JButton b = new JButton("Apply");
		b.addActionListener(e -> {
			byte[] data = model.rom().data();
			int[][] bytes = Power.takenBytes();
			try {
				if (!model.group(() -> {
					model.snapshotRanges(bytes[0], bytes[1]);
					for (TurtleSprites.Turtle t : turtles) {
						int m = (int) Math.round(((Number) spinners[idx(turtles, t)].getValue()).doubleValue() * Power.TAKEN_ONE);
						if (m != Power.damageTaken(data, t)) {
							Power.setDamageTaken(data, t, m);
						}
					}
				})) {
					status.accept("No change to damage taken");
					return;
				}
			} catch (IllegalStateException | IllegalArgumentException ex) {
				JOptionPane.showMessageDialog(this, ex.getMessage());
				return;
			}
			model.romEdited();
			status.accept("Updated damage taken");
		});
		grid.add(b);
	}

	private void speedRow(JPanel grid, TurtleSprites.Turtle[] turtles, byte[] d) {
		String help = "<html>Pixels per frame walking left or right (diagonals are about 0.71 of it). The game uses 1.25 (Donatello), "
				+ "1.5 (Leonardo, Michelangelo) and 2.25 (Raphael).<br>The first change replaces the walking routine ($00:ACBD) "
				+ "with one in bank $00 ($00:FE00) that has a speed for each turtle. When $82 is 2 or 7 (probably the surfing "
				+ "stages, 3 and 8) every turtle uses the surfing speed instead.</html>";
		JLabel name = new JLabel("Walking speed (px/frame)");
		name.setToolTipText(help);
		grid.add(name);
		double min = Power.MIN_SPEED / 256.0, max = Power.MAX_SPEED / 256.0;
		JSpinner[] spinners = new JSpinner[turtles.length];
		for (int i = 0; i < turtles.length; i++) {
			double v = Math.clamp(Power.walkSpeed(d, turtles[i]) / 256.0, min, max);
			spinners[i] = new JSpinner(new SpinnerNumberModel(v, min, max, 0.0625));
			spinners[i].setEditor(new JSpinner.NumberEditor(spinners[i], "0.00##"));
			spinners[i].setToolTipText(help);
			grid.add(spinners[i]);
		}
		JButton b = new JButton("Apply");
		b.addActionListener(e -> {
			byte[] data = model.rom().data();
			int[][] bytes = Power.walkBytes();
			try {
				model.snapshotRanges(bytes[0], bytes[1]);
				for (TurtleSprites.Turtle t : turtles) {
					int s = (int) Math.round(((Number) spinners[idx(turtles, t)].getValue()).doubleValue() * 256);
					if (s != Power.walkSpeed(data, t)) {
						Power.setWalkSpeed(data, t, s);
					}
				}
			} catch (IllegalStateException | IllegalArgumentException ex) {
				JOptionPane.showMessageDialog(this, ex.getMessage());
				return;
			}
			model.romEdited();
			status.accept("Updated walking speed");
		});
		grid.add(b);
		if (turtles.length == TurtleSprites.Turtle.values().length) {
			JLabel surf = new JLabel("Surfing speed? (everyone)");
			String surfHelp = "<html>Speed for every turtle when $82 is 2 or 7, probably the surfing stages (3 and 8; not checked in the "
					+ "game). The game uses Raphael's walking speed there (2.25); once walking speeds are changed it keeps its own.</html>";
			surf.setToolTipText(surfHelp);
			grid.add(surf);
			JSpinner sp = new JSpinner(new SpinnerNumberModel(Math.clamp(Power.walkSpeed(d, null) / 256.0, min, max), min, max, 0.0625));
			sp.setEditor(new JSpinner.NumberEditor(sp, "0.00##"));
			sp.setToolTipText(surfHelp);
			grid.add(sp);
			for (int i = 1; i < turtles.length; i++) {
				grid.add(new JLabel());
			}
			JButton sb = new JButton("Apply");
			sb.addActionListener(e -> {
				byte[] data = model.rom().data();
				int[][] bytes = Power.walkBytes();
				try {
					model.snapshotRanges(bytes[0], bytes[1]);
					Power.setWalkSpeed(data, null, (int) Math.round(((Number) sp.getValue()).doubleValue() * 256));
				} catch (IllegalStateException | IllegalArgumentException ex) {
					JOptionPane.showMessageDialog(this, ex.getMessage());
					return;
				}
				model.romEdited();
				status.accept("Updated surfing speed");
			});
			grid.add(sb);
		}
	}

	private JPanel namesBox(Rom rom) {
		JPanel p = box("Names");
		List<Names.Name> names = Names.read(rom.data());
		JPanel grid = new JPanel(new GridLayout(0, 3, 6, 4));
		grid.setAlignmentX(LEFT_ALIGNMENT);
		for (int i = 0; i < names.size(); i++) {
			Names.Name n = names.get(i);
			if (!visible(TurtleSprites.Turtle.values()[i % 4])) {
				continue;
			}
			JTextField f = new JTextField(n.text().trim(), n.maxLength() + 2);
			JButton b = new JButton("Apply");
			b.addActionListener(e -> {
				try {
					model.group(() -> {
						model.snapshotRanges(new int[]{n.fileOffset()}, n.maxLength());
						Names.write(model.rom().data(), n, f.getText());
					});
					model.romEdited();
					status.accept("Renamed " + n.label() + " to " + f.getText().toUpperCase());
				} catch (IllegalArgumentException ex) {
					JOptionPane.showMessageDialog(this, ex.getMessage());
				}
			});
			grid.add(new JLabel(String.format("%s (max %d)", n.label(), n.maxLength())));
			grid.add(f);
			grid.add(b);
		}
		p.add(grid);
		return p;
	}

	private static int idx(TurtleSprites.Turtle[] a, TurtleSprites.Turtle t) {
		return java.util.Arrays.asList(a).indexOf(t);
	}

	// --- roster -----------------------------------------------------------------------------------------------

	private JPanel rosterBox() {
		Roster roster = host.roster();
		Roster.Member editing = host.editing();
		JPanel p = box("Characters");
		JPanel info = row();
		info.add(new JLabel("<html><body style='width: 820px'>Add characters alongside the four turtles: a <b>new turtle</b> that shares a "
				+ "turtle's body drawings (source sprites), a character that <b>shares a source</b> with another added character, "
				+ "or a <b>unique</b> character. Click <b>Edit</b> and every tab (Sprites, Animations, Characters, Hit boxes, "
				+ "Select screen) edits that character, in the slot of the turtle it was made from.<br><br>"
				+ "<i>Added characters aren't in the ROM yet: they're saved with File &gt; Save in <b>"
				+ Roster.file(roster.rom().path()).getFileName() + "</b> next to the ROM, and playing the ROM still shows the four "
				+ "turtles.</i></html>"));
		p.add(info);

		JPanel grid = new JPanel(new java.awt.GridBagLayout());
		grid.setAlignmentX(LEFT_ALIGNMENT);
		java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
		c.anchor = java.awt.GridBagConstraints.WEST;
		c.insets = new java.awt.Insets(2, 8, 2, 8);
		c.gridy = 0;
		for (String h : new String[]{"Character", "Kind", "Slot", "Source sprites", ""}) {
			grid.add(new JLabel("<html><b>" + h + "</b></html>"), c);
		}
		for (TurtleSprites.Turtle t : TurtleSprites.Turtle.values()) {
			c.gridy++;
			grid.add(new JLabel(t.label()), c);
			grid.add(new JLabel("Turtle (in the ROM)"), c);
			grid.add(new JLabel(t.label()), c);
			grid.add(new JLabel("shared between the turtles"), c);
			grid.add(editButton(null, editing == null, "Edit the four turtles"), c);
		}
		for (Roster.Member m : roster.members()) {
			c.gridy++;
			grid.add(new JLabel("<html><b>" + m.name() + "</b></html>"), c);
			grid.add(new JLabel(m.kind() + ", from " + m.origin()), c);
			grid.add(new JLabel(m.slot().label()), c);
			String with = roster.sharesWith(m);
			grid.add(new JLabel(with == null ? "all its own" : roster.sharedCount(m) + " shared with " + with), c);
			JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
			buttons.add(editButton(m, editing == m, "Edit " + m.name()));
			JButton rename = new JButton("Rename");
			rename.addActionListener(e -> {
				String n = (String) JOptionPane.showInputDialog(this, "New name for " + m.name() + ":", "Rename",
						JOptionPane.PLAIN_MESSAGE, null, null, m.name());
				if (n != null) {
					try {
						roster.rename(m, n);
						host.rosterChanged(null);
						status.accept("Renamed to " + m.name());
					} catch (IllegalArgumentException ex) {
						JOptionPane.showMessageDialog(this, ex.getMessage());
					}
				}
			});
			buttons.add(rename);
			JButton remove = new JButton("Remove");
			remove.addActionListener(e -> {
				if (!roster.dependents(m).isEmpty()) {
					JOptionPane.showMessageDialog(this, roster.dependents(m).getFirst().name() + " shares " + m.name()
							+ "'s source sprites. Remove it first.");
					return;
				}
				if (JOptionPane.showConfirmDialog(this, "Remove " + m.name() + " and all its edits?\nThis can't be undone "
						+ "(the saved roster changes on the next Save).", "Remove character", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
					roster.remove(m);
					host.rosterChanged(m);
					status.accept("Removed " + m.name());
				}
			});
			buttons.add(remove);
			grid.add(buttons, c);
		}
		JPanel gridRow = row();
		gridRow.add(grid);
		p.add(gridRow);
		JPanel add = row();
		JButton b = new JButton("Add character...");
		b.addActionListener(e -> addCharacter());
		add.add(b);
		if (editing != null) {
			add.add(new JLabel("<html>Editing <b>" + editing.name() + "</b>: the sections below are " + editing.name()
					+ "'s, in " + editing.slot().label() + "'s slot.</html>"));
		}
		p.add(add);
		return p;
	}

	private JButton editButton(Roster.Member m, boolean current, String tip) {
		JButton b = new JButton(current ? "Editing" : "Edit");
		b.setEnabled(!current);
		b.setToolTipText(tip);
		b.addActionListener(e -> host.edit(m));
		return b;
	}

	private void addCharacter() {
		Roster roster = host.roster();
		JPanel form = new JPanel(new java.awt.GridBagLayout());
		java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
		c.anchor = java.awt.GridBagConstraints.WEST;
		c.fill = java.awt.GridBagConstraints.HORIZONTAL;
		c.insets = new java.awt.Insets(3, 3, 3, 3);
		javax.swing.ButtonGroup g = new javax.swing.ButtonGroup();
		javax.swing.JRadioButton[] kinds = new javax.swing.JRadioButton[Roster.Kind.values().length];
		c.gridy = 0;
		c.gridwidth = 2;
		form.add(new JLabel("Kind of character:"), c);
		for (Roster.Kind k : Roster.Kind.values()) {
			javax.swing.JRadioButton r = new javax.swing.JRadioButton("<html><b>" + k.label + "</b>: " + k.help + "</html>");
			r.setPreferredSize(new java.awt.Dimension(560, r.getPreferredSize().height * 2));
			kinds[k.ordinal()] = r;
			g.add(r);
			c.gridy++;
			form.add(r, c);
		}
		boolean anyAdded = !roster.isEmpty();
		kinds[Roster.Kind.SHARES_SOURCE.ordinal()].setEnabled(anyAdded);
		if (!anyAdded) {
			kinds[Roster.Kind.SHARES_SOURCE.ordinal()].setToolTipText("Add a new turtle or unique character first");
		}
		kinds[0].setSelected(true);
		c.gridwidth = 1;
		c.gridy++;
		form.add(new JLabel("Name:"), c);
		JTextField name = new JTextField("NEW TURTLE", 16);
		form.add(name, c);
		c.gridy++;
		JLabel fromLabel = new JLabel("Made from:");
		form.add(fromLabel, c);
		javax.swing.JComboBox<Object> from = new javax.swing.JComboBox<>();
		form.add(from, c);
		c.gridy++;
		c.gridwidth = 2;
		JLabel note = new JLabel();
		form.add(note, c);
		Runnable fill = () -> {
			Roster.Kind k = selected(kinds);
			from.removeAllItems();
			if (k != Roster.Kind.SHARES_SOURCE) {
				for (TurtleSprites.Turtle t : TurtleSprites.Turtle.values()) {
					from.addItem(t.label());
				}
			}
			if (k != Roster.Kind.NEW_TURTLE) {
				roster.members().forEach(from::addItem);
			}
			fromLabel.setText(k == Roster.Kind.SHARES_SOURCE ? "Shares the source of:" : "Made from:");
			note.setText("<html><body style='width: 540px'><i>" + switch (k) {
				case NEW_TURTLE -> "It starts with the turtle's colours, weapon, moves, stats and portrait; recolour it and redraw its weapon.";
				case SHARES_SOURCE -> "Painting a body drawing in either character changes both (and every character sharing it).";
				case UNIQUE -> "Copies every drawing, so you can redraw it completely without changing anyone else.";
			} + " It takes the slot of the turtle it's made from.</i></html>");
		};
		for (javax.swing.JRadioButton r : kinds) {
			r.addActionListener(e -> fill.run());
		}
		fill.run();
		if (JOptionPane.showConfirmDialog(this, form, "Add character", JOptionPane.OK_CANCEL_OPTION,
				JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
			return;
		}
		try {
			Object src = from.getSelectedItem();
			Roster.Member base = src instanceof Roster.Member m ? m : null;
			TurtleSprites.Turtle turtle = base != null ? base.slot() : java.util.Arrays.stream(TurtleSprites.Turtle.values())
					.filter(t -> t.label().equals(src)).findFirst().orElseThrow();
			host.edit(null);
			Roster.Member m = roster.add(name.getText(), selected(kinds), turtle, base);
			host.rosterChanged(null);
			host.edit(m);
			status.accept("Added " + m.name() + ". Every tab now edits " + m.name() + ", in " + m.slot().label() + "'s slot.");
		} catch (RuntimeException ex) {
			JOptionPane.showMessageDialog(this, ex.getMessage());
		}
	}

	private static Roster.Kind selected(javax.swing.JRadioButton[] kinds) {
		for (int i = 0; i < kinds.length; i++) {
			if (kinds[i].isSelected()) {
				return Roster.Kind.values()[i];
			}
		}
		return Roster.Kind.NEW_TURTLE;
	}

	private JPanel laterBox() {
		JPanel p = box("Not yet available");
		JPanel r = row();
		r.add(new JLabel("<html><body style='width: 820px'>Putting added characters into the ROM, so they can be picked on the select screen, "
				+ "is the next stage. It needs more of the game's code decoded. Portraits are edited in the Select screen tab.</html>"));
		p.add(r);
		return p;
	}

	private static final class WidthTrackingPanel extends JPanel implements javax.swing.Scrollable {
		@Override
		public java.awt.Dimension getPreferredScrollableViewportSize() {
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
			return r.height;
		}

		@Override
		public boolean getScrollableTracksViewportWidth() {
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight() {
			return false;
		}
	}

	private void structural(String question, Runnable action) {
		if (JOptionPane.showConfirmDialog(this, question, "Confirm", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
			return;
		}
		try {
			action.run();
			model.romEdited();
			afterStructuralChange.run();
			romChanged();
		} catch (RuntimeException ex) {
			JOptionPane.showMessageDialog(this, ex.getMessage());
		}
	}
}
