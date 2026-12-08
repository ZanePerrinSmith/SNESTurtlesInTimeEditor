package com.snes.tmnt;

import java.util.Arrays;
import java.util.List;

/**
 * The manual's "power ratings" (pages 10-13: normal attack, rush attack, special technique, defense, speed), as the
 * numbers the game really uses. All traced in Mesen; see the README's "How the power ratings are stored".
 * <ul>
 * <li><b>Damage</b> is per move and per turtle: the word at {@code $01:9AF3 + $5E} (move base + character), read at
 * $00:C71A when the hit object is set up. Low byte: hit effect; high byte: damage, which the hit takes off the
 * enemy's health.</li>
 * <li><b>Walking speed</b> is one of three 8-direction velocity blocks at {@code $01:9663}, chosen per turtle by the
 * offset table {@code $01:94C1} in $00:ACBD. When {@code $82} is 2 or 7 (probably the surfing stages; not checked)
 * every turtle uses Raphael's. To allow any speed, $00:ACBD is replaced with a jump to a routine in bank $00 that reads one block per
 * turtle, plus one for the surfing stages.</li>
 * <li><b>Defense</b> is max health and landing damage ({@link CharacterStats}): in the game, the damage a turtle takes
 * from a hit ($00:DD06, and a quarter of it at $00:CA97) is the same for every turtle. The editor can add a damage
 * taken multiplier per turtle by routing both through a helper in bank $00.</li>
 * </ul>
 */
public final class Power {

	/** Per-move damage table (bank $01), indexed by move base + character * 2. */
	static final int DAMAGE = 0x9AF3;

	/** A move: its base in the per-move tables and how it was identified. */
	public record Move(String label, int base, String help) {
		public int fileOffset(TurtleSprites.Turtle t) {
			return Rom.fileOffset(0x010000 | DAMAGE) + base + 2 + 2 * t.ordinal() + 1;
		}
	}

	public static final List<Move> NORMAL = List.of(
			new Move("Combo hit 1", 0x08, "First hit of the Y-button combo (traced in Mesen). The combo takes its moves from $01:9873 by hit number."),
			new Move("Combo hit 2", 0x18, "Second hit of the combo ($01:9873)."),
			new Move("Combo hit 3 and on", 0x20, "Third and later hits of the combo ($01:9873). Raphael picks this or the next row at random ($01:9AA7)."),
			new Move("Raphael's other hit 3", 0x10, "Raphael's alternative third hit ($01:9AA7). Only Raphael uses this row."),
			new Move("Jump attack", 0x48, "Y in the air after B (traced in Mesen)."));

	public static final List<Move> RUSH = List.of(
			new Move("Dash attack", 0x68, "Y while dashing, the manual's Bulldozer (traced in Mesen). Its hit box is placed at $00:B501."),
			new Move("Snake Killer", 0x70, "While dashing, B then Y: the sliding kick (traced in Mesen). Its hit box is placed at $00:B5D7."),
			new Move("Foot Flinger", 0x78, "While dashing, B and Y together: the flying kick (traced in Mesen)."));

	public static final List<Move> SPECIAL = List.of(
			new Move("Special attack", 0x30, "Y and B together (traced in Mesen). The same routine takes the special attack cost ($00:C29E)."));

	/** Moves found in the table but not yet matched to a button press. */
	public static final List<Move> OTHER = List.of(
			new Move("Move $00", 0x00, "Not identified yet."),
			new Move("Move $28", 0x28, "Chosen at $00:C744 instead of the next combo hit when $5E is already set. Not identified yet."),
			new Move("Move $38", 0x38, "Not identified yet."),
			new Move("Move $40", 0x40, "Set up at $00:BCAE. 32 for every turtle. Not identified yet."),
			new Move("Move $50", 0x50, "Its hit box is placed at $00:BFDA. Not identified yet."),
			new Move("Move $58", 0x58, "Not identified yet."),
			new Move("Move $60", 0x60, "Not identified yet."),
			new Move("Move $80", 0x80, "Not identified yet; perhaps the Cannon Ball."));

