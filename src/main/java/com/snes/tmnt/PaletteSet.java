package com.snes.tmnt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A set of palette records loaded in order (the way the palette loader $00:A444 runs them), giving the colours they set
 * and which record word sets each one, with colour edits written back to the records.
 */
final class PaletteSet {

	/**
	 * The palette entry tables in bank $01, {first, end}: 3-byte entries (record pointer in bank $09, slot: a byte
	 * offset into the slot table). The loader {@code $00:A444} reads entries from both. The first follows the slot
	 * table and holds 261 entries; a list of pointers to the second's entries follows it.
	 */
	static final int[][] ENTRY_TABLES = {{0x018A4E, 0x018D5D}, {0x0193E3, 0x0193EF}};
	/** The slot table: per slot, the CGRAM buffer address ($3200 + colour * 2) a record loads to. */
	static final int SLOT_TABLE = 0x018A16, SLOT_TABLE_END = 0x018A4E;

	final List<StageMaps.PalRecord> records = new ArrayList<>();
	private final int[] cg = new int[256];
	private final int[] colourRecord = new int[256];
	private final int[] colourWord = new int[256];
	private final int[] colourPlace = new int[256];

	/** Loads the records of these entries (file offsets of 3-byte entries), in order. */
	PaletteSet(byte[] d, List<Integer> entries) {
		for (int e : entries) {
			records.add(StageMaps.Area.readRecord(d, e));
		}
		compose();
	}

	/** The CGRAM index (0-255) an entry's record starts at, or -1 if it's outside CGRAM. */
	static int firstColour(byte[] d, int entry) {
		int slot = d[entry + 2] & 0xFF;
		if (SLOT_TABLE + slot + 2 > SLOT_TABLE_END) {
			return -1;
		}
		int x = StageMaps.u16(d, SLOT_TABLE + slot);
		return x >= 0x3200 && x < 0x3400 ? (x - 0x3200) / 2 : -1;
	}

	/** File offsets of every entry in the entry table whose record loads sprite palette {@code p} (0-7) first. */
	static List<Integer> spriteEntries(byte[] d, int p) {
		List<Integer> out = new ArrayList<>();
		for (int e : allEntries()) {
			int y = (d[e] & 0xFF) | (d[e + 1] & 0xFF) << 8;
			if (y >= 0x8000 && firstColour(d, e) == 128 + 16 * p) {
				out.add(e);
			}
		}
		return out;
	}

	/** File offsets of every entry in the {@link #ENTRY_TABLES}. */
	static List<Integer> allEntries() {
		List<Integer> out = new ArrayList<>();
		for (int[] t : ENTRY_TABLES) {
			for (int a = t[0]; a + 3 <= t[1]; a += 3) {
				out.add(Rom.fileOffset(a));
			}
		}
		return out;
	}

	void compose() {
		Arrays.fill(cg, 0);
		Arrays.fill(colourRecord, -1);
		for (int r = 0; r < records.size(); r++) {
			StageMaps.PalRecord rec = records.get(r);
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
	}

	/** True if one of the records sets colour {@code index}. */
	boolean sets(int index) {
		return index >= 0 && index < 256 && colourRecord[index] >= 0;
	}

	int colour(int index) {
		return cg[index & 0xFF];
	}

	StageMaps.PalRecord recordOf(int index) {
		return sets(index) ? records.get(colourRecord[index]) : null;
	}

	/** Sets colour {@code index} to SNES BGR {@code bgr}; a colour stored in a run of zeros is split out of it. */
	void setColour(int index, int bgr) {
		bgr &= 0x7FFF;
		if (!sets(index)) {
			throw new IllegalArgumentException("Colour " + index % 16 + " of palette " + index / 16 + " isn't set by these palettes");
		}
		if (cg[index] == bgr) {
			return;
		}
		StageMaps.PalRecord rec = records.get(colourRecord[index]);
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
		compose();
		if (!Arrays.equals(cg, expected)) {
			rec.words = before;
			compose();
			throw new IllegalStateException("Colour " + index % 16 + " of palette " + index / 16
					+ " is part of a run of zeros that crosses into the next palette, so it can't be changed on its own");
		}
	}

	/** True if colour {@code index} is stored as part of a run of zeros. */
	boolean inRun(int index) {
		return sets(index) && (records.get(colourRecord[index]).words[colourWord[index]] & 0x8000) != 0;
	}

	boolean modified() {
		for (StageMaps.PalRecord r : records) {
			if (!Arrays.equals(r.words, r.original)) {
				return true;
			}
		}
		return false;
	}

	int[][] snapshot() {
		return records.stream().map(r -> r.words).toArray(int[][]::new);
	}

	void restore(int[][] words) {
		for (int i = 0; i < records.size(); i++) {
			records.get(i).words = words[i];
		}
		compose();
	}
}
