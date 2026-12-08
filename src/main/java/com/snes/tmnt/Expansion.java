package com.snes.tmnt;

import java.nio.charset.StandardCharsets;

/**
 * Extra ROM space for new data.
 * <p>
 * The ROM is grown from 1 MiB to 2 MiB (LoROM banks $20-$3F, file $100000-$1FFFFF) and the header's ROM-size byte
 * ($7FD7) is set to $0B. A small header at file $100000 records how much of the new space is used, so allocations
 * survive saving and reopening. A second, much smaller pool is the free tail of bank $08 (file $047E60-$047FFF),
 * because the game reads piece layouts only from bank $08 through 16-bit pointers.
 */
public final class Expansion {

	public static final int BASE = 0x100000;
	public static final int EXPANDED_SIZE = 0x200000;
	private static final byte[] MAGIC = "TMNT4EDT".getBytes(StandardCharsets.US_ASCII);
	private static final int NEXT_FREE = BASE + 8;
	private static final int NEXT_FREE_BANK08 = BASE + 11;
	/** Frame count once {@link FrameTables} has moved the frame tables (16-bit). */
	static final int FRAME_COUNT_FIELD = BASE + 14;
	private static final int DATA_START = BASE + 16;
	public static final int BANK08_POOL_START = 0x047E60;
	public static final int BANK08_POOL_END = 0x048000;

	private Expansion() {
	}

	public static boolean isExpanded(Rom rom) {
		byte[] d = rom.data();
		if (d.length < EXPANDED_SIZE) {
			return false;
		}
		for (int i = 0; i < MAGIC.length; i++) {
			if (d[BASE + i] != MAGIC[i]) {
				return false;
			}
		}
		return true;
	}

	/** Grows the ROM to 2 MiB. Does nothing if it is already expanded. */
	public static void expand(Rom rom) {
		if (isExpanded(rom)) {
			return;
		}
		if (rom.length() != 0x100000) {
			throw new IllegalStateException("Expected a 1 MiB ROM, found " + rom.length() + " bytes");
		}
		rom.resize(EXPANDED_SIZE, (byte) 0xFF);
		byte[] d = rom.data();
		d[0x7FD7] = 0x0B;
		System.arraycopy(MAGIC, 0, d, BASE, MAGIC.length);
		put24(d, NEXT_FREE, DATA_START);
		put24(d, NEXT_FREE_BANK08, BANK08_POOL_START);
		rom.markDirty();
	}

	/** Reserves {@code size} bytes that do not cross a 32 KiB bank; returns the file offset. */
	public static int allocate(Rom rom, int size) {
		requireExpanded(rom);
		if (size > 0x8000) {
			throw new IllegalArgumentException("A block of " + size + " bytes doesn't fit in one 32 KiB LoROM bank");
		}
		byte[] d = rom.data();
		int next = get24(d, NEXT_FREE);
		if ((next & 0x7FFF) + size > 0x8000) {
			next = (next | 0x7FFF) + 1;
		}
		if (next + size > EXPANDED_SIZE) {
			throw new IllegalStateException("The expanded ROM space is full");
		}
		put24(d, NEXT_FREE, next + size);
		return next;
	}

	/** Reserves {@code size} bytes in bank $08 (for piece layouts); returns the file offset. */
	public static int allocateBank08(Rom rom, int size) {
		requireExpanded(rom);
		byte[] d = rom.data();
		int next = get24(d, NEXT_FREE_BANK08);
		if (next + size > BANK08_POOL_END) {
			throw new IllegalStateException("Bank $08 has no room left for another piece layout ("
					+ (BANK08_POOL_END - next) + " bytes free)");
		}
		put24(d, NEXT_FREE_BANK08, next + size);
		return next;
	}

	/**
	 * How far both pools are used in {@code d}: {next free, next free in bank $08}, the starting values if {@code d}
	 * isn't expanded. Two copies of the data with different values have claimed space independently.
	 */
	static int[] used(byte[] d) {
		boolean expanded = d.length >= EXPANDED_SIZE;
		for (int i = 0; expanded && i < MAGIC.length; i++) {
			expanded = d[BASE + i] == MAGIC[i];
		}
		return expanded ? new int[]{get24(d, NEXT_FREE), get24(d, NEXT_FREE_BANK08)}
				: new int[]{DATA_START, BANK08_POOL_START};
	}

	/** File offset and length of the allocation pointers (both pools, together). */
	static final int POINTERS = NEXT_FREE, POINTERS_LENGTH = 6;

	/** The {@link #POINTERS} bytes that record {@code used} (as {@link #used} returns it). */
	static byte[] pointerBytes(int[] used) {
		byte[] b = new byte[POINTERS_LENGTH];
		put24(b, 0, used[0]);
		put24(b, 3, used[1]);
		return b;
	}

	public static int bytesFree(Rom rom) {
		return isExpanded(rom) ? EXPANDED_SIZE - get24(rom.data(), NEXT_FREE) : 0;
	}

	public static int bank08BytesFree(Rom rom) {
		return isExpanded(rom) ? BANK08_POOL_END - get24(rom.data(), NEXT_FREE_BANK08) : BANK08_POOL_END - BANK08_POOL_START;
	}

	private static void requireExpanded(Rom rom) {
		if (!isExpanded(rom)) {
			throw new IllegalStateException("Expand the ROM to 2 MiB first");
		}
	}

	private static int get24(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8 | (d[o + 2] & 0xFF) << 16;
	}

	private static void put24(byte[] d, int o, int v) {
		d[o] = (byte) v;
		d[o + 1] = (byte) (v >> 8);
		d[o + 2] = (byte) (v >> 16);
	}
}
