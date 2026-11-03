package com.github.polymertim.emcshopscribe.mod;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.github.polymertim.emcshopscribe.core.CaptureLog;
import com.github.polymertim.emcshopscribe.core.CaptureRecord;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The one place a capture reaches the disk: {@code <game dir>/emcshopscribe/captures.jsonl}
 * (docs/specs/capture-and-export.md §4).
 *
 * <p>Nothing here touches the filesystem until a record is actually appended — {@link CaptureLog}
 * creates its directory on first write — so a client that never captures anything leaves no folder
 * behind. That is what makes D-13's "no shop sign ⇒ no record" checkable as zero file writes rather
 * than merely as a quiet chat.
 */
public final class CaptureService {

	private static final Logger LOGGER = LoggerFactory.getLogger(EmcShopScribeClient.MOD_ID);

	private static CaptureLog log;

	private CaptureService() {
	}

	/** {@return where captures are written for this client} */
	public static Path logFile(Minecraft client) {
		return client.gameDirectory.toPath().resolve(EmcShopScribeClient.MOD_ID).resolve("captures.jsonl");
	}

	/**
	 * Appends one record. A failed write is logged and swallowed: losing a capture is a nuisance,
	 * but a mod that throws out of a screen-close handler would take the player's game with it.
	 *
	 * @return true when the record was written
	 */
	public static boolean append(Minecraft client, CaptureRecord record) {
		boolean written = write(client, record);

		if (written) {
			RecordingState.countCapture();
		}

		return written;
	}

	/** The same for an area scan's record, which keeps its own count rather than the recording session's. */
	public static boolean appendScan(Minecraft client, CaptureRecord record) {
		return write(client, record);
	}

	private static boolean write(Minecraft client, CaptureRecord record) {
		try {
			log(client).append(record);
			return true;
		} catch (IOException e) {
			LOGGER.error("Could not write a capture to {}", logFile(client), e);
			return false;
		}
	}

	/**
	 * {@return how many bytes of capture history exist, across the current file and any rotated
	 * ones} Zero when nothing has been captured yet — including the case where the mod's directory
	 * does not exist at all, which is what recording-off looks like on disk.
	 */
	public static long logBytes(Minecraft client) {
		try {
			CaptureLog current = log(client);
			long bytes = Files.exists(current.file()) ? Files.size(current.file()) : 0;

			for (Path rotated : current.rotatedFiles()) {
				bytes += Files.size(rotated);
			}

			return bytes;
		} catch (IOException e) {
			LOGGER.warn("Could not measure the capture log", e);
			return 0;
		}
	}

	private static synchronized CaptureLog log(Minecraft client) {
		Path file = logFile(client);

		if (log == null || !log.file().equals(file)) {
			log = new CaptureLog(file);
		}

		return log;
	}
}
