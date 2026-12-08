package com.snes.tmnt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Sprites of the enemies and other stage objects (everything but the turtles).
 *
 * <p>Each stage area's graphics chain (bank $02) starts with layout commands: a command byte of $C0 or more, then 5-byte
 * entries (a 24-bit pointer to a compressed layout set, and the WRAM address in bank $7E to build it at; bit 15 of that
 * address set means another entry follows). The loader at $00:998F decompresses each set to $7E:4790 and $00:93C2
 * builds it into the frames the sprite drawer ($00:92FB) reads: a piece count, then 7 bytes per piece (x word, y word,
 * tile, attributes, size). A set holds: a frame count, a piece-count word, a piece count per frame, then the x offsets,
 * y offsets, tiles and attributes of all pieces (signed bytes for the offsets; attribute bit 4 = 16x16, bits 1-3 =
 * palette, bit 0 = second name table, bits 6-7 = flips). With a command byte whose low digit is C, tiles below $60 move
 * up by $30 and palette bit 0 is set. Objects point straight at the built frames, so a set keeps its frame and piece
 * counts; pieces can be moved, retiled, recoloured and flipped.
 */
public final class EnemySprites {

	/** A layout set: its compressed stream and where the stage chains load it. */
	public static final class LayoutSet {
		public final int pointer;
		public final int fileOffset;
		/** File offsets of the chain entries that load it (their first three bytes are the pointer). */
		final List<Integer> entries = new ArrayList<>();
		/** Stage/area labels ("1/2") that load it, with the WRAM address and whether it's the shifted variant. */
		public final List<String> users = new ArrayList<>();
		final List<int[]> usersAt = new ArrayList<>();
		/** WRAM address of the first load, and whether that load shifts tiles and palettes (command byte $xC). */
		public int wram;
		public boolean shifted;

		LayoutSet(int pointer) {
			this.pointer = pointer;
			this.fileOffset = Rom.fileOffset(pointer);
		}

		/** The first stage and area that load it (0-based). */
		public int[] firstUser() {
			return usersAt.get(0);
		}

		@Override
		public String toString() {
			EnemyTypes.Cast c = EnemyTypes.characterOfSet(this);
			String n = c == null ? "" : EnemyTypes.shortName(c);
			return String.format("%s$%06X (first in %s, $7E:%04X)", n.isEmpty() ? "" : n + ": ", pointer, users.get(0), wram);
		}
	}

	/** Decoded frames of one layout set. */
	public static final class Frames {
		public final int[] counts;
		public final int[] x, y, tile, attr;
		private final int[] first;
		private final int tail;
		private final byte[] extra;

		Frames(byte[] s) {
			int n = s[0] & 0xFF, p = (s[1] & 0xFF) | (s[2] & 0xFF) << 8;
			counts = new int[n];
			first = new int[n];
			int sum = 0;
			for (int i = 0; i < n; i++) {
				counts[i] = s[3 + i] & 0xFF;
				first[i] = sum;
				sum += counts[i];
			}
			x = new int[p];
			y = new int[p];
			tile = new int[p];
			attr = new int[p];
			int o = 3 + n;
			for (int i = 0; i < p; i++) {
				x[i] = s[o + i];
				y[i] = s[o + p + i];
				tile[i] = s[o + 2 * p + i] & 0xFF;
				attr[i] = s[o + 3 * p + i] & 0xFF;
			}
			tail = o + 4 * p;
			extra = Arrays.copyOfRange(s, Math.min(tail, s.length), s.length);
		}

		Frames(Frames o) {
			counts = o.counts;
			first = o.first;
			tail = o.tail;
			extra = o.extra;
			x = o.x.clone();
			y = o.y.clone();
			tile = o.tile.clone();
			attr = o.attr.clone();
		}

		public int frames() {
			return counts.length;
		}

		/** Index of piece {@code k} of frame {@code f}. */
		public int piece(int f, int k) {
			return first[f] + k;
		}

		byte[] bytes() {
			int n = counts.length, p = x.length;
			byte[] b = new byte[tail + extra.length];
			b[0] = (byte) n;
			b[1] = (byte) p;
			b[2] = (byte) (p >> 8);
			for (int i = 0; i < n; i++) {
				b[3 + i] = (byte) counts[i];
			}
			int o = 3 + n;
			for (int i = 0; i < p; i++) {
				b[o + i] = (byte) x[i];
				b[o + p + i] = (byte) y[i];
				b[o + 2 * p + i] = (byte) tile[i];
				b[o + 3 * p + i] = (byte) attr[i];
			}
			System.arraycopy(extra, 0, b, tail, extra.length);
			return b;
		}

		boolean sameAs(Frames o) {
			return Arrays.equals(x, o.x) && Arrays.equals(y, o.y) && Arrays.equals(tile, o.tile) && Arrays.equals(attr, o.attr);
		}
	}

