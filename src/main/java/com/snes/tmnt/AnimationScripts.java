package com.snes.tmnt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The turtles' animation scripts.
 * <p>
 * A script is a list of 16-bit words in bank $01 ($C29E-$C659), each a frame number times 3. The last word has bit 15
 * set; after it the script starts over. Player code starts a script with {@code LDA #delay / LDY #script /
 * JSL $04934B}: each frame is shown for delay+1 video frames (routine $04:9356). Many scripts are started with the
 * pointer taken from a per-character table ({@code LDY $14,X / LDA table,Y}); the delay is then either an immediate
 * shared by all four turtles, or taken from a parallel per-character delay table.
 * <p>
 * The game reads scripts with a 16-bit pointer and DB = $01, so they must stay in bank $01. A script made longer
 * than it was is moved to the free end of bank $01 ({@link #POOL_START}), preceded by a word holding the address of
 * the script it replaces, and every place found that starts the old one is pointed at the new one. The old copy is
 * left in place, so anything that still points at it keeps working with the old frames.
 */
public final class AnimationScripts {

	private static final int START = 0x00C29E;
	private static final int END = 0x00C65A;
	/**
	 * Written after a script that was shortened in place, so its old room stays part of it. Bit 15 makes each one an
	 * end marker, but the game stops at the script's own end first, and $7FFE / 3 is no frame, so no script word
	 * equals it (the original data has none).
	 */
	static final int FILLER = 0xFFFE;
	/** Free space at the end of bank $01 (all $FF in the original ROM). */
	public static final int POOL_START = 0x00FE20;
	public static final int POOL_END = 0x010000;
	private static final int TABLE_BANK = 0x01;
	private static final int JSL = 0x22;
	private static final int JML = 0x5C;

	/**
	 * Where the game sets this script's delay: the file offset of the byte. {@code perCharacter} is true for an entry
	 * in a per-character delay table (only this script uses it); otherwise it is an immediate in code, which every
	 * script started from that place shares.
	 */
	public record DelaySite(int fileOffset, int delay, boolean perCharacter) {
	}

	/**
	 * @param refs     file offsets of the 16-bit words that point at this script (code operands and table entries)
	 * @param replaces file offset of the original script this one replaces, or -1
	 */
	public record Script(int fileOffset, int[] frames, List<DelaySite> delays, List<Integer> refs,
						 TurtleSprites.Turtle turtle, int replaces, int room) {
		public String snesAddress() {
			return Rom.snesAddress(fileOffset);
		}

		/** Delay from the code that starts this script, or -1 when it is not known. */
		public int delay() {
			return delays.isEmpty() ? -1 : delays.getFirst().delay();
		}

		/** True when the game starts this script at more than one speed. */
		public boolean mixedDelays() {
			return delays.stream().mapToInt(DelaySite::delay).distinct().count() > 1;
		}

		/** Room in place, in frames (including {@link #FILLER} left by shortening): a longer list has to be moved. */
		public int capacity() {
			return room;
		}
	}

	private record Starts(List<DelaySite> delays, List<Integer> refs) {
	}

	private AnimationScripts() {
	}

	/** All current scripts: the originals, with any that were moved replaced by their new copies. */
	public static List<Script> parse(byte[] d) {
		Map<Integer, Starts> starts = findStarts(d);
		List<Script> out = new ArrayList<>();
		Map<Integer, Integer> replacedBy = new HashMap<>();
		List<Script> moved = new ArrayList<>();
		for (int o = POOL_START; o + 3 < POOL_END && u16(d, o) != 0xFFFF; ) {
			int origin = tableOffset(u16(d, o));
			int start = o + 2;
			int end = scriptEnd(d, start, POOL_END);
			if (end < 0) {
				break;
			}
			int room = afterFiller(d, end, POOL_END);
			moved.add(script(d, start, end, room, starts, origin));
			replacedBy.put(origin, moved.size() - 1);
			o = room;
		}
		for (int start = START; start < END; ) {
			int end = scriptEnd(d, start, END);
			if (end < 0) {
				break;
			}
			int room = afterFiller(d, end, END);
			Integer m = replacedBy.get(start);
			out.add(m == null ? script(d, start, end, room, starts, -1) : moved.get(m));
			start = room;
		}
		return out;
	}

	private static int scriptEnd(byte[] d, int start, int limit) {
		for (int o = start; o + 1 < limit; o += 2) {
			if ((u16(d, o) & 0x8000) != 0) {
				return o + 2;
			}
		}
		return -1;
	}

	/** The offset after any {@link #FILLER} words at {@code o}. */
	private static int afterFiller(byte[] d, int o, int limit) {
		while (o + 1 < limit && u16(d, o) == FILLER) {
			o += 2;
		}
		return o;
	}

	private static Script script(byte[] d, int start, int end, int roomEnd, Map<Integer, Starts> starts, int replaces) {
		int[] frames = new int[(end - start) / 2];
		int[] votes = new int[TurtleSprites.Turtle.values().length];
		int count = TurtleSprites.frameCount(d);
		for (int i = 0; i < frames.length; i++) {
			frames[i] = (u16(d, start + i * 2) & 0x7FFF) / 3;
			if (frames[i] < count) {
				votes[TurtleSprites.owner(d, frames[i]).ordinal()]++;
			}
		}
		int best = 0;
		for (int i = 1; i < votes.length; i++) {
			if (votes[i] > votes[best]) {
				best = i;
			}
		}
		Starts s = starts.getOrDefault(0x8000 | (start & 0x7FFF), new Starts(List.of(), List.of()));
		return new Script(start, frames, s.delays(), s.refs(), TurtleSprites.Turtle.values()[best], replaces, (roomEnd - start) / 2);
	}

	/**
	 * Rewrites a script. A shorter or equal list is written in place; a longer one is moved to free space in bank
	 * $01 and every known place that starts the script is repointed. Returns the script's new file offset.
	 */
	public static int write(Rom rom, Script s, int[] frames) {
		byte[] d = rom.data();
		int count = TurtleSprites.frameCount(d);
		if (frames.length == 0) {
			throw new IllegalArgumentException("A script needs at least one frame");
		}
		for (int f : frames) {
			if (f < 0 || f >= count) {
				throw new IllegalArgumentException("Frame " + f + " does not exist (0-" + (count - 1) + ")");
			}
		}
		if (frames.length <= s.capacity()) {
			putFrames(d, s.fileOffset(), frames);
			for (int i = frames.length; i < s.capacity(); i++) {
				d[s.fileOffset() + 2 * i] = (byte) FILLER;
				d[s.fileOffset() + 2 * i + 1] = (byte) (FILLER >> 8);
			}
			return s.fileOffset();
		}
		if (s.refs().isEmpty()) {
			throw new IllegalArgumentException("The code that starts this script hasn't been found, so it can't be made longer yet");
		}
		int origin = s.replaces() >= 0 ? s.replaces() : s.fileOffset();
		int at = poolNext(d);
		int need = 2 + frames.length * 2;
		if (at + need > POOL_END - 2) {
			throw new IllegalStateException(String.format("Not enough room in bank $01 for a longer script (%d bytes free, %d needed)",
					Math.max(0, POOL_END - 2 - at), need));
		}
		int addr = 0x8000 | (origin & 0x7FFF);
		d[at] = (byte) addr;
		d[at + 1] = (byte) (addr >> 8);
		putFrames(d, at + 2, frames);
		int target = 0x8000 | ((at + 2) & 0x7FFF);
		for (int ref : s.refs()) {
			d[ref] = (byte) target;
			d[ref + 1] = (byte) (target >> 8);
		}
		rom.markDirty();
		return at + 2;
	}

	/** Bytes left for longer scripts. */
	public static int poolFree(byte[] d) {
		return Math.max(0, POOL_END - 2 - poolNext(d));
	}

	private static int poolNext(byte[] d) {
		int o = POOL_START;
		while (o + 3 < POOL_END && u16(d, o) != 0xFFFF) {
			int end = scriptEnd(d, o + 2, POOL_END);
			if (end < 0) {
				break;
			}
			o = afterFiller(d, end, POOL_END);
		}
		return o;
	}

	/** The byte ranges {@link #write} changes for a list of {@code length} frames: {offsets, lengths}, for undo. */
	public static int[][] touchedByWrite(byte[] d, Script s, int length) {
		if (length <= s.capacity()) {
			return new int[][]{{s.fileOffset()}, {s.capacity() * 2}};
		}
		int n = s.refs().size();
		int[] offs = new int[n + 1], lens = new int[n + 1];
		offs[0] = poolNext(d);
		lens[0] = Math.min(2 + length * 2, POOL_END - offs[0]);
		for (int i = 0; i < n; i++) {
			offs[i + 1] = s.refs().get(i);
			lens[i + 1] = 2;
		}
		return new int[][]{offs, lens};
	}

	private static void putFrames(byte[] d, int at, int[] frames) {
		for (int i = 0; i < frames.length; i++) {
			int w = frames[i] * 3 | (i == frames.length - 1 ? 0x8000 : 0);
			d[at + i * 2] = (byte) w;
			d[at + i * 2 + 1] = (byte) (w >> 8);
		}
	}

	/** Other scripts whose speed changes too when this one's is written. */
	public static List<Script> sharingDelay(List<Script> all, Script s) {
		List<Script> out = new ArrayList<>();
		for (Script o : all) {
			if (o.fileOffset() != s.fileOffset() && o.delays().stream().anyMatch(a -> s.delays().stream()
					.anyMatch(b -> a.fileOffset() == b.fileOffset()))) {
				out.add(o);
			}
		}
		return out;
	}

	public static void writeDelay(byte[] d, Script s, int delay) {
		for (DelaySite site : s.delays()) {
			d[site.fileOffset()] = (byte) Math.clamp(delay, 0, 255);
		}
	}

	/**
	 * Finds the places in banks $00-$04 that start a script ({@code JSL} or {@code JML $04934B}):
	 * <ul>
	 *     <li>{@code LDA #dd / LDY #ssss} in either order;</li>
	 *     <li>{@code LDA ssss,Y / TAY / LDA #dd}: a per-character script table with one shared delay;</li>
	 *     <li>{@code LDA dddd,Y / PHA / LDA ssss,Y / TAY / PLA}: parallel per-character delay and script tables;</li>
	 *     <li>{@code LDA ssss,Y / TAY / PLA}: a script table whose delay was pushed earlier (not editable).</li>
	 * </ul>
	 * Tables are read with DB = $01 and indexed by character ($14,X = 2, 4, 6, 8) or by move*8 + character.
	 */
	private static Map<Integer, Starts> findStarts(byte[] d) {
		Map<Integer, Starts> out = new HashMap<>();
		int limit = Math.min(d.length, 0x028000);
		for (int o = 11; o + 4 <= limit; o++) {
			int op = d[o] & 0xFF;
			if ((op != JSL && op != JML) || u8(d, o + 1) != 0x4B || u8(d, o + 2) != 0x93 || u8(d, o + 3) != 0x04) {
				continue;
			}
			int b = o - 6;
			if (u8(d, b) == 0xA9 && u8(d, b + 2) == 0x00 && u8(d, b + 3) == 0xA0) {
				add(out, b + 4, new DelaySite(b + 1, u8(d, b + 1), false), d);
			} else if (u8(d, b) == 0xA0 && u8(d, b + 3) == 0xA9 && u8(d, b + 5) == 0x00) {
				add(out, b + 1, new DelaySite(b + 4, u8(d, b + 4), false), d);
			} else if (u8(d, o - 7) == 0xB9 && u8(d, o - 4) == 0xA8 && u8(d, o - 3) == 0xA9 && u8(d, o - 1) == 0x00) {
				int table = tableOffset(u16(d, o - 6));
				DelaySite site = new DelaySite(o - 2, u8(d, o - 2), false);
				for (int i = 1; isScript(d, table + i * 2); i++) {
					add(out, table + i * 2, site, d);
				}
			} else if (u8(d, o - 9) == 0xB9 && u8(d, o - 6) == 0x48 && u8(d, o - 5) == 0xB9 && u8(d, o - 2) == 0xA8
					&& u8(d, o - 1) == 0x68) {
				int delays = tableOffset(u16(d, o - 8));
				int table = tableOffset(u16(d, o - 4));
				for (int i = 1; isScript(d, table + i * 2) && u8(d, delays + i * 2 + 1) == 0; i++) {
					add(out, table + i * 2, new DelaySite(delays + i * 2, u8(d, delays + i * 2), true), d);
				}
			} else if (u8(d, o - 5) == 0xB9 && u8(d, o - 2) == 0xA8 && u8(d, o - 1) == 0x68) {
				int table = tableOffset(u16(d, o - 4));
				for (int i = 1; isScript(d, table + i * 2); i++) {
					add(out, table + i * 2, null, d);
				}
			}
		}
		return out;
	}

	/**
	 * Parallel per-character delay and script tables ({@code LDA delays,Y / PHA / LDA scripts,Y / TAY / PLA}):
	 * file offsets {delays, scripts}. Entry {@code i} of one goes with entry {@code i} of the other.
	 */
	public static List<int[]> delayTables(byte[] d) {
		List<int[]> out = new ArrayList<>();
		int limit = Math.min(d.length, 0x028000);
		for (int o = 11; o + 4 <= limit; o++) {
			int op = d[o] & 0xFF;
			if ((op == JSL || op == JML) && u8(d, o + 1) == 0x4B && u8(d, o + 2) == 0x93 && u8(d, o + 3) == 0x04
					&& u8(d, o - 9) == 0xB9 && u8(d, o - 6) == 0x48 && u8(d, o - 5) == 0xB9 && u8(d, o - 2) == 0xA8
					&& u8(d, o - 1) == 0x68) {
				out.add(new int[]{tableOffset(u16(d, o - 8)), tableOffset(u16(d, o - 4))});
			}
		}
		return out;
	}

	/** Records that the word at file offset {@code ref} starts a script, optionally with its delay site. */
	private static void add(Map<Integer, Starts> out, int ref, DelaySite site, byte[] d) {
		Starts s = out.computeIfAbsent(u16(d, ref), k -> new Starts(new ArrayList<>(), new ArrayList<>()));
		if (!s.refs().contains(ref)) {
			s.refs().add(ref);
		}
		if (site != null && s.delays().stream().noneMatch(x -> x.fileOffset() == site.fileOffset())) {
			s.delays().add(site);
		}
	}

	private static int tableOffset(int addr) {
		return Rom.fileOffset(TABLE_BANK << 16 | addr);
	}

	private static boolean isScript(byte[] d, int o) {
		if (o < 0 || o + 1 >= d.length) {
			return false;
		}
		int a = tableOffset(u16(d, o));
		return ((a >= START && a < END) || (a >= POOL_START + 2 && a < POOL_END)) && a % 2 == 0;
	}

	private static int u8(byte[] d, int o) {
		return d[o] & 0xFF;
	}

	private static int u16(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}
}
