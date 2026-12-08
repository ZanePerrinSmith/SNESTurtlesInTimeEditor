package com.snes.tmnt;

import java.util.ArrayList;
import java.util.List;

/**
 * The playable turtles' animation frames in Turtles in Time (USA), as worked out by tracing the game in an emulator.
 *
 * <h2>How the game draws a turtle</h2>
 * Each frame number indexes three parallel tables in bank $01 (3 bytes per entry):
 * <ul>
 *     <li>{@code $01:C65A}: long pointer to tile chunk 1: a size word followed by raw 4bpp tiles. The game DMAs it to
 *     the start of the turtle's sprite VRAM slot (routine $04:9373, queued through $00:8D8D).</li>
 *     <li>{@code $01:CBAC}: long pointer to tile chunk 2 (size word $FFFF = none), DMA'd 32 tiles ($400 bytes)
 *     further on.</li>
 *     <li>{@code $01:D0FE}: pointer (bank $08) to the piece layout used by the OAM builder at $00:9205: a count
 *     byte, then 4 bytes per piece: y offset, x offset (both signed), tile, attributes. Attribute bit 4 selects a 16x16
 *     piece (tiles t, t+1, t+16, t+17 in the 16-wide VRAM grid); bits 7/6 flip; bits 3-1 palette. Tiles below $60
 *     are the frame's own tiles; $60 and up are tiles shared by everyone (shadows, dust), loaded elsewhere.</li>
 * </ul>
 * The first piece is drawn on top. Turtle palettes are 13 colours (CGRAM entries 2-14) stored at $0492FD + 32*n.
 */
public final class TurtleSprites {

	/** Frames in the original game. More can be added once {@link FrameTables} has moved the tables. */
	public static final int ORIGINAL_FRAMES = 454;
	public static final int CHUNK1_TABLE = 0x00C65A;
	public static final int CHUNK2_TABLE = 0x00CBAC;
	public static final int LAYOUT_TABLE = 0x00D0FE;
	private static final int LAYOUT_BANK = 0x08;
	/** Each player's VRAM slot holds 48 tiles; tile numbers in layouts must stay below this. */
	public static final int SLOT_TILES = 48;
	private static final int SHARED_TILE_START = 0x60;
	private static final int EFFECTS_PALETTE = 0x048490;

	public enum Turtle {
		LEONARDO("Leonardo", 0, 137, 0x0492FD),
		MICHELANGELO("Michelangelo", 138, 247, 0x04931D),
		DONATELLO("Donatello", 248, 347, 0x04933D),
		RAPHAEL("Raphael", 348, 453, 0x04935D);

		private final String label;
		public final int firstFrame;
		public final int lastFrame;
		/** File offset of CGRAM colour 2; 13 colours follow. */
		public final int paletteOffset;

		Turtle(String label, int firstFrame, int lastFrame, int paletteOffset) {
			this.label = label;
			this.firstFrame = firstFrame;
			this.lastFrame = lastFrame;
			this.paletteOffset = paletteOffset;
		}

		/** The turtle an original frame belongs to, by number. Use {@link TurtleSprites#owner} for added frames. */
		public static Turtle forFrame(int frame) {
			for (Turtle t : values()) {
				if (frame >= t.firstFrame && frame <= t.lastFrame) {
					return t;
				}
			}
			return LEONARDO;
		}

		/** Name shown in place of the turtle's while an added character in its slot is being edited, or null. */
		private String alias;

		/** Shows {@code name} wherever this slot is listed (null to show the turtle's own name again). */
		public void setAlias(String name) {
			alias = name;
		}

		/** The turtle's own name, even while an added character is being edited in its slot. */
		public String label() {
			return label;
		}

		@Override
		public String toString() {
			return alias != null ? alias : label;
		}
	}

	/** Raw tile data in the ROM: {@code fileOffset} is the first tile byte (after the size word). */
	public record Chunk(int fileOffset, int size) {
	}

	public record Piece(int x, int y, int tile, int attr) {
		public boolean large() {
			return (attr & 0x10) != 0;
		}

		public int size() {
			return large() ? 16 : 8;
		}

		public boolean hFlip() {
			return (attr & 0x40) != 0;
		}

