package com.snes.tmnt;

import javax.swing.JColorChooser;
import javax.swing.JComponent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** 16 colour swatches. Click to choose the drawing colour, double-click to change a colour. */
public final class PalettePanel extends JComponent {

	private static final int SW = 26;
	private final EditorModel model;

	public PalettePanel(EditorModel model) {
		this.model = model;
		setPreferredSize(new Dimension(SW * 16 + 2, SW + 18));
		setToolTipText("Click: drawing colour.  Double-click: edit colour (rounded to SNES 15-bit).");
		model.addListener(this::repaint);
		addMouseListener(new MouseAdapter() {
			@Override
			public void mousePressed(MouseEvent e) {
				int i = e.getX() / SW;
				if (i < 0 || i >= model.colorCount()) {
					return;
				}
				model.setCurrentColor(i);
				if (e.getClickCount() == 2) {
					Color c = JColorChooser.showDialog(PalettePanel.this, "Colour " + i, model.palette().color(i));
					if (c != null) {
						Palette p = model.palette().copy();
						p.setBgr(i, Palette.rgbToBgr(c.getRGB()));
						model.setPalette(p);
					}
				}
			}
		});
	}

	@Override
	protected void paintComponent(Graphics g0) {
		Graphics2D g = (Graphics2D) g0;
		for (int i = 0; i < 16; i++) {
			boolean used = i < model.colorCount();
			g.setColor(model.palette().color(i));
			g.fillRect(i * SW + 1, 1, SW - 2, SW - 2);
			if (!used) {
				g.setColor(new Color(0, 0, 0, 160));
				g.fillRect(i * SW + 1, 1, SW - 2, SW - 2);
			}
			g.setColor(Color.GRAY);
			g.drawString(Integer.toHexString(i).toUpperCase(), i * SW + 9, SW + 14);
		}
		int c = model.currentColor();
		g.setStroke(new BasicStroke(2f));
		g.setColor(Color.WHITE);
		g.drawRect(c * SW + 1, 1, SW - 2, SW - 2);
		g.setColor(Color.BLACK);
		g.drawRect(c * SW + 3, 3, SW - 6, SW - 6);
	}
}
