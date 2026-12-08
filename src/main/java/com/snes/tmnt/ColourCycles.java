package com.snes.tmnt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The stages' colour animation, traced in Mesen. Two kinds:
 * <ul>
 *     <li><b>Rotation</b> ({@code $00:F001}): every few frames, a run of colours in one palette moves along by one (each
 *     colour takes the next one's value, the first goes to the end). Its colours are the palette's own, so they're edited
 *     like any other; its speed is a frame-counter mask in the code.</li>
 *     <li><b>Red flicker</b>: every few frames a step counter goes back and forth (0, 1, ..., n-1, n-2, ..., 0) and each
 *     flickering colour's red level is replaced by an entry of the red level table at {@code $01:A4DF}: the colour's first
 *     entry plus the step. Green and blue come from the palette.</li>
 * </ul>
 * The effects are chosen by stage code: effect number 1-4 from each area's record ({@code $02:BB03}, word 4, run by
 * {@code $00:F025}), stage 4's and stage 9's update routines ({@code $04:E232}, {@code $04:E248}), and stage 5's
 * update routine, which starts effect 4 partway through the stage ({@code $04:E209}). Edits are kept as word changes
 * (code constants and table entries) until written.
 */
public final class ColourCycles {

	public enum Kind {
		ROTATE, FLICKER
	}

	/** The red level table. Entries 0-19 are the ones the flickers read. */
	public static final int RED_TABLE = 0x01A4DF;
	public static final int RED_ENTRIES = 20;
	private static final int AREA_RECORDS = 0x02BB03;
	/** Stage 1's flicker: colour offsets (from palette 5) and first red entries, one word per colour. */
	private static final int STAGE1_COLOURS = 0x01A4C7;
	private static final int STAGE1_FIRST = 0x01A4D3;
	private static final int STAGE1_COUNT = 6;

	public static final class Effect {
		public final Kind kind;
		/** Shown in the editor. */
		public final String name;
		/** When it runs, for the editor. */
		public final String when;
		/** Word holding the speed: rotation, a frame-counter mask (runs every mask+1 frames); flicker, the step timer. */
		final int speedAt;
		// rotation: start address, mask and end constants (end < 0 means a fixed end of 0)
		final int startAt;
		final int maskAt;
		final int endAt;
		// flicker: per colour, where its CGRAM offset and first red entry are kept, and the step count's word
		final int[] colourAt;
		final int colourBase;
		final int[] firstAt;
		final int stepsAt;

		private Effect(Kind kind, String name, String when, int speedAt, int startAt, int maskAt, int endAt, int[] colourAt,
				int colourBase, int[] firstAt, int stepsAt) {
			this.kind = kind;
			this.name = name;
			this.when = when;
			this.speedAt = speedAt;
			this.startAt = startAt;
			this.maskAt = maskAt;
			this.endAt = endAt;
			this.colourAt = colourAt;
			this.colourBase = colourBase;
			this.firstAt = firstAt;
			this.stepsAt = stepsAt;
		}

		@Override
		public String toString() {
			return name;
		}
	}

	private static Effect rotation(String name, String when, int speedAt, int startAt, int maskAt, int endAt) {
		return new Effect(Kind.ROTATE, name, when, speedAt, startAt, maskAt, endAt, null, 0, null, 0);
	}

	private static Effect flicker(String name, String when, int speedAt, int[] colourAt, int colourBase, int[] firstAt,
			int stepsAt) {
		return new Effect(Kind.FLICKER, name, when, speedAt, 0, 0, 0, colourAt, colourBase, firstAt, stepsAt);
	}

	private static int[] words(int at, int n) {
		int[] out = new int[n];
		for (int i = 0; i < n; i++) {
			out[i] = Rom.fileOffset(at + 2 * i);
		}
		return out;
	}

	private static int fo(int snes) {
		return Rom.fileOffset(snes);
	}

