package com.snes.tmnt;

import javax.imageio.ImageIO;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Component;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.IntBinaryOperator;
import java.util.function.IntUnaryOperator;

/**
 * PNG export and import for the tabs that paint graphics. Exports are indexed images in the colours being edited, so
 * another paint program keeps the colour numbers; an indexed image is imported by its colour numbers, any other image
 * by the nearest colour (transparent pixels become colour 0).
 */
final class PngIO {

	private PngIO() {
	}

	/**
	 * An indexed image of {@code count} colours (a power of two; {@code rgb(i)} is colour i as 0xRRGGBB), with each pixel's
	 * colour number from {@code pixel(x, y)} (below 0 counts as 0).
	 */
	static BufferedImage image(int width, int height, int count, IntUnaryOperator rgb, IntBinaryOperator pixel) {
		if (count < 2 || Integer.bitCount(count) != 1 || count > 256) {
			throw new IllegalArgumentException("colour count " + count);
		}
		int bits = Integer.numberOfTrailingZeros(count);
		byte[] r = new byte[count], g = new byte[count], b = new byte[count];
		for (int i = 0; i < count; i++) {
			int c = rgb.applyAsInt(i);
			r[i] = (byte) (c >> 16);
			g[i] = (byte) (c >> 8);
			b[i] = (byte) c;
		}
		IndexColorModel cm = new IndexColorModel(bits, count, r, g, b, 0);
		BufferedImage img = new BufferedImage(width, height, bits <= 4 ? BufferedImage.TYPE_BYTE_BINARY : BufferedImage.TYPE_BYTE_INDEXED, cm);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				img.getRaster().setSample(x, y, 0, Math.max(0, pixel.applyAsInt(x, y)) & (count - 1));
			}
		}
		return img;
	}

	static boolean indexed(BufferedImage img) {
		return img.getColorModel() instanceof IndexColorModel;
	}

	/**
	 * The colour number of each pixel of {@code img}: an indexed image's own (limited to {@code count} colours), otherwise
	 * the nearest of colours {@code first} to {@code last} ({@code rgb(i)}: 0xRRGGBB), with transparent pixels colour 0.
	 */
	static IntBinaryOperator colours(BufferedImage img, int count, int first, int last, IntUnaryOperator rgb) {
		if (indexed(img)) {
			return (x, y) -> img.getRaster().getSample(x, y, 0) & (count - 1);
		}
		return (x, y) -> {
			int argb = img.getRGB(x, y);
			return (argb >>> 24) < 128 ? 0 : nearest(argb, first, last, rgb);
		};
	}

	/** The colour among {@code first} to {@code last} nearest to {@code argb} (squared distance in RGB). */
	static int nearest(int argb, int first, int last, IntUnaryOperator rgb) {
		int best = first, bestD = Integer.MAX_VALUE;
		for (int i = first; i <= last; i++) {
			int c = rgb.applyAsInt(i);
			int dr = (c >> 16 & 255) - (argb >> 16 & 255), dg = (c >> 8 & 255) - (argb >> 8 & 255), db = (c & 255) - (argb & 255);
			int d = dr * dr + dg * dg + db * db;
			if (d < bestD) {
				bestD = d;
				best = i;
			}
		}
		return best;
	}

	/** Asks where to save, starting in {@code dir} with {@code name}; adds ".png" if missing. Null if cancelled. */
	static File saveDialog(Component parent, Path dir, String name) {
		JFileChooser fc = chooser(dir);
		fc.setSelectedFile(new File(fc.getCurrentDirectory(), name));
		if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) {
			return null;
		}
		File f = fc.getSelectedFile();
		return f.getName().toLowerCase().endsWith(".png") ? f : new File(f.getPath() + ".png");
	}

	/** Asks for a PNG to open, starting in {@code dir}. Null if cancelled. */
	static File openDialog(Component parent, Path dir) {
		JFileChooser fc = chooser(dir);
		return fc.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile() : null;
	}

	/** Reads an image; throws if the file isn't one Java can read. */
	static BufferedImage read(File f) throws IOException {
		BufferedImage img = ImageIO.read(f);
		if (img == null) {
			throw new IOException(f.getName() + " isn't an image the editor can read.");
		}
		return img;
	}

	static void write(BufferedImage img, File f) throws IOException {
		if (!ImageIO.write(img, "png", f)) {
			throw new IOException("No PNG writer for this image");
		}
	}

	/** The folder of the ROM being edited, where the file dialogs start. */
	static Path folder(Rom rom) {
		return rom == null ? null : rom.path().toAbsolutePath().getParent();
	}

	private static JFileChooser chooser(Path dir) {
		JFileChooser fc = new JFileChooser(dir == null ? null : dir.toFile());
		fc.setFileFilter(new FileNameExtensionFilter("PNG image", "png"));
		return fc;
	}
}
