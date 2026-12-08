package com.snes.tmnt;

import java.awt.Color;

/**
 * 16 SNES colours. Each colour is a 15-bit little-endian word, 0BBBBBGG GGGRRRRR
 * (SNESdev wiki, "Palettes"). Index 0 is transparent for sprites.
 */
public final class Palette {

	private final int[] bgr = new int[16];

	public static Palette grayscale() {
		Palette p = new Palette();
		for (int i = 0; i < 16; i++) {
			int v = i * 31 / 15;
			p.bgr[i] = v | v << 5 | v << 10;
		}
		return p;
	}

	/** Strongly contrasting colours: useful for seeing shapes before the real palette is known. */
	public static Palette contrast() {
		int[] rgb = {0x202020, 0xF0F0F0, 0xC8C8C8, 0x909090, 0x585858, 0xF04040, 0xA02020, 0xF0A040,
				0xF0E040, 0x60D040, 0x208020, 0x40C0F0, 0x2050C0, 0xB060E0, 0xF080B0, 0x804020};
		Palette p = new Palette();
		for (int i = 0; i < 16; i++) {
			p.bgr[i] = rgbToBgr(rgb[i]);
		}
		return p;
	}

	public Palette copy() {
		Palette p = new Palette();
		System.arraycopy(bgr, 0, p.bgr, 0, 16);
		return p;
	}

	public int bgr(int i) {
		return bgr[i];
	}

	public void setBgr(int i, int value) {
		bgr[i] = value & 0x7FFF;
	}

	public int rgb(int i) {
		return bgrToRgb(bgr[i]);
	}

	public Color color(int i) {
		return new Color(rgb(i));
	}

	public static int bgrToRgb(int c) {
		int r = c & 31, g = (c >> 5) & 31, b = (c >> 10) & 31;
		return (r << 3 | r >> 2) << 16 | (g << 3 | g >> 2) << 8 | (b << 3 | b >> 2);
	}

	public static int rgbToBgr(int rgb) {
		int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
		return (r >> 3) | (g >> 3) << 5 | (b >> 3) << 10;
	}

	public void read(byte[] src, int off) {
		for (int i = 0; i < 16; i++) {
			int o = off + i * 2;
			bgr[i] = o + 1 < src.length ? ((src[o] & 0xFF) | (src[o + 1] & 0x7F) << 8) : 0;
		}
	}

	public void write(byte[] dst, int off) {
		for (int i = 0; i < 16 && off + i * 2 + 1 < dst.length; i++) {
			dst[off + i * 2] = (byte) bgr[i];
			dst[off + i * 2 + 1] = (byte) (bgr[i] >> 8);
		}
	}

	/** Loose test for whether 32 bytes could be a palette: bit 15 clear in every word and some variety. */
	public static boolean looksLikePalette(byte[] src, int off) {
		if (off + 32 > src.length) {
			return false;
		}
		java.util.Set<Integer> distinct = new java.util.HashSet<>();
		for (int i = 0; i < 16; i++) {
			int w = (src[off + i * 2] & 0xFF) | (src[off + i * 2 + 1] & 0xFF) << 8;
			if ((w & 0x8000) != 0) {
				return false;
			}
			distinct.add(w);
		}
		return distinct.size() >= 8;
	}
}
