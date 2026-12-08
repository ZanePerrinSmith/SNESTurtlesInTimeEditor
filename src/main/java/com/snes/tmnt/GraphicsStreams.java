package com.snes.tmnt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every compressed graphics stream the game loads into VRAM, found from the VRAM lists in bank $02.
 * <p>
 * All compressed data goes through one decompressor (its stream pointer is read at {@code $00:9FB8}). Traced in Mesen
 * from power-on through the intro, the title and three demo stages, every stream it loaded into VRAM came from a 5-byte
 * entry of a list in bank $02: a VRAM word address, then a 24-bit stream pointer. A list ends with an odd word (usually
 * {@code $00FF}, {@code $FFFF}, {@code $BFFF} or {@code $01FF}). Pointers read by other code lead to sprite layout sets
 * (Enemy sprites tab) and interleaved stage map data (Stage maps tab), not pixels. The turtles' own tiles aren't
 * compressed; they're sent straight from the ROM each frame (Sprites tab).
 * <p>
 * The lists are found by scanning bank $02 for runs of entries whose pointers lead to complete streams (the commands
 * must end exactly at the stream's stated size). A run is kept if it has at least two entries or ends with a word whose
 * low byte is {@code $FF}. That rule finds all 34 VRAM streams of the trace, and drops the chance matches the scan
 * also turns up (single entries ending in other data).
 */
public final class GraphicsStreams {

	private static final int BANK02 = 0x010000;
	private static final int BANK02_END = 0x018000;

	/** Lists loaded during the attract mode trace that no other tab names, by file offset of their first entry. */
	private static final Map<Integer, String> TRACED = Map.ofEntries(
			Map.entry(0x012223, "Copyright notice (power-on)"),
			Map.entry(0x01223D, "Intro (attract mode)"),
			Map.entry(0x012254, "Intro (attract mode)"),
			Map.entry(0x012502, "Intro (attract mode)"),
			Map.entry(0x012545, "Intro (attract mode)"),
			Map.entry(0x01254D, "Intro (attract mode)"),
			Map.entry(0x0125CF, "Title screen font"),
			Map.entry(0x012598, "Demo (attract mode)"),
			Map.entry(0x012679, "Demo (attract mode)"),
			Map.entry(0x013267, "Demo (attract mode)"),
			Map.entry(0x01278E, "Demo (attract mode)"),
			Map.entry(0x01326F, "Demo (attract mode)"),
			Map.entry(0x013012, "Demo (attract mode)"),
			Map.entry(0x01301A, "Demo (attract mode)"));

	/** What loads a list: {@code kind} 1 a stage area ({@code stage}, {@code area}), 2 the title, 3 the select screen, 0 other. */
	public record Context(String name, int kind, int stage, int area) {
	}

	/** A 5-byte list entry: {@code offset} is its file offset, {@code list} the file offset of its list's first entry. */
	public record Entry(int offset, int list, int vramWord) {
	}

	/** One compressed stream and every list entry that loads it. */
	public static final class Stream {
		public final int fileOffset;
		/** The pointer as the entries hold it (bit 23 is kept when repointing). */
		final int pointer;
		public final List<Entry> entries = new ArrayList<>();
		final byte[] original;
		byte[] data;
		String where = "";
		/** The first loader the editor knows the colours of: a stage area, the title or the select screen. */
		Context context;

		Stream(int fileOffset, int pointer, byte[] data) {
			this.fileOffset = fileOffset;
			this.pointer = pointer;
			this.original = data;
			this.data = data.clone();
		}

		public int length() {
			return data.length;
		}

		public boolean modified() {
			return !Arrays.equals(data, original);
		}

		/** Where the stream is loaded: stages, title, select screen, or the list's address. */
		public String where() {
			return where;
		}

		/** VRAM word address of the first entry that loads it. */
		public int vramWord() {
			return entries.getFirst().vramWord();
		}

		/** Bits per pixel to show it with by default: 2 for BG3's area of VRAM (words $4000-$5FFF), otherwise 4. */
		public int defaultBpp() {
			int v = vramWord();
			return v >= 0x4000 && v < 0x6000 ? 2 : 4;
		}

		/** True if it's loaded where the game keeps sprite tiles (VRAM words $6000-$7FFF). */
		public boolean spriteArea() {
			return vramWord() >= 0x6000;
		}

		public byte[] data() {
			return data;
		}

		public Context context() {
			return context;
		}

		public void setData(byte[] bytes) {
			data = Arrays.copyOf(bytes, original.length);
		}

		@Override
		public String toString() {
			return String.format("%s  VRAM $%04X  %,d bytes  %s%s", address(fileOffset), vramWord(), data.length, modified() ? "* " : "", where);
		}
	}

	private GraphicsStreams() {
	}

	/** A file offset as a LoROM address, the way the README writes them ($0F:F1EA). */
	public static String address(int fileOffset) {
		return String.format("$%02X:%04X", fileOffset >> 15, 0x8000 | (fileOffset & 0x7FFF));
	}

	/** Decompressed length of the stream at {@code fo}, or -1 if it isn't a complete stream. */
	static int streamLength(byte[] d, int fo) {
		if (fo < 0 || fo + 2 > d.length) {
			return -1;
		}
		int size = KonamiLz.compressedSize(d, fo);
		if (size < 4 || size > 0x8000 || fo + size > d.length) {
			return -1;
		}
		int y = 2, out = 0;
		while (y < size) {
			int c = d[fo + y++] & 0xFF;
			if (c < 0x80) {
				y++;
				out += (c >> 2) + 2;
			} else if (c < 0xA0) {
				y += KonamiLz.literals(c);
				out += KonamiLz.literals(c);
			} else if (c < 0xC0) {
				y += (c & 0x1F) + 2;
				out += 2 * ((c & 0x1F) + 2);
			} else if (c < 0xE0) {
				y++;
				out += (c & 0x1F) + 2;
			} else if (c < 0xFF) {
				out += (c & 0x1F) + 2;
			} else {
				out += (d[fo + y++] & 0xFF) + 2;
			}
		}
		return y == size && out > 0 && out <= 0x10000 ? out : -1;
	}

	private static int pointerAt(byte[] d, int o) {
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8 | (d[o + 2] & 0xFF) << 16;
	}

	private static int target(int pointer) {
		int bank = (pointer >> 16) & 0x7F;
		if (bank < 0x01 || bank > 0x3F || (pointer & 0xFFFF) < 0x8000) {
			return -1;
		}
		return Rom.fileOffset(pointer & 0x7FFFFF);
	}

	private static boolean isEntry(byte[] d, int o, Map<Integer, Integer> lengths) {
		if (o < BANK02 || o + 5 > BANK02_END) {
			return false;
		}
		int v = (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
		if ((v & 1) != 0 || v >= 0x8000) {
			return false;
		}
		int fo = target(pointerAt(d, o + 2));
		if (fo < 0) {
			return false;
		}
		int n = lengths.computeIfAbsent(fo, k -> streamLength(d, k));
		// VRAM data comes in whole words and has to fit in VRAM
		return n > 0 && (n & 1) == 0 && v * 2 + n <= 0x10000;
	}

	/** File offsets of the first entry of every VRAM list in bank $02, with the offsets of its entries. */
	static Map<Integer, List<Integer>> lists(byte[] d) {
		Map<Integer, Integer> lengths = new HashMap<>();
		Map<Integer, List<Integer>> out = new LinkedHashMap<>();
		Map<Integer, Integer> owner = new HashMap<>();
		List<Integer> dropped = new ArrayList<>();
		for (int o = BANK02; o + 5 <= BANK02_END; o++) {
			if (!isEntry(d, o, lengths)) {
				continue;
			}
			int s = o;
			while (isEntry(d, s - 5, lengths)) {
				s -= 5;
			}
			if (out.containsKey(s) || dropped.contains(s)) {
				continue;
			}
			List<Integer> entries = new ArrayList<>();
			int e = s;
			while (isEntry(d, e, lengths)) {
				entries.add(e);
				e += 5;
			}
			boolean ended = e + 2 <= d.length && (d[e] & 0xFF) == 0xFF;
			if (!ended && entries.size() < 2) {
				continue;
			}
			// two runs sharing bytes are a misreading of a pointer table, not lists: drop both
			Integer clash = null;
			for (int b = s; b < e + 2; b++) {
				if (owner.containsKey(b)) {
					clash = owner.get(b);
					break;
				}
			}
			if (clash != null) {
				out.remove(clash);
				dropped.add(clash);
				dropped.add(s);
				continue;
			}
			for (int b = s; b < e + 2; b++) {
				owner.put(b, s);
			}
			out.put(s, entries);
		}
		return out;
	}

	/** Every stream, in ROM order, decompressed. */
	public static List<Stream> load(byte[] d) {
		Map<Integer, List<Integer>> lists = lists(d);
		Map<Integer, Context> names = listNames(d, lists);
		Map<Integer, Stream> byOffset = new LinkedHashMap<>();
		for (Map.Entry<Integer, List<Integer>> l : lists.entrySet()) {
			for (int e : l.getValue()) {
				int ptr = pointerAt(d, e + 2);
				int fo = target(ptr);
				Stream s = byOffset.computeIfAbsent(fo, k -> new Stream(k, ptr, KonamiLz.decompress(d, k)));
				s.entries.add(new Entry(e, l.getKey(), (d[e] & 0xFF) | (d[e + 1] & 0xFF) << 8));
			}
		}
		List<Stream> out = new ArrayList<>(byOffset.values());
		out.sort((a, b) -> Integer.compare(a.fileOffset, b.fileOffset));
		for (Stream s : out) {
			List<String> w = new ArrayList<>();
			for (Entry e : s.entries) {
				Context c = names.get(e.list());
				if (!w.contains(c.name())) {
					w.add(c.name());
				}
				if (c.kind() != 0 && (s.context == null || c.kind() < s.context.kind())) {
					s.context = c;
				}
			}
			s.where = String.join(", ", w);
		}
		return out;
	}

	/** A name for each list: the stage areas, title or select screen that load it, else the list's address. */
	private static Map<Integer, Context> listNames(byte[] d, Map<Integer, List<Integer>> lists) {
		Map<Integer, List<String>> stages = new HashMap<>();
		Map<Integer, int[]> firstArea = new HashMap<>();
		for (int s = 0; s < StageMaps.graphicsStages(); s++) {
			for (int a = 0; a < StageMaps.areaCount(d, s); a++) {
				List<Integer> v = StageMaps.vramList(d, StageMaps.graphicsChain(d, s, a));
				if (!v.isEmpty()) {
					String n = StageMaps.NAMES[s].replaceFirst(":.*", "") + "/" + (a + 1);
					firstArea.putIfAbsent(v.getFirst(), new int[]{s, a});
					List<String> l = stages.computeIfAbsent(v.getFirst(), k -> new ArrayList<>());
					if (!l.contains(n)) {
						l.add(n);
					}
				}
			}
		}
		Map<Integer, Context> out = new HashMap<>();
		for (Map.Entry<Integer, List<Integer>> l : lists.entrySet()) {
			int s = l.getKey();
			Context c;
			if (stages.containsKey(s)) {
				int[] sa = firstArea.get(s);
				c = new Context("Stage " + String.join(" ", stages.get(s)).replace("Stage index ", "index "), 1, sa[0], sa[1]);
			} else if (l.getValue().contains(Rom.fileOffset(TitleScreen.VRAM_LIST)) || s == 0x012524) {
				c = new Context("Title screen", 2, -1, -1);
			} else if (l.getValue().contains(SelectScreen.PACK)) {
				c = new Context("Select screen", 3, -1, -1);
			} else if (l.getValue().contains(SelectScreen.OTHER_PACKS[0]) || l.getValue().contains(SelectScreen.OTHER_PACKS[1])) {
				c = new Context("Select screen (other pack)", 0, -1, -1);
			} else if (TRACED.containsKey(s)) {
				c = new Context(TRACED.get(s), 0, -1, -1);
			} else {
				c = new Context("List " + address(s), 0, -1, -1);
			}
			out.put(s, c);
		}
		return out;
	}


	/**
	 * The ROM writes for the changed streams. Only the bytes changed here are put over the stream as it is now in the
	 * ROM (another tab may have changed other parts of it), read through the first entry's current pointer. A stream
	 * that no longer fits after recompressing moves to the expanded ROM, and every list entry that loads it is
	 * repointed.
	 */
	public static List<StageMaps.Write> encode(Rom rom, List<Stream> streams) {
		List<StageMaps.Write> out = new ArrayList<>();
		for (Stream s : streams) {
			if (!s.modified()) {
				continue;
			}
			byte[] d = rom.data();
			int ptr = pointerAt(d, s.entries.getFirst().offset() + 2);
			int at = target(ptr);
			byte[] full = KonamiLz.decompress(d, at);
			for (int i = 0; i < Math.min(s.data.length, full.length); i++) {
				if (s.data[i] != s.original[i]) {
					full[i] = s.data[i];
				}
			}
			byte[] packed = KonamiLz.compress(full);
			if (packed.length > KonamiLz.compressedSize(d, at)) {
				Expansion.expand(rom);
				at = Expansion.allocate(rom, packed.length);
				int addr = Rom.cpuAddress(at) | (ptr & 0x800000);
				byte[] p = {(byte) addr, (byte) (addr >> 8), (byte) (addr >> 16)};
				for (Entry e : s.entries) {
					out.add(new StageMaps.Write(e.offset() + 2, p));
				}
			}
			out.add(new StageMaps.Write(at, packed));
		}
		return out;
	}

	// --- colours ----------------------------------------------------------------------------------------------------

	/** A 256-colour CGRAM image (SNES BGR) to show tiles with, and its name. */
	public record Colours(String name, int[] cg, int first) {
		@Override
		public String toString() {
			return name;
		}
	}

	public static Colours greys() {
		int[] cg = new int[256];
		for (int i = 0; i < 256; i++) {
			int v = (i & 15) * 31 / 15;
			cg[i] = v | v << 5 | v << 10;
		}
		return new Colours("Greys", cg, -1);
	}


	/**
	 * The palette entries in bank $01 that load a whole record: each as the colours it sets over black, named by its
	 * address and the colours it sets. Use one for graphics no stage or screen tab knows the colours of.
	 */
	public static List<Colours> paletteEntries(byte[] d) {
		List<Colours> out = new ArrayList<>();
		for (int[] t : PaletteSet.ENTRY_TABLES) {
			for (int a = t[0]; a + 3 <= t[1]; a += 3) {
				Colours c = paletteEntry(d, a);
				if (c != null) {
					out.add(c);
				}
			}
		}
		return out;
	}

	/** The colours one palette entry sets over black, or null if it isn't a usable entry. */
	private static Colours paletteEntry(byte[] d, int a) {
		int eo = Rom.fileOffset(a);
		int y = (d[eo] & 0xFF) | (d[eo + 1] & 0xFF) << 8;
		if (y < 0x8000) {
			return null;
		}
		int count = StageMaps.u16(d, 0x090000 | y);
		if (count < 1 || count > 0x200) {
			return null;
		}
		StageMaps.PalRecord r;
		try {
			r = StageMaps.Area.readRecord(d, eo);
		} catch (RuntimeException ex) {
			return null;
		}
		if (r.slot < 0x3200 || r.slot >= 0x3400) {
			return null;
		}
		int[] cg = new int[256];
		int[] lo = {256}, hi = {-1};
		int[] words = r.words;
		StageMaps.Area.walk(r.slot, r.count, i -> i < words.length ? words[i] : 0, (x, c) -> {
			int i = (x - 0x3200) / 2;
			if (i >= 0 && i < 256) {
				cg[i] = c & 0x7FFF;
				lo[0] = Math.min(lo[0], i);
				hi[0] = Math.max(hi[0], i);
			}
		}, null);
		if (hi[0] < 0) {
			return null;
		}
		return new Colours(String.format("Palette entry $01:%04X (colours %d-%d)", a & 0xFFFF, lo[0], hi[0]), cg, lo[0]);
	}
}