	/** Stage 1's neon flicker ($00:F108). */
	static final Effect STAGE1_FLICKER = flicker("Red flicker (neon signs)", "all through the stage", fo(0x00F102),
			words(STAGE1_COLOURS, STAGE1_COUNT), 0xA0, words(STAGE1_FIRST, STAGE1_COUNT), fo(0x00F148));
	/*
	 * Effect n runs the routine in word n-1 of the table at $00:F038 (08 F1 4F F0 40 F0 6B F0): effect 2 is $00:F04F and
	 * effect 3 is $00:F040, not the other way round.
	 */
	/** Effect 2: rotation from $32D8 ($00:F04F), which skips frames while $8A is 2 and $17D8 is 0. */
	static final Effect ROTATE_2 = rotation("Rotation", "all through the area (paused at times in some)", fo(0x00F062),
			fo(0x00F065), fo(0x00F05F), -1);
	/** Effect 3: rotation from $3262 ($00:F040). */
	static final Effect ROTATE_3 = rotation("Rotation", "all through the area", fo(0x00F046), fo(0x00F049), fo(0x00F043), -1);
	/** Effect 4: rotation from $32E6 ($00:F06B), started by stage 5's update routine. */
	static final Effect ROTATE_4 = rotation("Rotation", "from partway through the stage", fo(0x00F074), fo(0x00F077),
			fo(0x00F071), fo(0x00F06C));
	/** Stage 4's flicker ($00:F08A): one colour, at $3200 + $5C. */
	static final Effect STAGE4_FLICKER = flicker("Red flicker", "all through the stage (area 3: only at times)",
			fo(0x00F084), new int[]{-1}, 0x5C, new int[]{fo(0x00F0A1)}, fo(0x00F0B7));
	/** Stage 9's flicker ($00:F0CA): one colour, at $3200 + $E6. */
	static final Effect STAGE9_FLICKER = flicker("Red flicker", "in the later part of the stage", fo(0x00F0C4),
			new int[]{-1}, 0xE6, new int[]{fo(0x00F0E1)}, fo(0x00F0F7));

	/** The colour effects that run in a stage's area. */
	public static List<Effect> forArea(byte[] d, int stage, int area) {
		List<Effect> out = new ArrayList<>();
		int effect = areaEffect(d, stage, area);
		switch (effect) {
			case 1 -> out.add(STAGE1_FLICKER);
			case 2 -> out.add(ROTATE_2);
			case 3 -> out.add(ROTATE_3);
			case 4 -> out.add(ROTATE_4);
			default -> {
			}
		}
		if (stage == 3 && area != 3) {
			out.add(STAGE4_FLICKER);
		}
		if (stage == 4 && !out.contains(ROTATE_4)) {
			out.add(ROTATE_4);
		}
		if (stage == 8) {
			out.add(STAGE9_FLICKER);
		}
		return out;
	}

	/** The effect number in the area's record (word 4), 0 for none. */
	static int areaEffect(byte[] d, int stage, int area) {
		int list = StageMaps.u16(d, AREA_RECORDS + 2 * stage);
		int next = StageMaps.u16(d, AREA_RECORDS + 2 * (stage + 1));
		if (next > list && 2 * area >= next - list) {
			return 0;
		}
		int rec = StageMaps.u16(d, 0x020000 | (list + 2 * area));
		return StageMaps.u16(d, 0x020000 | (rec + 4));
	}

	/** All the effects, for sharing information. */
	static List<String> usedBy(byte[] d, Effect e) {
		List<String> out = new ArrayList<>();
		for (int s = 0; s < StageMaps.STAGES; s++) {
			int areas = StageMaps.areaCount(d, s);
			for (int a = 0; a < areas; a++) {
				if (forArea(d, s, a).contains(e)) {
					out.add(StageMaps.NAMES[s].replaceFirst(":.*", "") + "/" + (a + 1));
				}
			}
		}
		return out;
	}

	/** Pending word changes over the ROM, with the colour animation computed from them. */
	public static final class State {
		private final byte[] rom;
		private final Map<Integer, Integer> edits = new TreeMap<>();

		State(byte[] rom) {
			this.rom = rom;
		}

		int word(int fileOffset) {
			Integer v = edits.get(fileOffset);
			return v != null ? v : (rom[fileOffset] & 0xFF) | (rom[fileOffset + 1] & 0xFF) << 8;
		}

		void set(int fileOffset, int value) {
			value &= 0xFFFF;
			int orig = (rom[fileOffset] & 0xFF) | (rom[fileOffset + 1] & 0xFF) << 8;
			if (value == orig) {
				edits.remove(fileOffset);
			} else {
				edits.put(fileOffset, value);
			}
		}

		boolean modified() {
			return !edits.isEmpty();
		}

		Object snapshot() {
			return new TreeMap<>(edits);
		}

		@SuppressWarnings("unchecked")
		void restore(Object s) {
			edits.clear();
			edits.putAll((Map<Integer, Integer>) s);
		}

		List<StageMaps.Write> writes() {
			List<StageMaps.Write> out = new ArrayList<>();
			for (Map.Entry<Integer, Integer> e : edits.entrySet()) {
				out.add(new StageMaps.Write(e.getKey(), new byte[]{(byte) (int) e.getValue(), (byte) (e.getValue() >> 8)}));
			}
			return out;
		}

		// --- reading the effects --------------------------------------------------------------------------------

		/** Frames between steps. */
		public int period(Effect e) {
			return (word(e.speedAt) & 0xFF) + 1;
		}

