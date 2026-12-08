package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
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
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.List;
import java.util.function.Consumer;

/** Edits the turtles' attack hit boxes: which shape each attack uses, its timing, and the shapes themselves. */
public final class HitBoxPanel extends JPanel implements EditorTab {

	private final EditorModel model;
	private final JComboBox<TurtleSprites.Turtle> turtle = new JComboBox<>(TurtleSprites.Turtle.values());
	private final DefaultListModel<Integer> listModel = new DefaultListModel<>();
	private final JList<Integer> list = new JList<>(listModel);
	private final JSpinner type = spinner(1, 1, HitBoxes.CAPACITY);
	private final JSpinner windUp = spinner(0, 0, 255);
	private final JSpinner length = spinner(0, 0, 255);
	private final JSpinner forward = spinner(0, -128, 127);
	private final JSpinner up = spinner(0, -128, 127);
	private final JSpinner halfWidth = spinner(0, 0, 255);
	private final JSpinner height = spinner(0, 0, 255);
	private final JSpinner depth = spinner(0, 0, 255);
	private final JLabel typeTitle = new JLabel();
	private final JLabel users = new JLabel();
	private final Preview preview = new Preview();
	private final Timer timer;
	private List<AnimationScripts.Script> scripts = List.of();
	private boolean loading;
	private int tick;
	private Consumer<String> status = s -> {
	};

