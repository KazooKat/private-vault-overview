package com.pvo.client.data;

import com.pvo.PrivateVaultOverview;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.component.DataComponents;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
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

	/**
	 * How long {@link #warmDecodeCache} may spend in one client tick. A millisecond: under a tenth
	 * of a 60 fps frame, and at a fraction of a millisecond per vault still enough to have three
	 * hundred of them decoded within a few seconds of joining.
	 */
	public static final long WARM_BUDGET_NANOS = 1_000_000L;

	/**
	 * Where the warm-up has got to in the current profile's entries; {@code entries.size()} stands
	 * for the ender chest tile, which is not one of them.
	 */
	private static int warmCursor;

	/** True once a warm-up pass has reached the end; reset by anything that empties the cache. */
	private static boolean warmed;

	/** One thread, so saves land in the order they were asked for. Daemon: it must not keep the game alive. */
	private static final ExecutorService SAVER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "pvo-profile-save");
		t.setDaemon(true);
		return t;
	});

	/** The most recently queued write, which is the one {@link #flushSaves} waits for. */
	private static Future<?> lastSave = CompletableFuture.completedFuture(null);

	/** A snapshot and where it goes, waiting for the saver thread. */
	private record PendingSave(Path path, VaultProfile snapshot) {
	}

	/**
	 * The newest snapshot not yet taken by a write, or null. A save replaces whatever is here, so
	 * a run of saves asked for faster than they can be written collapses into the last of them.
	 */
	private static final AtomicReference<PendingSave> PENDING = new AtomicReference<>();

	/** True from a write being queued until it takes {@link #PENDING}; see {@link #saveCurrent}. */
	private static final AtomicBoolean WRITE_QUEUED = new AtomicBoolean();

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
		// A rejoin reads the file the leave queued a write of; it has to be there first.
		flushSaves();
		clearDecodeCache();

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
		// Waited for here rather than left to the next join: a quit to desktop is a disconnect
		// too, and the process may not be around long enough for a daemon thread to finish.
		flushSaves();
		current = new VaultProfile();
		currentPath = null;
		clearDecodeCache();
	}

	/**
	 * Writes the current profile to disk, from a background thread.
	 *
	 * <p>Used to be synchronous, on the grounds that a profile is a few kilobytes. It is not: it
	 * is a few kilobytes <em>per vault</em>, and at three hundred full vaults the JSON is sixteen
	 * megabytes and takes over a hundred milliseconds to write -- a visible hitch on every star,
	 * drag and capture. So the profile is copied ({@link VaultProfile#snapshot}, cheap) on this
	 * thread and serialised and written on {@link #SAVER}.
	 *
	 * <p>A write that is queued but not yet started is not queued again: the newer snapshot simply
	 * replaces the one it would have written. Each write is the whole profile, so a burst of stars
	 * or drops used to queue one full write apiece -- and a quit, which waits for the queue on the
	 * render thread, waited for all of them. Now there is at most one write running and one
	 * waiting, and the last save asked for is still the one that ends up on disk.
	 *
	 * <p>Why that holds: the write clears {@link #WRITE_QUEUED} <em>before</em> taking
	 * {@link #PENDING}. A save that lands after the take sees the flag clear and queues a write of
	 * its own; one that lands before it is the snapshot the take picks up. Either way nothing is
	 * left in {@link #PENDING} with no write coming for it.
	 *
	 * <p>Anything that then reads the file -- a rejoin, a quit -- must {@link #flushSaves} first.
	 */
	public static void saveCurrent() {
		if (currentPath == null) {
			LOGGER.debug("Not saving the vault profile: no world loaded, or the file was unreadable");
			return;
		}

		PENDING.set(new PendingSave(currentPath, current.snapshot()));

		if (!WRITE_QUEUED.getAndSet(true)) {
			lastSave = SAVER.submit(ProfileManager::writePending);
		}
	}

	/** Runs on {@link #SAVER}: writes the newest pending snapshot, if a write before this one has not. */
	private static void writePending() {
		WRITE_QUEUED.set(false);
		PendingSave save = PENDING.getAndSet(null);

		if (save == null) {
			return;
		}

		try {
			ProfileStore.save(save.path(), save.snapshot());
		} catch (UncheckedIOException e) {
			LOGGER.error("Could not write vault profile {}", save.path(), e);
			// The toast is a GUI object, and so is the thread it may be made on.
			Minecraft.getInstance().execute(() -> toast("Could not save profile"));
		}
	}

	/**
	 * Waits for every save asked for so far to reach the disk. Called before the file is read
	 * back (a rejoin) and before the game exits, and safe to call at any time -- there is nothing
	 * to wait for, or there is and it is short.
	 */
	public static void flushSaves() {
		try {
			lastSave.get(30, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (ExecutionException | TimeoutException e) {
			// The task catches its own I/O failure, so this is something unexpected: log it and
			// carry on, since there is nothing a caller could do differently.
			LOGGER.error("A vault profile save did not finish", e);
		}
	}

	/** Alias for {@link #saveCurrent()}, for call sites that read better as "I changed something". */
	public static void markDirtyAndSave() {
		saveCurrent();
	}

	/** Drops the cached decode of one entry; call after its contents are replaced. */
	public static void invalidateDecodeCache(int entryId) {
		DECODE_CACHE.remove(entryId);
		// Walked again from the top so the new contents are decoded before the gallery next
		// asks. Every other entry is a cache hit, so the second pass costs a map lookup each.
		restartWarmUp();
	}

	private static void clearDecodeCache() {
		DECODE_CACHE.clear();
		restartWarmUp();
	}

	private static void restartWarmUp() {
		warmCursor = 0;
		warmed = false;
	}

	/**
	 * Decodes the current profile's vaults ahead of the gallery asking for them, spending at most
	 * about {@code budgetNanos} per call. Run once per client tick.
	 *
	 * <p>Decoding is the gallery's one-off cost: a stack at a time through the item codecs, for
	 * every vault it shows. Left until the gallery opens, the first frame decodes everything on
	 * screen at once, and the first letter typed into the search decodes every vault there is --
	 * a hitch of tens and then hundreds of milliseconds on a large profile. Spread over the ticks
	 * after joining it is invisible, and the gallery finds the cache already full.
	 *
	 * <p>On the client thread, like every other decode, so nothing about the decoding itself
	 * changes: the same call fills the same cache with the same stacks.
	 *
	 * <p>The budget is checked after each vault, not before, so a call always makes progress, and
	 * it can overrun by one vault. A pass that reaches the end stops the walk until something
	 * empties the cache again; a vault whose decode fails is logged once by
	 * {@link #decodedContents} and cached as empty, so it cannot fill the log a tick at a time.
	 */
	public static void warmDecodeCache(long budgetNanos) {
		if (warmed || !ItemCodecs.registriesAvailable()) {
			return;
		}

		long deadline = System.nanoTime() + budgetNanos;
		List<VaultEntry> entries = current.entries;

		while (warmCursor <= entries.size()) {
			VaultEntry entry = warmCursor < entries.size() ? entries.get(warmCursor) : enderIfAny();
			warmCursor++;

			// Never-seen vaults return at once; already-decoded ones are a map lookup.
			decodedContents(entry);

			if (System.nanoTime() >= deadline) {
				return;
			}
		}

		warmed = true;
	}

	/**
	 * The ender chest tile if the profile has one, without making one: {@code enderChestEntry}
	 * would add the key to a profile that never showed the tile. Through that method otherwise,
	 * because it is what stamps the id the cache is keyed on.
	 */
	private static VaultEntry enderIfAny() {
		return current.enderChest == null ? null : current.enderChestEntry();
	}

	/**
	 * The stored contents of {@code entry} as live stacks, decoded once and cached.
	 *
	 * @return one stack per captured slot, in slot order, or an empty list when the vault has
	 *         never been seen, no level is loaded to decode against, or its stored contents could
	 *         not be decoded (logged once). Never null, and not modifiable -- the list backs
	 *         the cache.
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
				// Cached as empty, so it is logged once: the gallery asks for every visible tile
				// on every frame, and the same data against the same registries fails the same way.
				// A recapture (invalidateDecodeCache) or a rejoin (clearDecodeCache) tries again.
				LOGGER.error("Could not decode the stored contents of vault {}", entry.id, e);
				DECODE_CACHE.put(entry.id, List.of());
				return List.of();
			}

			// No glint, ever, on the stacks the gallery draws. The GUI caches an item's rendering
			// in an atlas keyed by its model, but a foiled stack is flagged animated and redrawn
			// from scratch every frame -- and a gallery is hundreds of cells, dozens of them
			// enchanted gear. Set here, once per decode, rather than copied per frame: these
			// stacks are this cache's own, never written back to the profile, and the enchantments
			// themselves are untouched, so the tooltip still lists them and the gallery marks the
			// cell its own cheaper way. See VaultProfile.enchantMarker.
			for (ItemStack stack : cached) {
				if (stack.hasFoil()) {
					stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
				}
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
