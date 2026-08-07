package com.pvo.client.capture;

import com.pvo.PrivateVaultOverview;
import com.pvo.client.data.AutoAdd;
import com.pvo.client.data.CommandMatcher;
import com.pvo.client.data.ItemCodecs;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * Connects {@link CaptureController} to the game: watches outgoing commands, watches container
 * screens open and close, and writes what a vault held into its profile entry.
 *
 * <p>The controller is a pure state machine; every Minecraft-shaped decision lives here.
 */
public final class CaptureGlue {
	private static final Logger LOGGER = PrivateVaultOverview.LOGGER;

	/** Slots per row in the layout the gallery reconstructs a captured container with. */
	private static final int SLOTS_PER_ROW = 9;

	/**
	 * Longest name auto-naming will write. A container title is arbitrary server text and can be
	 * far wider than a tile's header, which truncates for display anyway -- but the profile is a
	 * file a player edits by hand, so an essay does not belong in it either.
	 */
	private static final int MAX_AUTO_NAME = 48;

	/**
	 * The capture in progress, or null when none is. Held here rather than in the screen
	 * callbacks because a screen is re-initialised in place on a window resize, and the capture
	 * has to survive that.
	 */
	private static Session session;

	private CaptureGlue() {
	}

	/** One container screen claimed for one vault entry, and the best snapshot of it so far. */
	private static final class Session {
		private final Screen screen;
		private final int entryId;

		/**
		 * The container's title as it read when the screen was claimed, for auto-naming. Taken
		 * here rather than in {@link #commit} because the screen has already been torn down by
		 * the time its remove event fires -- the same reason {@link #latest} is held.
		 */
		private final String title;

		/** The most recent non-degenerate snapshot of the container's slots. */
		private final List<ItemStack> latest = new ArrayList<>();

		private int ticks;
		private boolean sawItems;

		private Session(Screen screen, int entryId) {
			this.screen = screen;
			this.entryId = entryId;
			this.title = screen.getTitle().getString();
		}
	}

