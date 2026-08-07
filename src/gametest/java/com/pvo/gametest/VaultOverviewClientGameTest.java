package com.pvo.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.Window;
import com.pvo.client.PvoClient;
import com.pvo.client.data.CommandMatcher;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.gui.EditVaultScreen;
import com.pvo.client.gui.GalleryScreen;
import com.pvo.client.gui.IconPickerScreen;
import com.pvo.client.gui.TileLayout;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Drives a real client through the whole mod: opens the gallery on the keybind, makes a vault,
 * edits it, captures a container into it, and deletes it -- clicking real pixels and pressing real
 * keys throughout.
 *
 * <p>The one thing simulated is the server that answers a vault command with a container; see
 * {@link PvoTestCommands}. Everything this exercises on the client is the shipped code.
 *
 * <p>Screenshots are written for every interesting state. Their paths are logged, since reviewing
 * what actually rendered is the point of running this at all.
 */
public class VaultOverviewClientGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("pvo-gametest");

	/**
	 * {@code GalleryScreen.TITLE_BAR_H}, which is private. Mirrored rather than exposed: widening a
	 * screen's API for a test is worse than one constant that a wrong click would immediately catch.
	 */
	private static final int TITLE_BAR_H = 20;

	/** {@code GalleryScreen.EDIT_ZONE} -- the pencil hit box in a tile's top-right corner. */
	private static final int EDIT_ZONE = 12;

	// IconPickerScreen geometry, mirrored for the same reason.
	private static final int PICKER_CELL = 18;
	private static final int PICKER_COLS = 9;
	private static final int PICKER_GRID_TOP = 56;

	/** Long enough for the container's contents packet to land and be snapshotted repeatedly. */
	private static final int CAPTURE_SETTLE_TICKS = 40;

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext singleplayer = context.worldBuilder().setUseConsistentSettings(true).create()) {
			singleplayer.getConnection().waitForChunksRender();

			emptyGallery(context);
			createAndEditFirstVault(context);
			assertFirstVaultOnDisk(context);
			captureIntoVault(context);
			inventoryDuringArmWindow(context);
			iconPicker(context);
			deleteSecondVault(context);
		}
	}

	// ---------------------------------------------------------------- phases

	/** The gallery on a profile with nothing in it: one "+" tile, and both ways of closing it. */
	private void emptyGallery(ClientGameTestContext context) {
		int entries = context.computeOnClient(client -> ProfileManager.current().entries.size());
		assertTrue(entries == 0, "a fresh world should start with no vaults, found " + entries);

		openGallery(context);
		screenshot(context, "gallery-empty");

		// Escape closes.
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		// And so does the key that opened it.
		openGallery(context);
		context.getInput().pressKey(PvoClient.KEY_OPEN);
		context.waitFor(client -> client.gui.screen() == null);
	}

	/** "+" makes a vault and opens its editor; rename it, bookmark it, and come back. */
	private void createAndEditFirstVault(ClientGameTestContext context) {
		openGallery(context);
		clickTile(context, TileLayout.PLUS_ID);
		context.waitForScreen(EditVaultScreen.class);
		screenshot(context, "edit-screen-new");

		// The name box holds initial focus and is seeded with "Vault 1", so clear it first --
		// typing alone would append.
		int nameLength = context.computeOnClient(client -> ProfileManager.current().byId(1).displayName.length());
		retypeField(context, nameLength, "Test");

		context.clickScreenButton("Bookmarked: No");
		context.waitFor(client -> ProfileManager.current().byId(1) != null
				&& ProfileManager.current().byId(1).bookmarked);

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
		screenshot(context, "gallery-nodata");
	}

	/** The editor's writes reached disk, in the shape the profile format promises. */
	private void assertFirstVaultOnDisk(ClientGameTestContext context) {
		JsonObject entry = diskEntry(context, 1);
		String name = entry.get("displayName").getAsString();

		assertTrue("Test".equals(name), "displayName on disk should be \"Test\", was \"" + name + "\"");
		assertTrue(entry.get("bookmarked").getAsBoolean(), "vault 1 should be bookmarked on disk");
		assertTrue(!entry.has("contents"), "a vault nobody has opened should have no contents on disk");
	}

	/**
	 * The capture pipeline end to end: point the vault at a command, click its tile, and let the
	 * container that answers be snapshotted into the entry.
	 */
	private void captureIntoVault(ClientGameTestContext context) {
		setCommand(context, 1, "/pvtest");

		// Clicking the tile body -- not the pencil -- is what sends the command.
		clickTile(context, 1);
		context.waitForScreen(AbstractContainerScreen.class);

		// The contents arrive in a packet of their own, a tick or more after the screen opens.
		context.waitTicks(CAPTURE_SETTLE_TICKS);
		screenshot(context, "capture-container");

		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		int rows = context.computeOnClient(client -> ProfileManager.current().byId(1).rows);
		assertTrue(rows == 3, "a 27-slot container should commit as 3 rows, was " + rows);

		JsonObject entry = diskEntry(context, 1);
		assertTrue(entry.get("rows").getAsInt() == 3, "rows should be 3 on disk");

		JsonArray contents = entry.getAsJsonArray("contents");
		assertTrue(contents != null && contents.size() == 27,
				"27 container slots should be stored, was " + (contents == null ? "none" : contents.size()));
		assertTrue(contents.toString().contains("diamond"),
				"the captured contents should mention the diamonds that were in the chest");

		openGallery(context);
		screenshot(context, "gallery-captured");
		closeGallery(context);
	}

	/**
	 * The Task 6 guard: opening your own inventory while a vault command is in flight must not let
	 * the inventory's crafting slots be committed as that vault's contents.
	 */
	private void inventoryDuringArmWindow(ClientGameTestContext context) {
		createSecondVault(context);
		setCommand(context, 2, "/pvtestempty");

		// Arms vault 2. The command succeeds and opens nothing, so the arm is left hanging -- which
		// is the only state in which the next screen to open could be wrongly claimed.
		clickTile(context, 2);
		context.waitFor(client -> client.gui.screen() == null);

		context.getInput().pressKey(options -> options.keyInventory);
		context.waitForScreen(InventoryScreen.class);
		screenshot(context, "inventory-during-arm");

		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);

		boolean secondStillUnseen = context.computeOnClient(client -> {
			VaultEntry second = ProfileManager.current().byId(2);
			return second.rows == 0 && second.contents == null;
		});
		assertTrue(secondStillUnseen,
				"the inventory's crafting slots were committed to vault 2 -- the container-id guard did not hold");

		int firstSlots = context.computeOnClient(client -> ProfileManager.current().byId(1).contents.size());
		assertTrue(firstSlots == 27, "vault 1's capture should be untouched, had " + firstSlots + " slots");
	}

	/** The icon picker: it opens, the search filters it, and a click changes the vault's icon. */
	private void iconPicker(ClientGameTestContext context) {
		openEditor(context, 1);

		context.clickScreenButton("Icon: minecraft:chest");
		context.waitForScreen(IconPickerScreen.class);

		// The search box holds initial focus.
		context.getInput().typeChars("diamond");
		context.waitTicks(2);
		screenshot(context, "icon-picker");

		clickPickerCell(context, 0);
		context.waitForScreen(EditVaultScreen.class);

		String icon = context.computeOnClient(client -> ProfileManager.current().byId(1).iconItemId);
		assertTrue(icon != null && icon.contains("diamond"),
				"picking from a \"diamond\" search should set a diamond icon, set \"" + icon + "\"");

		screenshot(context, "edit-screen");

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
		closeGallery(context);
	}

	/** Delete takes two clicks, and the first only arms it. */
	private void deleteSecondVault(ClientGameTestContext context) {
		openEditor(context, 2);

		context.clickScreenButton("Delete");
		context.waitTicks(2);

		boolean stillThere = context.computeOnClient(client -> ProfileManager.current().byId(2) != null);
		assertTrue(stillThere, "one click on Delete must only arm it");
		screenshot(context, "edit-delete-armed");

		context.clickScreenButton("Confirm delete?");
		context.waitForScreen(GalleryScreen.class);

		boolean gone = context.computeOnClient(client -> ProfileManager.current().byId(2) == null);
		assertTrue(gone, "the second click on Delete should have removed vault 2");
		screenshot(context, "gallery-after-delete");

		assertTrue(diskEntryOrNull(context, 2) == null, "the deleted vault should be gone from disk too");
		closeGallery(context);
	}

	// ---------------------------------------------------------------- steps

	private void createSecondVault(ClientGameTestContext context) {
		openGallery(context);
		clickTile(context, TileLayout.PLUS_ID);
		context.waitForScreen(EditVaultScreen.class);
		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
		closeGallery(context);
	}

	/** Types a command into the editor's command field, through the real widget. */
	private void setCommand(ClientGameTestContext context, int entryId, String command) {
		openEditor(context, entryId);

		// The box is seeded with the entry's display form, so ask the mod how long that is.
		int existing = context.computeOnClient(client ->
				CommandMatcher.displayForm(ProfileManager.current().byId(entryId).command).length());

		// Tab moves from the name box, which holds initial focus, to the command box beside it.
		context.getInput().pressKey(GLFW.GLFW_KEY_TAB);
		retypeField(context, existing, command);

		String stored = context.computeOnClient(client -> ProfileManager.current().byId(entryId).command);
		String expected = command.startsWith("/") ? command.substring(1) : command;
		assertTrue(expected.equals(stored),
				"typing \"" + command + "\" should store \"" + expected + "\", stored \"" + stored + "\"");

		context.clickScreenButton("Done");
		context.waitForScreen(GalleryScreen.class);
	}

	/** Opens the gallery and clicks a vault's pencil, which is how the editor is reached in play. */
	private void openEditor(ClientGameTestContext context, int entryId) {
		openGallery(context);

		TileLayout.Rect tile = tileRect(context, entryId);
		clickAt(context, tile.x() + tile.w() - EDIT_ZONE - 2 + EDIT_ZONE / 2, tile.y() + 2 + EDIT_ZONE / 2);

		context.waitForScreen(EditVaultScreen.class);
	}

	/**
	 * Leaves the gallery on screen. Idempotent on purpose: the keybind toggles, so pressing it
	 * with the gallery already up would close it instead -- and the phases below hand off to each
	 * other in both states.
	 */
	private void openGallery(ClientGameTestContext context) {
		if (context.computeOnClient(client -> client.gui.screen() instanceof GalleryScreen)) {
			return;
		}

		// The keybind is only honoured from in-world with nothing else open, so say so here
		// rather than time out on the screen that never appears.
		context.waitFor(client -> client.gui.screen() == null);

		context.getInput().pressKey(PvoClient.KEY_OPEN);
		context.waitForScreen(GalleryScreen.class);
	}

	private void closeGallery(ClientGameTestContext context) {
		context.getInput().pressKey(GLFW.GLFW_KEY_ESCAPE);
		context.waitFor(client -> client.gui.screen() == null);
	}

	/**
	 * Replaces the focused text field's contents by backspacing over them and typing.
	 *
	 * <p>Ctrl+A would be the obvious way and does not work: the client gametest API builds every
	 * synthetic key event as {@code new KeyEvent(key, 0, 0)}, with the modifier bits hardcoded to
	 * zero, so an {@code EditBox} never sees the control key that {@code holdControl()} is holding.
	 * Backspace needs no modifier and goes through the same real keyboard path.
	 *
	 * @param existingLength characters already in the field, which is seeded from the entry
	 */
	private void retypeField(ClientGameTestContext context, int existingLength, String text) {
		context.getInput().pressKey(GLFW.GLFW_KEY_END);

		for (int i = 0; i < existingLength; i++) {
			context.getInput().pressKey(GLFW.GLFW_KEY_BACKSPACE);
		}

		context.getInput().typeChars(text);
		context.waitTicks(2);
	}

	// ---------------------------------------------------------------- clicking

	/** Clicks the middle of a gallery tile, through the real cursor and the real mouse handler. */
	private void clickTile(ClientGameTestContext context, int entryId) {
		TileLayout.Rect tile = tileRect(context, entryId);
		clickAt(context, tile.x() + tile.w() / 2, tile.y() + tile.h() / 2);
	}

	private void clickPickerCell(ClientGameTestContext context, int index) {
		int left = context.computeOnClient(client ->
				(client.gui.screen().width - PICKER_COLS * PICKER_CELL) / 2);

		int col = index % PICKER_COLS;
		int row = index / PICKER_COLS;
		clickAt(context,
				left + col * PICKER_CELL + PICKER_CELL / 2,
				PICKER_GRID_TOP + row * PICKER_CELL + PICKER_CELL / 2);
	}

	/**
	 * Clicks at a point in GUI space.
	 *
	 * <p>The cursor is set in window pixels, which is what the mouse handler is fed by GLFW and
	 * what it scales back down itself -- so the GUI scale has to be undone here first.
	 */
	private void clickAt(ClientGameTestContext context, int guiX, int guiY) {
		double[] pixels = context.computeOnClient(client -> {
			Window window = client.getWindow();
			double scaleX = (double) window.getScreenWidth() / window.getGuiScaledWidth();
			double scaleY = (double) window.getScreenHeight() / window.getGuiScaledHeight();
			return new double[] { (guiX + 0.5) * scaleX, (guiY + 0.5) * scaleY };
		});

		context.getInput().setCursorPos(pixels[0], pixels[1]);
		context.getInput().pressMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	/**
	 * Where a tile is on screen right now, laid out by the same code the gallery lays it out with
	 * so a click cannot land somewhere the screen does not agree is that tile.
	 */
	private TileLayout.Rect tileRect(ClientGameTestContext context, int entryId) {
		return context.computeOnClient(client -> {
			Screen screen = client.gui.screen();
			List<Integer> favorites = new ArrayList<>();
			List<Integer> normals = new ArrayList<>();

			for (VaultEntry entry : ProfileManager.current().entries) {
				(entry.bookmarked ? favorites : normals).add(entry.id);
			}

			Collections.sort(favorites);

			// scrollY is zero: these tests never make enough vaults to scroll.
			for (TileLayout.Placed placed : TileLayout.layout(favorites, normals, screen.width, 0)) {
				if (placed.entryId() == entryId) {
					TileLayout.Rect rect = placed.rect();
					return new TileLayout.Rect(rect.x(), rect.y() + TITLE_BAR_H, rect.w(), rect.h());
				}
			}

			throw new AssertionError("no tile on screen for entry " + entryId);
		});
	}

	// ---------------------------------------------------------------- assertions

	private void screenshot(ClientGameTestContext context, String name) {
		Path path = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
		LOGGER.info("[pvo] screenshot {} -> {}", name, path);
	}

	/** The entry with {@code id} in the profile as it currently sits on disk. */
	private JsonObject diskEntry(ClientGameTestContext context, int id) {
		JsonObject entry = diskEntryOrNull(context, id);

		if (entry == null) {
			throw new AssertionError("no entry with id " + id + " in the profile on disk");
		}

		return entry;
	}

	private JsonObject diskEntryOrNull(ClientGameTestContext context, int id) {
		Path path = context.computeOnClient(client -> ProfileManager.currentPath());

		if (path == null) {
			throw new AssertionError("the mod decided the profile was not saveable in this world");
		}

		String json;

		try {
			json = Files.readString(path);
		} catch (IOException e) {
			throw new UncheckedIOException("could not read the profile the mod wrote to " + path, e);
		}

		for (var element : JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("entries")) {
			JsonObject entry = element.getAsJsonObject();

			if (entry.get("id").getAsInt() == id) {
				return entry;
			}
		}

		return null;
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
