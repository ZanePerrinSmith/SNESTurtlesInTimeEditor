package com.snes.tmnt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Stage maps (background layouts), as traced in Mesen.
 * <p>
 * A stage background layer is built from three levels of data, all decompressed into WRAM bank $7F when an area
 * starts ({@code $00:9C5E} with the {@link KonamiLz} format):
 * <ul>
 *     <li><b>Map</b>: a list of screen numbers, left to right. Two length-prefixed lists per area (playfield, then
 *     back layer) in bank $02, from the table at {@code $02:BA6F} (stage, then area). Copied to $7F:8E00 and
 *     $7F:CE00 by {@code $04:DDB5}.</li>
 *     <li><b>Screens</b>: 256x256 pixels = 8x8 blocks, 64 bytes of block numbers, row by row. Screen 0 is never
 *     loaded (all block 0); screen 1 starts at $7F:B040 (playfield) or $7F:F040 (back layer).</li>
 *     <li><b>Blocks</b>: 32x32 pixels = 4x4 SNES tilemap words (tile, palette, priority, flips), row by row; 32 bytes
 *     each, at $7F:9000 (playfield) or $7F:D000 (back layer). The low and high bytes are compressed as two separate
 *     streams (a source bank with bit 7 set makes the decompressor write every other byte). A block whose first word
 *     is $FFxx is block xx mirrored left to right ({@code $00:989C}).</li>
 * </ul>
 * The streams are listed in a pack per area: table {@code $02:B9D9} (stage, then area) points at a word, then 6-byte
 * entries (WRAM address, bank, 24-bit stream pointer) ending with $FFFF. Tiles come from the area's graphics chain
 * ({@code $01:A063}, its VRAM list) and colours from its palette list ({@code $01:A0F5}, loaded by {@code $00:A444});
 * both are only used here to draw the map.
 */
public final class StageMaps {

	public static final int STAGES = 12;
	private static final int PACK_TABLE = 0x02B9D9;
	private static final int MAP_TABLE = 0x02BA6F;
	private static final int GFX_TABLE = 0x01A063;
	private static final int PAL_TABLE = 0x01A0F5;
	private static final int GFX_STAGES = 11;
	private static final int PAL_SLOTS = 0x018A16;
	/**
	 * Status bar palettes (BG palettes 0 and 1), loaded by the status bar code rather than the stage's palette list:
	 * entries for player 1's palette (one per turtle), player 2's, and the text colours both share.
	 */
	private static final int STATUS_P1 = 0x018B98;
	private static final int STATUS_P2 = 0x018BA4;
	private static final int[] STATUS_TEXT = {0x018BB0, 0x018BB3};
	/** The status bar entry table, for repointing (entries $01:8B98-$01:8BB8). */
	private static final int STATUS_TABLE = 0x018B98;
	private static final int STATUS_TABLE_ENTRIES = 11;
	/** The turtles in the order of the status bar palettes (each has its own colour there). */
	public static final String[] STATUS_TURTLES = {"Leonardo", "Michelangelo", "Donatello", "Raphael"};
	/** BG1/BG2 character base in VRAM (bytes). */
	private static final int CHR_BASE = 0x4000;
	/** Sprite character base in VRAM (bytes): OBSEL selects word $6000, with the second name table straight after. */
	static final int OBJ_BASE = 0xC000;

	public static final String[] NAMES = {
			"1: Big Apple, 3 A.M.", "2: Alleycat Blues", "3: Sewer Surfin'", "4: Technodrome", "5: Prehistoric Turtlesaurus",
			"6: Skull and Crossbones", "7: Bury My Shell at Wounded Knee", "Stage index 7", "Stage index 8 (Starbase)",
			"Stage index 9", "Stage index 10", "Stage index 11"};

	public enum Layer {
		PLAYFIELD("Playfield (front)", 0x9000, 0xB000, 0x1000, 0),
		BACK("Back layer", 0xD000, 0xF000, 0x1000, 1);

		public final String label;
		final int blocks;
		final int screens;
		final int screensRoom;
		final int mapList;

