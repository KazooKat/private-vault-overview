package com.pvo.client.gui;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Placeholder so the gallery's edit and create paths compile and can be opened. The real editor
 * -- name, command and icon fields -- lands in task 8, which replaces this class wholesale.
 *
 * <p>Deliberately does nothing but open and close: it exists to prove the wiring, not to edit
 * anything. Escape returns to the game.
 */
public class EditVaultScreen extends Screen {
	private final int entryId;

	public EditVaultScreen(int entryId) {
		super(Component.literal("Edit Vault"));
		this.entryId = entryId;
	}

	/** The vault being edited. Unused until task 8 fills this screen in. */
	public int entryId() {
		return entryId;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
