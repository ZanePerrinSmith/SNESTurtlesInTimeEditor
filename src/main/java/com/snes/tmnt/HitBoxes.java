package com.snes.tmnt;

import java.util.ArrayList;
import java.util.List;

/**
 * The turtles' attack hit boxes, worked out from the code and checked in Mesen.
 * <p>
 * An attack spawns a hit object (player 1's at $05C0) whose box comes from an <b>attack type</b> (1-27). The type
 * indexes four tables in bank $01: $9885 (x offset, one word per facing, read by $00:C6C5), $98F1 (height offset,
 * same layout), $995D (half-width, $00:C706) and $9995 (a height byte and a depth byte). The enemy test at
 * $03:82A4 hits when, with the enemy's own box added:
 * <ul>
 *     <li>|dx| &lt; half-width + the enemy's half-width,</li>
 *     <li>the enemy is no more than {@code height} below the box's top (or the box is within the enemy's height above it),</li>
 *     <li>|depth difference| &lt; depth + the enemy's depth.</li>
 * </ul>
 * Types are shared: every attack that uses one changes with it.
 * <p>
 * Which type each attack uses is per turtle: the combo code ($00:BE8D-$00:BEE9) indexes per-move tables by
 * {@code $5E} = move * 8 + character * 2: the type ($976B), the frames before the hit appears ($96E7), how long the
 * attack lasts ($9729) and the animation script ($9831) with its delay ($97AD). Other attacks use fixed types in the
 * code: the dash attack type 3 ($00:B507, move base $68), the Snake Killer type 4 ($00:B5DC, base $70) and an
 * unidentified move type 2 ($00:BFE2, base $50). See {@link Power}.
 */
public final class HitBoxes {

	/** Attack types in the original game (1-27). */
	public static final int ORIGINAL_TYPES = 27;
	/** Attack types once the tables are moved (1-64). */
	public static final int CAPACITY = 64;
	public static final int MOVES = Movesets.MOVES;

	static final int X_OFFSET = 0x9885, HEIGHT_OFFSET = 0x98F1, HALF_WIDTH = 0x995D, SIZE = 0x9995;
	static final int ATTACK_TYPE = 0x976B, WIND_UP = 0x96E7, LENGTH = 0x9729, SCRIPT = 0x9831, DELAY = 0x97AD;

	/** Handler ($00:C56B) that sizes the box itself; the combo attacks can only use types with this handler. */
	static final int GENERAL_HANDLER = 0xC56B;
	/** The code that jumps to a type's handler: {@code LDA $00:C533,X} at $00:C529. */
	private static final int DISPATCH_OPERAND = 0x00C52A;
	private static final int ORIGINAL_DISPATCH = 0x00C533;
	/** Patch sites: the table reads in $00:C6C5 (21 bytes) and $00:C706 (13 bytes). */
	private static final int POSITION_PATCH = 0x00C6E3, POSITION_RESUME = 0x00C6F8;
	private static final int SIZE_PATCH = 0x00C707, SIZE_RESUME = 0x00C714;
	/**
	 * Free space in bank $00 ($00:F858-$00:FFBF is unused) where the moved tables and two helpers go. They end near
	 * $00:FC1A; $00:FE00 on is left for {@link Power}.
	 */
	private static final int FREE_START = 0x00F858, FREE_END = Power.FREE_START;
	private static final int NEW_X = 0x00F860, NEW_Z = NEW_X + 4 * CAPACITY, NEW_W = NEW_Z + 4 * CAPACITY,
			NEW_S = NEW_W + 2 * CAPACITY, NEW_DISPATCH = NEW_S + 2 * CAPACITY, NEW_CODE = NEW_DISPATCH + 2 * (CAPACITY + 4);

	/** A hit box shape. Offsets are for a turtle facing right; the game mirrors the x offset facing left. */
	public record Box(int forward, int up, int halfWidth, int height, int depth) {
	}

