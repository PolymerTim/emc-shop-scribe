package com.github.polymertim.emcshopscribe.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The append-only capture log (docs/specs/capture-and-export.md §4): one JSON object per line, in
 * capture order, size-rotated. This file is the source of truth — every export is a derived view
 * of it (D-08), and it is meant to stay readable by a human with a text editor.
 *
 * <p>No open file handle is kept: each append opens, writes one line and closes. At shop-keeping
 * rates (a few records a minute) the cost is irrelevant, and it means a crashed or force-quit game
 * can never lose buffered records or leave a half-written file locked.
 *
 * <p>Rotation is by size, checked before each append: the current file is renamed to
 * {@code captures-<UTC timestamp>.jsonl} and a fresh one started. {@link #readAll()} reads the
 * rotated files oldest-first followed by the current one, so the log reads as one continuous
 * history despite the rotation.
 */
public final class CaptureLog {

	/** Big enough that ordinary use never rotates; small enough to stay openable in an editor. */
	public static final long DEFAULT_MAX_BYTES = 8L * 1024 * 1024;

	private static final DateTimeFormatter ROTATION_STAMP =
			DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

	private final Path file;
	private final long maxBytes;

	public CaptureLog(Path file) {
		this(file, DEFAULT_MAX_BYTES);
	}

	public CaptureLog(Path file, long maxBytes) {
		if (maxBytes <= 0) {
			throw new IllegalArgumentException("maxBytes must be positive");
		}

		this.file = file;
		this.maxBytes = maxBytes;
	}

	public Path file() {
		return file;
	}

	/** Appends one record, rotating first if this write would push the file past its size limit. */
	public void append(CaptureRecord record) throws IOException {
		String line = CaptureRecordCodec.toJsonLine(record) + "\n";
		byte[] bytes = line.getBytes(StandardCharsets.UTF_8);

		if (Files.exists(file) && Files.size(file) + bytes.length > maxBytes) {
			rotate();
		}

		Path parent = file.getParent();

		if (parent != null) {
			Files.createDirectories(parent);
		}

		Files.write(file, bytes, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
	}

	/**
	 * Renames the current log out of the way and returns the new name (null if there was nothing
	 * to rotate). Public because a "start a fresh log" command is an obvious future nicety.
	 */
	public Path rotate() throws IOException {
		if (!Files.exists(file)) {
			return null;
		}

		String base = stripExtension(file.getFileName().toString());
		String stamp = ROTATION_STAMP.format(Instant.now());
		Path target = file.resolveSibling(base + "-" + stamp + ".jsonl");

		// Two rotations inside one second must not silently overwrite the first one's history.
		for (int n = 2; Files.exists(target); n++) {
			target = file.resolveSibling(base + "-" + stamp + "-" + n + ".jsonl");
		}

		Files.move(file, target);
		return target;
	}

	/** Reads the current log file only. */
	public ReadResult read() throws IOException {
		return readFiles(List.of(file));
	}

	/** Reads the whole history: rotated files oldest-first, then the current file. */
	public ReadResult readAll() throws IOException {
		List<Path> files = new ArrayList<>(rotatedFiles());
		files.add(file);
		return readFiles(files);
	}

	/** Rotated logs in the same directory, oldest first (their names sort chronologically). */
	public List<Path> rotatedFiles() throws IOException {
		Path directory = file.toAbsolutePath().getParent();

		if (directory == null || !Files.isDirectory(directory)) {
			return List.of();
		}

		String prefix = stripExtension(file.getFileName().toString()) + "-";

		try (Stream<Path> entries = Files.list(directory)) {
			return entries.filter(Files::isRegularFile)
					.filter(path -> {
						String name = path.getFileName().toString();
						return name.startsWith(prefix) && name.endsWith(".jsonl");
					})
					.sorted(Comparator.comparing(path -> path.getFileName().toString()))
					.toList();
		}
	}

	private static ReadResult readFiles(List<Path> files) throws IOException {
		List<CaptureRecord> records = new ArrayList<>();
		List<String> unreadable = new ArrayList<>();

		for (Path path : files) {
			if (!Files.exists(path)) {
				continue;
			}

			try (Stream<String> lines = Files.lines(path, StandardCharsets.UTF_8)) {
				lines.forEach(line -> {
					if (line.isBlank()) {
						return;
					}

					try {
						records.add(CaptureRecordCodec.fromJsonLine(line));
					} catch (RuntimeException e) {
						// A game killed mid-write leaves a truncated last line. One bad line must
						// not cost the owner the rest of their history, so collect and carry on.
						unreadable.add(line);
					}
				});
			} catch (UncheckedIOException e) {
				throw e.getCause();
			}
		}

		return new ReadResult(List.copyOf(records), List.copyOf(unreadable));
	}

	private static String stripExtension(String fileName) {
		int dot = fileName.lastIndexOf('.');
		return dot < 0 ? fileName : fileName.substring(0, dot);
	}

	/**
	 * What a read found: the records, plus any lines that could not be decoded (kept verbatim so
	 * the mod can tell the owner "3 lines were unreadable" instead of pretending they never existed).
	 */
	public record ReadResult(List<CaptureRecord> records, List<String> unreadableLines) {

		public int size() {
			return records.size();
		}
	}
}
