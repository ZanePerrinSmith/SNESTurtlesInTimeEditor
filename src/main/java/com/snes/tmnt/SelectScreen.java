package com.snes.tmnt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The turtle-select screen's portraits: background layer 1, mode 1, 4bpp.
 * <p>
 * The screen's graphics pack (bank $02, file $012610) loads three compressed streams ({@link KonamiLz}):
 * tiles 0-255 to VRAM word $2000, tiles 256-351 to $3000 and the 32x32 tilemap to $0000. Each turtle's portrait
 * fills a 64-pixel column and uses palette row 2 + turtle. The game shows the turtle under the cursor in colour
 * (palettes at file $0489A1 + 32*turtle, colours 2-14) and the others as silhouettes (one colour, at file
 * $048A1F + 32*turtle, repeated for colours 1-15).
 * <p>
 * Tiles 352-511 (VRAM $3600-$3FFF) are unused on this screen, so painting where a portrait has no tile of its own
 * adds tiles there by making the second tile stream longer. Two other packs ($01226C, $01231F) load the same tile
 * streams with their own tilemaps, so redrawn tiles show there too.
 */
public final class SelectScreen {

	/** File offsets of pack entries: VRAM word address (2 bytes), then a 24-bit pointer to the stream. */
	static final int PACK = 0x012610;
	private static final int ENTRY_TILES_A = PACK;
	private static final int ENTRY_TILES_B = PACK + 5;
	private static final int ENTRY_MAP = PACK + 10;
	/** Other packs that load the same tile streams. */
	static final int[] OTHER_PACKS = {0x01226C, 0x01231F};
	public static final int TILES_A = 256;
	public static final int MAX_TILES = 512;
	public static final int WIDTH = 256;
	public static final int HEIGHT = 224;
	private static final int COLOUR_PALETTES = 0x0489A1;
	private static final int SILHOUETTES = 0x048A1F;
	private static final int TILE_BYTES = 32;

	/** Decompressed tiles, {@link #MAX_TILES} slots. */
	private final byte[] tiles = new byte[MAX_TILES * TILE_BYTES];
	private int tileCount;
	/** 32x32 tilemap entries: tile (10 bits), palette (bits 10-12), priority, H/V flip. */
	private final int[] map = new int[1024];
	private final byte[] loadedA;
	private final byte[] loadedB;
	private final int[] loadedMap;

	private SelectScreen(byte[] a, byte[] b, byte[] m) {
		System.arraycopy(a, 0, tiles, 0, a.length);
		System.arraycopy(b, 0, tiles, TILES_A * TILE_BYTES, b.length);
		tileCount = TILES_A + b.length / TILE_BYTES;
		for (int i = 0; i < 1024; i++) {
			map[i] = (m[i * 2] & 0xFF) | (m[i * 2 + 1] & 0xFF) << 8;
		}
		loadedA = a;
		loadedB = b;
		loadedMap = map.clone();
	}

	/** Reads the screen from the ROM, or returns null if the pack doesn't look like the USA release's. */
	public static SelectScreen load(byte[] d) {
		try {
			if (vram(d, ENTRY_TILES_A) != 0x2000 || vram(d, ENTRY_TILES_B) != 0x3000 || vram(d, ENTRY_MAP) != 0x0000) {
				return null;
			}
			byte[] a = KonamiLz.decompress(d, stream(d, ENTRY_TILES_A));
			byte[] b = KonamiLz.decompress(d, stream(d, ENTRY_TILES_B));
			byte[] m = KonamiLz.decompress(d, stream(d, ENTRY_MAP));
			if (a.length != TILES_A * TILE_BYTES || b.length % TILE_BYTES != 0 || b.length > (MAX_TILES - TILES_A) * TILE_BYTES
					|| m.length != 2048) {
				return null;
			}
			return new SelectScreen(a, b, m);
		} catch (IndexOutOfBoundsException e) {
			return null;
		}
	}

	private static int vram(byte[] d, int entry) {
		return (d[entry] & 0xFF) | (d[entry + 1] & 0xFF) << 8;
	}

	private static int stream(byte[] d, int entry) {
		return Rom.fileOffset((d[entry + 4] & 0x7F) << 16 | (d[entry + 3] & 0xFF) << 8 | (d[entry + 2] & 0xFF));
	}