	/** The manual's ratings (1-8) for Leonardo, Michelangelo, Donatello, Raphael, pages 10-13. */
	public static final int[] MANUAL_NORMAL = {5, 6, 5, 4}, MANUAL_RUSH = {5, 4, 5, 8}, MANUAL_SPECIAL = {5, 6, 7, 8},
			MANUAL_DEFENSE = {5, 6, 4, 3}, MANUAL_SPEED = {5, 4, 3, 7};

	public static int damage(byte[] d, Move m, TurtleSprites.Turtle t) {
		return d[m.fileOffset(t)] & 0xFF;
	}

	public static void setDamage(byte[] d, Move m, TurtleSprites.Turtle t, int v) {
		if (v < 0 || v > 255) {
			throw new IllegalArgumentException("Damage must be between 0 and 255");
		}
		d[m.fileOffset(t)] = (byte) v;
	}

	// --- walking speed ------------------------------------------------------------------------------------------

	/** The original routine ($00:ACBD-$00:ACFB) and its two tables in bank $01. */
	static final int WALK_ROUTINE = 0x00ACBD, WALK_TIER = 0x94C1, WALK_VELOCITY = 0x9663;
	/**
	 * Bank $00 space for stat patches: $00:FE00-$00:FFBF (the hit box tables stop before it). Walking speed uses
	 * $00:FE00-$00:FEFF, damage taken $00:FF00-$00:FFBF.
	 */
	public static final int FREE_START = 0x00FE00, FREE_END = 0x00FFC0;
	static final int WALK_END = 0x00FF00;
	static final int NEW_ROUTINE = 0x00FE00, NEW_VELOCITY = 0x00FE60;
	/**
	 * The routine's second entry, {@code LDY #8} for the surfing block: {@code $00:BD09} calls it directly
	 * ({@code JSL $00:ACCB}), so it's sent to the new routine's {@code surf:} label too.
	 */
	static final int WALK_SURF_ENTRY = 0x00ACCB, NEW_SURF = NEW_ROUTINE + 14;
	/** Velocity blocks: one per turtle, then one for the surfing stages. */
	static final int BLOCK = 32, BLOCKS = 5, SURF = 4;
	/** Speeds are 8.8 fixed point pixels per frame. The game's are $0140, $0180 and $0240. */
	public static final int MIN_SPEED = 0x0010, MAX_SPEED = 0x0700;

	public static boolean walkPatched(byte[] d) {
		int o = Rom.fileOffset(WALK_ROUTINE);
		return (d[o] & 0xFF) == 0x5C && u16(d, o + 1) == (NEW_ROUTINE & 0xFFFF) && d[o + 3] == (byte) (NEW_ROUTINE >> 16);
	}

	/** File offset of the 32-byte velocity block {@code block} (0-3 a turtle, 4 the surfing stages) uses. */
	private static int block(byte[] d, int block) {
		if (walkPatched(d)) {
			return Rom.fileOffset(NEW_VELOCITY) + BLOCK * block;
		}
		int character = block == SURF ? 8 : 2 + 2 * block;
		return Rom.fileOffset(0x010000 | WALK_VELOCITY) + u16(d, Rom.fileOffset(0x010000 | WALK_TIER) + character);
	}

	/** Walking speed (8.8 pixels per frame, straight left or right) of a turtle, or of everyone on the surfing stages with {@code t} null. */
	public static int walkSpeed(byte[] d, TurtleSprites.Turtle t) {
		return u16(d, block(d, t == null ? SURF : t.ordinal()));
	}

	/** {offsets, lengths} that {@link #setWalkSpeed} can change, for undo. */
	public static int[][] walkBytes() {
		return new int[][]{{Rom.fileOffset(WALK_ROUTINE), Rom.fileOffset(WALK_SURF_ENTRY), Rom.fileOffset(FREE_START)},
				{4, 4, WALK_END - FREE_START}};
	}

	public static void setWalkSpeed(byte[] d, TurtleSprites.Turtle t, int speed) {
		if (speed < MIN_SPEED || speed > MAX_SPEED) {
			throw new IllegalArgumentException(String.format("Walking speed must be between %.2f and %.2f pixels per frame",
					MIN_SPEED / 256.0, MAX_SPEED / 256.0));
		}
		patchWalk(d);
		int o = block(d, t == null ? SURF : t.ordinal());
		// Right, down-right, down, down-left, left, up-left, up, up-right: x then depth. Diagonals are speed * 181/256,
		// as in the game's own blocks.
		int s = speed, g = speed * 181 >> 8;
		int[] v = {s, 0, g, g, 0, s, -g, g, -s, 0, -g, -g, 0, -s, g, -g};
		for (int i = 0; i < v.length; i++) {
			w16(d, o + 2 * i, v[i]);
		}
	}