		public boolean vFlip() {
			return (attr & 0x80) != 0;
		}

		public int palette() {
			return (attr >> 1) & 7;
		}

		public boolean shared() {
			return tile >= SHARED_TILE_START;
		}
	}

	public record Frame(int index, Chunk chunk1, Chunk chunk2, int layoutOffset, List<Piece> pieces, Turtle turtle) {
		/** File offset of tile {@code t} of this frame's VRAM slot, or -1 if the frame does not upload it. */
		public int tileOffset(int t) {
			if (chunk2 != null && t >= 32) {
				int rel = (t - 32) * 32;
				return rel + 32 <= chunk2.size ? chunk2.fileOffset + rel : -1;
			}
			int rel = t * 32;
			return rel + 32 <= chunk1.size ? chunk1.fileOffset + rel : -1;
		}
	}

	private TurtleSprites() {
	}

	private static int u16(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}

	private static int longPointer(byte[] d, int o) {
		return Rom.fileOffset((d[o + 2] & 0xFF) << 16 | u16(d, o));
	}

	/** Number of frames: 454, or more once frames have been added. */
	public static int frameCount(byte[] d) {
		return FrameTables.frameCount(d);
	}

	/** File offset of the chunk-1 pointer table (it moves when frames are added). */
	public static int chunk1Table(byte[] d) {
		return FrameTables.table(d, FrameTables.CHUNK1);
	}

	public static int chunk2Table(byte[] d) {
		return FrameTables.table(d, FrameTables.CHUNK2);
	}

	public static int layoutTable(byte[] d) {
		return FrameTables.table(d, FrameTables.LAYOUT);
	}

	/** The character a frame belongs to: by number for original frames, from the editor's table for added ones. */
	public static Turtle owner(byte[] d, int frame) {
		return frame < ORIGINAL_FRAMES ? Turtle.forFrame(frame) : FrameTables.addedOwner(d, frame);
	}

	public static Frame frame(byte[] d, int index) {
		int e = index * 3;
		int p1 = longPointer(d, chunk1Table(d) + e);
		Chunk c1 = new Chunk(p1 + 2, u16(d, p1));
		int p2 = longPointer(d, chunk2Table(d) + e);
		int s2 = u16(d, p2);
		Chunk c2 = s2 == 0xFFFF ? null : new Chunk(p2 + 2, s2);
		int layout = Rom.fileOffset(LAYOUT_BANK << 16 | u16(d, layoutTable(d) + e));
		int count = d[layout] & 0xFF;
		List<Piece> pieces = new ArrayList<>(count);
		for (int k = 0; k < count; k++) {
			int o = layout + 1 + k * 4;
			pieces.add(new Piece(d[o + 1], d[o], d[o + 2] & 0xFF, d[o + 3] & 0xFF));
		}
		return new Frame(index, c1, c2, layout, pieces, owner(d, index));
	}

	/**
	 * Checks that the tables look like the USA release: every frame's pieces must fit inside the tiles it uploads.
	 */
	public static boolean supports(Rom rom) {
		byte[] d = rom.data();
		if ((d.length != 0x100000 && d.length != Expansion.EXPANDED_SIZE) || !rom.internalTitle().startsWith("T.M.N.T. 4")) {
			return false;
		}
		try {
			int n = frameCount(d);
			if (n < ORIGINAL_FRAMES || n > FrameTables.CAPACITY) {
				return false;
			}
			for (int i = 0; i < n; i++) {
				Frame f = frame(d, i);
				if (f.pieces.isEmpty() || f.pieces.size() > 64 || f.chunk1.size % 32 != 0 || f.chunk1.size > 0x800) {
					return false;
				}
				for (Piece p : f.pieces) {
					if (p.shared()) {
						continue;
					}
					int last = p.large() ? p.tile + 17 : p.tile;
					if (f.tileOffset(last) < 0 || f.tileOffset(p.tile) < 0) {
						return false;
					}
				}
			}
			return true;
		} catch (IndexOutOfBoundsException e) {
			return false;
		}
	}

