package com.snes.tmnt;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;

/**
 * Makes and applies ROM patches, so the editor never has to write the ROM itself.
 *
 * <p>BPS (byuu's format, "BPS1"): a header with the source size, target size and metadata, then actions, each a
 * variable-length number holding ((length - 1) &lt;&lt; 2) | kind. Kind 0 copies the source byte at the same position
 * (SourceRead), 1 takes bytes from the patch (TargetRead), 2 copies from anywhere in the source (SourceCopy) and 3
 * from earlier in the output (TargetCopy, used for runs of one byte). Copies carry a signed offset relative to the
 * last copy. It ends with the CRC32 of the source, the target and the patch, so a BPS patch refuses the wrong ROM.
 *
 * <p>IPS ("PATCH" ... "EOF"): records of a 3-byte offset, a 2-byte size and that many bytes; size 0 means a run of
 * one byte (2-byte count, then the byte). A record can't start at $454F46 (it reads as "EOF"), so IPS
 * patches here are limited to ROMs up to that size; the editor's 2 MiB expanded ROM fits.
 */
public final class Patch {

	private static final byte[] BPS = "BPS1".getBytes(StandardCharsets.US_ASCII);
	private static final byte[] IPS = "PATCH".getBytes(StandardCharsets.US_ASCII);
	private static final int IPS_EOF = 0x454F46;
	/** Runs of one byte at least this long are written as a run, not byte by byte. */
	private static final int RUN = 8;

	private Patch() {
	}

	/** True if these bytes are a BPS or IPS patch. */
	public static boolean isPatch(byte[] p) {
		return startsWith(p, BPS) || startsWith(p, IPS);
	}

	/** Applies a BPS or IPS patch (told apart by their first bytes) to {@code source}. */
	public static byte[] apply(byte[] source, byte[] patch) {
		if (startsWith(patch, BPS)) {
			return applyBps(source, patch);
		}
		if (startsWith(patch, IPS)) {
			return applyIps(source, patch);
		}
		throw new IllegalArgumentException("not a BPS or IPS patch");
	}

	// --- BPS ------------------------------------------------------------------------------------------------------

