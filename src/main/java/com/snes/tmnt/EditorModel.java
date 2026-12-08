package com.snes.tmnt;

import java.awt.Rectangle;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Shared state: the ROM, how its bytes are laid out as a tile sheet, the palette, the selection and undo history.
 * <p>
 * The sheet is an endless grid of 8x8 cells, {@link #columns()} wide, starting at {@link #offset()}.
 * Cell (col,row) maps to a tile index according to the {@link Arrangement}, and tile index i lives at
 * {@code offset + i * bytesPerTile}. Selections are in sheet cells, so scrolling does not move them.
 */
public final class EditorModel {

	public enum Arrangement {
		LINEAR("Row by row"),
		BLOCK16("16x16 blocks: TL TR BL BR"),
		BLOCK16_COLUMN("16x16 blocks: TL BL TR BR");

		private final String label;

		Arrangement(String label) {
			this.label = label;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	private record UndoEntry(int[] offsets, byte[][] bytes) {
	}

	private final List<Runnable> listeners = new ArrayList<>();
	private Deque<UndoEntry> undo = new ArrayDeque<>();
	private Deque<UndoEntry> redo = new ArrayDeque<>();
	/** The snapshots taken so far inside {@link #group}, or null outside one. */
	private List<UndoEntry> group;
	/** Undo history of the other data this model has edited (added characters' copies), kept while switching. */
	private final java.util.Map<Rom, Deque<UndoEntry>[]> parked = new java.util.IdentityHashMap<>();

	private Rom rom;
	private int offset;
	private int columns = 16;
	private int bpp = 4;
	private Arrangement arrangement = Arrangement.LINEAR;
	private Palette palette = Palette.contrast();
	private Rectangle selection = new Rectangle(0, 0, 4, 4);
	private int currentColor = 1;

	public void addListener(Runnable r) {
		listeners.add(r);
	}

	public void fireChanged() {
		listeners.forEach(Runnable::run);
	}

	// --- properties -------------------------------------------------------------------------------------------

	public Rom rom() {
		return rom;
	}

	public void setRom(Rom rom) {
		this.rom = rom;
		undo.clear();
		redo.clear();
		parked.clear();
		offset = 0;
		selection = new Rectangle(0, 0, 4, 4);
		fireChanged();
	}

	/**
	 * Switches to editing other data (an added character's copy, or back to the ROM) without losing either's undo
	 * history.
	 */
	@SuppressWarnings("unchecked")
	public void switchTo(Rom target) {
		if (target == rom) {
			return;
		}
		if (rom != null) {
			parked.put(rom, new Deque[]{undo, redo});
		}
		Deque<UndoEntry>[] h = parked.remove(target);
		undo = h != null ? h[0] : new ArrayDeque<>();
		redo = h != null ? h[1] : new ArrayDeque<>();
		rom = target;
		fireChanged();
	}

	/**
	 * Forgets the bytes in {@code ranges} ({start, end} file offsets) from {@code target}'s undo and redo steps, current
	 * or parked: they were changed from outside its history (shared drawings copied in), so putting old bytes back there
	 * would overwrite newer ones. The rest of each step is kept; a step left empty is dropped.
	 */
	public void forgetBytes(Rom target, List<int[]> ranges) {
		if (ranges.isEmpty()) {
			return;
		}
		@SuppressWarnings("unchecked")
		Deque<UndoEntry>[] h = target == rom ? new Deque[]{undo, redo} : parked.get(target);
		if (h == null) {
			return;
		}
		for (Deque<UndoEntry> d : h) {
			List<UndoEntry> kept = new ArrayList<>();
			for (UndoEntry e : d) {
				UndoEntry t = without(e, ranges);
				if (t != null) {
					kept.add(t);
				}
			}
			d.clear();
			d.addAll(kept);
		}
	}

	private static UndoEntry without(UndoEntry e, List<int[]> ranges) {
		List<Integer> offs = new ArrayList<>();
		List<byte[]> bytes = new ArrayList<>();
		for (int i = 0; i < e.offsets.length; i++) {
			int off = e.offsets[i];
			List<int[]> pieces = new ArrayList<>(List.of(new int[]{off, off + e.bytes[i].length}));
			for (int[] r : ranges) {
				List<int[]> next = new ArrayList<>();
				for (int[] p : pieces) {
					if (r[1] <= p[0] || r[0] >= p[1]) {
						next.add(p);
						continue;
					}
					if (p[0] < r[0]) {
						next.add(new int[]{p[0], r[0]});
					}
					if (r[1] < p[1]) {
						next.add(new int[]{r[1], p[1]});
					}
				}
				pieces = next;
			}
			for (int[] p : pieces) {
				offs.add(p[0]);
				bytes.add(java.util.Arrays.copyOfRange(e.bytes[i], p[0] - off, p[1] - off));
			}
		}
		return offs.isEmpty() ? null : new UndoEntry(offs.stream().mapToInt(Integer::intValue).toArray(), bytes.toArray(byte[][]::new));
	}

	/** Forgets the undo history of data that is no longer edited (a removed character). */
	public void forget(Rom target) {
		parked.remove(target);
	}

	public int offset() {
		return offset;
	}

	public void setOffset(int offset) {
		int max = rom == null ? 0 : Math.max(0, rom.length() - 1);
		this.offset = Math.clamp(offset, 0, max);
		fireChanged();
	}

	public int columns() {
		return columns;
	}

	public void setColumns(int columns) {
		this.columns = Math.max(1, columns);
		if (arrangement != Arrangement.LINEAR && (this.columns & 1) == 1) {
			this.columns++;
		}
		clampSelection();
		fireChanged();
	}

	public int bpp() {
		return bpp;
	}

	public void setBpp(int bpp) {
		this.bpp = bpp;
		currentColor = Math.min(currentColor, colorCount() - 1);
		fireChanged();
	}

	public int colorCount() {
		return 1 << bpp;
	}

	public int bytesPerTile() {
		return TileCodec.bytesPerTile(bpp);
	}

	public Arrangement arrangement() {
		return arrangement;
	}

	public void setArrangement(Arrangement arrangement) {
		this.arrangement = arrangement;
		setColumns(columns);
	}

	public Palette palette() {
		return palette;
	}

	public void setPalette(Palette palette) {
		this.palette = palette;
		fireChanged();
	}

	public int currentColor() {
		return currentColor;
	}

	public void setCurrentColor(int c) {
		currentColor = Math.clamp(c, 0, colorCount() - 1);
		fireChanged();
	}

	public Rectangle selection() {
		return new Rectangle(selection);
	}

	public void setSelection(Rectangle r) {
		selection = new Rectangle(r);
		clampSelection();
		fireChanged();
	}

	private void clampSelection() {
		selection.x = Math.clamp(selection.x, 0, columns - 1);
		selection.width = Math.clamp(selection.width, 1, columns - selection.x);
		selection.y = Math.max(0, selection.y);
		selection.height = Math.max(1, selection.height);
	}

	// --- geometry ---------------------------------------------------------------------------------------------

	public int totalRows() {
		if (rom == null) {
			return 0;
		}
		int tiles = (rom.length() - offset) / bytesPerTile();
		int rows = (tiles + columns - 1) / columns;
		return arrangement == Arrangement.LINEAR ? rows : (rows + 1) & ~1;
	}

	public int tileIndex(int col, int row) {
		return switch (arrangement) {
			case LINEAR -> row * columns + col;
			case BLOCK16 -> ((row >> 1) * (columns >> 1) + (col >> 1)) * 4 + (row & 1) * 2 + (col & 1);
			case BLOCK16_COLUMN -> ((row >> 1) * (columns >> 1) + (col >> 1)) * 4 + (col & 1) * 2 + (row & 1);
		};
	}

	/** File offset of the tile in sheet cell (col,row), or -1 if it lies outside the ROM. */
	public int tileOffset(int col, int row) {
		if (rom == null || col < 0 || col >= columns || row < 0) {
			return -1;
		}
		long off = offset + (long) tileIndex(col, row) * bytesPerTile();
		return off + bytesPerTile() <= rom.length() ? (int) off : -1;
	}

	// --- pixel access -----------------------------------------------------------------------------------------

	/** Reads the cells in {@code r} as a (r.width*8) x (r.height*8) array of palette indices. */
	public int[] readRegion(Rectangle r) {
		int w = r.width * 8;
		int[] out = new int[w * r.height * 8];
		int[] tile = new int[64];
		for (int ty = 0; ty < r.height; ty++) {
			for (int tx = 0; tx < r.width; tx++) {
				int off = tileOffset(r.x + tx, r.y + ty);
				if (off < 0) {
					continue;
				}
				TileCodec.decode(rom.data(), off, bpp, tile);
				for (int y = 0; y < 8; y++) {
					System.arraycopy(tile, y * 8, out, (ty * 8 + y) * w + tx * 8, 8);
				}
			}
		}
		return out;
	}

	/** Writes pixels (same layout as {@link #readRegion}) back into the ROM. Call {@link #snapshot} first. */
	public void writeRegion(Rectangle r, int[] px) {
		int w = r.width * 8;
		int[] tile = new int[64];
		int mask = colorCount() - 1;
		for (int ty = 0; ty < r.height; ty++) {
			for (int tx = 0; tx < r.width; tx++) {
				int off = tileOffset(r.x + tx, r.y + ty);
				if (off < 0) {
					continue;
				}
				for (int y = 0; y < 8; y++) {
					for (int x = 0; x < 8; x++) {
						tile[y * 8 + x] = px[(ty * 8 + y) * w + tx * 8 + x] & mask;
					}
				}
				TileCodec.encode(tile, bpp, rom.data(), off);
			}
		}
		rom.markDirty();
		fireChanged();
	}

	public void setPixel(Rectangle r, int x, int y, int value) {
		int off = tileOffset(r.x + x / 8, r.y + y / 8);
		if (off < 0) {
			return;
		}
		int[] tile = new int[64];
		TileCodec.decode(rom.data(), off, bpp, tile);
		tile[(y & 7) * 8 + (x & 7)] = value & (colorCount() - 1);
		TileCodec.encode(tile, bpp, rom.data(), off);
		rom.markDirty();
		fireChanged();
	}

	// --- undo -------------------------------------------------------------------------------------------------

	/** Records the current bytes of every tile in {@code r} so the next edit can be undone. */
	public void snapshot(Rectangle r) {
		if (rom == null) {
			return;
		}
		record(capture(r));
	}

	/** Records {@code length} bytes at each offset so the next edit can be undone. */
	public void snapshotRanges(int[] offsets, int length) {
		int[] lengths = new int[offsets.length];
		java.util.Arrays.fill(lengths, length);
		snapshotRanges(offsets, lengths);
	}

	/** Records {@code lengths[i]} bytes at each {@code offsets[i]} as one undo step. */
	public void snapshotRanges(int[] offsets, int[] lengths) {
		if (rom == null) {
			return;
		}
		byte[][] b = new byte[offsets.length][];
		for (int i = 0; i < offsets.length; i++) {
			b[i] = java.util.Arrays.copyOfRange(rom.data(), offsets[i], offsets[i] + lengths[i]);
		}
		record(new UndoEntry(offsets.clone(), b));
	}

	/**
	 * Runs {@code change} as one undo step: the snapshots it takes are merged, and the step is dropped if no byte
	 * changed (nothing was different, or the change was refused before writing). Returns true if a byte changed. If
	 * {@code change} throws, every byte it snapshotted is put back and no step is kept (growing the ROM stays), then
	 * the exception is passed on.
	 */
	public boolean group(Runnable change) {
		if (group != null) {
			change.run();
			return true;
		}
		List<UndoEntry> taken = group = new ArrayList<>();
		boolean changed = false, failed = true;
		try {
			change.run();
			failed = false;
		} finally {
			group = null;
			// Newest first, so where snapshots overlap the oldest bytes are written last and win on undo.
			List<Integer> offs = new ArrayList<>();
			List<byte[]> bytes = new ArrayList<>();
			for (UndoEntry e : taken.reversed()) {
				for (int i = 0; i < e.offsets.length; i++) {
					offs.add(e.offsets[i]);
					bytes.add(e.bytes[i]);
				}
			}
			UndoEntry merged = new UndoEntry(offs.stream().mapToInt(Integer::intValue).toArray(), bytes.toArray(byte[][]::new));
			if (failed) {
				if (rom != null) {
					put(merged);
				}
			} else if (rom != null && !unchanged(merged)) {
				record(merged);
				changed = true;
			}
		}
		return changed;
	}

	/** Writes a step's bytes back, in order (where ranges overlap, the last written wins). */
	private void put(UndoEntry e) {
		byte[] d = rom.data();
		for (int i = 0; i < e.offsets.length; i++) {
			if (e.offsets[i] + e.bytes[i].length <= d.length) {
				System.arraycopy(e.bytes[i], 0, d, e.offsets[i], e.bytes[i].length);
			}
		}
	}

	/**
	 * Writes a tab's edits as one undo step: {@code encode} works out the writes, and may claim space for them first
	 * (expanding the ROM, moving the expanded space's allocation pointers), so the pointers are part of the step and
	 * undoing it frees the space again. If anything fails, nothing is kept (see {@link #group}). A ROM that had to be
	 * expanded stays 2 MiB; undo only resets what it records as used.
	 */
	public void applyWrites(java.util.function.Function<Rom, List<StageMaps.Write>> encode) {
		group(() -> {
			byte[] pointers = Expansion.pointerBytes(Expansion.used(rom.data()));
			List<StageMaps.Write> writes;
			try {
				writes = encode.apply(rom);
			} finally {
				// Recorded as they were before encode (the starting values if it expanded the ROM just now), also
				// when encode failed after claiming space, so the group puts them back.
				if (Expansion.isExpanded(rom)) {
					record(new UndoEntry(new int[]{Expansion.POINTERS}, new byte[][]{pointers}));
				}
			}
			snapshotRanges(writes.stream().mapToInt(StageMaps.Write::offset).toArray(),
					writes.stream().mapToInt(w -> w.bytes().length).toArray());
			StageMaps.apply(rom.data(), writes);
		});
		romEdited();
	}

	private boolean unchanged(UndoEntry e) {
		for (int i = 0; i < e.offsets.length; i++) {
			int off = e.offsets[i];
			if (off + e.bytes[i].length > rom.data().length
					|| !java.util.Arrays.equals(e.bytes[i], 0, e.bytes[i].length, rom.data(), off, off + e.bytes[i].length)) {
				return false;
			}
		}
		return true;
	}

	private void record(UndoEntry e) {
		if (group != null) {
			group.add(e);
			return;
		}
		undo.push(e);
		if (undo.size() > 200) {
			undo.removeLast();
		}
		redo.clear();
	}

	/** For edits made outside the tile sheet: marks the ROM dirty and notifies listeners. */
	public void romEdited() {
		if (rom != null) {
			rom.markDirty();
		}
		fireChanged();
	}

	private UndoEntry capture(Rectangle r) {
		List<Integer> offs = new ArrayList<>();
		for (int ty = 0; ty < r.height; ty++) {
			for (int tx = 0; tx < r.width; tx++) {
				int off = tileOffset(r.x + tx, r.y + ty);
				if (off >= 0) {
					offs.add(off);
				}
			}
		}
		int[] o = offs.stream().mapToInt(Integer::intValue).toArray();
		return new UndoEntry(o, captureBytes(o));
	}

	private byte[][] captureBytes(int[] offs) {
		byte[][] b = new byte[offs.length][];
		for (int i = 0; i < offs.length; i++) {
			b[i] = java.util.Arrays.copyOfRange(rom.data(), offs[i], offs[i] + bytesPerTile());
		}
		return b;
	}

	public void undo() {
		swap(undo, redo);
	}

	public void redo() {
		swap(redo, undo);
	}

	private void swap(Deque<UndoEntry> from, Deque<UndoEntry> to) {
		if (from.isEmpty() || rom == null) {
			return;
		}
		UndoEntry e = from.pop();
		// Read every range before writing any: a merged step's ranges can overlap.
		byte[][] current = new byte[e.offsets.length][];
		for (int i = 0; i < e.offsets.length; i++) {
			current[i] = java.util.Arrays.copyOfRange(rom.data(), e.offsets[i], e.offsets[i] + e.bytes[i].length);
		}
		for (int i = 0; i < e.offsets.length; i++) {
			System.arraycopy(e.bytes[i], 0, rom.data(), e.offsets[i], e.bytes[i].length);
		}
		to.push(new UndoEntry(e.offsets, current));
		rom.markDirty();
		fireChanged();
	}
}