		/** The BG colours (palette*16 + colour) the effect animates, in order. */
		public int[] colours(Effect e) {
			if (e.kind == Kind.ROTATE) {
				int x = word(e.startAt), mask = word(e.maskAt), end = e.endAt < 0 ? 0 : word(e.endAt);
				List<Integer> l = new ArrayList<>();
				l.add((x - 0x3200) / 2);
				for (x += 2; (x & mask) != end && l.size() < 16; x += 2) {
					l.add((x - 0x3200) / 2);
				}
				return l.stream().mapToInt(Integer::intValue).toArray();
			}
			int[] out = new int[e.colourAt.length];
			for (int i = 0; i < out.length; i++) {
				out[i] = ((e.colourAt[i] < 0 ? 0 : word(e.colourAt[i])) + e.colourBase) / 2;
			}
			return out;
		}

		public int steps(Effect e) {
			return e.kind == Kind.FLICKER ? word(e.stepsAt) : colours(e).length;
		}

		/** The first red table entry of the effect's {@code i}-th colour. */
		public int firstEntry(Effect e, int i) {
			return word(e.firstAt[i]);
		}

		public int redLevel(int entry) {
			return word(fo(RED_TABLE + 2 * entry));
		}

		// --- editing -------------------------------------------------------------------------------------------

		/**
		 * Sets how many frames pass between steps. A rotation runs when the frame counter's low bits are zero, so its
		 * speed is a power of two (1-128 frames); a flicker's step timer takes 1-256.
		 */
		public void setPeriod(Effect e, int frames) {
			if (e.kind == Kind.ROTATE) {
				if (frames < 1 || frames > 128 || Integer.bitCount(frames) != 1) {
					throw new IllegalArgumentException("A rotation's speed is a power of two: 1, 2, 4 ... 128 frames");
				}
			} else if (frames < 1 || frames > 256) {
				throw new IllegalArgumentException("A flicker step lasts 1-256 frames");
			}
			set(e.speedAt, (word(e.speedAt) & 0xFF00) | (frames - 1));
		}

		/** Sets how many steps a flicker goes through (2 or more; every colour's entries must stay in the table). */
		public void setSteps(Effect e, int steps) {
			check(e, steps, -1, -1);
			set(e.stepsAt, steps);
		}

		public void setFirstEntry(Effect e, int i, int entry) {
			check(e, steps(e), i, entry);
			set(e.firstAt[i], entry);
		}

		public void setRedLevel(int entry, int level) {
			if (entry < 0 || entry >= RED_ENTRIES || level < 0 || level > 31) {
				throw new IllegalArgumentException("Red levels are 0-31, in entries 0-" + (RED_ENTRIES - 1));
			}
			set(fo(RED_TABLE + 2 * entry), level);
		}

		private void check(Effect e, int steps, int changed, int entry) {
			if (e.kind != Kind.FLICKER) {
				throw new IllegalArgumentException("Only a flicker has steps and red entries");
			}
			if (steps < 2) {
				throw new IllegalArgumentException("A flicker needs at least 2 steps");
			}
			for (int i = 0; i < e.firstAt.length; i++) {
				int first = i == changed ? entry : firstEntry(e, i);
				if (first < 0 || first + steps > RED_ENTRIES) {
					throw new IllegalArgumentException("The red entries used (first entry plus steps) must stay within entries 0-"
							+ (RED_ENTRIES - 1));
				}
			}
		}

		// --- animation -----------------------------------------------------------------------------------------

		/** The step counter after {@code t} frames: rotations count up, flickers go back and forth. */
		public int step(Effect e, int t) {
			int n = t / period(e);
			if (e.kind == Kind.ROTATE) {
				return n;
			}
			int steps = steps(e), cycle = 2 * steps - 2;
			int k = n % cycle;
			return k < steps ? k : cycle - k;
		}

		/** Applies the effects at time {@code t} (frames) to {@code cg} (256 SNES colours). */
		public void apply(List<Effect> effects, int t, int[] cg) {
			for (Effect e : effects) {
				int[] c = colours(e);
				int s = step(e, t);
				if (e.kind == Kind.ROTATE) {
					int[] base = new int[c.length];
					for (int i = 0; i < c.length; i++) {
						base[i] = cg[c[i]];
					}
					for (int i = 0; i < c.length; i++) {
						cg[c[i]] = base[(i + s) % c.length];
					}
				} else {
					for (int i = 0; i < c.length; i++) {
						int entry = firstEntry(e, i) + s;
						cg[c[i]] = (cg[c[i]] & 0xFFE0) | (entry < RED_ENTRIES ? redLevel(entry) & 0x1F : 0);
					}
				}
			}
		}
	}
}
