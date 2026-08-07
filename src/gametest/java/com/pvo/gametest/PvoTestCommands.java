package com.pvo.gametest;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The server half of the capture test. Stands in for the vault plugin this mod is really written
 * against: something that answers a command by opening a container full of the player's things.
 *
 * <p>This is the only part of the capture pipeline the test simulates. Everything on the client
 * -- noticing the outgoing command, arming, claiming the container screen that answers it,
 * snapshotting it and committing -- is the mod's own shipped code, reached the same way a real
 * server would reach it. What a real plugin does differently is decide <em>which</em> container to
 * open; the packets it sends to do so are the same ones this produces.
 */
public class PvoTestCommands implements ModInitializer {
	/** A double chest is 54; three rows is the ordinary vault shape and enough to prove rows work. */
	private static final int CONTAINER_SLOTS = 27;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			// Answers with a container, like the real plugin does.
			dispatcher.register(Commands.literal("pvtest").executes(context -> {
				ServerPlayer player = context.getSource().getPlayerOrException();
				openTestContainer(player);
				return 1;
			}));

			// Succeeds and opens nothing. This is what leaves an arm hanging with no screen to
			// claim, which is the state the "press E while armed" guard has to survive.
			dispatcher.register(Commands.literal("pvtestempty").executes(context -> 1));
		});
	}

	private static void openTestContainer(ServerPlayer player) {
		SimpleContainer container = new SimpleContainer(CONTAINER_SLOTS);

		// Spread across three rows on purpose: the committed entry's `rows` is derived from the
		// slot count, and items in the last row prove the whole container was read, not just row 1.
		container.setItem(0, new ItemStack(Items.DIAMOND, 5));
		container.setItem(1, new ItemStack(Items.IRON_INGOT, 12));
		container.setItem(4, new ItemStack(Items.GOLDEN_APPLE, 3));
		container.setItem(13, new ItemStack(Items.NETHERITE_INGOT, 2));
		container.setItem(22, new ItemStack(Items.ENDER_PEARL, 16));
		container.setItem(26, new ItemStack(Items.EMERALD, 7));

		player.openMenu(new SimpleMenuProvider(
				(containerId, inventory, opener) -> ChestMenu.threeRows(containerId, inventory, container),
				Component.literal("Test Vault")));
	}
}