	public int tileCount() {
		return tileCount;
	}

	/** Palette row of the cell under pixel (x, y). */
	public int paletteAt(int x, int y) {
		return (map[(y / 8) * 32 + x / 8] >> 10) & 7;
	}

	/** Colour index 0-15 of a pixel. */
	public int pixel(int x, int y) {
		int e = map[(y / 8) * 32 + x / 8];
		int px = x & 7, py = y & 7;
		if ((e & 0x4000) != 0) {
			px = 7 - px;
		}
		if ((e & 0x8000) != 0) {
			py = 7 - py;
		}
		return pixelOf(e & 0x3FF, px, py);
	}

	private int pixelOf(int tile, int px, int py) {
		int o = tile * TILE_BYTES;
		if (tile >= tileCount) {
			return 0;
		}
		int bit = 7 - px;
		return ((tiles[o + py * 2] >> bit) & 1) | ((tiles[o + py * 2 + 1] >> bit) & 1) << 1
				| ((tiles[o + 16 + py * 2] >> bit) & 1) << 2 | ((tiles[o + 17 + py * 2] >> bit) & 1) << 3;
	}

	/**
	 * True if (x, y) may be painted for {@code turtle}: its own cells, or empty cells, in its 64-pixel column (the
	 * portraits are in turtle order, Leonardo's on the left).
	 */
	public boolean editable(int x, int y, TurtleSprites.Turtle turtle) {
		if (x < 0 || y < 0 || x >= WIDTH || y >= HEIGHT || x / 64 != turtle.ordinal()) {
			return false;
		}
		int e = map[(y / 8) * 32 + x / 8];
		return (e & 0x3FF) == 0 || ((e >> 10) & 7) == 2 + turtle.ordinal();
	}

	/**
	 * Sets a pixel for {@code turtle}. A cell with no tile (tile 0) or a tile used in several cells gets a tile of its
	 * own first. Returns false if the pixel can't be painted (another portrait's cell, or no tiles left).
	 */
	public boolean setPixel(int x, int y, int value, TurtleSprites.Turtle turtle) {
		if (!editable(x, y, turtle) || pixel(x, y) == value) {
			return editable(x, y, turtle);
		}
		int cell = (y / 8) * 32 + x / 8;
		int e = map[cell];
		int tile = e & 0x3FF;
		if (tile == 0 || cellsUsing(tile) > 1) {
			if (tileCount >= MAX_TILES) {
				return false;
			}
			int t = tileCount++;
			System.arraycopy(tiles, tile * TILE_BYTES, tiles, t * TILE_BYTES, TILE_BYTES);
			e = (e & 0xC000) | (e & 0x2000) | (2 + turtle.ordinal()) << 10 | t;
			if (tile == 0) {
				Arrays.fill(tiles, t * TILE_BYTES, (t + 1) * TILE_BYTES, (byte) 0);
				e = (2 + turtle.ordinal()) << 10 | t;
			}
			map[cell] = e;
			tile = t;
		}
		int px = x & 7, py = y & 7;
		if ((e & 0x4000) != 0) {
			px = 7 - px;
		}
		if ((e & 0x8000) != 0) {
			py = 7 - py;
		}
		int o = tile * TILE_BYTES, bit = 7 - px;
		int[] at = {o + py * 2, o + py * 2 + 1, o + 16 + py * 2, o + 17 + py * 2};
		for (int p = 0; p < 4; p++) {
			tiles[at[p]] = (byte) ((tiles[at[p]] & ~(1 << bit)) | ((value >> p) & 1) << bit);
		}
		return true;
	}

	private int cellsUsing(int tile) {
		int n = 0;
		for (int e : map) {
			if ((e & 0x3FF) == tile) {
				n++;
			}
		}
		return n;
	}