	public HitBoxPanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setCellRenderer((l, m, index, sel, focus) -> {
			String text = "Attack " + (m + 1);
			Rom rom = model.rom();
			if (rom != null && TurtleSprites.supports(rom)) {
				HitBoxes.Attack a = HitBoxes.attack(rom.data(), current(), m);
				text = String.format("Attack %d   type %d   script $%04X", m + 1, a.type(), a.script());
			}
			JLabel c = new JLabel(text);
			c.setOpaque(true);
			c.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
			c.setBackground(sel ? l.getSelectionBackground() : l.getBackground());
			c.setForeground(sel ? l.getSelectionForeground() : l.getForeground());
			return c;
		});
		for (int m = 0; m < HitBoxes.MOVES; m++) {
			listModel.addElement(m);
		}
		list.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				load();
			}
		});
		turtle.addActionListener(e -> {
			list.repaint();
			load();
		});
		type.addChangeListener(e -> {
			if (!loading) {
				loadType();
			}
		});
		for (JSpinner s : new JSpinner[]{windUp, length, forward, up, halfWidth, height, depth}) {
			s.addChangeListener(e -> preview.repaint());
		}

		JPanel left = new JPanel(new BorderLayout());
		left.add(turtle, BorderLayout.NORTH);
		left.add(new JScrollPane(list), BorderLayout.CENTER);
		left.setPreferredSize(new Dimension(300, 300));

		JPanel controls = new JPanel();
		controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
		controls.add(attackBox());
		controls.add(typeBox());
		for (java.awt.Component c : controls.getComponents()) {
			((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
		}
		JLabel help = new JLabel("<html><body style='width: 820px'><i>The game compares the hit box with the enemy's own box, so the real reach is a little "
				+ "longer than drawn. The preview shows the box once the hit appears (dashed before). Attacks not in the list "
				+ "use fixed types in the code: dash 2, special 3, jump 4. Each turtle's eight attacks are its combo hits and "
				+ "related attacks, in the game's order.</i></html>");
		help.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
		help.setAlignmentX(LEFT_ALIGNMENT);
		controls.add(help);

		JPanel right = new JPanel(new BorderLayout());
		right.add(preview, BorderLayout.CENTER);
		right.add(controls, BorderLayout.SOUTH);
		JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right);
		split.setDividerLocation(300);
		add(split, BorderLayout.CENTER);
		timer = new Timer(1000 / 60, e -> {
			tick++;
			preview.repaint();
		});
	}

	private static JSpinner spinner(int v, int min, int max) {
		return new JSpinner(new SpinnerNumberModel(v, min, max, 1));
	}

	private static JPanel titled(String title) {
		JPanel p = new JPanel();
		p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
		p.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(4, 4, 0, 4),
				BorderFactory.createTitledBorder(title)));
		return p;
	}

	private static void field(JPanel grid, String label, JSpinner s, String tip) {
		JLabel l = new JLabel(label);
		l.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 0));
		l.setToolTipText(tip);
		s.setPreferredSize(new Dimension(70, s.getPreferredSize().height));
		s.setToolTipText(tip);
		grid.add(l);
		grid.add(s);
	}

	private JPanel attackBox() {
		JPanel p = titled("This attack (this turtle only)");
		JPanel grid = new JPanel(new FlowLayout(FlowLayout.LEFT));
		field(grid, "Hit box type", type, "Which of the 27 shared hit box shapes this attack uses. Pick a type no other attack uses to change only this one.");
		field(grid, "Wind-up", windUp, "Video frames before the hit appears, minus one ($96E7).");
		field(grid, "Length", length, "Video frames the attack lasts before the turtle can act again ($9729).");
		p.add(grid);
		JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton apply = new JButton("Apply to ROM");
		apply.addActionListener(e -> applyAttack());
		r.add(apply);
		JButton own = new JButton("Give this attack its own hit box type");
		own.setToolTipText("Copies the current shape into a new type used only by this attack, so editing it changes nothing else.");
		own.addActionListener(e -> newType());
		r.add(own);
		p.add(r);
		return p;
	}

	private JPanel typeBox() {
		JPanel p = titled("Hit box shape (shared)");
		JPanel grid = new JPanel(new FlowLayout(FlowLayout.LEFT));
		grid.add(typeTitle);
		field(grid, "Forward", forward, "Pixels from the turtle to the box centre, in the direction it faces (negative = behind). Mirrored when facing left.");
		field(grid, "Up", up, "Pixels from the turtle's feet up to the top of the box.");
		field(grid, "Half-width", halfWidth, "Half the box's width, in pixels.");
		field(grid, "Height", height, "How far the box reaches down from its top, in pixels.");
		field(grid, "Depth", depth, "How far into or out of the screen it reaches (the walking plane), in pixels each way.");
		p.add(grid);
		JPanel r = new JPanel(new FlowLayout(FlowLayout.LEFT));
		JButton apply = new JButton("Apply to ROM");
		apply.addActionListener(e -> applyType());
		r.add(apply);
		p.add(r);
		JPanel u = new JPanel(new FlowLayout(FlowLayout.LEFT));
		u.add(users);
		p.add(u);
		return p;
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	public void setActive(boolean active) {
		if (active) {
			timer.start();
		} else {
			timer.stop();
		}
	}

	public void romChanged() {
		Rom rom = model.rom();
		scripts = rom != null && TurtleSprites.supports(rom) ? AnimationScripts.parse(rom.data()) : List.of();
		if (list.getSelectedIndex() < 0) {
			list.setSelectedIndex(0);
		} else {
			load();
		}
		list.repaint();
	}

	private TurtleSprites.Turtle current() {
		return (TurtleSprites.Turtle) turtle.getSelectedItem();
	}

	private boolean ready() {
		Rom rom = model.rom();
		return rom != null && TurtleSprites.supports(rom) && list.getSelectedIndex() >= 0;
	}

	private void load() {
		if (!ready()) {
			return;
		}
		HitBoxes.Attack a = HitBoxes.attack(model.rom().data(), current(), list.getSelectedIndex());
		loading = true;
		((SpinnerNumberModel) type.getModel()).setMaximum(HitBoxes.typeCount(model.rom().data()));
		type.setValue(Math.clamp(a.type(), 1, HitBoxes.typeCount(model.rom().data())));
		windUp.setValue(Math.clamp(a.windUp(), 0, 255));
		length.setValue(Math.clamp(a.length(), 0, 255));
		loading = false;
		loadType();
		tick = 0;
	}

	private void loadType() {
		if (!ready()) {
			return;
		}
		byte[] d = model.rom().data();
		int t = (Integer) type.getValue();
		HitBoxes.Box b = HitBoxes.box(d, t);
		forward.setValue(Math.clamp(b.forward(), -128, 127));
		up.setValue(Math.clamp(b.up(), -128, 127));
		halfWidth.setValue(b.halfWidth() & 0xFF);
		height.setValue(b.height());
		depth.setValue(b.depth());
		typeTitle.setText("Type " + t + ":");
		List<String> u = HitBoxes.users(d, t);
		users.setText("<html><body style='width: 640px'>Used by " + (u.isEmpty() ? "no turtle attack (code not decoded yet may still use it)"
				: String.join(", ", u)) + ". Changing it changes all of these.</html>");
		preview.repaint();
	}

	private void applyAttack() {
		if (!ready()) {
			return;
		}
		int m = list.getSelectedIndex();
		byte[] d = model.rom().data();
		int t = (Integer) type.getValue();
		if (!HitBoxes.usable(d, t)) {
			JOptionPane.showMessageDialog(this, "Hit box type " + t + " can't be used by these attacks: the game sizes its box elsewhere "
					+ "or gives it special behaviour.\nUse one of: " + HitBoxes.usableList(d) + ".");
			return;
		}
		model.snapshotRanges(HitBoxes.attackBytes(current(), m), 2);
		HitBoxes.writeAttack(d, current(), m, t, (Integer) windUp.getValue(), (Integer) length.getValue());
		model.romEdited();
		list.repaint();
		loadType();
		status.accept("Updated " + current() + " attack " + (m + 1));
	}

	private void applyType() {
		if (!ready()) {
			return;
		}
		int t = (Integer) type.getValue();
		int[][] bytes = HitBoxes.boxBytes(model.rom().data(), t);
		model.snapshotRanges(bytes[0], bytes[1]);
		HitBoxes.writeBox(model.rom().data(), t, currentBox());
		model.romEdited();
		loadType();
		status.accept("Updated hit box type " + t);
	}

	private void newType() {
		if (!ready()) {
			return;
		}
		byte[] d = model.rom().data();
		int m = list.getSelectedIndex();
		int source = HitBoxes.attack(d, current(), m).type();
		if (!HitBoxes.isMoved(d) && JOptionPane.showConfirmDialog(this, String.format(
				"The game has room for %d hit box types. To add more, the hit box tables move to free space in bank $00%n"
						+ "(room for %d) and the two routines that read them are patched. Undo (Ctrl+Z) reverses this.",
				HitBoxes.ORIGINAL_TYPES, HitBoxes.CAPACITY), "New hit box type", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
			return;
		}
		try {
			int[][] mv = HitBoxes.moveBytes();
			int[] slots = HitBoxes.attackBytes(current(), m);
			int[] offs = java.util.Arrays.copyOf(mv[0], mv[0].length + slots.length);
			int[] lens = java.util.Arrays.copyOf(mv[1], mv[1].length + slots.length);
			for (int i = 0; i < slots.length; i++) {
				offs[mv[0].length + i] = slots[i];
				lens[mv[1].length + i] = 2;
			}
			int[] n = new int[1];
			model.group(() -> {
				model.snapshotRanges(offs, lens);
				n[0] = HitBoxes.addType(d, source);
				HitBoxes.Attack a = HitBoxes.attack(d, current(), m);
				HitBoxes.writeAttack(d, current(), m, n[0], a.windUp(), a.length());
			});
			model.romEdited();
			list.repaint();
			load();
			status.accept(current() + " attack " + (m + 1) + " now has its own hit box type " + n[0] + " (a copy of type " + source + ")");
		} catch (IllegalStateException | IllegalArgumentException ex) {
			JOptionPane.showMessageDialog(this, ex.getMessage());
		}
	}

	private HitBoxes.Box currentBox() {
		return new HitBoxes.Box((Integer) forward.getValue(), (Integer) up.getValue(), (Integer) halfWidth.getValue(),
				(Integer) height.getValue(), (Integer) depth.getValue());
	}

	private final class Preview extends JComponent {
		Preview() {
			setPreferredSize(new Dimension(400, 300));
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(0x2B2B2B));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (!ready()) {
				return;
			}
			byte[] d = model.rom().data();
			HitBoxes.Attack a = HitBoxes.attack(d, current(), list.getSelectedIndex());
			int len = Math.max(1, (Integer) length.getValue());
			int t = tick % (len + 30);
			int scale = Math.max(1, Math.min(getWidth() / 200, getHeight() / 130));
			int ox = getWidth() / 2 - 20 * scale, oy = getHeight() * 3 / 4;
			g.setColor(new Color(0x404040));
			g.drawLine(0, oy, getWidth(), oy);

			AnimationScripts.Script s = null;
			for (AnimationScripts.Script c : scripts) {
				if (c.fileOffset() == Rom.fileOffset(0x010000 | a.script())) {
					s = c;
				}
			}
			if (s != null && s.frames().length > 0) {
				int step = Math.min(t, len) / (a.delay() + 1) % s.frames().length;
				int frame = s.frames()[step];
				FrameImage img = FrameImage.compose(d, TurtleSprites.frame(d, frame));
				Palette pal = TurtleSprites.turtlePalette(d, current());
				Palette fx = TurtleSprites.effectsPalette(d);
				for (int i = 0; i < img.color.length; i++) {
					int v = img.color[i];
					if (v <= 0) {
						continue;
					}
					int x = i % img.width - img.originX, y = i / img.width - img.originY;
					g.setColor(new Color(img.palette[i] == 2 ? fx.rgb(v) : pal.rgb(v)));
					g.fillRect(ox + x * scale, oy + y * scale, scale, scale);
				}
			}

			HitBoxes.Box b = currentBox();
			int x0 = ox + (b.forward() - b.halfWidth()) * scale, y0 = oy - b.up() * scale;
			int w = 2 * b.halfWidth() * scale, h = b.height() * scale;
			boolean live = t > (Integer) windUp.getValue() && t <= len;
			g.setColor(new Color(255, 60, 60, live ? 70 : 0));
			g.fillRect(x0, y0, w, h);
			g.setColor(new Color(255, 80, 80));
			g.setStroke(live ? new BasicStroke(2) : new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{4, 4}, 0));
			g.drawRect(x0, y0, w, h);
			g.setStroke(new BasicStroke(1));
			g.setColor(Color.LIGHT_GRAY);
			g.drawString(String.format("frame %d of %d%s   depth ±%d", Math.min(t, len), len, t > len ? " (pause)" : live ? "  HIT ACTIVE" : "",
					b.depth()), 10, 20);
		}
	}

	/** Shows {@code t}'s entries (used when switching to an added character in that turtle's slot). */
	/** Offers only {@code slot} while an added character in that slot is edited; null offers all four turtles. */
	public void limitTo(TurtleSprites.Turtle slot) {
		EditorTab.setItems(turtle, EditorTab.turtles(slot));
	}
}
