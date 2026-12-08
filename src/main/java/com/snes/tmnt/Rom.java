package com.snes.tmnt;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

/**
 * A LoROM SNES ROM image held in memory.
 * <p>
 * LoROM mapping (SNESdev wiki, "Memory map"): each 32 KiB bank of the file appears at CPU $8000-$FFFF,
 * so file offset = (bank &amp; $7F) * $8000 + (addr - $8000). The internal header sits at file $7FC0.
 * Turtles in Time (USA) is a 1 MiB LoROM ("T.M.N.T. 4").
 * <p>
 * The ROM file is never written. Edits are saved as a patch (BPS or IPS, see {@link Patch}) against the file as it
 * was opened, and opening the ROM again applies the patch saved beside it.
 */
public final class Rom {

	private static final int HEADER = 0x7FC0;
	private static final int COPIER_HEADER = 512;

	private final Path path;
	private final byte[] copierHeader;
	/** The ROM file's bytes (without the copier header) as opened; patches are made against these. */
	private final byte[] original;
	private byte[] data;
	private boolean dirty;
	/** The patch the edits are saved to. */
	private Path patch;

	private Rom(Path path, byte[] copierHeader, byte[] data) {
		this.path = path;
		this.copierHeader = copierHeader;
		this.original = data.clone();
		this.data = data;
		this.patch = defaultPatch(path);
	}

	/**
	 * The patch beside the ROM with the ROM's name and a .bps extension. Mesen, Snes9x and bsnes apply a patch named
	 * like this when they load the ROM, so the game runs with the edits without a patched copy.
	 */
	public static Path defaultPatch(Path rom) {
		String n = rom.getFileName().toString();
		int dot = n.lastIndexOf('.');
		return rom.resolveSibling((dot > 0 ? n.substring(0, dot) : n) + ".bps");
	}

	/** The patch next to the ROM that opening it applies: name.bps, else name.ips; null if neither exists. */
	public static Path existingPatch(Path rom) {
		Path bps = defaultPatch(rom);
		if (Files.exists(bps)) {
			return bps;
		}
		Path ips = bps.resolveSibling(bps.getFileName().toString().replaceFirst("\\.bps$", ".ips"));
		return Files.exists(ips) ? ips : null;
	}

	public static Rom load(Path path) throws IOException {
		byte[] all = Files.readAllBytes(path);
		if (all.length % 0x8000 == COPIER_HEADER) {
			return new Rom(path, Arrays.copyOf(all, COPIER_HEADER), Arrays.copyOfRange(all, COPIER_HEADER, all.length));
		}
		return new Rom(path, new byte[0], all);
	}

	/**
	 * An in-memory copy of {@code source}'s bytes that is never written as a ROM: used for an added character's own
	 * copy of the game data (see {@link Roster}).
	 */
	public static Rom image(Rom source, byte[] data) {
		return new Rom(source.path, new byte[0], data);
	}

	public byte[] data() {
		return data;
	}

	/** Grows the ROM to {@code size} bytes, filling the new space with {@code fill}. */
	public void resize(int size, byte fill) {
		if (size <= data.length) {
			return;
		}
		byte[] bigger = Arrays.copyOf(data, size);
		Arrays.fill(bigger, data.length, size, fill);
		data = bigger;
		dirty = true;
	}

	public int length() {
		return data.length;
	}

	public Path path() {
		return path;
	}

	public boolean isDirty() {
		return dirty;
	}

	public void markDirty() {
		dirty = true;
	}

	void markClean() {
		dirty = false;
	}

	public String internalTitle() {
		if (data.length < HEADER + 21) {
			return "";
		}
		return new String(data, HEADER, 21, StandardCharsets.US_ASCII).trim();
	}

	/** File offset to LoROM CPU address, e.g. 0x050000 -> "$8A:8000". */
	public static String snesAddress(int fileOffset) {
		int bank = 0x80 | (fileOffset >> 15);
		int addr = 0x8000 | (fileOffset & 0x7FFF);
		return String.format("$%02X:%04X", bank, addr);
	}

