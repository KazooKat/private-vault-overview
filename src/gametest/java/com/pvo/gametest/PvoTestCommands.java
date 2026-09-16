package com.pvo.gametest;

import com.mojang.brigadier.arguments.IntegerArgumentType;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;

import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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

	/** One row, so an ender capture is told apart from a vault's by its slot count alone. */
	private static final int ENDER_SLOTS = 9;

	/** A shulker box's own capacity, which is what its container component is sized to. */
	private static final int SHULKER_SLOTS = 27;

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

			// The shape the mod's auto-add is written against: the profile's command base and a
			// vault number. Registered under the real default base rather than a "pvtest" spelling
			// so the test types the command a player would -- auto-add rebuilds the tile's command
			// from the parsed number, and a base that only the test knows would prove less.
			dispatcher.register(Commands.literal("pv")
					.then(Commands.argument("number", IntegerArgumentType.integer(1))
							.executes(context -> {
								openTestContainer(context.getSource().getPlayerOrException());
								return 1;
							})));

			// Stands in for the server's own ender chest command, which the pinned tile claims by
			// alias whatever that tile is configured with.
			dispatcher.register(Commands.literal("ec").executes(context -> {
				openEnderContainer(context.getSource().getPlayerOrException());
				return 1;
			}));
		});
	}

	private static void openTestContainer(ServerPlayer player) {
		SimpleContainer container = new SimpleContainer(CONTAINER_SLOTS);

		// Spread across three rows on purpose: the committed entry's `rows` is derived from the
		// slot count, and items in the last row prove the whole container was read, not just row 1.
		container.setItem(0, new ItemStack(Items.DIAMOND, 5));
		container.setItem(1, new ItemStack(Items.IRON_INGOT, 12));
		container.setItem(4, new ItemStack(Items.GOLDEN_APPLE, 3));
		container.setItem(8, packedShulkerBox());
		container.setItem(13, new ItemStack(Items.NETHERITE_INGOT, 2));
		// Enchanted, so a vault holds the one kind of stack the gallery refuses to draw with its
		// glint. Iron rather than diamond or gold: the search phases query both of those words.
		container.setItem(17, enchantedPickaxe(player));
		container.setItem(22, new ItemStack(Items.ENDER_PEARL, 16));
		container.setItem(26, new ItemStack(Items.EMERALD, 7));

		player.openMenu(new SimpleMenuProvider(
				(containerId, inventory, opener) -> ChestMenu.threeRows(containerId, inventory, container),
				Component.literal("Test Vault")));
	}

	/**
	 * A shulker box with things in it, so a vault holds the case the search has to look inside.
	 *
	 * <p>Its contents are deliberately items no other slot in the container holds: a query that
	 * finds the gold ingot can only have found it by walking into this box, and a query that finds
	 * the redstone the same. The empty slots between them are as much of the point -- the stored
	 * component has to come back with its slots where they were, not with the two items slid to the
	 * front, or the preview a player is shown is not the box they own.
	 *
	 * <p>Sent as an ordinary container component, which is how the game itself packs a shulker box:
	 * nothing about the capture path is special-cased for this, and the client decodes it with the
	 * same stack codec it decodes the diamonds beside it with.
	 */
	private static ItemStack enchantedPickaxe(ServerPlayer player) {
		ItemStack pick = new ItemStack(Items.IRON_PICKAXE);
		pick.enchant(player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY), 1);
		return pick;
	}

	private static ItemStack packedShulkerBox() {
		List<ItemStack> packed = new ArrayList<>(Collections.nCopies(SHULKER_SLOTS, ItemStack.EMPTY));
		packed.set(0, new ItemStack(Items.GOLD_INGOT, 32));
		packed.set(5, new ItemStack(Items.REDSTONE, 8));

		ItemStack box = new ItemStack(Items.SHULKER_BOX);
		box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(packed));
		return box;
	}

	/**
	 * A one-row container standing in for the ender chest.
	 *
	 * <p>Deliberately a different shape and a different fill from {@link #openTestContainer}: the
	 * pinned tile's capture is asserted on its slot count and its items, so a commit that landed on
	 * the wrong tile -- or a vault's capture that landed on the pinned one -- cannot pass by looking
	 * like the other.
	 *
	 * <p>Built through the {@code ChestMenu} constructor rather than {@code oneRow}, which has no
	 * overload taking a container of our own to fill.
	 */
	private static void openEnderContainer(ServerPlayer player) {
		SimpleContainer container = new SimpleContainer(ENDER_SLOTS);
		container.setItem(0, new ItemStack(Items.OBSIDIAN, 9));
		container.setItem(8, new ItemStack(Items.ENDER_EYE, 4));

		player.openMenu(new SimpleMenuProvider(
				(containerId, inventory, opener) ->
						new ChestMenu(MenuType.GENERIC_9x1, containerId, inventory, container, 1),
				Component.literal("Test Ender")));
	}
}
