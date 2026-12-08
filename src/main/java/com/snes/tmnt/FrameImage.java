package com.snes.tmnt;

import java.util.HashMap;
import java.util.Map;

/**
 * A frame assembled the way the SNES draws it, plus, for every pixel, which ROM tile pixel it comes from so edits can be
 * written back.
 * <p>
 * Pixel values: -1 = no piece here, -2 = a shared tile (not part of this frame's graphics), otherwise the colour index.
 * When pieces overlap, the topmost piece with a visible pixel wins; if all are transparent there, the topmost piece
 * owns the pixel (so painting a transparent spot paints into the piece the player would see).
 */
public final class FrameImage {

	public static final int EMPTY = -1;
	public static final int SHARED = -2;

	public final TurtleSprites.Frame frame;
	public final int originX, originY, width, height;
	public final int[] color;
	public final int[] palette;
	public final int[] pieceIndex;
	public final int[] srcOffset;
	public final int[] srcPixel;

	private FrameImage(TurtleSprites.Frame frame, int originX, int originY, int width, int height) {
		this.frame = frame;
		this.originX = originX;
		this.originY = originY;
		this.width = width;
		this.height = height;
		int n = width * height;
		color = new int[n];
		palette = new int[n];
		pieceIndex = new int[n];
		srcOffset = new int[n];
		srcPixel = new int[n];
		java.util.Arrays.fill(color, EMPTY);
		java.util.Arrays.fill(pieceIndex, -1);
		java.util.Arrays.fill(srcOffset, -1);
	}

	public static FrameImage compose(byte[] rom, TurtleSprites.Frame f) {
		return compose(rom, f, false);
	}

	/**
	 * With {@code bodyOnly}, pixels from the frame's second tile chunk (the weapon and the hand holding it) are left
	 * out, showing only the first chunk: the source drawing the turtles share.
	 */
	public static FrameImage compose(byte[] rom, TurtleSprites.Frame f, boolean bodyOnly) {
		int minX = 0, minY = 0, maxX = 1, maxY = 1;
		for (TurtleSprites.Piece p : f.pieces()) {
			minX = Math.min(minX, p.x());
			minY = Math.min(minY, p.y());
			maxX = Math.max(maxX, p.x() + p.size());
			maxY = Math.max(maxY, p.y() + p.size());
		}
		FrameImage img = new FrameImage(f, -minX, -minY, maxX - minX, maxY - minY);
		boolean[] decided = new boolean[img.width * img.height];
		Map<Integer, int[]> tiles = new HashMap<>();
		for (int k = 0; k < f.pieces().size(); k++) {
			TurtleSprites.Piece p = f.pieces().get(k);
			int s = p.size();
			for (int py = 0; py < s; py++) {
				for (int px = 0; px < s; px++) {
					int sx = p.hFlip() ? s - 1 - px : px;
					int sy = p.vFlip() ? s - 1 - py : py;
					int i = (p.y() + py + img.originY) * img.width + (p.x() + px + img.originX);
					if (decided[i]) {
						continue;
					}
					if (p.shared()) {
						img.set(i, SHARED, p.palette(), k, -1, 0);
						decided[i] = true;
						continue;
					}
					int t = p.tile() + sx / 8 + (sy / 8) * 16;
					int off = f.tileOffset(t);
					if (bodyOnly && f.chunk2() != null && off >= f.chunk2().fileOffset()
							&& off < f.chunk2().fileOffset() + f.chunk2().size()) {
						continue;
					}
					int pix = (sy & 7) * 8 + (sx & 7);
					int v = off < 0 ? 0 : tiles.computeIfAbsent(off, o -> {
						int[] px64 = new int[64];
						TileCodec.decode(rom, o, 4, px64);
						return px64;
					})[pix];
					if (v != 0) {
						img.set(i, v, p.palette(), k, off, pix);
						decided[i] = true;
					} else if (img.pieceIndex[i] < 0) {
						img.set(i, 0, p.palette(), k, off, pix);
					}
				}
			}
		}
		return img;
	}

	private void set(int i, int c, int pal, int piece, int off, int pix) {
		color[i] = c;
		palette[i] = pal;
		pieceIndex[i] = piece;
		srcOffset[i] = off;
		srcPixel[i] = pix;
	}

	/** What may be painted: everything, only the weapon (tile chunk 2), or only the body (chunk 1). */
	public enum Lock {ALL, WEAPON, BODY}

	/** Set by the editor; {@link #editable} honours it. */
	public Lock lock = Lock.ALL;

	public boolean editable(int x, int y) {
		if (x < 0 || y < 0 || x >= width || y >= height || srcOffset[y * width + x] < 0) {
			return false;
		}
		return lock == Lock.ALL || frame.chunk2() == null || (lock == Lock.WEAPON) == weapon(x, y);
	}

	/**
	 * True if the pixel comes from the frame's second tile chunk. For the turtles that chunk holds the weapon and the
	 * hand gripping it; the body comes from chunk 1, which the turtles share.
	 */
	public boolean weapon(int x, int y) {
		int o = srcOffset[y * width + x];
		TurtleSprites.Chunk c = frame.chunk2();
		return o >= 0 && c != null && o >= c.fileOffset() && o < c.fileOffset() + c.size();
	}

	/** Writes colour {@code v} into the ROM tile pixel behind (x,y). */
	public void write(byte[] rom, int x, int y, int v) {
		int i = y * width + x;
		int off = srcOffset[i];
		if (off < 0) {
			return;
		}
		int[] px = new int[64];
		TileCodec.decode(rom, off, 4, px);
		px[srcPixel[i]] = v & 15;
		TileCodec.encode(px, 4, rom, off);
	}

	/** File offsets of every tile this frame uploads, for undo snapshots. */
	public int[] tileOffsets() {
		TurtleSprites.Frame f = frame;
		int n1 = f.chunk1().size() / 32, n2 = f.chunk2() == null ? 0 : f.chunk2().size() / 32;
		int[] out = new int[n1 + n2];
		for (int i = 0; i < n1; i++) {
			out[i] = f.chunk1().fileOffset() + i * 32;
		}
		for (int i = 0; i < n2; i++) {
			out[n1 + i] = f.chunk2().fileOffset() + i * 32;
		}
		return out;
	}
}
