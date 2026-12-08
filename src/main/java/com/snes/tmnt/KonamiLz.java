package com.snes.tmnt;

import java.io.ByteArrayOutputStream;

/**
 * The game's graphics compression, as decoded from its decompressor at $00:9F5E (worked out from the code and
 * checked byte for byte against VRAM in Mesen).
 * <p>
 * A stream starts with a 16-bit size (the whole stream, these two bytes included), then commands. Output goes
 * through a 1 KiB ring buffer that starts out zeroed ($00:9F8D); output byte {@code k} lands at ring position
 * {@code k & $3FF}, so early in a stream a copy can read zeros from positions not yet written.
 * <ul>
 *     <li>{@code $00-$7F} + 1 byte: copy {@code (b>>2)+2} bytes from ring position
 *     {@code ((b<<8 | next) - $3DF) & $3FF}, one byte at a time (the source may overlap the output).</li>
 *     <li>{@code $80-$9F}: {@code b & $1F} literal bytes follow; {@code $80} means 256 (the game's 8-bit counter,
 *     {@code DEC $0E} at $00:A063, wraps). The compressor never writes {@code $80}.</li>
 *     <li>{@code $A0-$BF}: {@code (b&$1F)+2} pairs of a zero byte and a literal byte (the literals follow).</li>
 *     <li>{@code $C0-$DF} + 1 byte: that byte repeated {@code (b&$1F)+2} times.</li>
 *     <li>{@code $E0-$FE}: {@code (b&$1F)+2} zero bytes.</li>
 *     <li>{@code $FF} + 1 byte n: {@code n+2} zero bytes.</li>
 * </ul>
 */
public final class KonamiLz {

	private static final int RING = 0x400;
	private static final int MAX_COPY = 33;

	private KonamiLz() {
	}

	/** Size of the compressed stream at {@code off}, header included. */
	public static int compressedSize(byte[] d, int off) {
		return (d[off] & 0xFF) | (d[off + 1] & 0xFF) << 8;
	}

	/** The number of literal bytes command {@code b} ($80-$9F) has. */
	static int literals(int b) {
		return (b & 0x1F) == 0 ? 256 : b & 0x1F;
	}

	public static byte[] decompress(byte[] d, int off) {
		int size = compressedSize(d, off);
		int y = 2;
		byte[] ring = new byte[RING];
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		int[] n = {0};
		java.util.function.IntConsumer put = v -> {
			ring[n[0] & (RING - 1)] = (byte) v;
			out.write(v);
			n[0]++;
		};
		while (y < size) {
			int b = d[off + y++] & 0xFF;
			if (b < 0x80) {
				int src = ((b << 8 | (d[off + y++] & 0xFF)) - 0x3DF) & (RING - 1);
				for (int i = (b >> 2) + 2; i > 0; i--) {
					put.accept(ring[src] & 0xFF);
					src = (src + 1) & (RING - 1);
				}
			} else if (b < 0xA0) {
				for (int i = literals(b); i > 0; i--) {
					put.accept(d[off + y++] & 0xFF);
				}
			} else if (b < 0xC0) {
				for (int i = (b & 0x1F) + 2; i > 0; i--) {
					put.accept(0);
					put.accept(d[off + y++] & 0xFF);
				}
			} else if (b < 0xE0) {
				int v = d[off + y++] & 0xFF;
				for (int i = (b & 0x1F) + 2; i > 0; i--) {
					put.accept(v);
				}
			} else {
				int count = b < 0xFF ? (b & 0x1F) + 2 : (d[off + y++] & 0xFF) + 2;
				for (int i = count; i > 0; i--) {
					put.accept(0);
				}
			}
		}
		return out.toByteArray();
	}

	/** Compresses {@code data} with an optimal parse (fewest bytes) over the commands above. */
	public static byte[] compress(byte[] data) {
		int n = data.length;
		int[] cost = new int[n + 1];
		int[] kind = new int[n + 1];
		int[] len = new int[n + 1];
		int[] arg = new int[n + 1];
		final int LIT = 0, COPY = 1, PAIRS = 2, FILL = 3, ZERO = 4;
		for (int i = n - 1; i >= 0; i--) {
			int best = Integer.MAX_VALUE, bk = 0, bl = 0, ba = 0;
			for (int k = 1; k <= 31 && i + k <= n; k++) {
				int c = 1 + k + cost[i + k];
				if (c < best) {
					best = c;
					bk = LIT;
					bl = k;
				}
			}
			int run = 1;
			while (i + run < n && run < 257 && data[i + run] == data[i]) {
				run++;
			}
			if (data[i] == 0) {
				for (int k = 2; k <= run; k++) {
					int c = (k <= 32 ? 1 : 2) + cost[i + k];
					if (c < best) {
						best = c;
						bk = ZERO;
						bl = k;
					}
				}
			} else {
				for (int k = 2; k <= Math.min(run, MAX_COPY); k++) {
					int c = 2 + cost[i + k];
					if (c < best) {
						best = c;
						bk = FILL;
						bl = k;
					}
				}
			}
			int pairs = 0;
			while (pairs < MAX_COPY && i + 2 * (pairs + 1) <= n && data[i + 2 * pairs] == 0) {
				pairs++;
			}
			for (int k = 2; k <= pairs; k++) {
				int c = 1 + k + cost[i + 2 * k];
				if (c < best) {
					best = c;
					bk = PAIRS;
					bl = k;
				}
			}
			// Before the start of the data the ring holds zeros, which the game's own streams copy too.
			for (int dist = 1; dist < RING; dist++) {
				int m = 0;
				while (m < MAX_COPY && i + m < n && data[i + m] == (i - dist + m < 0 ? 0 : data[i - dist + m])) {
					m++;
				}
				for (int k = 2; k <= m; k++) {
					int c = 2 + cost[i + k];
					if (c < best) {
						best = c;
						bk = COPY;
						bl = k;
						ba = dist;
					}
				}
			}
			cost[i] = best;
			kind[i] = bk;
			len[i] = bl;
			arg[i] = ba;
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(0);
		out.write(0);
		for (int i = 0; i < n; ) {
			int l = len[i];
			switch (kind[i]) {
				case LIT -> {
					out.write(0x80 | l);
					out.write(data, i, l);
					i += l;
				}
				case ZERO -> {
					if (l <= 32) {
						out.write(0xE0 | (l - 2));
					} else {
						out.write(0xFF);
						out.write(l - 2);
					}
					i += l;
				}
				case FILL -> {
					out.write(0xC0 | (l - 2));
					out.write(data[i]);
					i += l;
				}
				case PAIRS -> {
					out.write(0xA0 | (l - 2));
					for (int k = 0; k < l; k++) {
						out.write(data[i + 2 * k + 1]);
					}
					i += 2 * l;
				}
				default -> {
					int raw = (((i - arg[i]) & (RING - 1)) + 0x3DF) & (RING - 1);
					out.write((l - 2) << 2 | raw >> 8);
					out.write(raw & 0xFF);
					i += l;
				}
			}
		}
		byte[] r = out.toByteArray();
		if (r.length > 0xFFFF) {
			throw new IllegalArgumentException("The data doesn't compress into one stream (" + r.length + " bytes)");
		}
		r[0] = (byte) r.length;
		r[1] = (byte) (r.length >> 8);
		return r;
	}
}
