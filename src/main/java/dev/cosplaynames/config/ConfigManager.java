package dev.cosplaynames.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Loads the config and notices edits to it. {@link #reloadIfChanged()} does file IO, so call it off the
 * render thread; {@link #get()} is safe from any thread.
 */
public final class ConfigManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	private final Consumer<String> warn;
	private volatile ModConfig current = new ModConfig();
	private String lastContent;

	public ConfigManager(Path file, Consumer<String> warn) {
		this.file = file;
		this.warn = warn;
	}

	public ModConfig get() {
		return current;
	}

	/** Reads the config, writing the defaults first if there is no file. */
	public synchronized void load() {
		if (Files.notExists(file)) {
			try {
				Files.createDirectories(file.toAbsolutePath().getParent());
				Files.writeString(file, GSON.toJson(new ModConfig()), StandardCharsets.UTF_8);
			} catch (IOException e) {
				warn.accept("Could not write the default config: " + e);
			}
		}

		reloadIfChanged();
	}

	/** Changes a setting from inside the game and saves the file. */
	public synchronized void update(Consumer<ModConfig> change) {
		// Pick up edits made to the file by hand before writing over it.
		reloadIfChanged();
		ModConfig copy = GSON.fromJson(GSON.toJson(current), ModConfig.class);
		change.accept(copy);
		current = copy.sanitize();
		String content = GSON.toJson(current);

		try {
			Files.writeString(file, content, StandardCharsets.UTF_8);
			lastContent = content;
		} catch (IOException e) {
			warn.accept("Could not save " + file.getFileName() + ": " + e);
		}
	}

	/** @return true if a new, valid config replaced the current one */
	public synchronized boolean reloadIfChanged() {
		String content;

		try {
			content = Files.readString(file, StandardCharsets.UTF_8);
		} catch (IOException e) {
			return false;
		}

		if (content.equals(lastContent)) {
			return false;
		}

		lastContent = content;

		try {
			ModConfig parsed = GSON.fromJson(content, ModConfig.class);

			if (parsed == null) {
				return false;
			}

			current = parsed.sanitize();
			return true;
		} catch (JsonParseException e) {
			warn.accept("Ignoring invalid " + file.getFileName() + ", keeping the previous settings: " + e.getMessage());
			return false;
		}
	}
}