	/**
	 * Points a frame's chunk-1 or chunk-2 entry at the size word at {@code fileOffset}. {@code table} is
	 * {@link #chunk1Table} or {@link #chunk2Table}.
	 */
	public static void setChunkPointer(byte[] d, int table, int frame, int fileOffset) {
		int e = table + frame * 3;
		int addr = 0x8000 | (fileOffset & 0x7FFF);
		d[e] = (byte) addr;
		d[e + 1] = (byte) (addr >> 8);
		d[e + 2] = (byte) (fileOffset >> 15);
	}

	/** Points a frame's layout entry at {@code fileOffset}, which must be in bank $08. */
	public static void setLayoutPointer(byte[] d, int frame, int fileOffset) {
		if (fileOffset >> 15 != LAYOUT_BANK) {
			throw new IllegalArgumentException("Layouts must be in bank $08");
		}
		int addr = 0x8000 | (fileOffset & 0x7FFF);
		int e = layoutTable(d) + frame * 3;
		d[e] = (byte) addr;
		d[e + 1] = (byte) (addr >> 8);
	}

	/** Frames that use the same piece layout as {@code f}. */
	public static List<Integer> framesSharingLayout(byte[] d, Frame f) {
		List<Integer> out = new ArrayList<>();
		for (int i = 0, n = frameCount(d); i < n; i++) {
			if (i != f.index && frame(d, i).layoutOffset == f.layoutOffset) {
				out.add(i);
			}
		}
		return out;
	}

	/** The turtle's sprite palette as the game loads it: colours 0, 1 and 15 are black/transparent. */
	public static Palette turtlePalette(byte[] d, Turtle t) {
		Palette p = new Palette();
		for (int i = 2; i <= 14; i++) {
			int o = t.paletteOffset + (i - 2) * 2;
			p.setBgr(i, u16(d, o));
		}
		return p;
	}

	public static void writeTurtlePalette(byte[] d, Turtle t, Palette p) {
		for (int i = 2; i <= 14; i++) {
			int o = t.paletteOffset + (i - 2) * 2;
			d[o] = (byte) p.bgr(i);
			d[o + 1] = (byte) (p.bgr(i) >> 8);
		}
	}

	/** Palette 2, used by a few effect pieces (sparks, flashes). Colours 1-14 are stored. */
	public static Palette effectsPalette(byte[] d) {
		Palette p = new Palette();
		for (int i = 1; i <= 14; i++) {
			p.setBgr(i, u16(d, EFFECTS_PALETTE + (i - 1) * 2));
		}
		return p;
	}

	/**
	 * Source sprites: body drawings (first tile chunks) used by frames of more than one character (turtles and added
	 * characters). Each list holds the
	 * frames that use one drawing, lowest first; painting it changes all of them.
	 */
	public static List<List<Integer>> sharedBodies(byte[] d) {
		java.util.Map<Integer, List<Integer>> byChunk = new java.util.LinkedHashMap<>();
		for (int i = 0, n = frameCount(d); i < n; i++) {
			byChunk.computeIfAbsent(frame(d, i).chunk1.fileOffset, k -> new ArrayList<>()).add(i);
		}
		List<List<Integer>> out = new ArrayList<>();
		for (List<Integer> frames : byChunk.values()) {
			if (frames.stream().map(f -> owner(d, f)).distinct().count() > 1) {
				out.add(frames);
			}
		}
		return out;
	}

	/** Frames whose tile chunks overlap this frame's, so editing one changes the others too. */
	public static List<Integer> framesSharingGraphics(byte[] d, Frame f) {
		List<Integer> out = new ArrayList<>();
		for (int i = 0, n = frameCount(d); i < n; i++) {
			if (i == f.index) {
				continue;
			}
			Frame g = frame(d, i);
			if (overlaps(f.chunk1, g.chunk1) || overlaps(f.chunk1, g.chunk2) || overlaps(f.chunk2, g.chunk1)
					|| overlaps(f.chunk2, g.chunk2)) {
				out.add(i);
			}
		}
		return out;
	}

	private static boolean overlaps(Chunk a, Chunk b) {
		return a != null && b != null && a.fileOffset < b.fileOffset + b.size && b.fileOffset < a.fileOffset + a.size;
	}
}