	/** The turtle's portrait palette as shown in colour: colours 2-14 from the ROM, 0, 1 and 15 black. */
	public static Palette colourPalette(byte[] d, TurtleSprites.Turtle t) {
		Palette p = new Palette();
		for (int i = 2; i <= 14; i++) {
			int o = COLOUR_PALETTES + 32 * t.ordinal() + (i - 2) * 2;
			p.setBgr(i, (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8);
		}
		return p;
	}

	public static int colourPaletteOffset(TurtleSprites.Turtle t) {
		return COLOUR_PALETTES + 32 * t.ordinal();
	}

	public static int silhouetteOffset(TurtleSprites.Turtle t) {
		return SILHOUETTES + 32 * t.ordinal();
	}

	public static int silhouette(byte[] d, TurtleSprites.Turtle t) {
		int o = silhouetteOffset(t);
		return (d[o] & 0xFF) | (d[o + 1] & 0xFF) << 8;
	}

	public static void writeColourPalette(byte[] d, TurtleSprites.Turtle t, Palette p) {
		for (int i = 2; i <= 14; i++) {
			int o = colourPaletteOffset(t) + (i - 2) * 2;
			d[o] = (byte) p.bgr(i);
			d[o + 1] = (byte) (p.bgr(i) >> 8);
		}
	}

	public static void writeSilhouette(byte[] d, TurtleSprites.Turtle t, int bgr) {
		for (int i = 0; i < 15; i++) {
			d[silhouetteOffset(t) + i * 2] = (byte) bgr;
			d[silhouetteOffset(t) + i * 2 + 1] = (byte) (bgr >> 8);
		}
	}

	public boolean modified() {
		return !Arrays.equals(Arrays.copyOf(tiles, TILES_A * TILE_BYTES), loadedA) || !Arrays.equals(tilesB(), loadedB)
				|| !Arrays.equals(map, loadedMap);
	}

	private byte[] tilesB() {
		return Arrays.copyOfRange(tiles, TILES_A * TILE_BYTES, tileCount * TILE_BYTES);
	}

	/**
	 * Compresses whatever changed and works out where it goes: back where it was if it fits, otherwise in the
	 * expanded ROM (expanding it if needed), with every pack entry that loads it repointed. Returns the writes so the
	 * caller can snapshot them for undo before {@link StageMaps#apply}.
	 */
	public List<StageMaps.Write> encode(Rom rom) {
		List<StageMaps.Write> out = new ArrayList<>();
		byte[] a = Arrays.copyOf(tiles, TILES_A * TILE_BYTES);
		if (!Arrays.equals(a, loadedA)) {
			place(rom, ENTRY_TILES_A, KonamiLz.compress(a), out);
		}
		byte[] b = tilesB();
		if (!Arrays.equals(b, loadedB)) {
			place(rom, ENTRY_TILES_B, KonamiLz.compress(b), out);
		}
		if (!Arrays.equals(map, loadedMap)) {
			byte[] m = new byte[2048];
			for (int i = 0; i < 1024; i++) {
				m[i * 2] = (byte) map[i];
				m[i * 2 + 1] = (byte) (map[i] >> 8);
			}
			place(rom, ENTRY_MAP, KonamiLz.compress(m), out);
		}
		return out;
	}

	private static void place(Rom rom, int entry, byte[] packed, List<StageMaps.Write> out) {
		byte[] d = rom.data();
		int at = stream(d, entry);
		List<Integer> entries = entriesLoading(d, entry);
		if (packed.length > KonamiLz.compressedSize(d, at)) {
			Expansion.expand(rom);
			d = rom.data();
			at = Expansion.allocate(rom, packed.length);
			int addr = Rom.cpuAddress(at);
			for (int e : entries) {
				out.add(new StageMaps.Write(e + 2, new byte[]{(byte) addr, (byte) (addr >> 8), (byte) (addr >> 16)}));
			}
		}
		out.add(new StageMaps.Write(at, packed));
	}

	/** This pack entry and any entry in the other packs that loads the same stream. */
	private static List<Integer> entriesLoading(byte[] d, int entry) {
		List<Integer> out = new ArrayList<>(List.of(entry));
		for (int pack : OTHER_PACKS) {
			for (int e = pack; e + 5 <= d.length && ((d[e] & 1) == 0) && e < pack + 5 * 12; e += 5) {
				if (vram(d, e) == vram(d, entry) && stream(d, e) == stream(d, entry)) {
					out.add(e);
				}
			}
		}
		return out;
	}
}
