package com.snes.tmnt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which animations and poses each turtle uses, as chosen by the player code.
 * <p>
 * The code picks a turtle's animation script or single pose from tables in bank $01 indexed by the character
 * ({@code $14,X} = 2, 4, 6, 8), sometimes in groups (move * 8 + character). Each table group is four consecutive
 * words, Leonardo's to Raphael's. They are found by their contents: four words that are, in order, a script or a
 * frame belonging to Leonardo, Michelangelo, Donatello and Raphael. Scripts that come with a per-character delay
 * table have their delays in a parallel group.
 * <p>
 * The turtles' bodies are drawn alike and coloured by palette, so pointing one turtle's entries at another's
 * animations gives the first turtle the second one's weapon and moves in its own colours.
 * <p>
 * A move's reach and behaviour come from number tables that can't be found by content, so they are listed by
 * address ({@link #MOVE_TABLES}, {@link #CHARACTER_TABLES}). The stats (health, special cost, damage taken) are
 * left alone: they are edited separately on the Characters tab.
 */
public final class Movesets {

	/** A group of four per-character words at {@code offset}; {@code delays} is the parallel delay group or -1. */
	public record Group(int offset, boolean script, int delays) {
	}

	private static final int BANK01 = 0x008000;
	private static final int SCRIPT_AREA = 0x00C29E;
	private static final int FRAME_TABLES_END = 0x00D650;

	/**
	 * Bank $01 tables indexed by {@code $5E} = move * 8 + character, for the 8 combo hits, read by the combo attack
	 * code at $00:BEB0: the attack type ($976B, which sets the hit box's position and size through the tables at
	 * $9885/$98F1/$995D/$9995, so it is the weapon's reach), the hit sound ($9A65), a flip flag ($97EF), the frames
	 * before the hit appears ($96E7) and how long the attack lasts ($9729). See {@link HitBoxes}.
	 */
	static final int[] MOVE_TABLES = {0x976B, 0x9A65, 0x97EF, 0x96E7, 0x9729};
	static final int MOVES = 8;

	/**
	 * Bank $01 tables indexed by the character alone that belong to the moves: the special attack's state
	 * ($95EF, read at $00:B189), another attack state ($95F9, $00:B06A), move timers ($955F, $957D), the throw
	 * range ($964D, $00:B0AF) and two facing flips for poses drawn the other way round ($987B, $9A5B).
	 */
	static final int[] CHARACTER_TABLES = {0x95EF, 0x95F9, 0x955F, 0x957D, 0x964D, 0x987B, 0x9A5B};

	private Movesets() {
	}

	public static List<Group> groups(byte[] d) {
		Map<Integer, TurtleSprites.Turtle> scriptOwner = new HashMap<>();
		for (AnimationScripts.Script s : AnimationScripts.parse(d)) {
			scriptOwner.put(0x8000 | (s.fileOffset() & 0x7FFF), s.turtle());
			if (s.replaces() >= 0) {
				scriptOwner.put(0x8000 | (s.replaces() & 0x7FFF), s.turtle());
			}
		}
		List<int[]> delayTables = AnimationScripts.delayTables(d);
		List<Group> out = new ArrayList<>();
		for (int off = BANK01; off + 8 <= BANK01 + 0x8000; off++) {
			if (off + 8 > SCRIPT_AREA && off < FRAME_TABLES_END) {
				continue;
			}
			boolean scripts = true, frames = true;
			for (int i = 0; i < 4; i++) {
				int w = u16(d, off + 2 * i);
				TurtleSprites.Turtle t = TurtleSprites.Turtle.values()[i];
				scripts &= scriptOwner.get(w) == t;
				frames &= w >= 3 && w % 3 == 0 && w / 3 < TurtleSprites.ORIGINAL_FRAMES && TurtleSprites.Turtle.forFrame(w / 3) == t;
			}
			if (scripts || frames) {
				int delays = -1;
				for (int[] p : delayTables) {
					int run = 1;
					while (scriptOwner.containsKey(u16(d, p[1] + run * 2))) {
						run++;
					}
					int rel = off - p[1];
					if (scripts && rel > 0 && rel + 8 <= run * 2 && u8(d, p[0] + rel + 1) == 0 && u8(d, p[0] + rel + 7) == 0) {
						delays = p[0] + rel;
					}
				}
				out.add(new Group(off, scripts, delays));
				off += 7;
			}
		}
		for (int t : MOVE_TABLES) {
			for (int m = 0; m < MOVES; m++) {
				out.add(new Group(fileOffset(t + 8 * m + 2), false, -1));
			}
		}
		for (int t : CHARACTER_TABLES) {
			out.add(new Group(fileOffset(t + 2), false, -1));
		}
		return out;
	}

	/** File offsets (2 bytes each) {@link #copy} changes for {@code to}, for undo. */
	public static int[] touched(List<Group> groups, TurtleSprites.Turtle to) {
		List<Integer> l = new ArrayList<>();
		for (Group g : groups) {
			l.add(g.offset() + 2 * to.ordinal());
			if (g.delays() >= 0) {
				l.add(g.delays() + 2 * to.ordinal());
			}
		}
		return l.stream().mapToInt(Integer::intValue).toArray();
	}

	/** Makes {@code to} use {@code from}'s animations, poses and animation speeds. */
	public static void copy(byte[] d, List<Group> groups, TurtleSprites.Turtle from, TurtleSprites.Turtle to) {
		for (Group g : groups) {
			System.arraycopy(d, g.offset() + 2 * from.ordinal(), d, g.offset() + 2 * to.ordinal(), 2);
			if (g.delays() >= 0) {
				System.arraycopy(d, g.delays() + 2 * from.ordinal(), d, g.delays() + 2 * to.ordinal(), 2);
			}
		}
	}

	private static int fileOffset(int bank01Address) {
		return Rom.fileOffset(0x010000 | bank01Address);
	}

	private static int u8(byte[] d, int o) {
		return d[o] & 0xFF;
	}

	private static int u16(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}
}