	/** File offset to the 24-bit LoROM CPU address in banks $00-$3F, as pointers in the ROM hold it, e.g. 0x050000 -> $0A8000. */
	public static int cpuAddress(int fileOffset) {
		return (fileOffset >> 15) << 16 | 0x8000 | (fileOffset & 0x7FFF);
	}

	/** LoROM CPU address (24-bit) to file offset. */
	public static int fileOffset(int snesAddress) {
		int bank = (snesAddress >> 16) & 0x7F;
		return bank * 0x8000 + (snesAddress & 0x7FFF);
	}

	public int storedChecksum() {
		return u16(HEADER + 0x1E);
	}

	public int computeChecksum() {
		int sum = 0;
		for (int i = 0; i < data.length; i++) {
			int b = data[i] & 0xFF;
			// The complement/checksum pair always contributes $1FE when consistent.
			if (i >= HEADER + 0x1C && i < HEADER + 0x20) {
				continue;
			}
			sum += b;
		}
		return (sum + 0x1FE) & 0xFFFF;
	}

	public boolean checksumValid() {
		return storedChecksum() == computeChecksum();
	}

	public void fixChecksum() {
		int sum = computeChecksum();
		int comp = sum ^ 0xFFFF;
		data[HEADER + 0x1C] = (byte) comp;
		data[HEADER + 0x1D] = (byte) (comp >> 8);
		data[HEADER + 0x1E] = (byte) sum;
		data[HEADER + 0x1F] = (byte) (sum >> 8);
	}

	/** The patch the edits are saved to (by default {@link #defaultPatch} of the ROM). */
	public Path patch() {
		return patch;
	}

	/** True if the edits differ from the ROM file as opened. */
	public boolean changed() {
		return !Arrays.equals(original, data);
	}

	/**
	 * Applies a BPS or IPS patch to the ROM as opened, replacing any edits in memory, and makes it the patch that
	 * saving writes to. The patch covers the whole file, copier header included, like the ROM on disk.
	 */
	public void applyPatch(Path p) throws IOException {
		byte[] patched = Patch.apply(withHeader(original), Files.readAllBytes(p));
		if (patched.length < copierHeader.length) {
			throw new IllegalArgumentException("the patch leaves no ROM");
		}
		data = Arrays.copyOfRange(patched, copierHeader.length, patched.length);
		patch = p;
		dirty = false;
	}

	/**
	 * Saves the edits as a patch against the ROM as opened (IPS if the name ends in .ips, otherwise BPS), fixing the
	 * header checksum first. The ROM file itself is never written.
	 */
	public void savePatch(Path target) throws IOException {
		refuseRomFile(target);
		if (data.length >= 0x8000) {
			fixChecksum();
		}
		byte[] source = withHeader(original), result = withHeader(data);
		byte[] out = target.getFileName().toString().toLowerCase().endsWith(".ips")
				? Patch.ips(source, result) : Patch.bps(source, result);
		write(target, out);
		patch = target;
		dirty = false;
	}

	/**
	 * Writes a patched copy of the ROM to another file (for emulators or flash carts that don't apply patches). It
	 * refuses the ROM file it was opened from; the edits still count as unsaved until the patch is saved.
	 */
	public void exportRom(Path target) throws IOException {
		refuseRomFile(target);
		if (data.length >= 0x8000) {
			fixChecksum();
		}
		write(target, withHeader(data));
	}

	private void refuseRomFile(Path target) throws IOException {
		if (target.toAbsolutePath().normalize().equals(path.toAbsolutePath().normalize())
				|| (Files.exists(target) && Files.isSameFile(target, path))) {
			throw new IOException("That is the ROM being edited; the editor doesn't overwrite it. Pick another file.");
		}
	}

	private byte[] withHeader(byte[] body) {
		byte[] out = new byte[copierHeader.length + body.length];
		System.arraycopy(copierHeader, 0, out, 0, copierHeader.length);
		System.arraycopy(body, 0, out, copierHeader.length, body.length);
		return out;
	}

	private static void write(Path target, byte[] bytes) throws IOException {
		Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
		Files.write(tmp, bytes);
		Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
	}

	private int u16(int off) {
		return (data[off] & 0xFF) | (data[off + 1] & 0xFF) << 8;
	}
}
