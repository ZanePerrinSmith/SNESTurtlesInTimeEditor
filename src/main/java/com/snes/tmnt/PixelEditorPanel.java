package com.snes.tmnt;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayDeque;
import java.util.function.Consumer;

/** Zoomed editor for the tiles selected in the sheet. Left button paints, right button picks a colour. */
public final class PixelEditorPanel extends JComponent {

	public enum Tool {PENCIL, FILL, PICKER}

	private final EditorModel model;
	private Tool tool = Tool.PENCIL;
	private boolean grid = true;
	private int lastX = -1, lastY = -1;
	private Consumer<String> status = s -> {
	};

	public PixelEditorPanel(EditorModel model) {
		this.model = model;
		setPreferredSize(new Dimension(400, 300));
		model.addListener(this::repaint);
		MouseAdapter m = new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				int[] p = pixel(e);
				if (p == null) {
					return;
				}
				if (SwingUtilities.isRightMouseButton(e) || tool == Tool.PICKER) {
					pick(p);
					return;
				}
				Rectangle sel = model.selection();
				model.snapshot(sel);
				if (tool == Tool.FILL) {
					fill(sel, p[0], p[1]);
				} else {
					model.setPixel(sel, p[0], p[1], model.currentColor());
					lastX = p[0];
					lastY = p[1];
				}
			}

			@Override
			public void mouseDragged(MouseEvent e) {
				int[] p = pixel(e);
				report(p);
				if (p == null || tool != Tool.PENCIL || lastX < 0 || SwingUtilities.isRightMouseButton(e)) {
					return;
				}
				line(model.selection(), lastX, lastY, p[0], p[1]);
				lastX = p[0];
				lastY = p[1];
			}

			@Override
			public void mouseReleased(MouseEvent e) {
				lastX = lastY = -1;
			}

			@Override
			public void mouseMoved(MouseEvent e) {
				report(pixel(e));
			}
		};
		addMouseListener(m);
		addMouseMotionListener(m);
	}

	public void setTool(Tool tool) {
		this.tool = tool;
	}

	public void setGrid(boolean grid) {
		this.grid = grid;
		repaint();
	}

	public void setStatusSink(Consumer<String> status) {
		this.status = status;
	}

	private int scale() {
		Rectangle sel = model.selection();
		int s = Math.min(getWidth() / (sel.width * 8), getHeight() / (sel.height * 8));
		return Math.max(1, s);
	}

	private int[] pixel(MouseEvent e) {
		if (model.rom() == null) {
			return null;
		}
		Rectangle sel = model.selection();
		int s = scale();
		int x = e.getX() / s, y = e.getY() / s;
		if (x < 0 || y < 0 || x >= sel.width * 8 || y >= sel.height * 8) {
			return null;
		}
		return new int[]{x, y};
	}

	private void report(int[] p) {
		if (p == null) {
			return;
		}
		Rectangle sel = model.selection();
		int off = model.tileOffset(sel.x + p[0] / 8, sel.y + p[1] / 8);
		int v = model.readRegion(sel)[p[1] * sel.width * 8 + p[0]];
		status.accept(String.format("Pixel %d,%d = colour %d   tile at file $%06X (SNES %s)", p[0], p[1], v,
				Math.max(off, 0), Rom.snesAddress(Math.max(off, 0))));
	}

	private void pick(int[] p) {
		Rectangle sel = model.selection();
		model.setCurrentColor(model.readRegion(sel)[p[1] * sel.width * 8 + p[0]]);
	}

	private void line(Rectangle sel, int x0, int y0, int x1, int y1) {
		int[] px = model.readRegion(sel);
		int w = sel.width * 8;
		int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
		int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
		while (true) {
			px[y0 * w + x0] = model.currentColor();
			if (x0 == x1 && y0 == y1) {
				break;
			}
			int e2 = 2 * err;
			if (e2 >= dy) {
				err += dy;
				x0 += sx;
			}
			if (e2 <= dx) {
				err += dx;
				y0 += sy;
			}
		}
		model.writeRegion(sel, px);
	}

	private void fill(Rectangle sel, int x, int y) {
		int w = sel.width * 8, h = sel.height * 8;
		int[] px = model.readRegion(sel);
		int target = px[y * w + x], color = model.currentColor();
		if (target == color) {
			return;
		}
		ArrayDeque<int[]> q = new ArrayDeque<>();
		q.add(new int[]{x, y});
		while (!q.isEmpty()) {
			int[] p = q.poll();
			if (p[0] < 0 || p[1] < 0 || p[0] >= w || p[1] >= h || px[p[1] * w + p[0]] != target) {
				continue;
			}
			px[p[1] * w + p[0]] = color;
			q.add(new int[]{p[0] + 1, p[1]});
			q.add(new int[]{p[0] - 1, p[1]});
			q.add(new int[]{p[0], p[1] + 1});
			q.add(new int[]{p[0], p[1] - 1});
		}
		model.writeRegion(sel, px);
	}

	@Override
	protected void paintComponent(Graphics g0) {
		Graphics2D g = (Graphics2D) g0;
		g.setColor(new Color(0x2B2B2B));
		g.fillRect(0, 0, getWidth(), getHeight());
		if (model.rom() == null) {
			return;
		}
		Rectangle sel = model.selection();
		int w = sel.width * 8, h = sel.height * 8, s = scale();
		int[] px = model.readRegion(sel);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int v = px[y * w + x];
				if (v == 0) {
					// Colour 0 is transparent on sprites: show a checkerboard.
					g.setColor(((x + y) & 1) == 0 ? new Color(0x555555) : new Color(0x666666));
				} else {
					g.setColor(model.palette().color(v));
				}
				g.fillRect(x * s, y * s, s, s);
			}
		}
		if (grid && s >= 6) {
			g.setColor(new Color(0, 0, 0, 60));
			for (int x = 0; x <= w; x++) {
				g.drawLine(x * s, 0, x * s, h * s);
			}
			for (int y = 0; y <= h; y++) {
				g.drawLine(0, y * s, w * s, y * s);
			}
		}
		int selected = model.currentColor();
		ColourOutline.draw(g, w, h, 0, 0, s, (x, y) -> px[y * w + x] == selected);
		g.setColor(new Color(255, 255, 0, 120));
		for (int x = 0; x <= w; x += 8) {
			g.drawLine(x * s, 0, x * s, h * s);
		}
		for (int y = 0; y <= h; y += 8) {
			g.drawLine(0, y * s, w * s, y * s);
		}
	}
}
