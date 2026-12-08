package com.snes.tmnt;

import java.util.List;

/**
 * Per-type stats of the game's objects (enemies, bosses, their attacks and projectiles, and other stage objects).
 *
 * <p>When an object is spawned, $02:8000 copies an 8-byte record from $02:C08B + type*4 (types are even, $000-$1BE)
 * into the object: health ($4A), hit strength ($44), contact damage ($49), hit effect ($48), the body box used for
 * contact and hits ($18 half-width, $1B half-depth, $1A height) and a movement setting ($5C). Health falls by the
 * damage of each hit ($04:85A0); contact damage is what this object deals to whatever it touches ($03:839D), so an
 * enemy's punches are separate attack objects with their own records.
 */
public final class EnemyTypes {

	static final int TABLE = 0x02C08B;
	public static final int FIRST = 2;
	public static final int LAST = 0x1BE;

	public enum Field {
		HEALTH("Health", 1, "Hits it takes: each hit lowers it by the hit's damage"),
		DAMAGE("Contact damage", 2, "Damage dealt to what it touches (attacks and projectiles)"),
		STRENGTH("Hit strength", 0, "When several hits land at once, the strongest one's damage and effect count"),
		EFFECT("Hit effect", 7, "How what it hits reacts (knockback type)"),
		WIDTH("Half-width", 3, "Body box: half its width (x)"),
		DEPTH("Half-depth", 4, "Body box: half its depth (into the screen)"),
		HEIGHT("Height", 5, "Body box: height above its feet"),
		MOVEMENT("Movement", 6, "Movement setting (bits 0-6; bit 7 is cleared when spawned)");

		public final String label;
		public final int offset;
		public final String tip;

		Field(String label, int offset, String tip) {
			this.label = label;
			this.offset = offset;
			this.tip = tip;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	/**
	 * A character: its name, its sprite set (pointer in the original ROM), the file offset of a stage chain entry that
	 * loads the set (it stays put when an edit moves the set, so it still finds the set then) and its object types.
	 */
	public record Cast(String name, int set, int entry, boolean boss, int... types) {
		@Override
		public String toString() {
			return name;
		}
	}

	/**
	 * The characters identified so far. The bosses were watched in Mesen: each fight was started by setting the stage
	 * ($0082) and area ($008A) during the stage's title card, the boss object (always at $08D0, a second boss at $09B0)
	 * gave its type (object +$14) and its frame pointer (object +$00), and the frame pointer led to a frame of the set.
	 * Splinter was identified from his set's drawings only.
	 */
	public static final List<Cast> CHARACTERS = List.of(
			new Cast("Foot Soldier (purple, stage 1)", 0x0F833E, 0x12644, false, 0x160),
			new Cast("Baxter Stockman (boss, stage 1)", 0x0FC40A, 0x12694, true, 0x144),
			new Cast("Metalhead (boss, stage 2)", 0x0FCA26, 0x127D5, true, 0x146),
			new Cast("Rat King (boss, stage 3)", 0x0FDD22, 0x12913, true, 0x14A),
			new Cast("Tokka and Rahzar (bosses, stage 4)", 0x0FCEC3, 0x12949, true, 0x148, 0x1A0),
			new Cast("Shredder in the Technodrome (boss, stage 4)", 0x0FF070, 0x12A63, true, 0x0FE, 0x166),
			new Cast("Slash (boss, stage 5)", 0x0FE875, 0x12D28, true, 0x150),
			new Cast("Bebop and Rocksteady (bosses, stage 6)", 0x0FDF5C, 0x12BCD, true, 0x1AC, 0x1A8),
			new Cast("Leatherhead (boss, stage 7)", 0x0FD76B, 0x1296B, true, 0x1A2),
			new Cast("Super Shredder (final boss)", 0x0FECF5, 0x12EF8, true, 0x1AE),
			new Cast("Splinter", 0x0F81E0, 0x125D6, false));

	/** Names of types identified in the game (watched in Mesen). */
	public static String name(int type) {
		return switch (type) {
			case 0x160 -> "Foot Soldier (purple, stage 1)";
			case 0x144 -> "Baxter Stockman (boss, stage 1)";
			case 0x146 -> "Metalhead (boss, stage 2)";
			case 0x14A -> "Rat King (boss, stage 3)";
			case 0x148 -> "Tokka (boss, stage 4)";
			case 0x1A0 -> "Rahzar (boss, stage 4)";
			case 0x0FE -> "Shredder in the Technodrome (boss, stage 4)";
			case 0x166 -> "Foot Soldier thrown in the Technodrome fight";
			case 0x150 -> "Slash (boss, stage 5)";
			case 0x1AC -> "Bebop (boss, stage 6)";
			case 0x1A8 -> "Rocksteady (boss, stage 6)";
			case 0x1A2 -> "Leatherhead (boss, stage 7)";
			case 0x1AE -> "Super Shredder (final boss)";
			default -> "";
		};
	}

	/** The identified character drawn with this sprite set (found by its pointer or by a chain entry that loads it), or null. */
	public static Cast characterOfSet(EnemySprites.LayoutSet set) {
		for (Cast c : CHARACTERS) {
			if (c.set() == set.pointer || set.entries.contains(c.entry())) {
				return c;
			}
		}
		return null;
	}

	/** The character's name without the note in brackets, for lists. */
	public static String shortName(Cast c) {
		return c.name().replaceFirst(" \\(.*", "");
	}

	private EnemyTypes() {
	}

	public static boolean supports(Rom rom) {
		if (!StageMaps.supports(rom)) {
			return false;
		}
		byte[] d = rom.data();
		int o = offset(0x160);
		return d[o] == 0x02 && d[o + 1] == 0x10 && d[o + 3] == 0x0D;
	}

	/** File offset of type {@code type}'s record. */
	public static int offset(int type) {
		return Rom.fileOffset(TABLE + type * 4);
	}

	public static int get(byte[] d, int type, Field f) {
		return d[offset(type) + f.offset] & (f == Field.MOVEMENT ? 0x7F : 0xFF);
	}

	public static int max(Field f) {
		return f == Field.MOVEMENT ? 127 : 255;
	}

	public static void set(byte[] d, int type, Field f, int value) {
		if (value < 0 || value > max(f)) {
			throw new IllegalArgumentException(f.label + " must be 0-" + max(f));
		}
		int o = offset(type) + f.offset;
		d[o] = (byte) (f == Field.MOVEMENT ? (d[o] & 0x80) | value : value);
	}
}
