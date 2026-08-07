package com.pvo.client.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * Converts captured {@link ItemStack}s to and from the JSON stored in {@link VaultEntry#contents}.
 *
 * <p>Unlike the rest of this package these helpers touch Minecraft types and, worse, need live
 * registries: data components are serialized by registry id, so encoding and decoding are only
 * possible while a level is loaded. Call {@link #registriesAvailable()} before either direction.
 */
public final class ItemCodecs {
	/**
	 * {@code OPTIONAL_CODEC} is the only 26.2 JSON codec that survives an empty stack -- plain
	 * {@code CODEC} rejects a count of 0 and an id of {@code minecraft:air}. Captured containers
	 * are mostly empty slots, and slot index has to stay meaningful, so empties must round-trip.
	 */
	private static final Codec<List<ItemStack>> LIST_CODEC = ItemStack.OPTIONAL_CODEC.listOf();

	private ItemCodecs() {
	}

	/** Whether a level is loaded, and therefore whether the codecs below can run at all. */
	public static boolean registriesAvailable() {
		return Minecraft.getInstance().level != null;
	}

	/**
	 * Encodes {@code stacks} into the array shape stored in a profile, one element per slot.
	 *
	 * @throws IllegalStateException if no level is loaded, or if a stack cannot be encoded.
	 */
	public static JsonArray encodeStacks(List<ItemStack> stacks) {
		JsonElement json = LIST_CODEC.encodeStart(ops(), stacks)
				.getOrThrow(msg -> new IllegalStateException("Failed to encode vault contents: " + msg));
		return json.getAsJsonArray();
	}

	/**
	 * Decodes a stored contents array, one element per slot.
	 *
	 * <p>Deliberately lenient: each element is parsed on its own, and anything that fails becomes
	 * an "Unknown item" barrier rather than aborting the whole vault. A profile written on another
	 * Minecraft version, or referencing a mod that is no longer installed, will contain items this
	 * client cannot resolve, and losing one of them must not cost the player the other 53. The
	 * returned list always has the same length as {@code arr}, so slot indices stay aligned.
	 *
	 * @param arr the stored array; {@code null} (a vault that has never been seen) yields an empty list.
	 * @throws IllegalStateException if no level is loaded.
	 */
	public static List<ItemStack> decodeStacks(JsonArray arr) {
		if (arr == null) {
			return new ArrayList<>();
		}

		RegistryOps<JsonElement> ops = ops();
		List<ItemStack> stacks = new ArrayList<>(arr.size());
		for (JsonElement element : arr) {
			stacks.add(ItemStack.OPTIONAL_CODEC.parse(ops, element)
					.result()
					.orElseGet(ItemCodecs::unknownItem));
		}
		return stacks;
	}

	/** Stand-in for a slot this client cannot resolve, so the slot still occupies its place. */
	private static ItemStack unknownItem() {
		ItemStack stack = new ItemStack(Items.BARRIER);
		stack.set(DataComponents.CUSTOM_NAME, Component.literal("Unknown item"));
		return stack;
	}

	/**
	 * Registry-aware ops. Bare {@code JsonOps.INSTANCE} is not enough: registry-backed data
	 * components fail with "Not a registry ops".
	 */
	private static RegistryOps<JsonElement> ops() {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null) {
			throw new IllegalStateException("No client level; item registries unavailable");
		}
		return level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
	}
}