	public static void register(CaptureController controller) {
		// Arm on any outgoing command that matches a configured vault. This covers the player
		// typing it and the mod sending it on their behalf alike -- both go through sendCommand.
		ClientSendMessageEvents.COMMAND.register(command -> {
			VaultProfile profile = ProfileManager.current();

			// matchWithEnder, not match: the pinned ender chest tile is armed by the same send path
			// as any vault, it simply is not one of the profile's entries. It answers with
			// VaultProfile.ENDER_ID, which commit() below resolves the same way the gallery does.
			OptionalInt matched = CommandMatcher.matchWithEnder(command, profile);
			if (matched.isPresent()) {
				controller.arm(matched.getAsInt());
				return;
			}

			// Nothing configured opens with that command, but it may still be a vault command the
			// mod has not been told about -- the profile's base and a number. If so the player has
			// just told us everything a tile needs, so build one and capture this visit rather than
			// making them open the vault a second time. A command of any other shape falls through.
			// Gated on the setting: a player who has curated their gallery does not want it growing
			// a tile every time they poke at a vault they have deliberately left out of it.
			if (!profile.autoAdd) {
				return;
			}

			AutoAdd.parseIndex(command, profile.effectiveCommandBase()).ifPresent(number -> {
				VaultEntry added = AutoAdd.createFor(profile, number);
				ProfileManager.saveCurrent();
				controller.arm(added.id);
				LOGGER.info("Added vault {} from a typed command", number);
			});
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> controller.tick());

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			// Without this gate an armed capture would claim whatever screen opened next,
			// including one that has no container behind it at all.
			if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) {
				return;
			}

			AbstractContainerMenu menu = containerScreen.getMenu();

			// The player's own inventory is an AbstractContainerScreen too, and its crafting
			// grid and result slots do NOT belong to the player's Inventory container -- so the
			// filter in snapshot() lets them through as five "container" slots. Pressing E while
			// a vault command is in flight would otherwise consume the arm and overwrite the
			// vault with a one-row snapshot of the crafting grid. Only the player's own menus
			// carry container id 0; every menu the server opens is numbered from one.
			if (menu.containerId == InventoryMenu.CONTAINER_ID) {
				return;
			}

			OptionalInt bound = controller.bind();
			if (bound.isPresent()) {
				session = new Session(screen, bound.getAsInt());
			} else if (session == null || session.screen != screen) {
				// Nothing was armed, and this is not a screen we already claimed.
				return;
			}
			// Otherwise this is our own screen being initialised again -- a window resize
			// rebuilds the widgets in place. Fabric discards the previous screen's event
			// listeners on every init, so they have to be registered again, against the
			// same session so the snapshot taken before the resize is not lost.

			Session active = session;

			ScreenEvents.afterTick(screen).register(ticked -> snapshot(client, menu, active));
			ScreenEvents.remove(screen).register(removed -> commit(controller, active));
		});
	}

	/**
	 * Records the container's current contents. Called every tick the screen is up because the
	 * slots are still empty when it opens: the server sends the contents in a packet of their
	 * own, which lands a tick or more after the one that opened the screen.
	 */
	private static void snapshot(Minecraft client, AbstractContainerMenu menu, Session session) {
		if (client.player == null) {
			return;
		}

		Container playerInventory = client.player.getInventory();
		List<ItemStack> snap = new ArrayList<>();
		boolean anyItem = false;

		for (Slot slot : menu.slots) {
			// Every container menu also exposes the player's own inventory; only the part
			// belonging to the container is the vault.
			if (slot.container == playerInventory) {
				continue;
			}

			ItemStack stack = slot.getItem();
			anyItem |= !stack.isEmpty();
			snap.add(stack.copy());
		}

		if (snap.isEmpty()) {
			return; // no container slots at all: nothing here belongs to a vault
		}

		session.ticks++;
		session.sawItems |= anyItem;
		session.latest.clear();
		session.latest.addAll(snap);
	}

	/**
	 * Attributes the snapshot to its vault entry and saves. Works from {@link Session#latest}
	 * rather than the menu because the menu has already been torn down by the time a screen's
	 * remove event fires.
	 */
	private static void commit(CaptureController controller, Session session) {
		controller.release();
		if (CaptureGlue.session == session) {
			CaptureGlue.session = null;
		}

		if (!CommitPolicy.shouldCommit(session.latest.size(), session.sawItems, session.ticks)) {
			return;
		}

		// byIdOrEnder, so an armed ender chest lands on the pinned tile rather than on nothing. It
		// is the only difference the ender capture makes here: the snapshot, the row count, the
		// auto-name and the decode-cache invalidation all key on the same id and need no branch.
		VaultEntry entry = ProfileManager.current().byIdOrEnder(session.entryId);
		if (entry == null) {
			return; // deleted while the screen was open
		}

		if (!ItemCodecs.registriesAvailable()) {
			LOGGER.warn("No level loaded on closing vault {}; its contents were not recorded", session.entryId);
			return;
		}

		try {
			entry.contents = ItemCodecs.encodeStacks(session.latest);
		} catch (RuntimeException e) {
			// Leaves the previous capture in place, which is worth more than a half-written one.
			LOGGER.error("Could not encode the contents of vault {}", session.entryId, e);
			return;
		}

		// Round up: a 5-slot hopper is one row, and the stored array's own length stays the
		// authority on how many slots there actually are.
		entry.rows = Math.max(1, (session.latest.size() + SLOTS_PER_ROW - 1) / SLOTS_PER_ROW);
		entry.lastSeen = System.currentTimeMillis();
		applyAutoName(entry, session.title);

		ProfileManager.invalidateDecodeCache(session.entryId);
		ProfileManager.saveCurrent();
	}

	/**
	 * Renames {@code entry} to the container's own title, when the profile asks for it.
	 *
	 * <p>Unconditional on the existing name by design: the point of the setting is that the server
	 * knows what a vault is called better than "Vault 4" does, and a vault auto-added from a typed
	 * command has no name worth keeping. A player who wants their own name for a vault turns the
	 * setting off -- the alternative, renaming only names that look automatic, would silently stop
	 * working the first time a server titled a container "Vault 4" itself.
	 *
	 * <p>Only runs on a capture that was accepted, so a screen that closed before its contents
	 * arrived does not rename anything either.
	 */
	private static void applyAutoName(VaultEntry entry, String title) {
		if (!ProfileManager.current().autoNaming || title == null || title.isBlank()) {
			return;
		}

		String name = title.trim();
		entry.displayName = name.length() <= MAX_AUTO_NAME ? name : name.substring(0, MAX_AUTO_NAME);
	}
}
