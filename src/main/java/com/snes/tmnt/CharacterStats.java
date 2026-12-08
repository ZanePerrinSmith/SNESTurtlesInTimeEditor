package com.snes.tmnt;

import java.util.List;

/**
 * Per-character numbers in the player code. Each is a table of 16-bit words in bank $01 indexed by the character
 * number in {@code $14,X} (Leo 2, Mike 4, Don 6, Raph 8), so turtle {@code t} is at {@code table + 2 + 2*t}.
 * <p>
 * Max health was checked in Mesen (player 1 health at WRAM $044A starts at 80, 96, 64, 48).
 */
public final class CharacterStats {

	/** Max health at start ($00:AF72). */
	public static final int HEALTH = 0x9639;
	/** Cap when eating pizza ($00:DB53); the game keeps it equal to max health. */
	private static final int HEALTH_CAP = 0x9E35;
	/** HUD divisor ($00:C89F): bars shown = health / divisor rounded up, 16 bars when full. */
	private static final int HUD_DIVISOR = 0xA04F;
	private static final int HUD_BARS = 16;

	public record Stat(String label, int table, int min, int max, String help) {
		public int fileOffset(TurtleSprites.Turtle t) {
			return offset(table, t);
		}
	}

	public static final List<Stat> STATS = List.of(
			new Stat("Max health", HEALTH, 1, 4080,
					"Health at the start and after pizza. The HUD bar is rescaled so a full bar is still 16 segments."),
			new Stat("Special attack cost", 0x9643, 0, 255,
					"Health the special attack takes ($00:C290). The move is refused when health is not above this ($00:B196). Read from the code, not yet tested in-game."),
			new Stat("Knocked-flying damage", 0x9AE1, 0, 255,
					"Health lost when the turtle is knocked high into the air and lands ($00:BA68). Read from the code, not yet tested in-game."));

	private CharacterStats() {
	}

	public static int read(byte[] d, Stat s, TurtleSprites.Turtle t) {
		int o = s.fileOffset(t);
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}

	/** File offsets {@link #write} may change for this stat and turtle, for undo snapshots. */
	public static int[] touched(Stat s, TurtleSprites.Turtle t) {
		if (s.table() != HEALTH) {
			return new int[]{s.fileOffset(t)};
		}
		return new int[]{s.fileOffset(t), offset(HEALTH_CAP, t), offset(HUD_DIVISOR, t)};
	}

	public static void write(byte[] d, Stat s, TurtleSprites.Turtle t, int value) {
		if (value < s.min() || value > s.max()) {
			throw new IllegalArgumentException(s.label() + " must be between " + s.min() + " and " + s.max());
		}
		put(d, s.fileOffset(t), value);
		if (s.table() == HEALTH) {
			put(d, offset(HEALTH_CAP, t), value);
			put(d, offset(HUD_DIVISOR, t), (value + HUD_BARS - 1) / HUD_BARS);
		}
	}

	private static int offset(int table, TurtleSprites.Turtle t) {
		return Rom.fileOffset(0x010000 | table) + 2 + 2 * t.ordinal();
	}

	private static void put(byte[] d, int o, int v) {
		d[o] = (byte) v;
		d[o + 1] = (byte) (v >> 8);
	}
}
