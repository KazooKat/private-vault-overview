package com.pvo.gametest;

import com.pvo.client.data.ItemCodecs;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;
import com.pvo.client.gui.GalleryScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * A vault whose stored contents fail to decode is tried, and logged, once, not once per frame
 * while the gallery shows it. The failure is forced through {@link DecodeFault}; the gallery is
 * left open for 40 ticks, with a search typed, which before the fix meant a decode attempt and
 * an error line on every frame. A recapture of the vault must still get a fresh decode.
 */
public class DecodeFailureClientGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("pvo-gametest");

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("PVO_BENCH_ONLY") != null) {
			return;
		}

		try (TestSingleplayerContext singleplayer = context.worldBuilder().setUseConsistentSettings(true).create()) {
			singleplayer.getConnection().waitForChunksRender();
			int[] id = new int[1];

			context.runOnClient(client -> {
				VaultProfile profile = ProfileManager.current();
				profile.entries.clear();
				VaultEntry entry = profile.createNext();
				entry.rows = 1;
				entry.contents = ItemCodecs.encodeStacks(List.of(new ItemStack(Items.DIAMOND, 3)));
				id[0] = entry.id;

				DecodeFault.arm();
				ProfileManager.invalidateDecodeCache(entry.id);
			});

			context.setScreen(GalleryScreen::new);
			context.waitForScreen(GalleryScreen.class);
			context.waitTicks(20);
			setQuery(context, "diamond");
			context.waitTicks(20);

			context.runOnClient(client -> {
				int calls = DecodeFault.calls();
				LOGGER.info("decode-failure: {} decode attempts over 40 ticks with the gallery open", calls);
				check(calls == 1, "a failed decode was retried " + calls + " times; expected 1");

				// A recapture replaces the contents and invalidates the cache: that must decode again.
				DecodeFault.disarm();
				ProfileManager.invalidateDecodeCache(id[0]);
				VaultEntry entry = ProfileManager.current().entries.get(0);
				List<ItemStack> contents = ProfileManager.decodedContents(entry);
				check(contents.size() == 1 && contents.get(0).is(Items.DIAMOND),
						"after invalidation the vault did not decode again: " + contents);
				LOGGER.info("decode-failure: recapture decodes again ({})", contents.get(0));
			});

			context.setScreen(() -> null);
		} finally {
			context.runOnClient(client -> DecodeFault.disarm());
		}
	}

	private static void setQuery(ClientGameTestContext context, String query) {
		context.runOnClient(client -> {
			for (GuiEventListener child : client.gui.screen().children()) {
				if (child instanceof EditBox box) {
					box.setValue(query);
				}
			}
		});
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}
