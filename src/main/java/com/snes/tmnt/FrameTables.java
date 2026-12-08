package com.snes.tmnt;

import java.util.ArrayList;
import java.util.List;

/**
 * Makes room for new frame numbers.
 * <p>
 * The three per-frame tables ($01:C65A, $01:CBAC, $01:D0FE) sit end to end, so they can't grow where they are. The
 * only code that reads them is the frame upload at $04:9373, through five long-addressed {@code LDA table,X}
 * instructions. Moving the tables means copying them to the expanded ROM with room for {@link #CAPACITY} frames
 * and changing those five operands.
 * <p>
 * The editor also keeps, right after the moved layout table, one byte per frame saying which character a frame
 * belongs to (the game doesn't need it: it picks the palette by player), and the frame count in the expansion
 * header.
 */
public final class FrameTables {

	public static final int CHUNK1 = 0;
	public static final int CHUNK2 = 1;
	public static final int LAYOUT = 2;
	/** Frames the moved tables have room for. Script words store frame*3 in 15 bits, so up to 10922 would fit. */
	public static final int CAPACITY = 2048;

	/** File offsets of the 24-bit operands of the {@code LDA long,X} instructions at $04:9373-$04:93AB. */
	private static final int OP_LAYOUT = 0x021374;
	private static final int OP_CHUNK1 = 0x02137A;
	private static final int OP_CHUNK1_BANK = 0x021380;
	private static final int OP_CHUNK2 = 0x0213A6;
	private static final int OP_CHUNK2_BANK = 0x0213AC;
	private static final int ORIGINAL_LAYOUT = 0x01D0FE;

	private FrameTables() {
	}

	/** True once the tables have been moved to the expanded ROM. */
	public static boolean isMoved(byte[] d) {
		return d.length > OP_LAYOUT + 2 && long24(d, OP_LAYOUT) != ORIGINAL_LAYOUT;
	}

	public static int frameCount(byte[] d) {
		return isMoved(d) ? u16(d, Expansion.FRAME_COUNT_FIELD) : TurtleSprites.ORIGINAL_FRAMES;
	}

	/** File offset of table {@code which} ({@link #CHUNK1}, {@link #CHUNK2} or {@link #LAYOUT}), as the code reads it. */
	public static int table(byte[] d, int which) {
		int op = switch (which) {
			case CHUNK1 -> OP_CHUNK1;
			case CHUNK2 -> OP_CHUNK2;
			default -> OP_LAYOUT;
		};
		return Rom.fileOffset(long24(d, op));
	}

	static TurtleSprites.Turtle addedOwner(byte[] d, int frame) {
		TurtleSprites.Turtle[] t = TurtleSprites.Turtle.values();
		return t[Math.min(t.length - 1, d[ownerTable(d) + frame] & 0xFF)];
	}

	/** All frames that belong to {@code t}, original and added. */
	public static List<Integer> framesOf(byte[] d, TurtleSprites.Turtle t) {
		List<Integer> out = new ArrayList<>();
		for (int i = 0, n = frameCount(d); i < n; i++) {
			if (TurtleSprites.owner(d, i) == t) {
				out.add(i);
			}
		}
		return out;
	}

	private static int ownerTable(byte[] d) {
		return table(d, LAYOUT) + CAPACITY * 3;
	}

	/** Moves the tables to the expanded ROM (expanding it first if needed). Does nothing if already moved. */
	public static void move(Rom rom) {
		Expansion.expand(rom);
		byte[] d = rom.data();
		if (isMoved(d)) {
			return;
		}
		int n = TurtleSprites.ORIGINAL_FRAMES;
		int size = CAPACITY * 3;
		int block = Expansion.allocate(rom, size * 3 + CAPACITY);
		int[] src = {table(d, CHUNK1), table(d, CHUNK2), table(d, LAYOUT)};
		for (int k = 0; k < 3; k++) {
			System.arraycopy(d, src[k], d, block + k * size, n * 3);
		}
		int owners = block + size * 3;
		for (int i = 0; i < n; i++) {
			d[owners + i] = (byte) TurtleSprites.Turtle.forFrame(i).ordinal();
		}
		put16(d, Expansion.FRAME_COUNT_FIELD, n);
		put24(d, OP_CHUNK1, Rom.cpuAddress(block));
		put24(d, OP_CHUNK1_BANK, Rom.cpuAddress(block + 2));
		put24(d, OP_CHUNK2, Rom.cpuAddress(block + size));
		put24(d, OP_CHUNK2_BANK, Rom.cpuAddress(block + size + 2));
		put24(d, OP_LAYOUT, Rom.cpuAddress(block + size * 2));
		rom.markDirty();
	}

	/**
	 * Adds a new frame that starts as a copy of {@code source}: its tiles are copied, so painting it changes only the
	 * new frame, and it shares the source's piece layout, so it costs nothing in bank $08. Returns its number.
	 */
	public static int duplicate(Rom rom, int source, TurtleSprites.Turtle owner) {
		move(rom);
		byte[] d = rom.data();
		int n = frameCount(d);
		if (n >= CAPACITY) {
			throw new IllegalStateException("There is room for " + CAPACITY + " frames");
		}
		TurtleSprites.Frame f = TurtleSprites.frame(d, source);
		int c1 = copyChunk(rom, f.chunk1());
		System.arraycopy(d, table(d, CHUNK2) + source * 3, d, table(d, CHUNK2) + n * 3, 3);
		if (f.chunk2() != null) {
			TurtleSprites.setChunkPointer(d, table(d, CHUNK2), n, copyChunk(rom, f.chunk2()));
		}
		TurtleSprites.setChunkPointer(d, table(d, CHUNK1), n, c1);
		System.arraycopy(d, table(d, LAYOUT) + source * 3, d, table(d, LAYOUT) + n * 3, 3);
		d[ownerTable(d) + n] = (byte) owner.ordinal();
		put16(d, Expansion.FRAME_COUNT_FIELD, n + 1);
		rom.markDirty();
		return n;
	}

	/** Copies a chunk with its size word into the expanded ROM; returns the file offset of the size word. */
	private static int copyChunk(Rom rom, TurtleSprites.Chunk c) {
		int dst = Expansion.allocate(rom, c.size() + 2);
		System.arraycopy(rom.data(), c.fileOffset() - 2, rom.data(), dst, c.size() + 2);
		return dst;
	}

	private static int long24(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8 | (d[o + 2] & 0xFF) << 16;
	}

	private static int u16(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}

	private static void put16(byte[] d, int o, int v) {
		d[o] = (byte) v;
		d[o + 1] = (byte) (v >> 8);
	}

	private static void put24(byte[] d, int o, int v) {
		put16(d, o, v);
		d[o + 2] = (byte) (v >> 16);
	}
}
