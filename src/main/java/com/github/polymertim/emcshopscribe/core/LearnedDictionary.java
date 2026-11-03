package com.github.polymertim.emcshopscribe.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/**
 * Learned sign-name dictionary: normalized sign text → catalog item name,
 * taught by container-confirmed captures (the self-improving loop, spec §4).
 * Persistence uses the Properties format for now — a deliberate placeholder;
 * the storage format is an implementation detail the mod may change.
 *
 * <p><b>Two dictionaries, deliberately</b>: what this player has learned, which is saved
 * to their game directory, and the <b>seed</b> that ships inside the mod ({@link SeedDictionary}),
 * which is read-only and never written back. Keeping them apart is what stops a fresh install's own
 * file filling up with 200 names it did not learn, and it means a later, better seed replaces the old
 * one instead of being shadowed by a copy baked into every user's file on first run.
 *
 * <p>The player's own knowledge always wins a disagreement: they confirmed it, on their own res,
 * against the container in front of them.
 */
public final class LearnedDictionary {

	private final Map<String, String> entries = new HashMap<>();
	private final Map<String, String> seed;

	/** Whether {@link #entries} has changed since it was last read from or written to disk. */
	private boolean dirty;

	public LearnedDictionary() {
		this(Map.of());
	}

	private LearnedDictionary(Map<String, String> seed) {
		this.seed = Map.copyOf(seed);
	}

	/**
	 * Records a confirmed pair — unless the shipped seed already says exactly the same thing, in
	 * which case there is nothing to remember and the player's file stays about what <i>they</i>
	 * found.
	 *
	 * <p><b>Except when their file disagrees</b>. A confirmation is the freshest evidence
	 * there is: the container was open, in front of them, when it was made. But {@link #lookup} always
	 * prefers this player's file over the seed (D-38c), so a <i>wrong</i> pair already in it — the
	 * pre-D-29 poisoned-pair shape, or a hand-edit — would outrank a fresh confirmation of the seed's
	 * value and keep answering wrongly for good. So a conflicting entry is removed rather than left
	 * standing, and the seed's identical answer takes over. Their newest confirmation must never lose
	 * to their own oldest mistake.
	 */
	public void teach(String signText, String itemName) {
		String key = Catalog.normalize(signText);

		if (itemName != null && itemName.equals(seed.get(key))) {
			if (entries.containsKey(key) && !itemName.equals(entries.get(key))) {
				entries.remove(key);
				dirty = true;
			}

			return;
		}

		if (!entries.containsKey(key) || !Objects.equals(entries.get(key), itemName)) {
			entries.put(key, itemName);
			dirty = true;
		}
	}

	/**
	 * {@return whether anything has been learned, corrected or dropped since the last successful save}
	 *
	 * <p>Why the caller cannot just watch {@link #size}: a <b>correction</b> — teaching a key a new
	 * value, or dropping a stale one the seed answers correctly — leaves the size unchanged or
	 * smaller, so a
	 * save-when-it-grew rule persists new names and silently loses fixes to old ones. The
	 * flag survives a failed save deliberately, so the next capture tries again.
	 */
	public boolean hasUnsavedChanges() {
		return dirty;
	}

	public Optional<String> lookup(String signText) {
		String key = Catalog.normalize(signText);
		String learned = entries.get(key);
		return Optional.ofNullable(learned != null ? learned : seed.get(key));
	}

	/** {@return how many names this player has learned} The seed is counted by {@link #seedSize()}. */
	public int size() {
		return entries.size();
	}

	/** {@return how many names the mod shipped with} */
	public int seedSize() {
		return seed.size();
	}

	/**
	 * Writes the dictionary out, replacing the file in one step.
	 *
	 * <p>The whole file is rewritten on every lesson, so writing it in place would mean a game
	 * force-quit mid-save could leave a truncated dictionary — everything learned so far, lost to a
	 * crash that happened to land in the wrong millisecond. Writing beside it and moving over the top
	 * gives this the same property the capture log has: whatever survives a crash is a complete file.
	 */
	public void save(Path file) throws IOException {
		Properties p = new Properties();
		entries.forEach(p::setProperty);
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");

		try (OutputStream out = Files.newOutputStream(temp)) {
			p.store(out, "EMC Shop Scribe learned sign names");
		}

		try {
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		}

		dirty = false;
	}

	public static LearnedDictionary load(Path file) throws IOException {
		LearnedDictionary dict = new LearnedDictionary(loadSeed());
		if (Files.exists(file)) {
			Properties p = new Properties();
			try (InputStream in = Files.newInputStream(file)) {
				p.load(in);
			}
			for (String key : p.stringPropertyNames()) {
				dict.entries.put(key, p.getProperty(key));
			}
		}
		return dict;
	}

	/**
	 * {@return the dictionary bundled with the mod, or an empty map when there is none}
	 *
	 * <p>Absent is a supported state rather than an error, exactly as a missing catalog is (D-06): the
	 * seed makes the first capture better, it is not something the mod depends on. So a build without
	 * the resource, or one whose file cannot be read, degrades to a mod that simply learns everything
	 * itself.
	 *
	 * <p>The seed is two files with two kinds of evidence: names containers proved, which
	 * {@code seedDictionary} rebuilds from a walk, and names the owner checked by hand, which no walk
	 * can rebuild (D-52). Neither file overrides the other; a test holds that they never share a key.
	 */
	private static Map<String, String> loadSeed() {
		Map<String, String> seed = new HashMap<>();

		try {
			readResource(SeedDictionary.REVIEWED_RESOURCE, seed);
			readResource(SeedDictionary.RESOURCE, seed);
		} catch (IOException | RuntimeException e) {
			return Map.of();
		}

		return seed;
	}

	static void readResource(String resource, Map<String, String> into) throws IOException {
		try (InputStream in = LearnedDictionary.class.getResourceAsStream(resource)) {
			if (in == null) {
				return;
			}

			Properties p = new Properties();
			p.load(in);

			for (String key : p.stringPropertyNames()) {
				into.put(key, p.getProperty(key));
			}
		}
	}
}
