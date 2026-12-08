package com.snes.tmnt;

import java.util.ArrayList;
import java.util.List;

/**
 * Character names. The game's text uses its own encoding: A-Z = $10-$29, space = $00, end = $FF.
 * <ul>
 *     <li>HUD names (LEO, MIKE, DON, RAPH): pointer table at $01:E5A3, 4 letters max.</li>
 *     <li>Full names (LEONARDO...): at $01:FBF4, each preceded by a 2-byte screen position. Edited in place, so a
 *     name can't be longer than the original.</li>
 * </ul>
 */
public final class Names {

	private static final int HUD_POINTERS = 0x00E5A3;
	private static final int FULL_NAMES = 0x00FBF4;

	/** {@code maxLength} letters fit at {@code fileOffset} before the $FF terminator. */
	public record Name(String label, int fileOffset, int maxLength, String text) {
	}

	private Names() {
	}

	public static List<Name> read(byte[] d) {
		List<Name> out = new ArrayList<>();
		TurtleSprites.Turtle[] turtles = TurtleSprites.Turtle.values();
		for (int i = 0; i < 4; i++) {
			int p = (d[HUD_POINTERS + i * 2] & 0xFF) | (d[HUD_POINTERS + i * 2 + 1] & 0xFF) << 8;
			int o = Rom.fileOffset(0x010000 | p);
			out.add(new Name(turtles[i] + " (HUD)", o, 4, decode(d, o)));
		}
		int o = FULL_NAMES;
		for (int i = 0; i < 4; i++) {
			int text = o + 2;
			String s = decode(d, text);
			out.add(new Name(turtles[i] + " (full name)", text, s.length(), s));
			o = text + s.length() + 1;
		}
		return out;
	}

	private static String decode(byte[] d, int o) {
		StringBuilder sb = new StringBuilder();
		for (int i = o; i < d.length && (d[i] & 0xFF) != 0xFF && sb.length() < 32; i++) {
			int b = d[i] & 0xFF;
			sb.append(b == 0 ? ' ' : b >= 0x10 && b <= 0x29 ? (char) ('A' + b - 0x10) : '?');
		}
		return sb.toString();
	}

	/** Writes {@code text} (A-Z and spaces), padding with spaces to keep the layout the game expects. */
	public static void write(byte[] d, Name n, String text) {
		String t = text.toUpperCase();
		if (t.length() > n.maxLength()) {
			throw new IllegalArgumentException(n.label() + " can be at most " + n.maxLength() + " letters");
		}
		for (char c : t.toCharArray()) {
			if (c != ' ' && (c < 'A' || c > 'Z')) {
				throw new IllegalArgumentException("Only letters A-Z and spaces are supported");
			}
		}
		for (int i = 0; i < n.maxLength(); i++) {
			char c = i < t.length() ? t.charAt(i) : ' ';
			d[n.fileOffset() + i] = (byte) (c == ' ' ? 0 : 0x10 + c - 'A');
		}
	}
}