	private EnemySprites() {
	}

	private static boolean validPointer(byte[] d, int p) {
		int bank = (p >> 16) & 0x7F;
		return (p & 0xFFFF) >= 0x8000 && bank >= 0x01 && bank < 0x40 && Rom.fileOffset(p) + 4 < d.length;
	}

	/** Every layout set the stage chains load, in order of first use. */
	public static List<LayoutSet> sets(byte[] d) {
		Map<Integer, LayoutSet> out = new LinkedHashMap<>();
		for (int s = 0; s < StageMaps.graphicsStages(); s++) {
			for (int a = 0; a < StageMaps.areaCount(d, s); a++) {
				int o = StageMaps.graphicsChain(d, s, a);
				for (int guard = 0; guard < 16 && o >= 0 && (d[o] & 0xFF) >= 0xC0; guard++) {
					int cmd = d[o] & 0xFF;
					o++;
					boolean more = true, ok = true;
					for (int k = 0; more && k < 32; k++, o += 5) {
						int src = (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8 | (d[o + 2] & 0xFF) << 16;
						int dst = (d[o + 3] & 0xFF) | (d[o + 4] & 0xFF) << 8;
						if (!validPointer(d, src)) {
							ok = false;
							break;
						}
						LayoutSet set = out.computeIfAbsent(src, LayoutSet::new);
						if (set.users.isEmpty()) {
							set.wram = dst | 0x8000;
							set.shifted = (cmd & 0x0F) == 0x0C;
						}
						if (!set.entries.contains(o)) {
							set.entries.add(o);
						}
						String label = StageMaps.NAMES[s].replaceFirst(":.*", "") + "/" + (a + 1);
						if (!set.users.contains(label)) {
							set.users.add(label);
							set.usersAt.add(new int[]{s, a});
						}
						more = (dst & 0x8000) != 0;
					}
					if (!ok) {
						break;
					}
				}
			}
		}
		return new ArrayList<>(out.values());
	}

	public static Frames decode(byte[] d, LayoutSet set) {
		return new Frames(KonamiLz.decompress(d, set.fileOffset));
	}

	/** The WRAM address (bank $7E) the game builds frame {@code f} at, for the set's first load. */
	public static int wramOf(LayoutSet set, Frames fr, int f) {
		int a = set.wram;
		for (int i = 0; i < f; i++) {
			a += 1 + 7 * fr.counts[i];
		}
		return a;
	}

	/** The piece as the game draws it: tile name (0-511), palette (0-7), flips and size, for a set loaded {@code shifted}. */
	public static int drawnTile(Frames fr, int p, boolean shifted) {
		int t = fr.tile[p];
		if (shifted && t < 0x60) {
			t = (t + 0x30) & 0xFF;
		}
		return t | (fr.attr[p] & 1) << 8;
	}

	public static int drawnPalette(Frames fr, int p, boolean shifted) {
		return ((fr.attr[p] | (shifted ? 2 : 0)) >> 1) & 7;
	}

	public static boolean large(Frames fr, int p) {
		return (fr.attr[p] & 0x10) != 0;
	}

	/**
	 * Writes for a set's edited frames: recompressed in place if they fit, otherwise in the expanded ROM with every chain
	 * entry that loads the set repointed.
	 */
	public static List<StageMaps.Write> encode(Rom rom, LayoutSet set, Frames edited) {
		List<StageMaps.Write> out = new ArrayList<>();
		byte[] d = rom.data();
		byte[] packed = KonamiLz.compress(edited.bytes());
		int at = set.fileOffset;
		if (packed.length > KonamiLz.compressedSize(d, set.fileOffset)) {
			Expansion.expand(rom);
			at = Expansion.allocate(rom, packed.length);
			int addr = Rom.cpuAddress(at);
			byte[] ptr = {(byte) addr, (byte) (addr >> 8), (byte) (addr >> 16)};
			for (int e : entriesLoading(rom.data(), set)) {
				out.add(new StageMaps.Write(e, ptr));
			}
		}
		out.add(new StageMaps.Write(at, packed));
		return out;
	}

	/**
	 * Chain entries that load the set: those found in the stage chains, and any other copy of its 3-byte pointer in bank
	 * $02 (lists loaded outside the stages, such as the title and attract mode).
	 */
	static List<Integer> entriesLoading(byte[] d, LayoutSet set) {
		List<Integer> out = new ArrayList<>(set.entries);
		byte[] ptr = {(byte) set.pointer, (byte) (set.pointer >> 8), (byte) (set.pointer >> 16)};
		for (int o = 0x010000; o + 5 <= 0x018000; o++) {
			if (!out.contains(o) && Arrays.equals(d, o, o + 3, ptr, 0, 3)) {
				out.add(o);
			}
		}
		return out;
	}
}