	/**
	 * Replaces the walking routine with a jump to one that reads a velocity block per turtle (and one for the surfing
	 * stages) from bank $00, copying the blocks each one uses now. Does nothing if already done.
	 */
	public static void patchWalk(byte[] d) {
		if (walkPatched(d)) {
			jml(d, WALK_SURF_ENTRY, NEW_SURF); // patches from older versions of the editor lack it
			return;
		}
		for (int o = Rom.fileOffset(FREE_START); o < Rom.fileOffset(WALK_END); o++) {
			if ((d[o] & 0xFF) != 0xFF) {
				throw new IllegalStateException("The free space at $00:FE00 is in use, so walking speed can't be changed.");
			}
		}
		int table = Rom.fileOffset(NEW_VELOCITY);
		for (int b = 0; b < BLOCKS; b++) {
			System.arraycopy(d, block(d, b), d, table + BLOCK * b, BLOCK);
		}
		// Same results as $00:ACBD-$00:ACFB, but block = character * 16 - 32 from a long-addressed table.
		int z = NEW_VELOCITY - BLOCK + 2, x = NEW_VELOCITY - BLOCK;
		byte[] code = {
				(byte) 0xB4, 0x14,                                  // LDY $14,X      character 2-8
				(byte) 0xA5, (byte) 0x82,                           // LDA $82
				(byte) 0xC9, 0x02, 0x00,                            // CMP #2
				(byte) 0xF0, 0x05,                                  // BEQ surf
				(byte) 0xC9, 0x07, 0x00,                            // CMP #7
				(byte) 0xD0, 0x03,                                  // BNE +3
				(byte) 0xA0, 0x0A, 0x00,                            // surf: LDY #10  (the fifth block)
				(byte) 0x98, 0x0A, 0x0A, 0x0A, 0x0A,                // TYA; ASL x4
				(byte) 0x85, 0x10,                                  // STA $10
				0x74, 0x1E, 0x74, 0x22,                             // STZ $1E,X; STZ $22,X
				(byte) 0xB5, 0x5C, 0x0A, 0x0A,                      // LDA $5C,X; ASL; ASL   (direction * 4)
				0x18, 0x65, 0x10,                                   // CLC; ADC $10
				(byte) 0xDA, (byte) 0xAA,                           // PHX; TAX
				(byte) 0xBF, (byte) z, (byte) (z >> 8), (byte) (z >> 16),   // LDA depth,X
				(byte) 0x85, 0x10,                                  // STA $10
				(byte) 0xBF, (byte) x, (byte) (x >> 8), (byte) (x >> 16),   // LDA x,X
				(byte) 0xFA,                                        // PLX
				(byte) 0x95, 0x1D,                                  // STA $1D,X
				(byte) 0x89, 0x00, (byte) 0x80,                     // BIT #$8000
				(byte) 0xF0, 0x07,                                  // BEQ +7
				(byte) 0xB5, 0x1E, 0x09, 0x00, (byte) 0xFF, (byte) 0x95, 0x1E,  // LDA $1E,X; ORA #$FF00; STA $1E,X
				(byte) 0xA5, 0x10,                                  // LDA $10
				(byte) 0x95, 0x21,                                  // STA $21,X
				(byte) 0x89, 0x00, (byte) 0x80,                     // BIT #$8000
				(byte) 0xF0, 0x07,                                  // BEQ +7
				(byte) 0xB5, 0x22, 0x09, 0x00, (byte) 0xFF, (byte) 0x95, 0x22,  // LDA $22,X; ORA #$FF00; STA $22,X
				0x6B};                                              // RTL
		if (NEW_ROUTINE + code.length > NEW_VELOCITY) {
			throw new IllegalStateException("walking routine too long");
		}
		if ((code[14] & 0xFF) != 0xA0 || code[15] != 0x0A) {
			throw new IllegalStateException("surf: label moved");
		}
		System.arraycopy(code, 0, d, Rom.fileOffset(NEW_ROUTINE), code.length);
		jml(d, WALK_ROUTINE, NEW_ROUTINE);
		jml(d, WALK_SURF_ENTRY, NEW_SURF);
	}

