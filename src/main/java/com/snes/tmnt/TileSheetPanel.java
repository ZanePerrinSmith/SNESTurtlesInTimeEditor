package com.snes.tmnt;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/** Scrollable view of ROM bytes decoded as a grid of tiles. Drag to select the block to edit. */
public final class TileSheetPanel extends JPanel {

	private final EditorModel model;
	private final JScrollBar scroll = new JScrollBar(JScrollBar.VERTICAL);
	private final Canvas canvas = new Canvas();
	private int zoom = 3;
	private boolean grid = true;
	private Consumer<String> status = s -> {
	};

	public TileSheetPanel(EditorModel model) {
		super(new BorderLayout());
		this.model = model;
		add(canvas, BorderLayout.CENTER);
		add(scroll, BorderLayout.EAST);
		scroll.addAdjustmentListener(e -> canvas.repaint());
		model.addListener(this::sync);
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	public void setZoom(int zoom) {
		this.zoom = zoom;
		sync();
	}

	public void setGrid(boolean grid) {
		this.grid = grid;
		canvas.repaint();
	}

	public void setTopRow(int row) {
		scroll.setValue(row);
	}

	public int visibleRows() {
		return Math.max(1, canvas.getHeight() / (8 * zoom));
	}

	private void sync() {
		int visible = visibleRows();
		int total = model.totalRows();
		scroll.setValues(Math.min(scroll.getValue(), Math.max(0, total - 1)), visible, 0, Math.max(total, visible));
		scroll.setBlockIncrement(Math.max(1, visible - 1));
		canvas.setPreferredSize(new Dimension(model.columns() * 8 * zoom, 400));
		revalidate();
		canvas.repaint();
	}

	private final class Canvas extends JComponent {
		private Point anchor;

		Canvas() {
			MouseAdapter m = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					Point c = cell(e);
					if (c != null) {
						anchor = c;
						model.setSelection(new Rectangle(c.x, c.y, 1, 1));
					}
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					Point c = cell(e);
					if (anchor != null && c != null) {
						int x0 = Math.min(anchor.x, c.x), y0 = Math.min(anchor.y, c.y);
						model.setSelection(new Rectangle(x0, y0, Math.abs(c.x - anchor.x) + 1, Math.abs(c.y - anchor.y) + 1));
					}
					report(e);
				}

				@Override
				public void mouseReleased(MouseEvent e) {
					anchor = null;
				}

				@Override
				public void mouseMoved(MouseEvent e) {
					report(e);
				}

				@Override
				public void mouseWheelMoved(MouseWheelEvent e) {
					scroll.setValue(scroll.getValue() + e.getWheelRotation() * 2);
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
			addMouseWheelListener(m);
			addComponentListener(new java.awt.event.ComponentAdapter() {
				@Override
				public void componentResized(java.awt.event.ComponentEvent e) {
					sync();
				}
			});
		}

		private Point cell(MouseEvent e) {
			int col = Math.clamp(e.getX() / (8 * zoom), 0, model.columns() - 1);
			int row = Math.max(0, e.getY() / (8 * zoom) + scroll.getValue());
			return model.rom() == null ? null : new Point(col, row);
		}

		private void report(MouseEvent e) {
			Point c = cell(e);
			if (c == null || e.getX() >= model.columns() * 8 * zoom) {
				return;
			}
			int off = model.tileOffset(c.x, c.y);
			status.accept(off < 0 ? "" : String.format("Tile at file $%06X  (SNES %s)   cell %d,%d", off,
					Rom.snesAddress(off), c.x, c.y));
		}

		@Override
		protected void paintComponent(Graphics g0) {
			Graphics2D g = (Graphics2D) g0;
			g.setColor(new Color(0x3C3F41));
			g.fillRect(0, 0, getWidth(), getHeight());
			if (model.rom() == null) {
				g.setColor(Color.LIGHT_GRAY);
				g.drawString("File > Open ROM...", 20, 30);
				return;
			}
			int cols = model.columns();
			int rows = visibleRows() + 1;
			int top = scroll.getValue();
			BufferedImage img = new BufferedImage(cols * 8, rows * 8, BufferedImage.TYPE_INT_RGB);
			int[] tile = new int[64];
			int[] rgb = new int[16];
			for (int i = 0; i < 16; i++) {
				rgb[i] = model.palette().rgb(i);
			}
			byte[] data = model.rom().data();
			for (int r = 0; r < rows; r++) {
				for (int c = 0; c < cols; c++) {
					int off = model.tileOffset(c, top + r);
					if (off < 0) {
						continue;
					}
					TileCodec.decode(data, off, model.bpp(), tile);
					for (int i = 0; i < 64; i++) {
						img.setRGB(c * 8 + (i & 7), r * 8 + (i >> 3), rgb[tile[i]]);
					}
				}
			}
			g.drawImage(img, 0, 0, cols * 8 * zoom, rows * 8 * zoom, null);
			int s = 8 * zoom;
			if (grid) {
				g.setColor(new Color(255, 255, 255, 40));
				int step = model.arrangement() == EditorModel.Arrangement.LINEAR ? 1 : 2;
				for (int c = 0; c <= cols; c += step) {
					g.drawLine(c * s, 0, c * s, rows * s);
				}
				for (int r = 0; r <= rows; r++) {
					if ((top + r) % step == 0) {
						g.drawLine(0, r * s, cols * s, r * s);
					}
				}
			}
			Rectangle sel = model.selection();
			g.setStroke(new BasicStroke(2f));
			g.setColor(Color.YELLOW);
			g.drawRect(sel.x * s, (sel.y - top) * s, sel.width * s, sel.height * s);
		}
	}
}
