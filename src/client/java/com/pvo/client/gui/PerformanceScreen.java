package com.pvo.client.gui;

import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultProfile;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * What the gallery may leave out to draw faster. Reached from {@link SettingsScreen}, and edited
 * the same way -- straight through to the live {@link VaultProfile}, saved on the way out -- so
 * see that class for the contract.
 *
 * <p>A screen of its own because the settings block was already at the height of the shortest
 * window Minecraft will give it, and because these three answer a different question from the
 * others: not "how should the gallery behave" but "how much of it can this machine afford". The
 * defaults draw everything; each toggle takes something away in exchange for frames, in the order
 * listed -- the marker costs nothing, the sprites are most of the cost, the grid lines are the rest.
 */
public class PerformanceScreen extends Screen {
	private static final int COL_W = 220;
	private static final int ROW_H = 20;
	private static final int GAP = 4;

	/** A caption line above the toggles, the way the settings screen captions its command box. */
	private static final int LABEL_H = 11;

	/** The caption, three toggles, then Done. */
	private static final int BLOCK_H = LABEL_H + (ROW_H + GAP) * 3 + ROW_H;

	private static final int MIN_TOP = 34;

	private static final int COL_TITLE = 0xFFFFFFFF;
	private static final int COL_LABEL = 0xFFA0A0A0;

	private int left;
	private int captionY;

	public PerformanceScreen() {
		super(Component.literal("Performance"));
	}

	@Override
	protected void init() {
		left = (width - COL_W) / 2;
		int y = Math.max(MIN_TOP, (height - BLOCK_H) / 2);

		captionY = y;
		y += LABEL_H;

		addRenderableWidget(toggle("Enchant marker", y, "On", "Off",
				() -> ProfileManager.current().enchantMarker,
				v -> ProfileManager.current().enchantMarker = v));
		y += ROW_H + GAP;

		// Inverted on purpose: the setting is "sprites only on hover", the button says where the
		// sprites are, because "All" is the state a player will want to read at a glance.
		addRenderableWidget(toggle("Item sprites", y, "Hovered tile", "All",
				() -> ProfileManager.current().spritesHoveredOnly,
				v -> ProfileManager.current().spritesHoveredOnly = v));
		y += ROW_H + GAP;

		addRenderableWidget(toggle("Cell grid", y, "Flat", "Lines",
				() -> ProfileManager.current().flatGrid,
				v -> ProfileManager.current().flatGrid = v));
		y += ROW_H + GAP;

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> done())
				.bounds(left, y, COL_W, ROW_H)
				.build());
	}

	/**
	 * One "Label: X/Y" button that flips its setting and relabels itself from what the profile
	 * then holds, exactly as {@link SettingsScreen}'s toggles do.
	 */
	private Button toggle(String label, int y, String whenOn, String whenOff, BooleanSupplier get, Consumer<Boolean> set) {
		return Button.builder(toggleLabel(label, whenOn, whenOff, get.getAsBoolean()), b -> {
			set.accept(!get.getAsBoolean());
			b.setMessage(toggleLabel(label, whenOn, whenOff, get.getAsBoolean()));
		}).bounds(left, y, COL_W, ROW_H).build();
	}

	private static Component toggleLabel(String label, String whenOn, String whenOff, boolean on) {
		return Component.literal(label + ": " + (on ? whenOn : whenOff));
	}

	/** Saves and returns to the settings screen this was opened from. Also what Escape does. */
	private void done() {
		ProfileManager.saveCurrent();
		minecraft.gui.setScreen(new SettingsScreen());
	}

	@Override
	public void onClose() {
		done();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
		super.extractRenderState(g, mouseX, mouseY, a);

		g.centeredText(font, getTitle(), width / 2, 14, COL_TITLE);
		g.text(font, "Each one draws less, for more frames", left, captionY, COL_LABEL);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
