package com.snes.tmnt;

/**
 * SNES planar tile format (SNESdev wiki, "Tiles").
 * <p>
 * A tile is 8x8 pixels. Bitplanes are stored in pairs: for each pair, 8 rows of two bytes
 * (low plane, then high plane). 2bpp = 16 bytes (planes 0/1); 4bpp = 32 bytes (planes 0/1, then 2/3).
 * Bit 7 of each byte is the leftmost pixel. All sprite (OBJ) tiles on the SNES are 4bpp.
 */
public final class TileCodec {

	private TileCodec() {
	}

	public static int bytesPerTile(int bpp) {
		return bpp * 8;
	}

	/** Decodes one tile into {@code out[64]} (row-major palette indices). */
	public static void decode(byte[] src, int off, int bpp, int[] out) {
		for (int y = 0; y < 8; y++) {
			for (int x = 0; x < 8; x++) {
				int v = 0;
				int shift = 7 - x;
				for (int p = 0; p < bpp; p++) {
					int b = src[off + (p >> 1) * 16 + y * 2 + (p & 1)];
					v |= ((b >> shift) & 1) << p;
				}
				out[y * 8 + x] = v;
			}
		}
	}

	/** Encodes {@code px[64]} (palette indices) into one tile at {@code dst[off]}. */
	public static void encode(int[] px, int bpp, byte[] dst, int off) {
		for (int y = 0; y < 8; y++) {
			for (int p = 0; p < bpp; p++) {
				int b = 0;
				for (int x = 0; x < 8; x++) {
					b |= ((px[y * 8 + x] >> p) & 1) << (7 - x);
				}
				dst[off + (p >> 1) * 16 + y * 2 + (p & 1)] = (byte) b;
			}
		}
	}
}
