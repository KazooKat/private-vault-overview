package com.pvo.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.pvo.PrivateVaultOverview;
import com.pvo.client.capture.CaptureController;
import com.pvo.client.capture.CaptureGlue;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.gui.GalleryScreen;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import net.minecraft.client.KeyMapping;

import org.lwjgl.glfw.GLFW;

public class PvoClient implements ClientModInitializer {
	/** The one capture state machine; the glue in {@link CaptureGlue} drives it. */
	public static final CaptureController CONTROLLER = new CaptureController();

	/**
	 * Opens the vault gallery. Assigned during client init and never after: registering a key
	 * mapping once the game's options exist throws.
	 */
	public static KeyMapping KEY_OPEN;

	@Override
	public void onInitializeClient() {
		// Registering a category id twice throws, so this must happen exactly once.
		// Its label comes from the lang key key.category.private-vault-overview.main.
		KeyMapping.Category category = KeyMapping.Category.register(PrivateVaultOverview.id("main"));

		KEY_OPEN = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.private-vault-overview.open",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_GRAVE_ACCENT,
				category));

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ProfileManager.onJoin());
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ProfileManager.onDisconnect());
		// Saves are written off-thread; a quit must not race the last one to the exit.
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> ProfileManager.flushSaves());

		CaptureGlue.register(CONTROLLER);

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			// A millisecond a tick of decoding ahead of the gallery, so opening it and searching it
			// find the vaults already decoded. Does nothing once they all are.
			ProfileManager.warmDecodeCache(ProfileManager.WARM_BUDGET_NANOS);

			// Drained in a loop, as vanilla does: a press queued while the gate below was shut
			// must be discarded rather than firing the next time it opens.
			while (KEY_OPEN.consumeClick()) {
				// Only from in-world with nothing else open: the gallery reads the profile for
				// wherever the player is, and GalleryScreen itself handles closing on this key.
				if (client.player != null && client.gui.screen() == null) {
					client.gui.setScreen(new GalleryScreen());
				}
			}
		});
	}
}
