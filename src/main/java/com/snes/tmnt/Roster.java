package com.snes.tmnt;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Characters added in the editor, on top of the four turtles. They are not in the ROM yet: each one keeps its own copy
 * of the game data (an image of the ROM), in which it takes the place of the turtle in its slot. Every tab edits that
 * copy while the character is selected, so an added character supports everything the turtles do: sprites, palette,
 * source sprites, animations, stats, names, weapon and moves, hit boxes and the select screen portrait.
 * <p>
 * Characters that share a source sprite keep their body drawings (the turtles' shared first tile chunks) in step with
 * the character they share them with: {@link #pull} copies the shared drawings in before a character is edited and
 * {@link #push} copies them back afterwards.
 * <p>
 * The roster is saved next to the ROM as {@code <rom>.characters} (a zip of a manifest and one image per character).
 */
public final class Roster {

	public enum Kind {
		NEW_TURTLE("New turtle", "Shares a turtle's body drawings (source sprites); its weapon, colours, moves, stats, "
				+ "names, hit boxes and portrait are its own."),
		SHARES_SOURCE("Shares a source", "Shares the body drawings of another character, so a group of characters can be "
				+ "drawn alike; everything else is its own."),
		UNIQUE("Unique", "Starts as a copy of another character but shares nothing: every drawing is its own.");

		public final String label;
		public final String help;

		Kind(String label, String help) {
			this.label = label;
			this.help = help;
		}

		@Override
		public String toString() {
			return label;
		}
	}

	public static final class Member {
		private String name;
		private final Kind kind;
		private final TurtleSprites.Turtle slot;
		/** The added character it was made from, or null if it was made from the turtle in its slot. */
		private final Member basedOn;
		private final Rom image;
		/** The ROM as it was when {@link #image} was last brought up to date with it (see {@link Roster#sync}). */
		private byte[] base;

		private Member(String name, Kind kind, TurtleSprites.Turtle slot, Member basedOn, Rom image, byte[] base) {
			this.name = name;
			this.kind = kind;
			this.slot = slot;
			this.basedOn = basedOn;
			this.image = image;
			this.base = base;
		}

		public String name() {
			return name;
		}

		public Kind kind() {
			return kind;
		}

		/** The turtle whose place it takes in its copy of the game data. */
		public TurtleSprites.Turtle slot() {
			return slot;
		}

		public Member basedOn() {
			return basedOn;
		}

		public Rom image() {
			return image;
		}

		/** What it was made from: an added character's name, or the turtle's. */
		public String origin() {
			return basedOn != null ? basedOn.name : slot.label();
		}

		@Override
		public String toString() {
			return name;
		}
	}

	private static final String MANIFEST = "roster.properties";

	private final Rom rom;
	private final List<Member> members = new ArrayList<>();
	private boolean dirty;
	/** Told which bytes {@link #pull} or {@link #push} changed in which data, outside that data's undo history. */
	private java.util.function.BiConsumer<Rom, List<int[]>> synced = (r, ranges) -> {
	};

	public Roster(Rom rom) {
		this.rom = rom;
	}

	public Rom rom() {
		return rom;
	}

	/**
	 * Sets who is told when {@link #pull} or {@link #push} copies shared drawings into some data: that data and the
	 * {start, end} file offset ranges that changed. Its undo history must forget those bytes, or undoing an older edit
	 * there would write stale drawings over the newer ones.
	 */
	public void setSyncListener(java.util.function.BiConsumer<Rom, List<int[]>> listener) {
		synced = listener;
	}

	public List<Member> members() {
		return Collections.unmodifiableList(members);
	}

	public boolean isEmpty() {
		return members.isEmpty();
	}

	/** True if the list or any character's data changed since it was loaded or saved. */
	public boolean isDirty() {
		return dirty || members.stream().anyMatch(m -> m.image.isDirty());
	}

	// --- changes ----------------------------------------------------------------------------------------------

	/**
	 * Adds a character made from {@code basedOn} (an added character), or from {@code turtle} when that is null. It starts
	 * as a copy of that character's data and takes the same slot.
	 */
	public Member add(String name, Kind kind, TurtleSprites.Turtle turtle, Member basedOn) {
		String n = checkName(name, null);
		if (kind == Kind.NEW_TURTLE && basedOn != null) {
			throw new IllegalArgumentException("A new turtle is made from one of the four turtles");
		}
		Rom from = basedOn != null ? basedOn.image : rom;
		if (basedOn != null) {
			pull(basedOn);
		}
		Member m = new Member(n, kind, basedOn != null ? basedOn.slot : turtle, basedOn,
				Rom.image(rom, from.data().clone()), basedOn != null ? basedOn.base.clone() : rom.data().clone());
		members.add(m);
		dirty = true;
		return m;
	}

	public void rename(Member m, String name) {
		m.name = checkName(name, m);
		dirty = true;
	}

	/** Characters that share {@code m}'s source sprites and would lose them if it were removed. */
	public List<Member> dependents(Member m) {
		return members.stream().filter(o -> o.basedOn == m && o.kind == Kind.SHARES_SOURCE).toList();
	}

	public void remove(Member m) {
		if (!dependents(m).isEmpty()) {
			throw new IllegalStateException(dependents(m).getFirst().name + " shares " + m.name
					+ "'s source sprites; remove it first");
		}
		members.remove(m);
		dirty = true;
	}

	private String checkName(String name, Member self) {
		String n = name == null ? "" : name.trim();
		if (n.isEmpty()) {
			throw new IllegalArgumentException("Enter a name");
		}
		for (TurtleSprites.Turtle t : TurtleSprites.Turtle.values()) {
			if (t.label().equalsIgnoreCase(n)) {
				throw new IllegalArgumentException(t.label() + " is one of the four turtles");
			}
		}
		for (Member o : members) {
			if (o != self && o.name.equalsIgnoreCase(n)) {
				throw new IllegalArgumentException("There is already a character called " + o.name);
			}
		}
		return n;
	}

	// --- shared source sprites ----------------------------------------------------------------------------------

	/** The data whose body drawings {@code m} shares (the ROM or another character's), or null if it shares none. */
	public Rom sourceOwner(Member m) {
		return switch (m.kind) {
			case UNIQUE -> null;
			case NEW_TURTLE -> rom;
			case SHARES_SOURCE -> {
				Rom up = m.basedOn == null ? rom : sourceOwner(m.basedOn);
				yield up != null ? up : m.basedOn.image;
			}
		};
	}

	/** Who {@code m} shares its source sprites with, for display. */
	public String sharesWith(Member m) {
		Rom owner = sourceOwner(m);
		if (owner == null) {
			return null;
		}
		if (owner == rom) {
			return m.slot.label();
		}
		return members.stream().filter(o -> o.image == owner).map(o -> o.name).findFirst().orElse("?");
	}

	/**
	 * Brings changes made to the ROM since {@code m} was last synced into its copy of the game data (a three-way merge
	 * against the ROM as it was then): every byte the ROM changed and the character didn't is copied in; where both
	 * changed a byte, the character's stays. Returns null when done, or why nothing was copied: if both have claimed
	 * expanded space since, the same addresses hold different data in each, so merging would mix them up.
	 */
	public String sync(Member m) {
		byte[] r = rom.data(), b = m.base;
		int[] romUsed = Expansion.used(r), baseUsed = Expansion.used(b), ownUsed = Expansion.used(m.image.data());
		boolean romClaimed = !java.util.Arrays.equals(romUsed, baseUsed), ownClaimed = !java.util.Arrays.equals(ownUsed, baseUsed);
		if (romClaimed && ownClaimed) {
			return "the ROM and " + m.name + " have both used new space in the expanded ROM since " + m.name
					+ " was last brought up to date, so the ROM's later changes weren't copied into it";
		}
		if (m.image.length() < r.length) {
			m.image.resize(r.length, (byte) 0xFF);
		}
		byte[] own = m.image.data();
		List<int[]> changed = new ArrayList<>();
		int start = -1;
		for (int i = 0; i <= r.length; i++) {
			boolean take = i < r.length && r[i] != own[i] && r[i] != (i < b.length ? b[i] : (byte) 0xFF)
					&& own[i] == (i < b.length ? b[i] : (byte) 0xFF);
			if (romClaimed && i >= Expansion.POINTERS && i < Expansion.POINTERS + Expansion.POINTERS_LENGTH) {
				take = r[i] != own[i]; // the ROM's claims hold now, even where the character expanded on its own
			}
			if (take && start < 0) {
				start = i;
			} else if (!take && start >= 0) {
				System.arraycopy(r, start, own, start, i - start);
				changed.add(new int[]{start, i});
				start = -1;
			}
		}
		m.base = r.clone();
		if (!changed.isEmpty()) {
			m.image.markDirty();
			synced.accept(m.image, changed);
		}
		return null;
	}

	/** Copies the shared body drawings into {@code m}'s data, so it shows the latest version. */
	public void pull(Member m) {
		Rom owner = sourceOwner(m);
		if (owner != null) {
			List<int[]> changed = copyShared(owner.data(), m.image.data(), m.slot);
			if (!changed.isEmpty()) {
				synced.accept(m.image, changed);
			}
		}
	}

	/** Copies {@code m}'s shared body drawings back to the character (or ROM) they belong to. */
	public void push(Member m) {
		Rom owner = sourceOwner(m);
		if (owner != null) {
			List<int[]> changed = copyShared(m.image.data(), owner.data(), m.slot);
			if (!changed.isEmpty()) {
				owner.markDirty();
				synced.accept(owner, changed);
			}
		}
	}

	/** Number of source sprites {@code m} shares. */
	public int sharedCount(Member m) {
		Rom owner = sourceOwner(m);
		return owner == null ? 0 : sharedChunks(owner.data(), m.image.data(), m.slot).size();
	}

	/** Copies the shared chunks that differ; returns their {start, end} file offset ranges. */
	private static List<int[]> copyShared(byte[] from, byte[] to, TurtleSprites.Turtle slot) {
		List<int[]> changed = new ArrayList<>();
		for (TurtleSprites.Chunk c : sharedChunks(from, to, slot)) {
			if (!java.util.Arrays.equals(from, c.fileOffset(), c.fileOffset() + c.size(), to, c.fileOffset(),
					c.fileOffset() + c.size())) {
				System.arraycopy(from, c.fileOffset(), to, c.fileOffset(), c.size());
				changed.add(new int[]{c.fileOffset(), c.fileOffset() + c.size()});
			}
		}
		return changed;
	}

	/**
	 * The source sprites (body chunks shared between turtles) used by {@code slot}'s frames that are still at the same
	 * place in both copies of the data. A character that gave its slot its own graphics stops sharing them.
	 */
	private static List<TurtleSprites.Chunk> sharedChunks(byte[] a, byte[] b, TurtleSprites.Turtle slot) {
		List<TurtleSprites.Chunk> out = new ArrayList<>();
		for (List<Integer> group : TurtleSprites.sharedBodies(a)) {
			for (int f : group) {
				if (f >= TurtleSprites.ORIGINAL_FRAMES || TurtleSprites.owner(a, f) != slot) {
					continue;
				}
				TurtleSprites.Chunk ca = TurtleSprites.frame(a, f).chunk1();
				if (f < TurtleSprites.frameCount(b) && TurtleSprites.frame(b, f).chunk1().equals(ca)
						&& ca.fileOffset() + ca.size() <= Math.min(a.length, b.length)) {
					out.add(ca);
					break;
				}
			}
		}
		return out;
	}

	// --- file -------------------------------------------------------------------------------------------------

	public static Path file(Path romPath) {
		return romPath.resolveSibling(romPath.getFileName() + ".characters");
	}

	/** Reads the roster saved next to the ROM, or an empty one if there is none. */
	public static Roster load(Rom rom) throws IOException {
		Roster r = new Roster(rom);
		Path f = file(rom.path());
		if (!Files.exists(f)) {
			return r;
		}
		Properties p = new Properties();
		java.util.Map<String, byte[]> images = new java.util.HashMap<>();
		try (ZipInputStream in = new ZipInputStream(Files.newInputStream(f))) {
			for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
				if (e.getName().equals(MANIFEST)) {
					p.load(new java.io.InputStreamReader(nonClosing(in), StandardCharsets.UTF_8));
				} else {
					images.put(e.getName(), in.readAllBytes());
				}
			}
		}
		int n = Integer.parseInt(p.getProperty("count", "0"));
		for (int i = 0; i < n; i++) {
			String k = "character." + i + ".";
			int based = Integer.parseInt(p.getProperty(k + "basedOn", "-1"));
			byte[] data = images.get(p.getProperty(k + "image"));
			if (data == null) {
				throw new IOException("Character " + i + "'s data is missing from " + f.getFileName());
			}
			// Saved before characters kept a base: take the ROM as it is now, so only later changes are brought in.
			byte[] base = images.getOrDefault(p.getProperty(k + "base", ""), rom.data().clone());
			r.members.add(new Member(p.getProperty(k + "name"), Kind.valueOf(p.getProperty(k + "kind")),
					TurtleSprites.Turtle.valueOf(p.getProperty(k + "slot")), based < 0 ? null : r.members.get(based),
					Rom.image(rom, data), base));
		}
		return r;
	}

	/** Writes the roster next to {@code romPath}; if it is empty, removes any saved roster there. */
	public void save(Path romPath) throws IOException {
		Path f = file(romPath);
		if (members.isEmpty()) {
			Files.deleteIfExists(f);
		} else {
			Properties p = new Properties();
			p.setProperty("count", String.valueOf(members.size()));
			for (int i = 0; i < members.size(); i++) {
				Member m = members.get(i);
				String k = "character." + i + ".";
				p.setProperty(k + "name", m.name);
				p.setProperty(k + "kind", m.kind.name());
				p.setProperty(k + "slot", m.slot.name());
				p.setProperty(k + "basedOn", String.valueOf(members.indexOf(m.basedOn)));
				p.setProperty(k + "image", "character" + i + ".bin");
				p.setProperty(k + "base", "character" + i + ".base.bin");
			}
			Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
			try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(tmp))) {
				out.putNextEntry(new ZipEntry(MANIFEST));
				p.store(new java.io.OutputStreamWriter(nonClosing(out), StandardCharsets.UTF_8),
						"Turtles in Time editor: added characters (not in the ROM yet)");
				out.closeEntry();
				for (int i = 0; i < members.size(); i++) {
					out.putNextEntry(new ZipEntry("character" + i + ".bin"));
					out.write(members.get(i).image.data());
					out.closeEntry();
					out.putNextEntry(new ZipEntry("character" + i + ".base.bin"));
					out.write(members.get(i).base);
					out.closeEntry();
				}
			}
			Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
		}
		dirty = false;
		members.forEach(m -> m.image.markClean());
	}

	private static InputStream nonClosing(InputStream in) {
		return new java.io.FilterInputStream(in) {
			@Override
			public void close() {
			}
		};
	}

	private static OutputStream nonClosing(OutputStream out) {
		return new java.io.FilterOutputStream(out) {
			@Override
			public void write(byte[] b, int off, int len) throws IOException {
				out.write(b, off, len);
			}

			@Override
			public void close() throws IOException {
				flush();
			}
		};
	}
}
