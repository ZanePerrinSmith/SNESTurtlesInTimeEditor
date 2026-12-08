package com.snes.tmnt;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.JTableHeader;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Edits the per-type stats of enemies and other objects (health, damage, body box), straight into the ROM. */
public final class EnemyStatsPanel extends JPanel implements EditorTab {

	private static final EnemyTypes.Field[] FIELDS = EnemyTypes.Field.values();

	private final EditorModel model;
	private final JCheckBox onlyHealth = new JCheckBox("Only types with health", true);
	private final JCheckBox onlyNamed = new JCheckBox("Only named types (bosses)");
	private final JLabel info = new JLabel(" ");
	private final List<Integer> types = new ArrayList<>();
	private final Model tableModel = new Model();
	private final JTable table = new JTable(tableModel) {
		@Override
		protected JTableHeader createDefaultTableHeader() {
			return new JTableHeader(columnModel) {
				@Override
				public String getToolTipText(MouseEvent e) {
					int c = columnModel.getColumnIndexAtX(e.getX());
					int m = c < 0 ? -1 : columnModel.getColumn(c).getModelIndex();
					return m >= 2 ? FIELDS[m - 2].tip : null;
				}
			};
		}
	};
	private boolean enabled;
	private Consumer<String> status = s -> {
	};

	public EnemyStatsPanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		bar.add(onlyHealth);
		onlyHealth.addActionListener(e -> fill());
		bar.add(onlyNamed);
		onlyNamed.addActionListener(e -> fill());
		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.setAutoCreateRowSorter(true);
		table.getColumnModel().getColumn(1).setPreferredWidth(220);
		info.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
		info.setText("<html>Each object type's stats are copied into the object when it spawns (table at $02:C08B). Edits go straight into the ROM "
				+ "(Ctrl+Z undoes them).<br>Health falls by the damage of each hit. Contact damage is what the object deals to whatever it touches: "
				+ "enemies hit with separate attack objects, which are types of their own. The body box is used for touching and being hit. "
				+ "Hover over a column for more.<br>Most types aren't named yet: only the ones identified in the game are.</html>");
		add(bar, BorderLayout.NORTH);
		add(new JScrollPane(table), BorderLayout.CENTER);
		add(info, BorderLayout.SOUTH);
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	public void romLoaded() {
		enabled = EnemyTypes.supports(model.rom());
		fill();
	}

	public void romChanged() {
		tableModel.fireTableDataChanged();
	}

	private void fill() {
		types.clear();
		if (enabled) {
			byte[] d = model.rom().data();
			for (int t = EnemyTypes.FIRST; t <= EnemyTypes.LAST; t += 2) {
				if ((!onlyHealth.isSelected() || EnemyTypes.get(d, t, EnemyTypes.Field.HEALTH) > 0)
						&& (!onlyNamed.isSelected() || !EnemyTypes.name(t).isEmpty())) {
					types.add(t);
				}
			}
		}
		tableModel.fireTableDataChanged();
	}

	private final class Model extends AbstractTableModel {
		@Override
		public int getRowCount() {
			return types.size();
		}

		@Override
		public int getColumnCount() {
			return 2 + FIELDS.length;
		}

		@Override
		public String getColumnName(int c) {
			return c == 0 ? "Type" : c == 1 ? "Name" : FIELDS[c - 2].label;
		}

		@Override
		public Class<?> getColumnClass(int c) {
			return c <= 1 ? String.class : Integer.class;
		}

		@Override
		public boolean isCellEditable(int r, int c) {
			return c >= 2;
		}

		@Override
		public Object getValueAt(int r, int c) {
			int t = types.get(r);
			if (c == 0) {
				return String.format("$%03X", t);
			}
			if (c == 1) {
				return EnemyTypes.name(t);
			}
			return EnemyTypes.get(model.rom().data(), t, FIELDS[c - 2]);
		}

		@Override
		public void setValueAt(Object v, int r, int c) {
			if (c < 2 || v == null) {
				return;
			}
			int t = types.get(r);
			EnemyTypes.Field f = FIELDS[c - 2];
			int value = (Integer) v;
			if (value < 0 || value > EnemyTypes.max(f)) {
				JOptionPane.showMessageDialog(EnemyStatsPanel.this, f.label + " must be 0-" + EnemyTypes.max(f));
				return;
			}
			byte[] d = model.rom().data();
			if (EnemyTypes.get(d, t, f) == value) {
				return;
			}
			model.snapshotRanges(new int[]{EnemyTypes.offset(t) + f.offset}, 1);
			EnemyTypes.set(d, t, f, value);
			model.romEdited();
			fireTableRowsUpdated(r, r);
			status.accept(String.format("Type $%03X: %s set to %d", t, f.label.toLowerCase(), value));
		}
	}
}
