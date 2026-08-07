package com.pvo.client.data;

import com.pvo.PrivateVaultOverview;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import org.slf4j.Logger;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Owns the profile for wherever the player currently is: which file it lives in, when it is
 * read and written, and a cache of its decoded contents.
 *
 * <p>Profiles are per-destination -- keyed by server address, or by save folder in singleplayer
 * -- so vaults configured on one server do not appear on another. Everything here runs on the
 * client thread and none of it is thread safe.
 *
 * <p>No method here throws. Disk failures are logged and surfaced as a toast, because losing a
 * profile is annoying but crashing the client over it is worse.
 */
public final class ProfileManager {
	private static final Logger LOGGER = PrivateVaultOverview.LOGGER;

	/** One id for every message this class raises, so a repeat replaces rather than stacks. */
	private static final SystemToast.SystemToastId TOAST_ID = new SystemToast.SystemToastId(6000L);

	private static final Pattern UNSAFE_FILE_CHARS = Pattern.compile("[^a-zA-Z0-9._-]");

	/** Used when a destination yields no usable key at all, so there is always somewhere to save. */
	private static final String FALLBACK_KEY = "default";

	/** Never null: callers may read and mutate it without a world loaded, it just will not persist. */
	private static VaultProfile current = new VaultProfile();

	/**
	 * Where {@link #current} is saved, or {@code null} when there is nowhere safe to write --
	 * either no world is loaded, or the file could not be read and overwriting it would destroy
	 * data that is probably still intact.
	 */
	private static Path currentPath;

	/**
	 * Decoded contents by entry id. Decoding runs every stored stack through the item codecs,
	 * which is far too expensive to repeat per frame, and the result only changes when an entry
	 * is recaptured. Cleared on every join and disconnect: ids are only unique within one
	 * profile, so entries of the same id in two profiles are unrelated.
	 */
	private static final Map<Integer, List<ItemStack>> DECODE_CACHE = new HashMap<>();

	private ProfileManager() {
	}

	/** The profile in force right now. Never null; empty and unsaveable outside a world. */
	public static VaultProfile current() {
		return current;
	}

	/** Where the current profile is saved, or {@code null} if it cannot be saved. */
	public static Path currentPath() {
		return currentPath;
	}

	/**
	 * Loads the profile for the destination the player just joined, replacing whatever was
	 * in force. Reports a corrupt or unreadable profile to the player via a toast.
	 */
	public static void onJoin() {
		DECODE_CACHE.clear();

		Path path;
		try {
			path = resolvePath(Minecraft.getInstance());
		} catch (RuntimeException e) {
			LOGGER.error("Could not work out where to store the vault profile", e);
			current = new VaultProfile();
			currentPath = null;
			toast("Could not open profile - changes will not be saved");
			return;
		}

		try {
			current = ProfileStore.load(path);
			currentPath = path;
		} catch (UncheckedIOException e) {
			// ProfileStore throws rather than returning empty precisely so that a file it could
			// not read is not saved over. Honour that: leave currentPath null so this session
			// works normally in memory but never writes.
			LOGGER.error("Could not read vault profile {}; this session will not be saved", path, e);
			current = new VaultProfile();
			currentPath = null;
			toast("Could not read profile - changes will not be saved");
			return;
		}

		if (current.backupFailed) {
			// The file could not be parsed *and* could not be moved aside, so it is still sitting
			// at `path`. Unreadable to us is not unrecoverable to the player -- a hand-editable
			// JSON file is often one missing brace from working -- and saving would replace it
			// with an empty profile. Same treatment as the unreadable-file branch above: leave
			// currentPath null so this session works in memory and never writes.
			LOGGER.error("Vault profile {} was unreadable and could not be backed up; "
					+ "this session will not be saved", path);
			currentPath = null;
			toast("Could not back up profile - changes will not be saved");
		} else if (current.wasCorrupt) {
			LOGGER.warn("Vault profile {} was unreadable and has been reset; the old file is at {}.bak",
					path, path);
			toast("Profile was corrupt - reset, old file kept as .bak");
		}
	}

	/** Saves the current profile and drops it, so nothing leaks into the next destination. */
	public static void onDisconnect() {
		saveCurrent();
		current = new VaultProfile();
		currentPath = null;
		DECODE_CACHE.clear();
	}

