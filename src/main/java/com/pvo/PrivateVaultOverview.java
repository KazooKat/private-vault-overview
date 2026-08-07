package com.pvo;

import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PrivateVaultOverview implements ModInitializer {
	public static final String MOD_ID = "private-vault-overview";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Everything this mod does is client-side; this entrypoint exists only so the
		// jar loads without crashing on a dedicated server.
		LOGGER.info("Private Vault Overview loaded (client-side only).");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
