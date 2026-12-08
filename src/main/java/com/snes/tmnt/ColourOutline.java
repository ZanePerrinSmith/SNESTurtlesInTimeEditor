package com.snes.tmnt;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Stroke;

/**
 * Draws a dotted line around the pixels that use the selected palette colour, so you can see where a colour is used
 * before painting or changing it. The line runs along the edges between matching and other pixels, in white with
 * black dashes so it shows on any colour, and the dashes line up across neighbouring edges.
 */
public final class ColourOutline {

	/** Says whether the pixel at (x, y) uses the selected colour. */
	public interface Match {
		boolean test(int x, int y);
	}

	private static final float DASH = 3f;
	private static final Color LIGHT = new Color(255, 255, 255, 230), DARK = new Color(0, 0, 0, 230);

	private ColourOutline() {
	}

	/**
	 * Outlines the matching pixels of a {@code w} x {@code h} image drawn at ({@code ox}, {@code oy}) with
	 * {@code s} screen pixels per image pixel. Does nothing below 2x zoom, where the line would hide the pixels.
	 */
	public static void draw(Graphics2D g, int w, int h, int ox, int oy, int s, Match m) {
		if (s < 2 || w <= 0 || h <= 0) {
			return;
		}
		boolean[] on = new boolean[w * h];
		boolean any = false;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				on[y * w + x] = m.test(x, y);
				any |= on[y * w + x];
			}
		}
		if (!any) {
			return;
		}
		Stroke old = g.getStroke();
		Color oldColour = g.getColor();
		// Horizontal edges: the top of each row y (between y-1 and y), joined into runs.
		for (int y = 0; y <= h; y++) {
			int start = -1;
			for (int x = 0; x <= w; x++) {
				boolean edge = x < w && edge(on, w, h, x, y - 1, x, y);
				if (edge && start < 0) {
					start = x;
				} else if (!edge && start >= 0) {
					line(g, ox + start * s, oy + y * s, ox + x * s, oy + y * s);
					start = -1;
				}
			}
		}
		// Vertical edges: the left of each column x (between x-1 and x).
		for (int x = 0; x <= w; x++) {
			int start = -1;
			for (int y = 0; y <= h; y++) {
				boolean edge = y < h && edge(on, w, h, x - 1, y, x, y);
				if (edge && start < 0) {
					start = y;
				} else if (!edge && start >= 0) {
					line(g, ox + x * s, oy + start * s, ox + x * s, oy + y * s);
					start = -1;
				}
			}
		}
		g.setStroke(old);
		g.setColor(oldColour);
	}

	/** True if exactly one of the two pixels (outside the image counts as not matching) is selected. */
	private static boolean edge(boolean[] on, int w, int h, int x0, int y0, int x1, int y1) {
		return at(on, w, h, x0, y0) != at(on, w, h, x1, y1);
	}

	private static boolean at(boolean[] on, int w, int h, int x, int y) {
		return x >= 0 && y >= 0 && x < w && y < h && on[y * w + x];
	}

	/** A white line with black dashes, phased by position so dashes continue across separate runs. */
	private static void line(Graphics2D g, int x0, int y0, int x1, int y1) {
		g.setStroke(new BasicStroke(1f));
		g.setColor(LIGHT);
		g.drawLine(x0, y0, x1, y1);
		float phase = (x0 == x1 ? y0 : x0) % (2 * DASH);
		g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{DASH, DASH}, phase));
		g.setColor(DARK);
		g.drawLine(x0, y0, x1, y1);
	}
}
