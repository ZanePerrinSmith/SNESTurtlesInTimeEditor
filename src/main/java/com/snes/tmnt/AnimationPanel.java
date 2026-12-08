package com.snes.tmnt;

import javax.swing.BorderFactory;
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
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Lists the turtles' animation scripts, plays them, and edits their frame lists and speed. */
public final class AnimationPanel extends JPanel implements EditorTab {

	private final EditorModel model;
	private final DefaultListModel<AnimationScripts.Script> listModel = new DefaultListModel<>();
	private final JList<AnimationScripts.Script> list = new JList<>(listModel);
	private final JComboBox<Object> filter = new JComboBox<>();
	private final JTextField framesField = new JTextField(30);
	private final JSpinner delaySpinner = new JSpinner(new SpinnerNumberModel(4, 0, 255, 1));
	private final JLabel info = new JLabel(" ");
	private final Preview preview = new Preview();
	private final Timer timer;
	private List<AnimationScripts.Script> scripts = List.of();
	private Palette palette = Palette.grayscale();
	private int step;
	private int tick;
	private Consumer<String> status = s -> {
	};

	public AnimationPanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setCellRenderer((l, s, index, sel, focus) -> {
			JLabel c = new JLabel(String.format("%s  %-12s %2d frames  %s", s.snesAddress(), s.turtle(), s.frames().length,
					s.delay() < 0 ? "" : "delay " + s.delay()));
			c.setOpaque(true);
			c.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
			c.setBackground(sel ? l.getSelectionBackground() : l.getBackground());
			c.setForeground(sel ? l.getSelectionForeground() : l.getForeground());
			return c;
		});
		list.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				select();
			}
		});
		limitTo(null);
		filter.addActionListener(e -> fill());

		JPanel left = new JPanel(new BorderLayout());
		left.add(filter, BorderLayout.NORTH);
		left.add(new JScrollPane(list), BorderLayout.CENTER);
		left.setPreferredSize(new Dimension(340, 400));

		JPanel edit = new JPanel(new FlowLayout(FlowLayout.LEFT));
		edit.add(new JLabel("Frames:"));
		framesField.setToolTipText("Frame numbers in play order, separated by spaces. The script loops after the last one. "
				+ "A longer list moves the script to free space in bank $01.");
		edit.add(framesField);
		edit.add(new JLabel("Delay:"));
		delaySpinner.setToolTipText("Video frames each animation frame stays on screen, minus one (set in the code that starts the move).");
		edit.add(delaySpinner);
		JButton apply = new JButton("Apply to ROM");
		apply.addActionListener(e -> apply());
		edit.add(apply);

		JPanel right = new JPanel(new BorderLayout());
		right.add(preview, BorderLayout.CENTER);
		JPanel south = new JPanel(new BorderLayout());
		info.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
		south.add(info, BorderLayout.NORTH);
		south.add(edit, BorderLayout.CENTER);
		right.add(south, BorderLayout.SOUTH);

		add(new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, right), BorderLayout.CENTER);
		timer = new Timer(1000 / 60, e -> advance());
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	public void romChanged() {
		Rom rom = model.rom();
		scripts = rom != null && TurtleSprites.supports(rom) ? AnimationScripts.parse(rom.data()) : List.of();
		fill();
	}

	public void setActive(boolean active) {
		if (active) {
			timer.start();
		} else {
			timer.stop();
		}
	}

	private void fill() {
		int keep = list.getSelectedIndex();
		AnimationScripts.Script prev = list.getSelectedValue();
		listModel.clear();
		Object f = filter.getSelectedItem();
		for (AnimationScripts.Script s : scripts) {
			if (!(f instanceof TurtleSprites.Turtle t) || s.turtle() == t) {
				listModel.addElement(s);
			}
		}
		if (!listModel.isEmpty()) {
			int idx = 0;
			for (int i = 0; prev != null && i < listModel.size(); i++) {
				if (listModel.get(i).fileOffset() == prev.fileOffset()) {
					idx = i;
				}
			}
			list.setSelectedIndex(keep < 0 ? 0 : idx);
		}
		preview.repaint();
	}

	private void select() {
		AnimationScripts.Script s = list.getSelectedValue();
		step = 0;
		tick = 0;
		if (s == null) {
			info.setText(" ");
			return;
		}
		framesField.setText(Arrays.stream(s.frames()).mapToObj(String::valueOf).collect(Collectors.joining(" ")));
		delaySpinner.setEnabled(s.delay() >= 0);
		delaySpinner.setValue(Math.max(0, s.delay()));
		info.setText(String.format("<html>Script at %s (file $%06X)%s, %d frames, loops. Started from %d known place(s)%s. %s</html>",
				s.snesAddress(), s.fileOffset(), s.replaces() < 0 ? "" : ", replacing " + Rom.snesAddress(s.replaces()),
				s.frames().length, s.refs().size(), s.refs().isEmpty() ? ", so it can't be made longer yet" : "", speedNote(s)));
		palette = TurtleSprites.turtlePalette(model.rom().data(), s.turtle());
		preview.repaint();
	}

	private String speedNote(AnimationScripts.Script s) {
		if (s.delay() < 0) {
			return "Its speed is set by code that isn't decoded yet; preview uses 4.";
		}
		StringBuilder sb = new StringBuilder();
		boolean own = s.delays().stream().allMatch(AnimationScripts.DelaySite::perCharacter);
		sb.append(own ? "Speed comes from a per-character table, so it is this turtle's own." : "Speed is set in the code that starts it.");
		if (s.mixedDelays()) {
			sb.append(" The game starts it at different speeds in different places; applying sets them all to one value.");
		}
		List<AnimationScripts.Script> shared = AnimationScripts.sharingDelay(scripts, s);
		if (!shared.isEmpty()) {
			sb.append(" Changing it also changes: ").append(shared.stream().map(o -> o.snesAddress() + " (" + o.turtle() + ")")
					.collect(Collectors.joining(", "))).append('.');
		}
		return sb.toString();
	}

	private void advance() {
		AnimationScripts.Script s = list.getSelectedValue();
		if (s == null) {
			return;
		}
		int delay = s.delay() < 0 ? 4 : (Integer) delaySpinner.getValue();
		if (++tick > delay) {
			tick = 0;
			step = (step + 1) % s.frames().length;
			preview.repaint();
		}
	}

	private void apply() {
		AnimationScripts.Script s = list.getSelectedValue();
		if (s == null) {
			return;
		}
		try {
			int[] frames = Arrays.stream(framesField.getText().trim().split("[\\s,]+")).mapToInt(Integer::parseInt).toArray();
			byte[] d = model.rom().data();
			if (frames.length > s.capacity() && JOptionPane.showConfirmDialog(this, String.format(
					"This makes the script longer than it was (%d frames, now %d), so it moves to free space in bank $01%n"
							+ "(%d bytes left) and the %d place(s) in the code that start it are repointed.",
					s.capacity(), frames.length, AnimationScripts.poolFree(d), s.refs().size()),
					"Longer script", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
				return;
			}
			int delay = (Integer) delaySpinner.getValue();
			int[] at = new int[1];
			// One undo step for the frames and the delay; none if the action is refused before anything is written.
			model.group(() -> {
				int[][] t = AnimationScripts.touchedByWrite(d, s, frames.length);
				model.snapshotRanges(t[0], t[1]);
				at[0] = AnimationScripts.write(model.rom(), s, frames);
				if (s.delay() >= 0 && (delay != s.delay() || s.mixedDelays())) {
					int[] offs = s.delays().stream().mapToInt(AnimationScripts.DelaySite::fileOffset).toArray();
					model.snapshotRanges(offs, 1);
					AnimationScripts.writeDelay(model.rom().data(), s, delay);
				}
			});
			model.romEdited();
			romChanged();
			status.accept(at[0] == s.fileOffset() ? "Updated animation script at " + s.snesAddress()
					: "Moved the animation script to " + Rom.snesAddress(at[0]) + " with " + frames.length + " frames");
		} catch (NumberFormatException e) {
			JOptionPane.showMessageDialog(this, "Enter frame numbers separated by spaces.");
		} catch (IllegalArgumentException | IllegalStateException e) {
			JOptionPane.showMessageDialog(this, e.getMessage());
		}
	}

	private final class Preview extends JComponent {
		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(0x2B2B2B));
			g.fillRect(0, 0, getWidth(), getHeight());
			AnimationScripts.Script s = list.getSelectedValue();
			if (s == null || model.rom() == null) {
				return;
			}
			byte[] d = model.rom().data();
			int frame = s.frames()[Math.min(step, s.frames().length - 1)];
			FrameImage img = FrameImage.compose(d, TurtleSprites.frame(d, frame));
			Palette pal = palette;
			Palette fx = TurtleSprites.effectsPalette(d);
			int scale = Math.max(1, Math.min(getWidth() / 128, (getHeight() - 20) / 128));
			int ox = getWidth() / 2, oy = getHeight() * 3 / 4;
			g.setColor(new Color(0x404040));
			g.drawLine(0, oy, getWidth(), oy);
			for (int i = 0; i < img.color.length; i++) {
				int v = img.color[i];
				if (v <= 0) {
					continue;
				}
				int x = i % img.width - img.originX, y = i / img.width - img.originY;
				g.setColor(new Color(img.palette[i] == 2 ? fx.rgb(v) : pal.rgb(v)));
				g.fillRect(ox + x * scale, oy + y * scale, scale, scale);
			}
			g.setColor(Color.LIGHT_GRAY);
			g.drawString(String.format("step %d/%d: frame %d", step + 1, s.frames().length, frame), 10, 20);
		}
	}

	/** Shows {@code t}'s entries (used when switching to an added character in that turtle's slot). */
	/** Lists only {@code slot}'s scripts while an added character in that slot is edited; null lists all. */
	public void limitTo(TurtleSprites.Turtle slot) {
		List<Object> items = new ArrayList<>();
		if (slot == null) {
			items.add("All turtles");
		}
		items.addAll(EditorTab.turtles(slot));
		EditorTab.setItems(filter, items);
		if (slot != null) {
			filter.setSelectedItem(slot);
		}
	}
}