		Layer(String label, int blocks, int screens, int screensRoom, int mapList) {
			this.label = label;
			this.blocks = blocks;
			this.screens = screens;
			this.screensRoom = screensRoom;
			this.mapList = mapList;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	/** A compressed stream loaded by a pack entry. {@code entry} is the file offset of the entry. */
	private record Stream(int entry, int dest, boolean interleaved, int fileOffset, int length) {
	}

	/** A graphics stream from an area's VRAM list: {@code entry} is the file offset of its 5-byte list entry. */
	static final class TileStream {
		final int entry;
		final int vramByte;
		final int fileOffset;
		final int pointer;
		final byte[] original;
		byte[] data;

		TileStream(int entry, int vramByte, int fileOffset, int pointer, byte[] data) {
			this.entry = entry;
			this.vramByte = vramByte;
			this.fileOffset = fileOffset;
			this.pointer = pointer;
			this.original = data;
			this.data = data.clone();
		}

		boolean covers(int a) {
			return a >= vramByte && a < vramByte + data.length;
		}

		/**
		 * Where the stream is now, read from its list entry: another tab (All graphics) may have moved it to the
		 * expanded ROM since this copy was loaded.
		 */
		int currentOffset(byte[] d) {
			return Rom.fileOffset((d[entry + 4] & 0x7F) << 16 | (d[entry + 3] & 0xFF) << 8 | (d[entry + 2] & 0xFF));
		}
	}

	/**
	 * File offsets of the entries of the VRAM list in a graphics chain. The chain's sprite commands vary in length, so
	 * the list is found as the first "command 0, header 0" followed by valid entries.
	 */
	static List<Integer> vramList(byte[] d, int chain) {
		for (int k = 0; k < 200; k++) {
			int p = chain + k;
			if (p + 2 >= d.length || d[p] != 0 || d[p + 1] != 0) {
				continue;
			}
			List<Integer> entries = new ArrayList<>();
			boolean ok = true;
			for (int q = p + 2; entries.size() < 16 && q + 5 <= d.length; q += 5) {
				int v = (d[q] & 0xFF) | (d[q + 1] & 0xFF) << 8;
				if (v == 0xFFFF || (v & 1) != 0) {
					break;
				}
				int src = (d[q + 2] & 0xFF) | (d[q + 3] & 0xFF) << 8 | (d[q + 4] & 0xFF) << 16;
				if (((src >> 16) & 0x7F) > 0x3F || (src & 0xFFFF) < 0x8000 || v >= 0x8000) {
					ok = false;
					break;
				}
				entries.add(q);
			}
			if (ok && !entries.isEmpty()) {
				return entries;
			}
		}
		return List.of();
	}

	/** VRAM list entries of every stage and area. */
	private static Set<Integer> allVramEntries(byte[] d) {
		Set<Integer> out = new LinkedHashSet<>();
		for (int s = 0; s < GFX_STAGES; s++) {
			for (int c : areaPointers(d, GFX_TABLE, GFX_STAGES, s, PAL_TABLE)) {
				out.addAll(vramList(d, Rom.fileOffset(0x020000 | c)));
			}
		}
		return out;
	}

	/** File offset of the graphics chain (in bank $02) of a stage's area; -1 if the stage has none. */
	static int graphicsChain(byte[] d, int stage, int area) {
		if (stage >= GFX_STAGES) {
			return -1;
		}
		int[] chains = areaPointers(d, GFX_TABLE, GFX_STAGES, stage, PAL_TABLE);
		return Rom.fileOffset(0x020000 | chains[Math.min(area, chains.length - 1)]);
	}

	/** Number of stages with graphics chains. */
	static int graphicsStages() {
		return GFX_STAGES;
	}

	/** Stages and areas ("1/2") whose graphics load the compressed stream at {@code fileOffset}. */
	static List<String> stagesLoading(byte[] d, int fileOffset) {
		List<String> out = new ArrayList<>();
		for (int s = 0; s < GFX_STAGES; s++) {
			int[] chains = areaPointers(d, GFX_TABLE, GFX_STAGES, s, PAL_TABLE);
			int areas = areaCount(d, s);
			for (int a = 0; a < areas; a++) {
				for (int q : vramList(d, Rom.fileOffset(0x020000 | chains[Math.min(a, chains.length - 1)]))) {
					int src = (d[q + 2] & 0xFF) | (d[q + 3] & 0xFF) << 8 | (d[q + 4] & 0xFF) << 16;
					if (Rom.fileOffset(src) == fileOffset) {
						out.add(NAMES[s].replaceFirst(":.*", "") + "/" + (a + 1));
						break;
					}
				}
			}
		}
		return out;
	}

	/** Bytes to write at a file offset. */
	public record Write(int offset, byte[] bytes) {
	}

	private StageMaps() {
	}

	static int u16(byte[] d, int snes) {
		int o = Rom.fileOffset(snes);
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}

	/** Area pointers from a table of per-stage lists (each list ends where the next stage's starts). */
	private static int[] areaPointers(byte[] d, int table, int stages, int stage, int end) {
		int bank = table & 0xFF0000;
		int s = u16(d, table + 2 * stage);
		int e = stage + 1 < stages ? u16(d, table + 2 * (stage + 1)) : end & 0xFFFF;
		if (e <= s) {
			e = s + 2;
		}
		int[] out = new int[(e - s) / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = u16(d, bank | (s + 2 * i));
		}
		return out;
	}

	/**
	 * Word {@code area} of {@code stage}'s list in a bank $02 table, read the way the game does ({@code $04:DDB5}: no
	 * check against the list's length). Stage index 5's map list has 5 words for its 6 areas, so its area 6 reads the
	 * first word of stage index 6's list.
	 */
	private static int areaPointer(byte[] d, int table, int stage, int area) {
		return u16(d, (table & 0xFF0000) | (u16(d, table + 2 * stage) + 2 * area));
	}

	public static boolean supports(Rom rom) {
		return rom != null && TurtleSprites.supports(rom);
	}

	public static int areaCount(byte[] d, int stage) {
		return areaPointers(d, PACK_TABLE, STAGES, stage, MAP_TABLE).length;
	}

	public static Area load(byte[] d, int stage, int area) {
		return new Area(d, stage, area);
	}

	/** Every distinct pack (file offset of its first entry) of every stage and area. */
	private static Set<Integer> allPacks(byte[] d) {
		Set<Integer> out = new LinkedHashSet<>();
		for (int s = 0; s < STAGES; s++) {
			for (int p : areaPointers(d, PACK_TABLE, STAGES, s, MAP_TABLE)) {
				out.add(Rom.fileOffset(0x020000 | p) + 2);
			}
		}
		return out;
	}

	private static List<Stream> streams(byte[] d, int first) {
		List<Stream> out = new ArrayList<>();
		for (int o = first; o + 6 <= d.length; o += 6) {
			int dest = (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
			if (dest == 0xFFFF) {
				break;
			}
			int bank = d[o + 2] & 0xFF;
			int src = (d[o + 3] & 0xFF) | (d[o + 4] & 0xFF) << 8 | (d[o + 5] & 0xFF) << 16;
			if (bank != 0x7F) {
				out.add(new Stream(o, dest | bank << 16, false, Rom.fileOffset(src), 0));
				continue;
			}
			int fo = Rom.fileOffset(src);
			int len = KonamiLz.decompress(d, fo).length;
			out.add(new Stream(o, dest, (src & 0x800000) != 0, fo, len));
		}
		return out;
	}

	/** A palette record in bank $09 (a count, then colours and runs of zeros) and the slot it loads to. */
	static final class PalRecord {
		final int entry;
		final int pointer;
		final int fileOffset;
		final int slot;
		final int count;
		final int[] original;
		int[] words;
		/** -1 for a stage palette; 0 or 1 for player 1's or 2's status bar palette; 2 for the status bar text colours. */
		int group = -1;
		/** For a player's status bar palette, the turtle it's for (index into STATUS_TURTLES). */
		int turtle = -1;

		PalRecord(int entry, int pointer, int fileOffset, int slot, int count, int[] words) {
			this.entry = entry;
			this.pointer = pointer;
			this.fileOffset = fileOffset;
			this.slot = slot;
			this.count = count;
			this.original = words;
			this.words = words;
		}

		byte[] bytes() {
			byte[] b = new byte[2 + 2 * words.length];
			b[0] = (byte) count;
			b[1] = (byte) (count >> 8);
			for (int i = 0; i < words.length; i++) {
				b[2 + 2 * i] = (byte) words[i];
				b[3 + 2 * i] = (byte) (words[i] >> 8);
			}
			return b;
		}
	}

	/** File offsets of the 3-byte palette entries (record pointer in bank $09, slot index) an area loads, in order. */
	static List<Integer> paletteEntries(byte[] d, int stage, int area) {
		List<Integer> out = new ArrayList<>();
		if (stage >= GFX_STAGES) {
			return out;
		}
		int[] lists = areaPointers(d, PAL_TABLE, GFX_STAGES, stage, 0x01A10B);
		int o = Rom.fileOffset(0x010000 | lists[Math.min(area, lists.length - 1)]);
		for (int guard = 0; guard < 32; guard++, o += 2) {
			int e = (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
			if (e == 0) {
				break;
			}
			out.add(Rom.fileOffset(0x010000 | e));
		}
		return out;
	}

	/** Every palette entry: the bank $01 entry tables, and any other entry a stage's palette list uses. */
	private static Set<Integer> allPaletteEntries(byte[] d) {
		Set<Integer> out = new LinkedHashSet<>(PaletteSet.allEntries());
		for (int e : TitleScreen.PAL_ENTRIES) {
			out.add(Rom.fileOffset(e));
		}
		for (int i = 0; i < STATUS_TABLE_ENTRIES; i++) {
			out.add(Rom.fileOffset(STATUS_TABLE + 3 * i));
		}
		for (int s = 0; s < GFX_STAGES; s++) {
			for (int a = 0; a < areaCount(d, s); a++) {
				out.addAll(paletteEntries(d, s, a));
			}
		}
		return out;
	}

	/** One area of a stage: its map lists and the screens and blocks of both layers, editable before writing back. */
	public static final class Area {
		public final int stage;
		public final int area;
		private final byte[] ram = new byte[0x10000];
		private final byte[] loaded;
		private final List<Stream> streams;
		private final int[] streamLengths;
		private final int[][] maps = new int[2][];
		private final int[] mapOffsets = new int[2];
		private final int[][] loadedMaps = new int[2][];
		private final byte[] vram = new byte[0x10000];
		private final List<TileStream> tileStreams = new ArrayList<>();
		private final int[] rgb = new int[256];
		/** CGRAM as the area's palettes leave it (SNES colours), and which record word sets each colour. */
		private final int[] cg = new int[256];
		private final int[] colourRecord = new int[256];
		private final int[] colourWord = new int[256];
		private final int[] colourPlace = new int[256];
		private final List<PalRecord> palRecords = new ArrayList<>();
		/** Colour animation: the area's effects, their pending edits, and the preview time in frames (-1: off). */
		private final ColourCycles.State cycles;
		private final List<ColourCycles.Effect> effects;
		private int animationTime = -1;
		private final int packOffset;

		private Area(byte[] d, int stage, int area) {
			this.stage = stage;
			this.area = area;
			cycles = new ColourCycles.State(d);
			effects = stage < GFX_STAGES ? ColourCycles.forArea(d, stage, area) : List.of();
			int p = areaPointers(d, PACK_TABLE, STAGES, stage, MAP_TABLE)[area];
			packOffset = Rom.fileOffset(0x020000 | p) + 2;
			streams = streams(d, packOffset);
			streamLengths = new int[streams.size()];
			for (int i = 0; i < streams.size(); i++) {
				Stream s = streams.get(i);
				streamLengths[i] = s.length;
				if (s.length == 0) {
					continue;
				}
				byte[] out = KonamiLz.decompress(d, s.fileOffset);
				int step = s.interleaved ? 2 : 1;
				for (int k = 0; k < out.length && s.dest + k * step < ram.length; k++) {
					ram[s.dest + k * step] = out[k];
				}
			}
			loaded = ram.clone();
			int o = Rom.fileOffset(0x020000 | areaPointer(d, MAP_TABLE, stage, area));
			for (int l = 0; l < 2; l++) {
				int n = d[o] & 0xFF;
				mapOffsets[l] = o + 1;
				maps[l] = new int[n];
				for (int i = 0; i < n; i++) {
					maps[l][i] = d[o + 1 + i] & 0xFF;
				}
				loadedMaps[l] = maps[l].clone();
				o += 1 + n;
			}
			if (stage < GFX_STAGES) {
				loadTiles(d);
				loadColours(d);
			}
		}

		private void loadTiles(byte[] d) {
			int[] chains = areaPointers(d, GFX_TABLE, GFX_STAGES, stage, PAL_TABLE);
			int chain = Rom.fileOffset(0x020000 | chains[Math.min(area, chains.length - 1)]);
			for (int q : vramList(d, chain)) {
				int v = (d[q] & 0xFF) | (d[q + 1] & 0xFF) << 8;
				int src = (d[q + 2] & 0xFF) | (d[q + 3] & 0xFF) << 8 | (d[q + 4] & 0xFF) << 16;
				int fo = Rom.fileOffset(src);
				byte[] out = KonamiLz.decompress(d, fo);
				tileStreams.add(new TileStream(q, v * 2, fo, src, Arrays.copyOf(out, Math.min(out.length, vram.length - v * 2))));
			}
			composeVram();
		}

		/** Fills VRAM the way the game does: list entries in order, later ones on top. */
		private void composeVram() {
			for (TileStream t : tileStreams) {
				System.arraycopy(t.data, 0, vram, t.vramByte, t.data.length);
			}
		}

		/** The stream that supplies tile {@code tile} (the last list entry that loads it), or null. */
		private TileStream tileStream(int tile) {
			int a = CHR_BASE + (tile & 0x3FF) * 32;
			TileStream found = null;
			for (TileStream t : tileStreams) {
				if (t.covers(a) && t.covers(a + 31)) {
					found = t;
				}
			}
			return found;
		}

		// --- sprite tiles (OBJ base: VRAM word $6000, second name table at $7000, so name n is at byte $C000 + 32n) ---

		/** The area's VRAM as its graphics list leaves it (read only). */
		public byte[] vram() {
			return vram;
		}

		private TileStream streamCovering(int a, int length) {
			TileStream found = null;
			for (TileStream t : tileStreams) {
				if (t.covers(a) && t.covers(a + length - 1)) {
					found = t;
				}
			}
			return found;
		}

		/** True if sprite tile {@code name} (0-511) comes from the area's graphics list, so it can be painted. */
		public boolean spriteTileEditable(int name) {
			return streamCovering(OBJ_BASE + (name & 0x1FF) * 32, 32) != null;
		}

		/** The 64 pixels of sprite tile {@code name} (0-511). */
		public void spriteTile(int name, int[] px) {
			TileCodec.decode(vram, OBJ_BASE + (name & 0x1FF) * 32, 4, px);
		}

		public void setSpriteTilePixel(int name, int x, int y, int colour) {
			int a = OBJ_BASE + (name & 0x1FF) * 32;
			TileStream t = streamCovering(a, 32);
			if (t == null) {
				throw new IllegalArgumentException("Sprite tile " + (name & 0x1FF) + " isn't loaded by this area's graphics list, so it can't be painted here");
			}
			int[] px = new int[64];
			TileCodec.decode(vram, a, 4, px);
			px[y * 8 + x] = colour & 15;
			TileCodec.encode(px, 4, t.data, a - t.vramByte);
			System.arraycopy(t.data, a - t.vramByte, vram, a, 32);
		}

		/** Where sprite tile {@code name}'s pixels are stored, and the other stages and areas that load them. */
		public String spriteTileSource(byte[] d, int name) {
			TileStream t = streamCovering(OBJ_BASE + (name & 0x1FF) * 32, 32);
			if (t == null) {
				return "not loaded by this area's graphics list (the game loads it some other way, as it does the turtles and shared tiles such as shadows)";
			}
			List<String> other = stagesLoading(d, t.fileOffset);
			other.remove(NAMES[stage].replaceFirst(":.*", "") + "/" + (area + 1));
			String list = other.size() <= 6 ? String.join(", ", other) : String.join(", ", other.subList(0, 6)) + " and " + (other.size() - 6) + " more";
			return String.format("stream at $%06X (VRAM $%04X)", t.fileOffset, t.vramByte / 2)
					+ (other.isEmpty() ? "" : "; also loaded by " + list + " (edits show there too)");
		}

		/** True if the tile comes from the area's graphics, so it can be painted. */
		public boolean tileEditable(int tile) {
			return tileStream(tile) != null;
		}

		/** Sets pixel (x, y) of BG tile {@code tile} to colour index {@code colour} (0-15). */
		public void setTilePixel(int tile, int x, int y, int colour) {
			TileStream t = tileStream(tile);
			if (t == null) {
				throw new IllegalArgumentException("Tile " + (tile & 0x3FF) + " isn't loaded by this area's graphics, so it can't be painted");
			}
			int a = CHR_BASE + (tile & 0x3FF) * 32;
			int[] px = new int[64];
			TileCodec.decode(vram, a, 4, px);
			px[y * 8 + x] = colour & 15;
			TileCodec.encode(px, 4, t.data, a - t.vramByte);
			System.arraycopy(t.data, a - t.vramByte, vram, a, 32);
		}

		/** Where tile {@code tile}'s pixels are stored, for display. */
		public String tileSource(int tile) {
			TileStream t = tileStream(tile);
			return t == null ? "not loaded by this area's graphics"
					: String.format("stream at $%06X (VRAM $%04X)", t.fileOffset, t.vramByte / 2);
		}

		/** Other stages and areas whose graphics load the stream that holds {@code tile}. */
		public List<String> tileSharedWith(byte[] d, int tile) {
			TileStream t = tileStream(tile);
			List<String> out = new ArrayList<>();
			if (t == null) {
				return out;
			}
			for (int s = 0; s < GFX_STAGES; s++) {
				int[] chains = areaPointers(d, GFX_TABLE, GFX_STAGES, s, PAL_TABLE);
				int areas = areaCount(d, s);
				for (int a = 0; a < areas; a++) {
					if (s == stage && a == area) {
						continue;
					}
					for (int q : vramList(d, Rom.fileOffset(0x020000 | chains[Math.min(a, chains.length - 1)]))) {
						int src = (d[q + 2] & 0xFF) | (d[q + 3] & 0xFF) << 8 | (d[q + 4] & 0xFF) << 16;
						if (Rom.fileOffset(src) == t.fileOffset) {
							out.add(NAMES[s].replaceFirst(":.*", "") + "/" + (a + 1));
						}
					}
				}
			}
			return out;
		}

		/** Emulates the palette loader ($00:A444) for the first frame of each palette in the area's list. */
		private void loadColours(byte[] d) {
			for (int eo : paletteEntries(d, stage, area)) {
				palRecords.add(readRecord(d, eo));
			}
			for (int p = 0; p < 2; p++) {
				for (int t = 0; t < 4; t++) {
					PalRecord r = readRecord(d, Rom.fileOffset((p == 0 ? STATUS_P1 : STATUS_P2) + 3 * t));
					r.group = p;
					r.turtle = t;
					palRecords.add(r);
				}
			}
			for (int e : STATUS_TEXT) {
				PalRecord r = readRecord(d, Rom.fileOffset(e));
				r.group = 2;
				palRecords.add(r);
			}
			composeColours();
		}

		static PalRecord readRecord(byte[] d, int eo) {
			int y = (d[eo] & 0xFF) | (d[eo + 1] & 0xFF) << 8;
			int x = u16(d, PAL_SLOTS + (d[eo + 2] & 0xFF));
			int count = u16(d, 0x090000 | y);
			// read the record's words the way the loader consumes them
			List<Integer> words = new ArrayList<>();
			walk(x, count, i -> i < words.size() ? words.get(i) : readWord(d, y, i, words), null, null);
			return new PalRecord(eo, y, Rom.fileOffset(0x090000 | y), x, count, words.stream().mapToInt(Integer::intValue).toArray());
		}

		/** Turtles whose status bar colours palettes 0 (player 1) and 1 (player 2) show. */
		private final int[] statusTurtles = {0, 1};

		/** Shows palettes 0 and 1 as the status bar has them when the players are these turtles (0-3, STATUS_TURTLES). */
		public void setStatusTurtles(int player1, int player2) {
			statusTurtles[0] = player1 & 3;
			statusTurtles[1] = player2 & 3;
			if (stage < GFX_STAGES) {
				composeColours();
			}
		}

		public int statusTurtle(int player) {
			return statusTurtles[player];
		}

		private boolean active(PalRecord r) {
			return r.group < 0 || r.group == 2 || r.turtle == statusTurtles[r.group];
		}

		/** The same word in the other turtles' versions of a player's status bar palette, or empty. */
		private List<PalRecord> versions(PalRecord r) {
			List<PalRecord> out = new ArrayList<>();
			if (r.group == 0 || r.group == 1) {
				for (PalRecord o : palRecords) {
					if (o.group == r.group) {
						out.add(o);
					}
				}
			}
			return out;
		}

		/** True if every turtle's version of the status bar palette has this word, so they change together. */
		private boolean sameForAllTurtles(PalRecord r, int w) {
			List<PalRecord> v = versions(r);
			if (v.isEmpty()) {
				return false;
			}
			for (PalRecord o : v) {
				if (o.words.length != r.words.length || o.words[w] != r.words[w] || (o.words[w] & 0x8000) != 0) {
					return false;
				}
			}
			return true;
		}

		static int readWord(byte[] d, int y, int i, List<Integer> words) {
			int w = u16(d, 0x090000 | ((y + 2 + 2 * i) & 0xFFFF));
			words.add(w);
			return w;
		}

		/**
		 * One pass of the loader over a record: {@code word} supplies the i-th word; {@code out} receives
		 * (WRAM address, colour) and {@code owner} (WRAM address, word index, place in a run of zeros). Returns the number
		 * of words used.
		 */
		static int walk(int x, int count, java.util.function.IntUnaryOperator word, java.util.function.BiConsumer<Integer, Integer> out,
				Owner owner) {
			int i = 0;
			while (x + 1 < 0x10000) {
				if ((x & 0x1FF) != 0 && (x & 0x1F) == 0) {
					x += 2;
				}
				int c = word.applyAsInt(i);
				if ((c & 0x8000) != 0) {
					int k = c & 0xFF, n = 0;
					do {
						if (x + 1 < 0x10000) {
							if (out != null) {
								out.accept(x, 0);
							}
							if (owner != null) {
								owner.set(x, i, n);
							}
						}
						x += 2;
						count -= 2;
						n++;
					} while (--k > 0);
				} else {
					if (out != null) {
						out.accept(x, c);
					}
					if (owner != null) {
						owner.set(x, i, 0);
					}
					x += 2;
					count -= 2;
				}
				i++;
				if (count < 0) {
					break;
				}
			}
			return i;
		}

		interface Owner {
			void set(int address, int word, int place);
		}

		/** Runs the loader over the records as edited, filling CGRAM, the colours shown and which word sets each colour. */
		private void composeColours() {
			Arrays.fill(cg, 0);
			Arrays.fill(colourRecord, -1);
			for (int r = 0; r < palRecords.size(); r++) {
				PalRecord rec = palRecords.get(r);
				if (!active(rec)) {
					continue;
				}
				int ri = r;
				walk(rec.slot, rec.count, i -> i < rec.words.length ? rec.words[i] : 0x8000, (a, c) -> {
					if (a >= 0x3200 && a < 0x3400) {
						cg[(a - 0x3200) / 2] = c;
					}
				}, (a, w, place) -> {
					if (a >= 0x3200 && a < 0x3400 && (a & 1) == 0) {
						int idx = (a - 0x3200) / 2;
						colourRecord[idx] = ri;
						colourWord[idx] = w;
						colourPlace[idx] = place;
					}
				});
			}
			updateRgb();
		}

		/** The colours shown: the palettes, with the colour animation at the preview time if there is one. */
		private void updateRgb() {
			int[] shown = cg;
			if (animationTime >= 0 && !effects.isEmpty()) {
				shown = cg.clone();
				cycles.apply(effects, animationTime, shown);
			}
			for (int i = 0; i < 256; i++) {
				int c = shown[i];
				int r = (c & 31) * 255 / 31, g = (c >> 5 & 31) * 255 / 31, b = (c >> 10 & 31) * 255 / 31;
				rgb[i] = r << 16 | g << 8 | b;
			}
		}

		// --- colour animation -------------------------------------------------------------------------------------

		public List<ColourCycles.Effect> colourEffects() {
			return effects;
		}

		/** The animation's pending edits and readings (speed, steps, red levels). */
		public ColourCycles.State cycles() {
			return cycles;
		}

		/** Shows the colours as they are {@code frames} frames into the animation; -1 shows the palettes as loaded. */
		public void setAnimationTime(int frames) {
			animationTime = frames;
			updateRgb();
		}

		public int animationTime() {
			return animationTime;
		}

		/** Call after changing the animation (speed, steps, red levels) so the colours shown follow. */
		public void animationChanged() {
			updateRgb();
		}

		/** The effect that animates BG colour {@code index}, or null. */
		public ColourCycles.Effect effectOf(int index) {
			for (ColourCycles.Effect e : effects) {
				for (int c : cycles.colours(e)) {
					if (c == index) {
						return e;
					}
				}
			}
			return null;
		}

		/** Stages and areas that run effect {@code e}. */
		public List<String> effectUsedBy(byte[] d, ColourCycles.Effect e) {
			return ColourCycles.usedBy(d, e);
		}

		/** The colour (SNES BGR, 5 bits each) of BG colour {@code index} (palette*16 + colour). */
		public int colour(int index) {
			return cg[index & 0xFF];
		}

		/** True if BG colour {@code index} comes from one of this area's palette records, so it can be changed. */
		public boolean colourEditable(int index) {
			return index >= 0 && index < 256 && colourRecord[index] >= 0 && palRecords.get(colourRecord[index]).pointer >= 0x8000;
		}

		/**
		 * Sets BG colour {@code index} to {@code bgr} (SNES colour: 5 bits each of red, green and blue). A colour stored
		 * as part of a run of zeros is split out of the run, which makes its record two or four bytes longer.
		 */
		public void setColour(int index, int bgr) {
			bgr &= 0x7FFF;
			if (!colourEditable(index)) {
				throw new IllegalArgumentException("Colour " + index % 16 + " of palette " + index / 16
						+ " isn't set by this area's palettes, so it can't be changed here");
			}
			if (cg[index] == bgr) {
				return;
			}
			PalRecord rec = palRecords.get(colourRecord[index]);
			int w = colourWord[index], place = colourPlace[index];
			boolean allTurtles = sameForAllTurtles(rec, w);
			int[] before = rec.words, expected = cg.clone();
			expected[index] = bgr;
			int c = rec.words[w];
			if ((c & 0x8000) == 0) {
				rec.words = rec.words.clone();
				rec.words[w] = bgr;
			} else {
				int k = Math.max(c & 0xFF, 1);
				List<Integer> l = new ArrayList<>();
				for (int i = 0; i < w; i++) {
					l.add(rec.words[i]);
				}
				if (place > 0) {
					l.add(0x8000 | place);
				}
				l.add(bgr);
				if (k - place - 1 > 0) {
					l.add(0x8000 | (k - place - 1));
				}
				for (int i = w + 1; i < rec.words.length; i++) {
					l.add(rec.words[i]);
				}
				rec.words = l.stream().mapToInt(Integer::intValue).toArray();
			}
			composeColours();
			if (!Arrays.equals(cg, expected)) {
				rec.words = before;
				composeColours();
				throw new IllegalStateException("Colour " + index % 16 + " of palette " + index / 16
						+ " is part of a run of zeros that crosses into the next palette, so it can't be changed on its own");
			}
			if (allTurtles) {
				for (PalRecord o : versions(rec)) {
					if (o != rec) {
						o.words = o.words.clone();
						o.words[w] = bgr;
					}
				}
			}
		}

		/** Where colour {@code index} is stored, for display. */
		public String colourSource(int index) {
			if (!colourEditable(index)) {
				return "not set by this area's palettes";
			}
			PalRecord rec = palRecords.get(colourRecord[index]);
			String run = (rec.words[colourWord[index]] & 0x8000) != 0 ? " (stored as a run of zeros)" : "";
			if (rec.group == 2) {
				return String.format("status bar text colours, record $09:%04X%s", rec.pointer, run);
			}
			if (rec.group >= 0) {
				return String.format("player %d's status bar, %s's version (record $09:%04X)%s; %s", rec.group + 1,
						STATUS_TURTLES[rec.turtle], rec.pointer, run, sameForAllTurtles(rec, colourWord[index])
								? "the same in all four turtles' versions, which change together"
								: STATUS_TURTLES[rec.turtle] + "'s own colour");
			}
			return String.format("palette record $09:%04X%s", rec.pointer, run);
		}

		/** Other stages and areas that load the palette record holding colour {@code index}. */
		public List<String> colourSharedWith(byte[] d, int index) {
			List<String> out = new ArrayList<>();
			if (!colourEditable(index)) {
				return out;
			}
			if (palRecords.get(colourRecord[index]).group >= 0) {
				out.add("every stage (it's the status bar)");
				return out;
			}
			int pointer = palRecords.get(colourRecord[index]).pointer;
			for (int s = 0; s < GFX_STAGES; s++) {
				int areas = areaCount(d, s);
				for (int a = 0; a < areas; a++) {
					if (s == stage && a == area) {
						continue;
					}
					for (int eo : paletteEntries(d, s, a)) {
						if (((d[eo] & 0xFF) | (d[eo + 1] & 0xFF) << 8) == pointer) {
							out.add(NAMES[s].replaceFirst(":.*", "") + "/" + (a + 1));
							break;
						}
					}
				}
			}
			return out;
		}

		// --- layers -----------------------------------------------------------------------------------------------

		private Stream stream(int dest) {
			for (Stream s : streams) {
				if (s.dest == dest) {
					return s;
				}
			}
			return null;
		}

		private int streamIndex(int dest) {
			for (int i = 0; i < streams.size(); i++) {
				if (streams.get(i).dest == dest) {
					return i;
				}
			}
			return -1;
		}

		/** True if this area's pack loads the layer where the standard layer code reads it. */
		public boolean has(Layer l) {
			Stream lo = stream(l.blocks), hi = stream(l.blocks + 1), sc = stream(l.screens + 0x40);
			return lo != null && hi != null && sc != null && lo.interleaved && hi.interleaved && maps[l.mapList].length > 0;
		}

		/** Number of screens, counting the empty screen 0. */
		public int screenCount(Layer l) {
			return 1 + streamLengths[streamIndex(l.screens + 0x40)] / 64;
		}

		public int blockCount(Layer l) {
			int i = streamIndex(l.blocks);
			return Math.min(streamLengths[i], streamLengths[streamIndex(l.blocks + 1)]) * 2 / 32;
		}

		public int[] map(Layer l) {
			return maps[l.mapList].clone();
		}

		public int screenBlock(Layer l, int screen, int cell) {
			return ram[l.screens + screen * 64 + cell] & 0xFF;
		}

		/** The tilemap word for cell 0-15 of a block, with mirrored blocks resolved. */
		public int blockWord(Layer l, int block, int cell) {
			return blockWord(l, block, cell, 0);
		}

		private int blockWord(Layer l, int block, int cell, int depth) {
			int base = l.blocks + block * 32;
			int first = word(base);
			if (block < 256 && first >= 0xFF00 && depth < 4) {
				int src = first & 0xFF;
				return blockWord(l, src, (cell & ~3) | (3 - (cell & 3)), depth + 1) ^ 0x4000;
			}
			return word(base + cell * 2);
		}

		/** True if the block is stored as a mirror image of another block. */
		public int mirrorOf(Layer l, int block) {
			int first = word(l.blocks + block * 32);
			return block < 256 && first >= 0xFF00 ? first & 0xFF : -1;
		}

		private int word(int a) {
			return (ram[a] & 0xFF) | (ram[a + 1] & 0xFF) << 8;
		}

		/** Map positions (0-based) that show {@code screen}. */
		public List<Integer> positionsOf(Layer l, int screen) {
			List<Integer> out = new ArrayList<>();
			int[] m = maps[l.mapList];
			for (int i = 0; i < m.length; i++) {
				if (m[i] == screen) {
					out.add(i);
				}
			}
			return out;
		}

		/** Screens that use {@code block}. */
		public List<Integer> screensUsing(Layer l, int block) {
			List<Integer> out = new ArrayList<>();
			for (int s = 1; s < screenCount(l); s++) {
				for (int c = 0; c < 64; c++) {
					if (screenBlock(l, s, c) == block) {
						out.add(s);
						break;
					}
				}
			}
			return out;
		}

		// --- drawing --------------------------------------------------------------------------------------------

		/** 8x8 pixels of colour indices (0-15) of BG tile {@code tile}. */
		public void tile(int tile, int[] out) {
			TileCodec.decode(vram, CHR_BASE + (tile & 0x3FF) * 32, 4, out);
		}

		/** RGB of BG colour {@code index} (palette*16 + colour). */
		public int rgb(int index) {
			return rgb[index & 0xFF];
		}

		/** Draws a block into {@code out} (32x32 ARGB), colour 0 transparent. */
		public void drawBlock(Layer l, int block, int[] out) {
			int[] px = new int[64];
			Arrays.fill(out, 0);
			for (int cell = 0; cell < 16; cell++) {
				int w = blockWord(l, block, cell);
				tile(w, px);
				int pal = (w >> 10) & 7;
				boolean hf = (w & 0x4000) != 0, vf = (w & 0x8000) != 0;
				for (int y = 0; y < 8; y++) {
					for (int x = 0; x < 8; x++) {
						int c = px[(vf ? 7 - y : y) * 8 + (hf ? 7 - x : x)];
						if (c != 0) {
							out[((cell >> 2) * 8 + y) * 32 + (cell & 3) * 8 + x] = 0xFF000000 | rgb(pal * 16 + c);
						}
					}
				}
			}
		}

		// --- editing --------------------------------------------------------------------------------------------

		public void setMapScreen(Layer l, int position, int screen) {
			if (screen < 0 || screen >= screenCount(l)) {
				throw new IllegalArgumentException("This layer has screens 0-" + (screenCount(l) - 1));
			}
			maps[l.mapList][position] = screen;
		}

		public void setScreenBlock(Layer l, int screen, int cell, int block) {
			if (screen < 1 || screen >= screenCount(l)) {
				throw new IllegalArgumentException("Screen 0 is the game's empty screen and can't be painted. "
						+ "Point this map position at another screen, or add a screen.");
			}
			if (block < 0 || block >= blockCount(l)) {
				throw new IllegalArgumentException("This layer has blocks 0-" + (blockCount(l) - 1));
			}
			ram[l.screens + screen * 64 + cell] = (byte) block;
		}

		public void setBlockWord(Layer l, int block, int cell, int word) {
			if (block < 0 || block >= blockCount(l)) {
				throw new IllegalArgumentException("No block " + block);
			}
			materialize(l, block);
			int a = l.blocks + block * 32 + cell * 2;
			ram[a] = (byte) word;
			ram[a + 1] = (byte) (word >> 8);
		}

		/** Turns a mirrored block into an ordinary one with the same look, so it can be edited on its own. */
		private void materialize(Layer l, int block) {
			if (mirrorOf(l, block) < 0) {
				return;
			}
			int[] w = new int[16];
			for (int c = 0; c < 16; c++) {
				w[c] = blockWord(l, block, c);
			}
			for (int c = 0; c < 16; c++) {
				int a = l.blocks + block * 32 + c * 2;
				ram[a] = (byte) w[c];
				ram[a + 1] = (byte) (w[c] >> 8);
			}
		}

		/** Adds a screen (a copy of {@code from}) and returns its number. */
		public int addScreen(Layer l, int from) {
			int i = streamIndex(l.screens + 0x40);
			int n = screenCount(l);
			if (0x40 + (n) * 64 > l.screensRoom) {
				throw new IllegalStateException("There is room for " + (l.screensRoom / 64 - 1) + " screens in this layer");
			}
			checkFree(l.screens + n * 64, 64, i);
			System.arraycopy(ram, l.screens + from * 64, ram, l.screens + n * 64, 64);
			streamLengths[i] += 64;
			return n;
		}

		/** Adds a block (a copy of {@code from}, resolved if mirrored) and returns its number. */
		public int addBlock(Layer l, int from) {
			int n = blockCount(l);
			if (n >= 256) {
				throw new IllegalStateException("Screens store block numbers in one byte, so a layer has at most 256 blocks");
			}
			int lo = streamIndex(l.blocks), hi = streamIndex(l.blocks + 1);
			checkFree(l.blocks + n * 32, 32, lo, hi);
			for (int c = 0; c < 16; c++) {
				int w = blockWord(l, from, c);
				int a = l.blocks + n * 32 + c * 2;
				ram[a] = (byte) w;
				ram[a + 1] = (byte) (w >> 8);
			}
			streamLengths[lo] = (n + 1) * 16;
			streamLengths[hi] = (n + 1) * 16;
			return n;
		}

		/** Throws if [start, start+len) overlaps WRAM that another stream of the pack fills. */
		private void checkFree(int start, int len, int... except) {
			for (int k = 0; k < streams.size(); k++) {
				final int kk = k;
				if (Arrays.stream(except).anyMatch(e -> e == kk)) {
					continue;
				}
				Stream s = streams.get(k);
				if (s.dest > 0xFFFF) {
					continue;
				}
				int end = s.dest + streamLengths[k] * (s.interleaved ? 2 : 1);
				if (start < end && s.dest < start + len) {
					throw new IllegalStateException(String.format("No room: $7F:%04X is used by other stage data", start));
				}
			}
		}

		public boolean modified() {
			if (cycles.modified()) {
				return true;
			}
			for (PalRecord r : palRecords) {
				if (!Arrays.equals(r.words, r.original)) {
					return true;
				}
			}
			for (TileStream t : tileStreams) {
				if (!Arrays.equals(t.data, t.original)) {
					return true;
				}
			}
			if (!Arrays.equals(maps[0], loadedMaps[0]) || !Arrays.equals(maps[1], loadedMaps[1])) {
				return true;
			}
			for (int i = 0; i < streams.size(); i++) {
				if (streamLengths[i] != streams.get(i).length || changed(i)) {
					return true;
				}
			}
			return false;
		}

		private boolean changed(int i) {
			Stream s = streams.get(i);
			if (s.length == 0) {
				return false;
			}
			int step = s.interleaved ? 2 : 1;
			for (int k = 0; k < streamLengths[i]; k++) {
				int a = s.dest + k * step;
				if (a < ram.length && ram[a] != loaded[a]) {
					return true;
				}
			}
			return streamLengths[i] != s.length;
		}

		/** A copy of the editable state, for undo. */
		public Object snapshot() {
			byte[][] tiles = new byte[tileStreams.size()][];
			for (int i = 0; i < tiles.length; i++) {
				tiles[i] = tileStreams.get(i).data.clone();
			}
			int[][] pals = new int[palRecords.size()][];
			for (int i = 0; i < pals.length; i++) {
				pals[i] = palRecords.get(i).words;
			}
			return new Object[]{ram.clone(), maps[0].clone(), maps[1].clone(), streamLengths.clone(), tiles, pals, cycles.snapshot()};
		}

		public void restore(Object snapshot) {
			Object[] s = (Object[]) snapshot;
			System.arraycopy((byte[]) s[0], 0, ram, 0, ram.length);
			maps[0] = ((int[]) s[1]).clone();
			maps[1] = ((int[]) s[2]).clone();
			System.arraycopy((int[]) s[3], 0, streamLengths, 0, streamLengths.length);
			byte[][] tiles = (byte[][]) s[4];
			for (int i = 0; i < tiles.length; i++) {
				tileStreams.get(i).data = tiles[i].clone();
			}
			composeVram();
			int[][] pals = (int[][]) s[5];
			for (int i = 0; i < pals.length; i++) {
				palRecords.get(i).words = pals[i];
			}
			cycles.restore(s[6]);
			if (stage < GFX_STAGES) {
				composeColours();
			}
		}

		/**
		 * The ROM writes for the edits: changed map lists in place, and changed streams recompressed, in place if they
		 * fit, otherwise in the expanded ROM with every pack entry that loads them repointed.
		 */
		public List<Write> encode(Rom rom) {
			List<Write> out = new ArrayList<>();
			for (int l = 0; l < 2; l++) {
				if (!Arrays.equals(maps[l], loadedMaps[l])) {
					byte[] b = new byte[maps[l].length];
					for (int i = 0; i < b.length; i++) {
						b[i] = (byte) maps[l][i];
					}
					out.add(new Write(mapOffsets[l], b));
				}
			}
			for (int i = 0; i < streams.size(); i++) {
				if (!changed(i)) {
					continue;
				}
				Stream s = streams.get(i);
				byte[] raw = new byte[streamLengths[i]];
				int step = s.interleaved ? 2 : 1;
				for (int k = 0; k < raw.length; k++) {
					raw[k] = ram[s.dest + k * step];
				}
				byte[] packed = KonamiLz.compress(raw);
				int at = s.fileOffset;
				// A stream also loaded to another place (both layers' blocks, in stage indexes 3, 9, 10 and 11) is
				// moved even if it fits, so the edit doesn't change the other copy too; only this copy's entries move.
				if (packed.length > KonamiLz.compressedSize(rom.data(), s.fileOffset) || loadedElsewhere(rom.data(), s)) {
					Expansion.expand(rom);
					at = Expansion.allocate(rom, packed.length);
					int addr = Rom.cpuAddress(at) | (s.interleaved ? 0x800000 : 0);
					byte[] ptr = {(byte) addr, (byte) (addr >> 8), (byte) (addr >> 16)};
					for (int e : entriesLoading(rom.data(), s)) {
						out.add(new Write(e + 3, ptr));
					}
				}
				out.add(new Write(at, packed));
			}
			for (TileStream t : tileStreams) {
				if (Arrays.equals(t.data, t.original)) {
					continue;
				}
				// only the bytes edited here, over the stream as it is now (it may be shared with the title screen)
				int src = t.currentOffset(rom.data());
				byte[] full = KonamiLz.decompress(rom.data(), src);
				for (int k = 0; k < Math.min(t.data.length, full.length); k++) {
					if (t.data[k] != t.original[k]) {
						full[k] = t.data[k];
					}
				}
				byte[] packed = KonamiLz.compress(full);
				int at = src;
				if (packed.length > KonamiLz.compressedSize(rom.data(), src)) {
					Expansion.expand(rom);
					at = Expansion.allocate(rom, packed.length);
					int addr = Rom.cpuAddress(at) | (t.pointer & 0x800000);
					byte[] ptr = {(byte) addr, (byte) (addr >> 8), (byte) (addr >> 16)};
					for (int e : tileEntriesLoading(rom.data(), t)) {
						out.add(new Write(e + 2, ptr));
					}
				}
				out.add(new Write(at, packed));
			}
			encodePalettes(rom.data(), palRecords, out);
			out.addAll(cycles.writes());
			return out;
		}

		/**
		 * Changed palette records: in place if they're the same length, otherwise in the free space at the end of bank
		 * $09 (the loader reads them from that bank), with every palette entry that points at them repointed. New records
		 * go after any bank $09 writes already in {@code out}, so two calls for one Apply don't use the same space.
		 */
		static void encodePalettes(byte[] d, List<PalRecord> palRecords, List<Write> out) {
			int bankStart = Rom.fileOffset(0x098000), bankEnd = bankStart + 0x8000, free = bankEnd;
			while (free > bankStart && d[free - 1] == (byte) 0xFF) {
				free--;
			}
			for (Write w : out) {
				if (w.offset() >= free && w.offset() < bankEnd) {
					free = Math.max(free, w.offset() + w.bytes().length);
				}
			}
			for (PalRecord r : palRecords) {
				if (Arrays.equals(r.words, r.original)) {
					continue;
				}
				byte[] b = r.bytes();
				if (r.words.length == r.original.length) {
					out.add(new Write(r.fileOffset, b));
					continue;
				}
				if (free + b.length > bankEnd) {
					throw new IllegalStateException(String.format(
							"No room in bank $09 for the longer palette record $09:%04X (%d bytes free)", r.pointer, bankEnd - free));
				}
				out.add(new Write(free, b));
				int ptr = 0x8000 | (free & 0x7FFF);
				byte[] pb = {(byte) ptr, (byte) (ptr >> 8)};
				for (int e : allPaletteEntries(d)) {
					if (((d[e] & 0xFF) | (d[e + 1] & 0xFF) << 8) == r.pointer) {
						out.add(new Write(e, pb));
					}
				}
				free += b.length;
			}
		}

		/**
		 * VRAM list entries that load the same stream to the same place: those of every stage and area, and any other
		 * 5-byte entry in bank $02 with the same VRAM address and pointer (lists loaded outside the stage start).
		 */
		static List<Integer> tileEntriesLoading(byte[] d, TileStream t) {
			Set<Integer> out = new LinkedHashSet<>();
			out.add(t.entry);
			byte[] pattern = Arrays.copyOfRange(d, t.entry, t.entry + 5);
			for (int e : allVramEntries(d)) {
				if (Arrays.equals(Arrays.copyOfRange(d, e, e + 5), pattern)) {
					out.add(e);
				}
			}
			for (int o = 0x010000; o + 5 <= 0x018000; o++) {
				if (Arrays.equals(d, o, o + 5, pattern, 0, 5)) {
					out.add(o);
				}
			}
			return new ArrayList<>(out);
		}

		/** True if a pack entry, in any stage or area, loads the same stream to another place. */
		private boolean loadedElsewhere(byte[] d, Stream s) {
			for (int pack : allPacks(d)) {
				for (Stream o : streams(d, pack)) {
					if (o.fileOffset == s.fileOffset && (o.dest != s.dest || o.interleaved != s.interleaved)) {
						return true;
					}
				}
			}
			return false;
		}

		/** Pack entries, in any stage or area, that load the same stream to the same place. */
		private List<Integer> entriesLoading(byte[] d, Stream s) {
			List<Integer> out = new ArrayList<>();
			for (int pack : allPacks(d)) {
				for (Stream o : streams(d, pack)) {
					if (o.dest == s.dest && o.fileOffset == s.fileOffset) {
						out.add(o.entry);
					}
				}
			}
			if (!out.contains(s.entry)) {
				out.add(s.entry);
			}
			return out;
		}

		/** Stages and areas whose pack loads the same streams as this one (edits show there too). */
		public List<String> sharedWith(byte[] d) {
			List<String> out = new ArrayList<>();
			for (int s = 0; s < STAGES; s++) {
				int[] packs = areaPointers(d, PACK_TABLE, STAGES, s, MAP_TABLE);
				for (int a = 0; a < packs.length; a++) {
					if ((s != stage || a != area) && Rom.fileOffset(0x020000 | packs[a]) + 2 == packOffset) {
						out.add(NAMES[s].replaceFirst(":.*", "") + "/" + (a + 1));
					}
				}
			}
			return out;
		}
	}

	public static void apply(byte[] d, List<Write> writes) {
		for (Write w : writes) {
			System.arraycopy(w.bytes(), 0, d, w.offset(), w.bytes().length);
		}
	}
}
