package com.pvo.client.data;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;

/** Reads and writes a {@link VaultProfile} as pretty-printed JSON. */
public final class ProfileStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private ProfileStore() {
	}

	/**
	 * Loads the profile at {@code file}. A missing file yields an empty profile. A file
	 * that cannot be parsed into a profile is moved aside to {@code <name>.bak} and an
	 * empty profile with {@link VaultProfile#wasCorrupt} set is returned instead. If that
	 * move fails the unreadable file stays put and {@link VaultProfile#backupFailed} is set
	 * as well, which makes {@code file} unsafe to write to.
	 *
	 * @throws UncheckedIOException if the file exists but cannot be read at all, since
	 *         returning an empty profile would invite the caller to save over data that
	 *         is probably still intact.
	 */
	public static VaultProfile load(Path file) {
		String json;
		try {
			json = Files.readString(file);
		} catch (NoSuchFileException e) {
			return new VaultProfile();
		} catch (IOException e) {
			throw new UncheckedIOException("Failed to read vault profile " + file, e);
		}

		VaultProfile p;
		try {
			p = GSON.fromJson(json, VaultProfile.class);
		} catch (JsonParseException e) {
			return setAside(file);
		}

		if (p == null) { // empty or all-whitespace file
			return setAside(file);
		}

		// A hand-edited or truncated file can produce nulls that would NPE later.
		if (p.entries == null) {
			p.entries = new ArrayList<>();
		}
		p.entries.removeIf(e -> e == null);
		return p;
	}

	/** Moves an unusable profile out of the way and returns a fresh one flagged corrupt. */
	private static VaultProfile setAside(Path file) {
		Path bak = file.resolveSibling(file.getFileName() + ".bak");
		VaultProfile p = new VaultProfile();
		p.wasCorrupt = true;

		try {
			Files.move(file, bak, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			// The player still gets a working empty profile, but the unreadable file is now
			// sitting where the next save would land, so the caller has to be told: saving
			// over it would destroy the only copy of vaults we merely could not parse.
			p.backupFailed = true;
		}

		return p;
	}

	/** Writes {@code p} to {@code file}, creating parent directories as needed. */
	public static void save(Path file, VaultProfile p) {
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			// Write beside the target and move into place, so a crash mid-write leaves
			// the previous profile intact rather than a truncated file.
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(p));
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			throw new UncheckedIOException("Failed to write vault profile " + file, e);
		}
	}
}