	public static byte[] bps(byte[] source, byte[] target) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(BPS);
		number(out, source.length);
		number(out, target.length);
		number(out, 0);
		int n = target.length;
		int literal = -1;
		long relative = 0;
		for (int i = 0; i < n; ) {
			int same = 0;
			while (i + same < n && i + same < source.length && target[i + same] == source[i + same]) {
				same++;
			}
			if (same >= 4 || (same > 0 && i + same == n)) {
				literal = flushLiteral(out, target, literal, i);
				number(out, (long) (same - 1) << 2);
				i += same;
				continue;
			}
			int run = 1;
			while (i + run < n && target[i + run] == target[i]) {
				run++;
			}
			if (run >= RUN) {
				// the run's first byte comes from the patch, the rest copies it from the output
				if (literal < 0) {
					literal = i;
				}
				literal = flushLiteral(out, target, literal, i + 1);
				number(out, ((long) (run - 2) << 2) | 3);
				long delta = i - relative;
				number(out, Math.abs(delta) << 1 | (delta < 0 ? 1 : 0));
				relative = i + (run - 1);
				i += run;
				continue;
			}
			if (literal < 0) {
				literal = i;
			}
			i++;
		}
		flushLiteral(out, target, literal, n);
		int32(out, crc(source, source.length));
		int32(out, crc(target, target.length));
		byte[] body = out.toByteArray();
		int32(out, crc(body, body.length));
		return out.toByteArray();
	}

	/** Writes target[from, to) as a TargetRead action, if any; returns -1 (no literal pending). */
	private static int flushLiteral(ByteArrayOutputStream out, byte[] target, int from, int to) {
		if (from >= 0 && to > from) {
			number(out, ((long) (to - from - 1) << 2) | 1);
			out.write(target, from, to - from);
		}
		return -1;
	}

	static byte[] applyBps(byte[] source, byte[] p) {
		if (p.length < BPS.length + 12) {
			throw new IllegalArgumentException("BPS patch too short");
		}
		int end = p.length - 12;
		if (crc(p, p.length - 4) != int32(p, p.length - 4)) {
			throw new IllegalArgumentException("the BPS patch is damaged (its own checksum doesn't match)");
		}
		if (crc(source, source.length) != int32(p, end)) {
			throw new IllegalArgumentException("the BPS patch was made for a different ROM (source checksum doesn't match)");
		}
		int[] at = {BPS.length};
		long sourceSize = number(p, at), targetSize = number(p, at), meta = number(p, at);
		if (sourceSize != source.length) {
			throw new IllegalArgumentException("the BPS patch expects a " + sourceSize + "-byte ROM, this one has " + source.length);
		}
		at[0] += (int) meta;
		byte[] t = new byte[(int) targetSize];
		int o = 0, sourceRel = 0, targetRel = 0;
		while (at[0] < end) {
			long d = number(p, at);
			int len = (int) (d >> 2) + 1;
			switch ((int) (d & 3)) {
				case 0 -> System.arraycopy(source, o, t, o, len);
				case 1 -> {
					System.arraycopy(p, at[0], t, o, len);
					at[0] += len;
				}
				case 2 -> {
					sourceRel += signed(number(p, at));
					System.arraycopy(source, sourceRel, t, o, len);
					sourceRel += len;
				}
				default -> {
					targetRel += signed(number(p, at));
					for (int k = 0; k < len; k++) {
						t[o + k] = t[targetRel++];
					}
				}
			}
			o += len;
		}
		if (o != t.length || crc(t, t.length) != int32(p, end + 4)) {
			throw new IllegalArgumentException("the BPS patch didn't produce the ROM it describes (target checksum doesn't match)");
		}
		return t;
	}

	private static int signed(long v) {
		return (int) ((v & 1) != 0 ? -(v >> 1) : v >> 1);
	}

	private static void number(ByteArrayOutputStream out, long v) {
		while (true) {
			int x = (int) (v & 0x7F);
			v >>= 7;
			if (v == 0) {
				out.write(0x80 | x);
				return;
			}
			out.write(x);
			v--;
		}
	}

	private static long number(byte[] p, int[] at) {
		long v = 0, shift = 1;
		while (true) {
			int x = p[at[0]++] & 0xFF;
			v += (x & 0x7F) * shift;
			if ((x & 0x80) != 0) {
				return v;
			}
			shift <<= 7;
			v += shift;
		}
	}

	// --- IPS ------------------------------------------------------------------------------------------------------

	public static byte[] ips(byte[] source, byte[] target) {
		if (target.length < source.length) {
			throw new IllegalArgumentException("an IPS patch can't shrink the ROM");
		}
		if (target.length > IPS_EOF) {
			// offsets stop at 16 MiB, and one at $454F46 would read as the end marker
			throw new IllegalArgumentException("an IPS patch can't reach past 4.3 MiB; use BPS");
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.writeBytes(IPS);
		int n = target.length;
		for (int i = 0; i < n; ) {
			if (i < source.length && target[i] == source[i]) {
				i++;
				continue;
			}
			// a changed stretch: up to the next 6 unchanged bytes (cheaper to repeat fewer than a record header)
			int end = i;
			int same = 0;
			while (end < n && same < 6) {
				if (end < source.length && target[end] == source[end]) {
					same++;
				} else {
					same = 0;
				}
				end++;
			}
			end -= same;
			writeIps(out, target, i, end);
			i = end;
		}
		out.writeBytes("EOF".getBytes(StandardCharsets.US_ASCII));
		return out.toByteArray();
	}

	private static void writeIps(ByteArrayOutputStream out, byte[] t, int from, int to) {
		int i = from;
		while (i < to) {
			int run = 1;
			while (i + run < to && t[i + run] == t[i] && run < 0xFFFF) {
				run++;
			}
			if (run >= RUN) {
				int24(out, i);
				out.write(0);
				out.write(0);
				out.write(run >> 8);
				out.write(run);
				out.write(t[i]);
				i += run;
				continue;
			}
			// bytes up to the next long run (or the end), at most $FFFF per record
			int j = i;
			while (j < to && j - i < 0xFFFF) {
				int r = 1;
				while (j + r < to && t[j + r] == t[j] && r < RUN) {
					r++;
				}
				if (r >= RUN && j > i) {
					break;
				}
				j++;
			}
			int24(out, i);
			out.write((j - i) >> 8);
			out.write(j - i);
			out.write(t, i, j - i);
			i = j;
		}
	}

	static byte[] applyIps(byte[] source, byte[] p) {
		byte[] t = source.clone();
		int at = IPS.length;
		int size = t.length;
		while (true) {
			if (at + 3 > p.length) {
				throw new IllegalArgumentException("IPS patch ends without EOF");
			}
			int off = (p[at] & 0xFF) << 16 | (p[at + 1] & 0xFF) << 8 | p[at + 2] & 0xFF;
			at += 3;
			if (off == IPS_EOF) {
				break;
			}
			int len = (p[at] & 0xFF) << 8 | p[at + 1] & 0xFF;
			at += 2;
			int count = len;
			if (len == 0) {
				count = (p[at] & 0xFF) << 8 | p[at + 1] & 0xFF;
				at += 2;
			}
			if (off + count > t.length) {
				t = Arrays.copyOf(t, Math.max(off + count, t.length * 2));
			}
			if (len == 0) {
				Arrays.fill(t, off, off + count, p[at++]);
			} else {
				System.arraycopy(p, at, t, off, len);
				at += len;
			}
			size = Math.max(size, off + count);
		}
		if (at + 3 <= p.length) {
			size = (p[at] & 0xFF) << 16 | (p[at + 1] & 0xFF) << 8 | p[at + 2] & 0xFF;
		}
		return Arrays.copyOf(t, size);
	}

	// --- helpers --------------------------------------------------------------------------------------------------

	private static boolean startsWith(byte[] p, byte[] magic) {
		return p.length >= magic.length && Arrays.equals(p, 0, magic.length, magic, 0, magic.length);
	}

	private static int crc(byte[] b, int len) {
		CRC32 c = new CRC32();
		c.update(b, 0, len);
		return (int) c.getValue();
	}

	private static void int32(ByteArrayOutputStream out, int v) {
		out.write(v);
		out.write(v >> 8);
		out.write(v >> 16);
		out.write(v >> 24);
	}

	private static int int32(byte[] p, int at) {
		return (p[at] & 0xFF) | (p[at + 1] & 0xFF) << 8 | (p[at + 2] & 0xFF) << 16 | (p[at + 3] & 0xFF) << 24;
	}

	private static void int24(ByteArrayOutputStream out, int v) {
		out.write(v >> 16);
		out.write(v >> 8);
		out.write(v);
	}
}