	/**
	 * Writes the current profile to disk. Synchronous -- a profile is a few kilobytes of JSON,
	 * and doing it inline means an edit is durable the moment the player made it.
	 */
	public static void saveCurrent() {
		if (currentPath == null) {
			LOGGER.debug("Not saving the vault profile: no world loaded, or the file was unreadable");
			return;
		}

		try {
			ProfileStore.save(currentPath, current);
		} catch (UncheckedIOException e) {
			LOGGER.error("Could not write vault profile {}", currentPath, e);
			toast("Could not save profile");
		}
	}

	/** Alias for {@link #saveCurrent()}, for call sites that read better as "I changed something". */
	public static void markDirtyAndSave() {
		saveCurrent();
	}

	/** Drops the cached decode of one entry; call after its contents are replaced. */
	public static void invalidateDecodeCache(int entryId) {
		DECODE_CACHE.remove(entryId);
	}

	/**
	 * The stored contents of {@code entry} as live stacks, decoded once and cached.
	 *
	 * @return one stack per captured slot, in slot order, or an empty list when the vault has
	 *         never been seen or no level is loaded to decode against. Never null, and not
	 *         modifiable -- the list backs the cache.
	 */
	public static List<ItemStack> decodedContents(VaultEntry entry) {
		if (entry == null || entry.contents == null) {
			return List.of();
		}

		List<ItemStack> cached = DECODE_CACHE.get(entry.id);
		if (cached == null) {
			if (!ItemCodecs.registriesAvailable()) {
				// Not cached: registries will be there later, and an empty answer must not stick.
				return List.of();
			}

			try {
				cached = ItemCodecs.decodeStacks(entry.contents);
			} catch (RuntimeException e) {
				LOGGER.error("Could not decode the stored contents of vault {}", entry.id, e);
				return List.of();
			}

			DECODE_CACHE.put(entry.id, cached);
		}

		return Collections.unmodifiableList(cached);
	}

	/** The profile file for the destination {@code client} is connected to. */
	private static Path resolvePath(Minecraft client) {
		return FabricLoader.getInstance()
				.getConfigDir()
				.resolve(PrivateVaultOverview.MOD_ID)
				.resolve(fileName(destinationKey(client)));
	}

	/**
	 * A stable string identifying where the player is. Singleplayer is checked first: it is the
	 * unambiguous signal, whereas the last-connected server can outlive the connection that set it.
	 */
	private static String destinationKey(Minecraft client) {
		IntegratedServer singleplayer = client.getSingleplayerServer();
		if (singleplayer != null) {
			// The save folder, not the world's display name. Display names are not unique --
			// make two worlds and accept the default and both are called "New World" -- and
			// keying on one would show each of them the other's vaults. Folder names are
			// unique by construction: the second world lands in "New World (1)".
			//
			// LevelResource.ROOT's id is ".", so the path comes back as "<save folder>/.";
			// normalising drops that component and leaves the folder itself.
			Path folder = singleplayer.getWorldPath(LevelResource.ROOT).normalize().getFileName();
			if (folder != null && !folder.toString().isBlank()) {
				return "sp_" + folder;
			}
		}

		ServerData server = client.getCurrentServer();
		if (server != null && server.ip != null && !server.ip.isBlank()) {
			return server.ip;
		}

		return FALLBACK_KEY;
	}

	/**
	 * Reduces a key to a filename. Everything outside {@code [A-Za-z0-9._-]} becomes an
	 * underscore, which also rules out path separators, so a hostile server name cannot steer
	 * the write out of the config directory.
	 */
	private static String fileName(String key) {
		String safe = UNSAFE_FILE_CHARS.matcher(key).replaceAll("_");

		// A key of only unsafe characters would leave ".json", a hidden file with no name.
		if (safe.isBlank() || safe.chars().allMatch(c -> c == '.')) {
			safe = FALLBACK_KEY;
		}

		return safe + ".json";
	}

	private static void toast(String message) {
		Minecraft client = Minecraft.getInstance();
		if (client.gui == null) {
			return;
		}

		SystemToast.addOrUpdate(
				client.gui.toastManager(),
				TOAST_ID,
				Component.literal("Private Vault Overview"),
				Component.literal(message));
	}
}
