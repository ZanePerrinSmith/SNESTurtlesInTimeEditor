package com.snes.tmnt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The title screen (the logo, the skyline and the menu): its background map and tiles (BG2), its colours, and the menu
 * text (BG3), editable before writing back.
 *
 * <p>The graphics come from the VRAM list at $02:A55B (5-byte entries: VRAM word address, then a pointer to a
 * compressed stream; $00FF ends it). BG2's map is two 32x32 screens at VRAM word $1000 and $1400 (28 rows are shown),
 * its tiles 4bpp at word $2000. The text is drawn on BG3 (map at word $5000, font from tile $100 at word $4800) from
 * strings in bank $01. The colours: palettes 0 and 1 are the status bar's (player 1's and 2's, Leonardo's versions),
 * palettes 2-7 and the sprite palette of "TURTLES IN TIME" come from the records the title's palette list ($01:9209)
 * loads.
 *
 * <p>"TURTLES IN TIME" is a sprite layout set (the enemy sets' format, see {@link EnemySprites}) at $0F:F1EA, loaded by
 * the title's graphics chain ($02:A553, and the same chain at $02:A51C) into $7E:89DC. Its four frames are the words
 * TURTLES, IN, TIME and the trademark sign, each drawn by its own object: the table at $01:DA78 (frame pointer, start x,
 * x speed) and the code at $04:B146 spawn the words at y 242 and slide them to (128, 114) over 16 frames; $04:B0BC puts
 * the trademark sign straight at (128, 114). The objects point at the built frames, so the frames keep their piece
 * counts. Sprite tiles are at VRAM word $6000 (second name table $7000; OBSEL $03: 8x8 and 16x16 pieces).
 */
public final class TitleScreen {

	static final int VRAM_LIST = 0x02A55B;
	/** Palette entries the title loads (status bar player 1 and 2, Leonardo's versions; the title's own two). */
	static final int[] PAL_ENTRIES = {0x018B98, 0x018BA4, 0x018ADB, 0x018AD8};
	/** The menu strings: groups of (VRAM word address, characters, $FE for another string or $FF to end). */
	static final int TEXT_START = 0x0185BD;
	static final int TEXT_GROUPS = 6;
	/** The title chain's sprite command: $FF, then the logo set's entry (24-bit pointer, WRAM address $09DC). */
	static final int LOGO_ENTRY = 0x012554;
	/** Where the four logo objects end up on screen, and the frames' piece counts (the code points at each frame). */
	public static final int LOGO_X = 128, LOGO_Y = 114;
	static final int[] LOGO_COUNTS = {26, 4, 18, 1};
	static final String[] LOGO_WORDS = {"TURTLES", "IN", "TIME", "trademark sign"};
	static final int OBJ_BYTE = 0xC000;

	public static final int MAP_COLUMNS = 64;
	public static final int MAP_ROWS = 28;
	public static final int TEXT_COLUMNS = 32;
	static final int MAP_BYTE = 0x2000;
	static final int CHR_BYTE = 0x4000;
	static final int TEXT_MAP_WORD = 0x5000;
	static final int FONT_BYTE = 0x8000 + 0x100 * 16;

	/** Characters by code ($00-$2B); '\0' for codes with no character. */
	private static final String CHARS = " 0123456789©,.\"!ABCDEFGHIJKLMNOPQRSTUVWXYZ'-";

	/** One menu string: where its address word is, the BG3 map address, and its character codes. */
	public static final class TextLine {
		final int offset;
		final int originalAddress;
		final int[] originalCodes;
		int address;
		int[] codes;

		TextLine(int offset, int address, int[] codes) {
			this.offset = offset;
			this.originalAddress = address;
			this.address = address;
			this.originalCodes = codes;
			this.codes = codes.clone();
		}

		public int column() {
			return (address - TEXT_MAP_WORD) & 31;
		}

		public int row() {
			return ((address - TEXT_MAP_WORD) >> 5) & 31;
		}

		public int length() {
			return codes.length;
		}

		public String text() {
			StringBuilder b = new StringBuilder();
			for (int c : codes) {
				b.append(c < CHARS.length() ? CHARS.charAt(c) : '?');
			}
			return b.toString();
		}

		@Override
		public String toString() {
			return text().strip();
		}
	}

	private final byte[] vram = new byte[0x10000];
	private final List<StageMaps.TileStream> streams = new ArrayList<>();
	private final List<StageMaps.PalRecord> palRecords = new ArrayList<>();
	private final int[] cg = new int[256];
	private final int[] rgb = new int[256];
	private final int[] colourRecord = new int[256];
	private final int[] colourWord = new int[256];
	private final int[] colourPlace = new int[256];
	private final List<TextLine> text = new ArrayList<>();
	private EnemySprites.LayoutSet logoSet;
	private EnemySprites.Frames logoOriginal;
	private EnemySprites.Frames logo;

	private TitleScreen(byte[] d) {
		for (int q = Rom.fileOffset(VRAM_LIST); q + 5 <= d.length; q += 5) {
			int v = (d[q] & 0xFF) | (d[q + 1] & 0xFF) << 8;
			if (v == 0x00FF || v == 0xFFFF || (v & 0x8000) != 0) {
				break;
			}
			int src = (d[q + 2] & 0xFF) | (d[q + 3] & 0xFF) << 8 | (d[q + 4] & 0xFF) << 16;
			int fo = Rom.fileOffset(src);
			byte[] out = KonamiLz.decompress(d, fo);
			streams.add(new StageMaps.TileStream(q, v * 2, fo, src, Arrays.copyOf(out, Math.min(out.length, vram.length - v * 2))));
		}
		composeVram();
		for (int e : PAL_ENTRIES) {
			palRecords.add(StageMaps.Area.readRecord(d, Rom.fileOffset(e)));
		}
		composeColours();
		int o = Rom.fileOffset(TEXT_START);
		for (int g = 0; g < TEXT_GROUPS; g++) {
			while (true) {
				int addr = (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
				int p = o + 2;
				while (d[p] != (byte) 0xFE && d[p] != (byte) 0xFF) {
					p++;
				}
				int[] codes = new int[p - o - 2];
				for (int i = 0; i < codes.length; i++) {
					codes[i] = d[o + 2 + i] & 0xFF;
				}
				text.add(new TextLine(o, addr, codes));
				boolean end = d[p] == (byte) 0xFF;
				o = p + 1;
				if (end) {
					break;
				}
			}
		}
		loadLogo(d);
	}

	private void loadLogo(byte[] d) {
		int e = LOGO_ENTRY;
		if (d[e - 1] != (byte) 0xFF || d[e + 3] != (byte) 0xDC || d[e + 4] != 0x09) {
			return;
		}
		int ptr = (d[e] & 0xFF) | (d[e + 1] & 0xFF) << 8 | (d[e + 2] & 0xFF) << 16;
		if ((ptr & 0xFFFF) < 0x8000 || Rom.fileOffset(ptr) + 4 >= d.length) {
			return;
		}
		try {
			EnemySprites.LayoutSet set = new EnemySprites.LayoutSet(ptr);
			EnemySprites.Frames f = EnemySprites.decode(d, set);
			if (Arrays.equals(f.counts, LOGO_COUNTS)) {
				logoSet = set;
				logoOriginal = f;
				logo = new EnemySprites.Frames(f);
			}
		} catch (RuntimeException ex) {
			// not the layout the code expects: leave the logo out
		}
	}

	public static boolean supports(Rom rom) {
		if (!StageMaps.supports(rom)) {
			return false;
		}
		byte[] d = rom.data();
		int q = Rom.fileOffset(VRAM_LIST);
		return d[q] == 0x00 && d[q + 1] == 0x20 && d[Rom.fileOffset(TEXT_START) + 1] == 0x52;
	}

	public static TitleScreen load(byte[] d) {
		return new TitleScreen(d);
	}

	// --- background ---------------------------------------------------------------------------------------------

	private void composeVram() {
		for (StageMaps.TileStream t : streams) {
			System.arraycopy(t.data, 0, vram, t.vramByte, t.data.length);
		}
	}

	public byte[] vram() {
		return vram;
	}

	private static int mapAddress(int column, int row) {
		return MAP_BYTE + (column >= 32 ? 0x800 : 0) + (row * 32 + (column & 31)) * 2;
	}

	/** BG2 map word at (column, row): tile (10 bits), palette (3), priority, h-flip, v-flip. */
	public int mapWord(int column, int row) {
		int a = mapAddress(column, row);
		return (vram[a] & 0xFF) | (vram[a + 1] & 0xFF) << 8;
	}

	private StageMaps.TileStream streamAt(int a, int length) {
		StageMaps.TileStream found = null;
		for (StageMaps.TileStream t : streams) {
			if (t.covers(a) && t.covers(a + length - 1)) {
				found = t;
			}
		}
		return found;
	}

	public void setMapWord(int column, int row, int word) {
		int a = mapAddress(column, row);
		StageMaps.TileStream t = streamAt(a, 2);
		if (t == null) {
			throw new IllegalArgumentException("That part of the map isn't loaded by the title's graphics list");
		}
		t.data[a - t.vramByte] = (byte) word;
		t.data[a - t.vramByte + 1] = (byte) (word >> 8);
		vram[a] = (byte) word;
		vram[a + 1] = (byte) (word >> 8);
	}

	/** The 64 pixels (colour indexes 0-15) of BG2 tile {@code tile}. */
	public void tile(int tile, int[] px) {
		TileCodec.decode(vram, CHR_BYTE + (tile & 0x3FF) * 32, 4, px);
	}

	public boolean tileEditable(int tile) {
		return streamAt(CHR_BYTE + (tile & 0x3FF) * 32, 32) != null;
	}

	public void setTilePixel(int tile, int x, int y, int colour) {
		int a = CHR_BYTE + (tile & 0x3FF) * 32;
		StageMaps.TileStream t = streamAt(a, 32);
		if (t == null) {
			throw new IllegalArgumentException("Tile " + (tile & 0x3FF) + " isn't loaded by the title's graphics, so it can't be painted");
		}
		int[] px = new int[64];
		TileCodec.decode(vram, a, 4, px);
		px[y * 8 + x] = colour & 15;
		TileCodec.encode(px, 4, t.data, a - t.vramByte);
		System.arraycopy(t.data, a - t.vramByte, vram, a, 32);
	}

	/** Where tile {@code tile}'s pixels are stored, and what else loads them. */
	public String tileSource(byte[] d, int tile) {
		StageMaps.TileStream t = streamAt(CHR_BYTE + (tile & 0x3FF) * 32, 32);
		if (t == null) {
			return "not loaded by the title's graphics";
		}
		return String.format("stream at $%06X (VRAM $%04X)", t.fileOffset, t.vramByte / 2) + alsoLoadedBy(d, t);
	}

	public String mapSource(byte[] d, int column) {
		StageMaps.TileStream t = streamAt(mapAddress(column, 0), 2);
		return t == null ? "not loaded" : String.format("map stream at $%06X", t.fileOffset) + alsoLoadedBy(d, t);
	}

	private static String alsoLoadedBy(byte[] d, StageMaps.TileStream t) {
		List<String> stages = StageMaps.stagesLoading(d, t.fileOffset);
		int others = 0;
		byte[] ptr = Arrays.copyOfRange(d, t.entry + 2, t.entry + 5);
		for (int o = 0x010000; o + 3 <= 0x018000; o++) {
			if (o != t.entry + 2 && Arrays.equals(d, o, o + 3, ptr, 0, 3) && (d[o - 1] & 1) == 0 && (d[o - 1] & 0x80) == 0) {
				others++;
			}
		}
		if (!stages.isEmpty()) {
			return "; also loaded by stages " + stages + " (edits show there too)";
		}
		return others > 0 ? "; also loaded by " + others + " other graphics list" + (others > 1 ? "s" : "") + " (edits show there too)" : "";
	}

	// --- "TURTLES IN TIME" (sprites) ------------------------------------------------------------------------------

	/** The logo's frames, or null if this ROM's logo set isn't the expected layout. */
	public EnemySprites.Frames logo() {
		return logo;
	}

	public static String logoWord(int frame) {
		return LOGO_WORDS[frame];
	}

	public String logoSource() {
		return logoSet == null ? "" : String.format("Layout set $%02X:%04X", logoSet.pointer >> 16, logoSet.pointer & 0xFFFF);
	}

	/** Pieces of every frame, in the order the game draws them: the first is on top. */
	public int logoPieces() {
		return logo == null ? 0 : logo.x.length;
	}

	public int logoFrameOf(int piece) {
		int f = 0;
		while (f + 1 < logo.frames() && piece >= logo.piece(f + 1, 0)) {
			f++;
		}
		return f;
	}

	public static int pieceSize(EnemySprites.Frames fr, int p) {
		return EnemySprites.large(fr, p) ? 16 : 8;
	}

	/** Top-left corner of piece {@code p} on the screen. */
	public int pieceX(int p) {
		return LOGO_X + logo.x[p];
	}

	public int pieceY(int p) {
		return LOGO_Y + logo.y[p];
	}

	/** The piece (topmost first) whose square covers screen pixel (x, y), or -1. */
	public int pieceAt(int x, int y) {
		for (int p = 0; p < logoPieces(); p++) {
			int s = pieceSize(logo, p), px = pieceX(p), py = pieceY(p);
			if (x >= px && x < px + s && y >= py && y < py + s) {
				return p;
			}
		}
		return -1;
	}

	/** The sprite tile (0-511) and the pixel in it that piece {@code p} draws at (dx, dy) within its square, as {tile, x, y}. */
	public int[] pieceTilePixel(int p, int dx, int dy) {
		int s = pieceSize(logo, p), a = logo.attr[p];
		if ((a & 0x40) != 0) {
			dx = s - 1 - dx;
		}
		if ((a & 0x80) != 0) {
			dy = s - 1 - dy;
		}
		int t = EnemySprites.drawnTile(logo, p, false);
		int name = (t & 0x100) | (((t & 0x0F) + (dx >> 3)) & 0x0F) | (((t & 0xF0) + (dy >> 3 << 4)) & 0xF0);
		return new int[]{name, dx & 7, dy & 7};
	}

	/** Colour index (0-15) of piece {@code p} at (dx, dy) within its square. */
	public int piecePixel(int p, int dx, int dy) {
		int[] t = pieceTilePixel(p, dx, dy);
		int[] px = new int[64];
		spriteTile(t[0], px);
		return px[t[2] * 8 + t[1]];
	}

	public static int piecePalette(EnemySprites.Frames fr, int p) {
		return EnemySprites.drawnPalette(fr, p, false);
	}

	private static int spriteByte(int tile) {
		return OBJ_BYTE + (tile & 0x1FF) * 32;
	}

	/** The 64 pixels of sprite tile {@code tile} (0-511: VRAM word $6000, then the second name table at $7000). */
	public void spriteTile(int tile, int[] px) {
		TileCodec.decode(vram, spriteByte(tile), 4, px);
	}

	public boolean spriteTileEditable(int tile) {
		return streamAt(spriteByte(tile), 32) != null;
	}

	public void setSpritePixel(int tile, int x, int y, int colour) {
		int a = spriteByte(tile);
		StageMaps.TileStream t = streamAt(a, 32);
		if (t == null) {
			throw new IllegalArgumentException("Sprite tile " + (tile & 0x1FF) + " isn't loaded by the title's graphics, so it can't be painted");
		}
		int[] px = new int[64];
		TileCodec.decode(vram, a, 4, px);
		px[y * 8 + x] = colour & 15;
		TileCodec.encode(px, 4, t.data, a - t.vramByte);
		System.arraycopy(t.data, a - t.vramByte, vram, a, 32);
	}

	public String spriteTileSource(byte[] d, int tile) {
		StageMaps.TileStream t = streamAt(spriteByte(tile), 32);
		if (t == null) {
			return "not loaded by the title's graphics";
		}
		return String.format("stream at $%06X (VRAM $%04X)", t.fileOffset, t.vramByte / 2) + alsoLoadedBy(d, t);
	}

	/** Moves piece {@code p} to screen position (x, y) (its top-left corner). */
	public void movePiece(int p, int x, int y) {
		int dx = x - LOGO_X, dy = y - LOGO_Y;
		if (dx < -128 || dx > 127 || dy < -128 || dy > 127) {
			throw new IllegalArgumentException("A piece can be at most 128 pixels left or above, and 127 right or below, the logo's centre ("
					+ LOGO_X + ", " + LOGO_Y + "): x " + (LOGO_X - 128) + "-" + (LOGO_X + 127) + ", y " + (LOGO_Y - 128) + "-" + (LOGO_Y + 127));
		}
		logo.x[p] = dx;
		logo.y[p] = dy;
	}

	/** Sets piece {@code p}'s tile (0-511), palette (0-7), size and flips. */
	public void setPiece(int p, int tile, int palette, boolean large, boolean hFlip, boolean vFlip) {
		if (tile < 0 || tile > 511 || palette < 0 || palette > 7) {
			throw new IllegalArgumentException("Tile must be 0-511 and palette 0-7");
		}
		logo.tile[p] = tile & 0xFF;
		logo.attr[p] = (logo.attr[p] & 0x20) | (tile >> 8) | palette << 1 | (large ? 0x10 : 0) | (hFlip ? 0x40 : 0) | (vFlip ? 0x80 : 0);
	}

	// --- colours ------------------------------------------------------------------------------------------------

	private void composeColours() {
		Arrays.fill(cg, 0);
		Arrays.fill(colourRecord, -1);
		for (int r = 0; r < palRecords.size(); r++) {
			StageMaps.PalRecord rec = palRecords.get(r);
			int ri = r;
			StageMaps.Area.walk(rec.slot, rec.count, i -> i < rec.words.length ? rec.words[i] : 0x8000, (a, c) -> {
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
		for (int i = 0; i < 256; i++) {
			int c = cg[i];
			rgb[i] = (c & 31) * 255 / 31 << 16 | (c >> 5 & 31) * 255 / 31 << 8 | (c >> 10 & 31) * 255 / 31;
		}
	}

	/** RGB of CGRAM colour {@code index} (0-127 background, 128-255 sprites). */
	public int rgb(int index) {
		return rgb[index & 0xFF];
	}

	public int colour(int index) {
		return cg[index & 0xFF];
	}

	public boolean colourEditable(int index) {
		return index >= 0 && index < 256 && colourRecord[index] >= 0;
	}

	/** Sets colour {@code index} (SNES BGR); a colour stored in a run of zeros is split out of it. */
	public void setColour(int index, int bgr) {
		bgr &= 0x7FFF;
		if (!colourEditable(index)) {
			throw new IllegalArgumentException("Colour " + index % 16 + " of palette " + index / 16
					+ " isn't set by the title's palettes, so it can't be changed here");
		}
		if (cg[index] == bgr) {
			return;
		}
		StageMaps.PalRecord rec = palRecords.get(colourRecord[index]);
		int w = colourWord[index], place = colourPlace[index];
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
	}

	/** Where colour {@code index} is stored, and what else uses it. */
	public String colourSource(int index) {
		if (!colourEditable(index)) {
			return "not set by the title's palettes";
		}
		StageMaps.PalRecord rec = palRecords.get(colourRecord[index]);
		String run = (rec.words[colourWord[index]] & 0x8000) != 0 ? " (stored as a run of zeros)" : "";
		String where = switch (colourRecord[index]) {
			case 0 -> "; it's also player 1's status bar colour (Leonardo) in every stage";
			case 1 -> "; it's also player 2's status bar colour (Leonardo) in every stage";
			default -> "";
		};
		return String.format("record $09:%04X%s%s", rec.pointer, run, where);
	}

	// --- text ---------------------------------------------------------------------------------------------------

	public List<TextLine> text() {
		return text;
	}

	/** Characters that can be typed (also '@' for the copyright sign). */
	public static String characters() {
		return CHARS;
	}

	/** The font tile (BG3, 2bpp) for character code {@code code}. */
	public void fontTile(int code, int[] px) {
		TileCodec.decode(vram, FONT_BYTE + (code & 0x3FF) * 16, 2, px);
	}

	/** Changes a string's characters; it keeps its length (shorter text is padded with spaces). */
	public void setText(int line, String s) {
		TextLine t = text.get(line);
		s = s.toUpperCase().replace('@', '©');
		if (s.length() > t.codes.length) {
			throw new IllegalArgumentException("\"" + t.text().strip() + "\" has room for " + t.codes.length
					+ " characters (the strings are packed together and the code points at each one)");
		}
		int[] codes = new int[t.codes.length];
		for (int i = 0; i < s.length(); i++) {
			int c = CHARS.indexOf(s.charAt(i));
			if (c < 0) {
				throw new IllegalArgumentException("The font has no '" + s.charAt(i) + "': use A-Z, 0-9, space and " + CHARS.substring(11, 16)
						+ CHARS.substring(42));
			}
			codes[i] = c;
		}
		t.codes = codes;
	}

	/** Moves a string to (column, row) of the screen (32x28 characters). */
	public void setTextPosition(int line, int column, int row) {
		TextLine t = text.get(line);
		if (column < 0 || row < 0 || row >= MAP_ROWS || column + t.codes.length > TEXT_COLUMNS) {
			throw new IllegalArgumentException("\"" + t.text().strip() + "\" must fit on the screen: columns 0-"
					+ (TEXT_COLUMNS - t.codes.length) + ", rows 0-" + (MAP_ROWS - 1));
		}
		t.address = TEXT_MAP_WORD + row * 32 + column;
	}

	// --- state --------------------------------------------------------------------------------------------------

	public boolean modified() {
		for (StageMaps.TileStream t : streams) {
			if (!Arrays.equals(t.data, t.original)) {
				return true;
			}
		}
		for (StageMaps.PalRecord r : palRecords) {
			if (!Arrays.equals(r.words, r.original)) {
				return true;
			}
		}
		for (TextLine t : text) {
			if (t.address != t.originalAddress || !Arrays.equals(t.codes, t.originalCodes)) {
				return true;
			}
		}
		return logo != null && !logo.sameAs(logoOriginal);
	}

	public Object snapshot() {
		Object[] s = new Object[4];
		s[0] = streams.stream().map(t -> t.data.clone()).toArray(byte[][]::new);
		s[1] = palRecords.stream().map(r -> r.words).toArray(int[][]::new);
		s[2] = text.stream().map(t -> {
			int[] a = Arrays.copyOf(t.codes, t.codes.length + 1);
			a[t.codes.length] = t.address;
			return a;
		}).toArray(int[][]::new);
		s[3] = logo == null ? null : new EnemySprites.Frames(logo);
		return s;
	}

	public void restore(Object snapshot) {
		Object[] s = (Object[]) snapshot;
		byte[][] tiles = (byte[][]) s[0];
		for (int i = 0; i < streams.size(); i++) {
			streams.get(i).data = tiles[i].clone();
		}
		composeVram();
		int[][] words = (int[][]) s[1];
		for (int i = 0; i < palRecords.size(); i++) {
			palRecords.get(i).words = words[i];
		}
		composeColours();
		int[][] t = (int[][]) s[2];
		for (int i = 0; i < text.size(); i++) {
			text.get(i).codes = Arrays.copyOf(t[i], t[i].length - 1);
			text.get(i).address = t[i][t[i].length - 1];
		}
		if (s[3] != null) {
			logo = new EnemySprites.Frames((EnemySprites.Frames) s[3]);
		}
	}

	/**
	 * The ROM writes for the edits. A changed stream is recompressed over the stream as it is now in the ROM (so edits
	 * made elsewhere to other parts of a shared stream are kept), and moved to the expansion area if it no longer fits,
	 * with every list entry that loads it repointed. The logo set is recompressed the same way, and if it moves, both
	 * title chains' entries are repointed.
	 */
	public List<StageMaps.Write> encode(Rom rom) {
		List<StageMaps.Write> out = new ArrayList<>();
		for (StageMaps.TileStream t : streams) {
			if (Arrays.equals(t.data, t.original)) {
				continue;
			}
			int src = t.currentOffset(rom.data());
			byte[] full = KonamiLz.decompress(rom.data(), src);
			for (int i = 0; i < Math.min(t.data.length, full.length); i++) {
				if (t.data[i] != t.original[i]) {
					full[i] = t.data[i];
				}
			}
			byte[] packed = KonamiLz.compress(full);
			int at = src;
			if (packed.length > KonamiLz.compressedSize(rom.data(), src)) {
				Expansion.expand(rom);
				at = Expansion.allocate(rom, packed.length);
				int addr = Rom.cpuAddress(at) | (t.pointer & 0x800000);
				byte[] ptr = {(byte) addr, (byte) (addr >> 8), (byte) (addr >> 16)};
				for (int e : StageMaps.Area.tileEntriesLoading(rom.data(), t)) {
					out.add(new StageMaps.Write(e + 2, ptr));
				}
			}
			out.add(new StageMaps.Write(at, packed));
		}
		StageMaps.Area.encodePalettes(rom.data(), palRecords, out);
		for (TextLine t : text) {
			if (t.address != t.originalAddress) {
				out.add(new StageMaps.Write(t.offset, new byte[] {(byte) t.address, (byte) (t.address >> 8)}));
			}
			if (!Arrays.equals(t.codes, t.originalCodes)) {
				byte[] b = new byte[t.codes.length];
				for (int i = 0; i < b.length; i++) {
					b[i] = (byte) t.codes[i];
				}
				out.add(new StageMaps.Write(t.offset + 2, b));
			}
		}
		if (logo != null && !logo.sameAs(logoOriginal)) {
			out.addAll(EnemySprites.encode(rom, logoSet, logo));
		}
		return out;
	}
}