	/** One of a turtle's 8 table-driven attacks. {@code script} is a bank $01 address. */
	public record Attack(int type, int windUp, int length, int script, int delay) {
	}

	private HitBoxes() {
	}

	private static int file(int bank01) {
		return Rom.fileOffset(0x010000 | bank01);
	}

	private static int s16(byte[] d, int o) {
		return (short) ((d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8);
	}

	private static int u16(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}

	private static void w16(byte[] d, int o, int v) {
		d[o] = (byte) v;
		d[o + 1] = (byte) (v >> 8);
	}

	/** Whether the hit box tables have been moved to bank $00, making room for new types. */
	public static boolean isMoved(byte[] d) {
		int o = Rom.fileOffset(DISPATCH_OPERAND);
		return ((d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8 | (d[o + 2] & 0xFF) << 16) != ORIGINAL_DISPATCH;
	}

	/** File offsets of the x, height, half-width and size tables and the handler table. */
	private static int[] tables(byte[] d) {
		if (isMoved(d)) {
			return new int[]{Rom.fileOffset(NEW_X), Rom.fileOffset(NEW_Z), Rom.fileOffset(NEW_W), Rom.fileOffset(NEW_S),
					Rom.fileOffset(NEW_DISPATCH)};
		}
		return new int[]{file(X_OFFSET), file(HEIGHT_OFFSET), file(HALF_WIDTH), file(SIZE), Rom.fileOffset(ORIGINAL_DISPATCH)};
	}

	public static int typeCount(byte[] d) {
		if (!isMoved(d)) {
			return ORIGINAL_TYPES;
		}
		int h = tables(d)[4], n = 0;
		while (n < CAPACITY && u16(d, h + 2 * (n + 1)) != 0xFFFF) {
			n++;
		}
		return n;
	}

	/** Whether the combo attacks can use {@code type}: its handler sizes the box (the others are sized by the code that spawns them, or behave specially). */
	public static boolean usable(byte[] d, int type) {
		return type >= 1 && type <= typeCount(d) && u16(d, tables(d)[4] + 2 * type) == GENERAL_HANDLER;
	}

	public static Box box(byte[] d, int type) {
		int[] t = tables(d);
		int i = type - 1;
		return new Box(s16(d, t[0] + 4 * i), -s16(d, t[1] + 4 * i), u16(d, t[2] + 2 * i), d[t[3] + 2 * i] & 0xFF, d[t[3] + 2 * i + 1] & 0xFF);
	}

	/** {offsets, lengths} that {@link #writeBox} changes, for undo. */
	public static int[][] boxBytes(byte[] d, int type) {
		int[] t = tables(d);
		int i = type - 1;
		return new int[][]{{t[0] + 4 * i, t[1] + 4 * i, t[2] + 2 * i, t[3] + 2 * i}, {4, 4, 2, 2}};
	}

	public static void writeBox(byte[] d, int type, Box b) {
		int[] t = tables(d);
		int i = type - 1;
		w16(d, t[0] + 4 * i, b.forward());
		w16(d, t[0] + 4 * i + 2, -b.forward());
		w16(d, t[1] + 4 * i, -b.up());
		w16(d, t[1] + 4 * i + 2, -b.up());
		w16(d, t[2] + 2 * i, b.halfWidth());
		d[t[3] + 2 * i] = (byte) b.height();
		d[t[3] + 2 * i + 1] = (byte) b.depth();
	}

	/** {offsets, lengths} that {@link #move} and {@link #addType} can change, for undo. */
	public static int[][] moveBytes() {
		return new int[][]{{Rom.fileOffset(FREE_START), Rom.fileOffset(POSITION_PATCH), Rom.fileOffset(SIZE_PATCH), Rom.fileOffset(DISPATCH_OPERAND)},
				{FREE_END - FREE_START, POSITION_RESUME - POSITION_PATCH, SIZE_RESUME - SIZE_PATCH, 3}};
	}

	/**
	 * Moves the four hit box tables and the handler table to free space in bank $00 with room for
	 * {@link #CAPACITY} types. The two routines that read the tables with 16-bit addresses (bank $01) are patched
	 * to call helpers that read them with long addresses; the handler jump reads a 24-bit address already.
	 */
	public static void move(byte[] d) {
		if (isMoved(d)) {
			return;
		}
		for (int o = Rom.fileOffset(FREE_START); o < Rom.fileOffset(FREE_END); o++) {
			if ((d[o] & 0xFF) != 0xFF) {
				throw new IllegalStateException("The free space at $00:F858 is in use, so the hit box tables can't be moved.");
			}
		}
		int[] old = tables(d);
		int x = Rom.fileOffset(NEW_X), z = Rom.fileOffset(NEW_Z), w = Rom.fileOffset(NEW_W), s = Rom.fileOffset(NEW_S),
				h = Rom.fileOffset(NEW_DISPATCH);
		java.util.Arrays.fill(d, x, h, (byte) 0);
		java.util.Arrays.fill(d, h, h + 2 * (CAPACITY + 1), (byte) 0xFF);
		System.arraycopy(d, old[0], d, x, 4 * ORIGINAL_TYPES);
		System.arraycopy(d, old[1], d, z, 4 * ORIGINAL_TYPES);
		System.arraycopy(d, old[2], d, w, 2 * ORIGINAL_TYPES);
		System.arraycopy(d, old[3], d, s, 2 * ORIGINAL_TYPES);
		System.arraycopy(d, old[4], d, h, 2 * (ORIGINAL_TYPES + 1));

		// Position helper. In: A = (type-1)*4 + facing*2, X = hit object. Same results as $00:C6E3-$00:C6F7.
		int c = Rom.fileOffset(NEW_CODE);
		int pos = NEW_CODE;
		byte[] posCode = {
				(byte) 0xDA,                                                    // PHX
				(byte) 0xAA,                                                    // TAX
				(byte) 0xBF, (byte) NEW_X, (byte) (NEW_X >> 8), 0x00,           // LDA x,X
				(byte) 0x85, 0x08,                                              // STA $08
				(byte) 0xBF, (byte) NEW_Z, (byte) (NEW_Z >> 8), 0x00,           // LDA z,X
				(byte) 0x85, 0x0A,                                              // STA $0A
				(byte) 0xFA,                                                    // PLX
				0x18, (byte) 0xA5, 0x08, 0x75, 0x08, (byte) 0x85, 0x00,         // CLC; LDA $08; ADC $08,X; STA $00
				0x18, (byte) 0xA5, 0x0A, 0x75, 0x10, (byte) 0x85, 0x04,         // CLC; LDA $0A; ADC $10,X; STA $04
				0x6B};                                                          // RTL
		System.arraycopy(posCode, 0, d, c, posCode.length);
		int size = NEW_CODE + posCode.length;
		// Size helper. In: A = type, X = hit object. Same results as $00:C707-$00:C713.
		byte[] sizeCode = {
				(byte) 0x9B,                                                    // TXY
				0x3A, 0x0A, (byte) 0xAA,                                        // DEC; ASL; TAX
				(byte) 0xBF, (byte) NEW_S, (byte) (NEW_S >> 8), 0x00,           // LDA size,X
				0x48,                                                           // PHA
				(byte) 0xBF, (byte) NEW_W, (byte) (NEW_W >> 8), 0x00,           // LDA width,X
				(byte) 0xBB,                                                    // TYX
				(byte) 0x95, 0x18,                                              // STA $18,X
				0x68,                                                           // PLA
				(byte) 0x95, 0x1A,                                              // STA $1A,X
				0x6B};                                                          // RTL
		System.arraycopy(sizeCode, 0, d, c + posCode.length, sizeCode.length);

		patchCall(d, POSITION_PATCH, POSITION_RESUME, pos);
		patchCall(d, SIZE_PATCH, SIZE_RESUME, size);
		int op = Rom.fileOffset(DISPATCH_OPERAND);
		d[op] = (byte) NEW_DISPATCH;
		d[op + 1] = (byte) (NEW_DISPATCH >> 8);
		d[op + 2] = 0x00;
	}

	/** Replaces the code from {@code at} to {@code resume} with JSL {@code target} and a branch to {@code resume}. */
	private static void patchCall(byte[] d, int at, int resume, int target) {
		int o = Rom.fileOffset(at);
		java.util.Arrays.fill(d, o, Rom.fileOffset(resume), (byte) 0xEA);
		d[o] = 0x22;
		d[o + 1] = (byte) target;
		d[o + 2] = (byte) (target >> 8);
		d[o + 3] = (byte) (target >> 16);
		d[o + 4] = (byte) 0x80;
		d[o + 5] = (byte) (resume - (at + 6));
	}

	/** Adds a type copying {@code source}'s shape and handler, moving the tables first if needed. Returns its number. */
	public static int addType(byte[] d, int source) {
		move(d);
		int n = typeCount(d) + 1;
		if (n > CAPACITY) {
			throw new IllegalStateException("There is room for " + CAPACITY + " hit box types and all are in use.");
		}
		int[] t = tables(d);
		w16(d, t[4] + 2 * n, u16(d, t[4] + 2 * source));
		writeBox(d, n, box(d, source));
		return n;
	}

	private static int slot(int table, int move, TurtleSprites.Turtle t) {
		return file(table + 8 * move + 2 + 2 * t.ordinal());
	}

	public static Attack attack(byte[] d, TurtleSprites.Turtle t, int move) {
		return new Attack(u16(d, slot(ATTACK_TYPE, move, t)), u16(d, slot(WIND_UP, move, t)), u16(d, slot(LENGTH, move, t)),
				u16(d, slot(SCRIPT, move, t)), u16(d, slot(DELAY, move, t)));
	}

	/** File offsets (2 bytes each) {@link #writeAttack} changes, for undo. */
	public static int[] attackBytes(TurtleSprites.Turtle t, int move) {
		return new int[]{slot(ATTACK_TYPE, move, t), slot(WIND_UP, move, t), slot(LENGTH, move, t)};
	}

	public static void writeAttack(byte[] d, TurtleSprites.Turtle t, int move, int type, int windUp, int length) {
		if (!usable(d, type)) {
			throw new IllegalArgumentException("Hit box type " + type + " can't be used by these attacks: the game sizes its box "
					+ "elsewhere or gives it special behaviour. Use one of: " + usableList(d) + ".");
		}
		w16(d, slot(ATTACK_TYPE, move, t), type);
		w16(d, slot(WIND_UP, move, t), windUp);
		w16(d, slot(LENGTH, move, t), length);
	}

	public static String usableList(byte[] d) {
		StringBuilder sb = new StringBuilder();
		for (int t = 1; t <= typeCount(d); t++) {
			if (usable(d, t)) {
				sb.append(sb.isEmpty() ? "" : ", ").append(t);
			}
		}
		return sb.toString();
	}

	/** What uses attack type {@code type}: the turtles' attacks that point at it, and the fixed uses in the code. */
	public static List<String> users(byte[] d, int type) {
		List<String> out = new ArrayList<>();
		switch (type) {
			// The code that starts these passes the type to $00:C685 in Y, or stores it in $14,X itself.
			case 2 -> out.add("every turtle's move $50 ($00:BFDC, not identified yet)");
			case 3 -> out.add("every turtle's dash attack ($00:B501)");
			case 4 -> out.add("every turtle's Snake Killer ($00:B5D3)");
			case 6 -> out.add("every turtle's move $40 ($00:BCB9, not identified yet)");
			case 7 -> out.add("every turtle's special attack ($00:C22C)");
			default -> {
			}
		}
		for (TurtleSprites.Turtle t : TurtleSprites.Turtle.values()) {
			for (int m = 0; m < MOVES; m++) {
				if (attack(d, t, m).type() == type) {
					out.add(t + " attack " + (m + 1));
				}
			}
		}
		return out;
	}
}