	/** Writes {@code JML target} at {@code at} (both CPU addresses). */
	private static void jml(byte[] d, int at, int target) {
		int o = Rom.fileOffset(at);
		d[o] = 0x5C;
		d[o + 1] = (byte) target;
		d[o + 2] = (byte) (target >> 8);
		d[o + 3] = (byte) (target >> 16);
	}

	// --- damage taken -------------------------------------------------------------------------------------------

	/**
	 * The two places a hit lowers a turtle's health: {@code SEC; LDA $4A,X; SBC $56,X} at $00:DD06 (5 bytes, every hit
	 * seen in Mesen) and {@code STA $00; SEC; LDA $4A,X; SBC $00} at $00:CAA0 (7 bytes, a quarter of the damage, in a
	 * case not identified yet).
	 */
	static final int HIT_SITE = 0x00DD06, HIT_LENGTH = 5, QUARTER_SITE = 0x00CAA0, QUARTER_LENGTH = 7;
	static final int DEF_START = WALK_END, DEF_END = FREE_END;
	static final int HIT_HELPER = 0x00FF00, QUARTER_HELPER = 0x00FF10, SCALE = 0x00FF20;
	/** Multiplier per character, in 16ths, one byte at {@code table + character} (2, 4, 6, 8). */
	static final int DEF_TABLE = 0x00FFB0;
	/** Damage taken multipliers are in 16ths: 16 is the game's own damage. */
	public static final int TAKEN_ONE = 16, MAX_TAKEN = 128;

	public static boolean takenPatched(byte[] d) {
		int o = Rom.fileOffset(HIT_SITE);
		return (d[o] & 0xFF) == 0x22 && u16(d, o + 1) == (HIT_HELPER & 0xFFFF) && d[o + 3] == (byte) (HIT_HELPER >> 16);
	}

	/** Damage taken multiplier of {@code t} in 16ths (16 = the damage the game deals). */
	public static int damageTaken(byte[] d, TurtleSprites.Turtle t) {
		return takenPatched(d) ? d[Rom.fileOffset(DEF_TABLE) + 2 + 2 * t.ordinal()] & 0xFF : TAKEN_ONE;
	}

	/** {offsets, lengths} that {@link #setDamageTaken} can change, for undo. */
	public static int[][] takenBytes() {
		return new int[][]{{Rom.fileOffset(HIT_SITE), Rom.fileOffset(QUARTER_SITE), Rom.fileOffset(DEF_START)},
				{HIT_LENGTH, QUARTER_LENGTH, DEF_END - DEF_START}};
	}

	public static void setDamageTaken(byte[] d, TurtleSprites.Turtle t, int sixteenths) {
		if (sixteenths < 0 || sixteenths > MAX_TAKEN) {
			throw new IllegalArgumentException("Damage taken must be between 0 and " + (MAX_TAKEN / TAKEN_ONE) + " times");
		}
		patchTaken(d);
		d[Rom.fileOffset(DEF_TABLE) + 2 + 2 * t.ordinal()] = (byte) sixteenths;
	}

