package com.github.polymertim.emcshopscribe.mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.github.polymertim.emcshopscribe.core.Config;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Where the settings file lives and when it is read:
 * {@code <game dir>/emcshopscribe/config.properties} (docs/specs/capture-and-export.md §7). The
 * settings themselves — keys, defaults, what a mistyped value does — are {@link Config}, in the
 * core tree, where they can be tested without a game.
 *
 * <p><b>Reading never writes.</b> The default file is created only by {@link #ensureFile}, which
 * {@code /scribe on} and {@code /scribe status} call: a deliberate act by the player, and the same
 * moment the mod already announces itself. That keeps "recording off ⇒ the mod touches no files at
 * all" (D-13/D-14) literally true, while still leaving the owner a documented file to edit as soon
 * as they have used the mod once.
 */
public final class ConfigService {

	private static final Logger LOGGER = LoggerFactory.getLogger(EmcShopScribeClient.MOD_ID);

	private static final String FILE_NAME = "config.properties";

	private static Config config;
	private static Path file;

	private ConfigService() {
	}

	/** {@return the settings file for this client} */
	public static Path configFile(Minecraft client) {
		return client.gameDirectory.toPath().resolve(EmcShopScribeClient.MOD_ID).resolve(FILE_NAME);
	}

	/** {@return the current settings, read from disk once per client session (or after a reload)} */
	public static synchronized Config get(Minecraft client) {
		Path path = configFile(client);

		if (config != null && path.equals(file)) {
			return config;
		}

		file = path;
		config = read(path);
		return config;
	}

	/**
	 * Writes the documented default file if none exists yet, so the owner has something to open.
	 * A failure here costs the convenience, never the capture.
	 */
	public static synchronized void ensureFile(Minecraft client) {
		Path path = configFile(client);

		if (Files.exists(path)) {
			return;
		}

		try {
			Files.createDirectories(path.getParent());
			Files.writeString(path, Config.defaults().render(), StandardCharsets.UTF_8);
			LOGGER.info("Wrote a default settings file to {}", path);
		} catch (IOException e) {
			LOGGER.warn("Could not write {} — running on the built-in defaults", path, e);
		}
	}

	/** Drops the cached settings so the next read picks up an edited file ({@code /scribe reload}). */
	public static synchronized Config reload(Minecraft client) {
		config = null;
		return get(client);
	}

	private static Config read(Path path) {
		if (!Files.isReadable(path)) {
			return Config.defaults();
		}

		try {
			return Config.parse(Files.readString(path, StandardCharsets.UTF_8),
					problem -> LOGGER.warn("{}: {}", path.getFileName(), problem));
		} catch (IOException e) {
			LOGGER.warn("Could not read {} — running on the built-in defaults", path, e);
			return Config.defaults();
		}
	}
}
