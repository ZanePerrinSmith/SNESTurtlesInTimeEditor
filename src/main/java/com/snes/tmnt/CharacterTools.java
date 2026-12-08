package com.snes.tmnt;

import java.util.HashMap;
import java.util.Map;

/** Structural edits to a turtle's sprite data: separating its graphics, and changing piece layouts. */
public final class CharacterTools {

	private CharacterTools() {
	}

	/**
	 * Copies every tile chunk used by the turtle's frames that is also used by a frame of another turtle into the
	 * expanded ROM, and points the turtle's frames at the copies. Afterwards, editing this turtle no longer changes
	 * the others. Returns the number of chunks copied.
	 */
	public static int giveOwnGraphics(Rom rom, TurtleSprites.Turtle t) {
		Expansion.expand(rom);
		byte[] d = rom.data();
		Map<Integer, Integer> copies = new HashMap<>();
		int copied = 0;
		for (int f : FrameTables.framesOf(d, t)) {
			TurtleSprites.Frame fr = TurtleSprites.frame(d, f);
			for (int which = 0; which < 2; which++) {
				TurtleSprites.Chunk c = which == 0 ? fr.chunk1() : fr.chunk2();
				if (c == null || !usedOutside(d, c, t)) {
					continue;
				}
				int sizeWord = c.fileOffset() - 2;
				Integer dst = copies.get(sizeWord);
				if (dst == null) {
					dst = Expansion.allocate(rom, c.size() + 2);
					System.arraycopy(d, sizeWord, d, dst, c.size() + 2);
					copies.put(sizeWord, dst);
					copied++;
				}
				TurtleSprites.setChunkPointer(d, which == 0 ? TurtleSprites.chunk1Table(d) : TurtleSprites.chunk2Table(d), f, dst);
			}
		}
		rom.markDirty();
		return copied;
	}

	private static boolean usedOutside(byte[] d, TurtleSprites.Chunk c, TurtleSprites.Turtle t) {
		for (int i = 0, n = TurtleSprites.frameCount(d); i < n; i++) {
			if (TurtleSprites.owner(d, i) == t) {
				continue;
			}
			TurtleSprites.Frame g = TurtleSprites.frame(d, i);
			if (same(c, g.chunk1()) || same(c, g.chunk2())) {
				return true;
			}
		}
		return false;
	}

	private static boolean same(TurtleSprites.Chunk a, TurtleSprites.Chunk b) {
		return b != null && a.fileOffset() < b.fileOffset() + b.size() && b.fileOffset() < a.fileOffset() + a.size();
	}

	/** Number of frames (other than this one) whose graphics are shared with any other frame. */
	public static int sharedChunkCount(byte[] d, TurtleSprites.Turtle t) {
		int n = 0;
		for (int f : FrameTables.framesOf(d, t)) {
			TurtleSprites.Frame fr = TurtleSprites.frame(d, f);
			if (usedOutside(d, fr.chunk1(), t) || (fr.chunk2() != null && usedOutside(d, fr.chunk2(), t))) {
				n++;
			}
		}
		return n;
	}

	// --- piece layouts ----------------------------------------------------------------------------------------

	public static int pieceOffset(TurtleSprites.Frame f, int piece) {
		return f.layoutOffset() + 1 + piece * 4;
	}

	public static void movePiece(byte[] d, TurtleSprites.Frame f, int piece, int x, int y) {
		int o = pieceOffset(f, piece);
		d[o] = (byte) Math.clamp(y, -128, 127);
		d[o + 1] = (byte) Math.clamp(x, -128, 127);
	}

	public static void toggleAttr(byte[] d, TurtleSprites.Frame f, int piece, int mask) {
		int o = pieceOffset(f, piece) + 3;
		d[o] ^= (byte) mask;
	}

	/** Removes a piece in place (the layout gets shorter). */
	public static void deletePiece(byte[] d, TurtleSprites.Frame f, int piece) {
		int count = d[f.layoutOffset()] & 0xFF;
		if (count <= 1) {
			throw new IllegalStateException("A frame needs at least one piece");
		}
		int o = pieceOffset(f, piece);
		System.arraycopy(d, o + 4, d, o, (count - piece - 1) * 4);
		d[f.layoutOffset()] = (byte) (count - 1);
	}

	/**
	 * Adds an 8x8 piece with a new blank tile to frame {@code f}: the frame gets its own copy of the tile chunk with
	 * one more tile (in the expanded ROM) and its own copy of the layout with one more piece (in bank $08).
	 * Returns the new piece's index.
	 */
	public static int addPiece(Rom rom, TurtleSprites.Frame f, int x, int y) {
		Expansion.expand(rom);
		byte[] d = rom.data();
		// Chunk 1 fills tiles from 0; chunk 2 (if any) fills tiles from 32. Use whichever has a free tile.
		int n1 = f.chunk1().size() / 32;
		boolean intoChunk2 = f.chunk2() != null && n1 >= 32;
		TurtleSprites.Chunk c = intoChunk2 ? f.chunk2() : f.chunk1();
		int tile = intoChunk2 ? 32 + c.size() / 32 : n1;
		int limit = f.chunk2() != null && !intoChunk2 ? 32 : TurtleSprites.SLOT_TILES;
		if (tile >= limit) {
			throw new IllegalStateException("This frame already uses all " + TurtleSprites.SLOT_TILES
					+ " tiles of the player's sprite memory");
		}
		int count = d[f.layoutOffset()] & 0xFF;
		int layout = Expansion.allocateBank08(rom, 1 + (count + 1) * 4);
		int chunk = Expansion.allocate(rom, 2 + c.size() + 32);

		System.arraycopy(d, c.fileOffset(), d, chunk + 2, c.size());
		java.util.Arrays.fill(d, chunk + 2 + c.size(), chunk + 2 + c.size() + 32, (byte) 0);
		int size = c.size() + 32;
		d[chunk] = (byte) size;
		d[chunk + 1] = (byte) (size >> 8);
		TurtleSprites.setChunkPointer(d, intoChunk2 ? TurtleSprites.chunk2Table(d) : TurtleSprites.chunk1Table(d), f.index(), chunk);

		System.arraycopy(d, f.layoutOffset(), d, layout, 1 + count * 4);
		d[layout] = (byte) (count + 1);
		int p = layout + 1 + count * 4;
		d[p] = (byte) Math.clamp(y, -128, 127);
		d[p + 1] = (byte) Math.clamp(x, -128, 127);
		d[p + 2] = (byte) tile;
		d[p + 3] = 0;
		TurtleSprites.setLayoutPointer(d, f.index(), layout);
		rom.markDirty();
		return count;
	}
}