	/**
	 * Routes both health losses through helpers that scale the damage by the turtle's multiplier: health -
	 * round(damage * m / 16). Every multiplier starts at 16, which gives the game's own results. Does nothing if
	 * already done.
	 */
	public static void patchTaken(byte[] d) {
		if (takenPatched(d)) {
			return;
		}
		for (int o = Rom.fileOffset(DEF_START); o < Rom.fileOffset(DEF_END); o++) {
			if ((d[o] & 0xFF) != 0xFF) {
				throw new IllegalStateException("The free space at $00:FF00 is in use, so damage taken can't be changed.");
			}
		}
		// Health - A, with the flags of the subtraction for the BPL that follows each site: ~A + 1 + health.
		byte[] subtract = {
				0x49, (byte) 0xFF, (byte) 0xFF,                     // EOR #$FFFF
				0x38,                                               // SEC
				0x75, 0x4A,                                         // ADC $4A,X
				0x6B};                                              // RTL
		byte[] hit = concat(new byte[]{
				(byte) 0xB5, 0x56,                                  // LDA $56,X      damage
				0x20, (byte) SCALE, (byte) (SCALE >> 8)}, subtract); // JSR scale
		byte[] quarter = concat(new byte[]{
				0x20, (byte) SCALE, (byte) (SCALE >> 8),            // JSR scale      A = quarter damage
				(byte) 0x85, 0x00}, subtract);                      // STA $00        as the original leaves it
		int t = DEF_TABLE;
		byte[] scale = {
				(byte) 0x89, 0x00, (byte) 0xFF,                     // BIT #$FF00     over 255: leave it
				(byte) 0xF0, 0x01,                                  // BEQ +1
				0x60,                                               // RTS
				0x5A, (byte) 0xDA, 0x48,                            // PHY; PHX; PHA  damage at 1,S
				(byte) 0xB4, 0x14,                                  // LDY $14,X      character
				(byte) 0xBB,                                        // TYX
				(byte) 0xBF, (byte) t, (byte) (t >> 8), (byte) (t >> 16),  // LDA table,X
				0x29, (byte) 0xFF, 0x00,                            // AND #$00FF
				(byte) 0xA8,                                        // TAY            multiplier, in 16ths
				(byte) 0xA9, 0x08, 0x00,                            // LDA #8         to round
				(byte) 0xC0, 0x00, 0x00,                            // loop: CPY #0
				(byte) 0xF0, 0x06,                                  // BEQ done
				0x18, 0x63, 0x01,                                   // CLC; ADC 1,S
				(byte) 0x88,                                        // DEY
				(byte) 0x80, (byte) 0xF5,                           // BRA loop
				0x4A, 0x4A, 0x4A, 0x4A,                             // done: LSR x4
				(byte) 0x83, 0x01,                                  // STA 1,S
				0x68, (byte) 0xFA, 0x7A,                            // PLA; PLX; PLY
				0x60};                                              // RTS
		if (HIT_HELPER + hit.length > QUARTER_HELPER || QUARTER_HELPER + quarter.length > SCALE || SCALE + scale.length > DEF_TABLE) {
			throw new IllegalStateException("damage taken helpers too long");
		}
		System.arraycopy(hit, 0, d, Rom.fileOffset(HIT_HELPER), hit.length);
		System.arraycopy(quarter, 0, d, Rom.fileOffset(QUARTER_HELPER), quarter.length);
		System.arraycopy(scale, 0, d, Rom.fileOffset(SCALE), scale.length);
		for (int c = 2; c <= 8; c += 2) {
			d[Rom.fileOffset(DEF_TABLE) + c] = TAKEN_ONE;
		}
		callAt(d, HIT_SITE, HIT_LENGTH, HIT_HELPER);
		callAt(d, QUARTER_SITE, QUARTER_LENGTH, QUARTER_HELPER);
	}

	/** JSL {@code target} at {@code at}, then NOPs to fill {@code length} bytes (NOP keeps the helper's flags). */
	private static void callAt(byte[] d, int at, int length, int target) {
		int o = Rom.fileOffset(at);
		Arrays.fill(d, o, o + length, (byte) 0xEA);
		d[o] = 0x22;
		d[o + 1] = (byte) target;
		d[o + 2] = (byte) (target >> 8);
		d[o + 3] = (byte) (target >> 16);
	}

	private static byte[] concat(byte[] a, byte[] b) {
		byte[] r = Arrays.copyOf(a, a.length + b.length);
		System.arraycopy(b, 0, r, a.length, b.length);
		return r;
	}

	/** Every damage offset of {@code moves} for {@code t}, for undo snapshots (1 byte each). */
	public static int[] damageBytes(List<Move> moves, TurtleSprites.Turtle t) {
		return moves.stream().mapToInt(m -> m.fileOffset(t)).toArray();
	}

	private Power() {
	}

	private static int u16(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}

	private static void w16(byte[] d, int o, int v) {
		d[o] = (byte) v;
		d[o + 1] = (byte) (v >> 8);
	}
}
