package com.pvo.client.gui;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Looks inside the boxes. A shulker box in a vault is a hole in the search that the player cannot
 * see into: the cell shows the box, the box shows nothing, and the diamonds they are hunting for
 * are two clicks away in a vault they would have to open. Everything here exists to close that
 * hole from stored data alone -- a packed container carries its contents in
 * {@code DataComponents.CONTAINER}, which is captured, stored and decoded along with the rest of
 * the stack, so no server is asked anything it was not already told.
 *
 * <p>Nothing here knows what a query <em>is</em>. Callers pass the same per-item test the gallery
 * uses on a cell, so an item found inside a box is judged by exactly the rule that found the ones
 * beside it.
 *
 * <p>Written against {@code DataComponents.CONTAINER} rather than against shulker boxes: that
 * component is what "this item has things in it" means to the game, so a modded backpack that
 * stores its contents the ordinary way is searched for free and no item id list has to be kept up
 * to date.
 */
public final class ContainerSearch {
	/**
	 * How far in to look. A shulker box inside a shulker box is not vanilla-obtainable, but it is a
	 * command and a creative click away, and a profile can hold whatever a server handed the player
	 * -- so the walk is recursive, and bounded so that a cycle nobody has thought of yet cannot
	 * hang a frame. Three is past anything real.
	 */
	private static final int MAX_DEPTH = 3;

	private ContainerSearch() {
	}

	/**
	 * Does anything packed inside {@code stack} answer the search?
	 *
	 * <p>Short-circuits on the first hit and allocates nothing on the way in: this is asked of every
	 * cell that failed the direct test, on every frame a query is live, so an item that is not a
	 * container at all must cost one component lookup and no more.
	 *
	 * <p>Says nothing about {@code stack} itself -- a shulker box named "shulker box" is not found
	 * by this method. {@link SearchMatcher#hit} is where the two questions are put in order.
	 */
	public static boolean anyMatch(ItemStack stack, Predicate<ItemStack> matcher) {
		return anyMatch(stack, matcher, MAX_DEPTH);
	}

	private static boolean anyMatch(ItemStack stack, Predicate<ItemStack> matcher, int depth) {
		if (depth <= 0) {
			return false;
		}

		ItemContainerContents contents = contentsOf(stack);

		if (contents == null) {
			return false;
		}

		// Tested before descending, so the common case -- a box of plain items -- never builds a
		// second level of stream at all. Empty slots are skipped by the stream itself rather than
		// by a guard in here: an empty box is mostly empty slots, and each one skipped is a stack
		// copy not made.
		return contents.nonEmptyItemCopyStream()
				.anyMatch(inner -> matcher.test(inner) || anyMatch(inner, matcher, depth - 1));
	}

	/**
	 * Every item packed inside {@code stack} that answers the search, outermost first.
	 *
	 * <p>This is what a player without a preview mod has instead of one: the gallery can only
	 * outline the box, so the hover tooltip names what is in it. Asked of one hovered cell rather
	 * than of a gallery, which is what pays for the list.
	 *
	 * <p>The stacks are fresh copies -- {@code ItemContainerContents} hands out no other kind, since
	 * what it stores are templates rather than stacks. Writing to them is harmless but pointless:
	 * nothing reads them again.
	 */
	public static List<ItemStack> matchesInside(ItemStack stack, Predicate<ItemStack> matcher) {
		List<ItemStack> found = new ArrayList<>();
		collect(stack, matcher, MAX_DEPTH, found);
		return found;
	}

	private static void collect(ItemStack stack, Predicate<ItemStack> matcher, int depth, List<ItemStack> found) {
		if (depth <= 0) {
			return;
		}

		ItemContainerContents contents = contentsOf(stack);

		if (contents == null) {
			return;
		}

		contents.nonEmptyItemCopyStream().forEach(inner -> {
			if (matcher.test(inner)) {
				found.add(inner);
			}

			// Descended into regardless of whether the box itself matched: a box that answered by
			// its own name may still hold the item the player is actually after.
			collect(inner, matcher, depth - 1, found);
		});
	}

	/**
	 * {@code stack} rewritten so that a preview mod draws the matches with a glint, or {@code stack}
	 * itself when there is nothing in it to point at.
	 *
	 * <p><strong>Why a glint and not an outline.</strong> The preview over a hovered shulker box is
	 * drawn by Tweakeroo, from its own geometry, in a mixin this mod has no part in -- see the
	 * second tooltip call in {@code GalleryScreen.extractRenderState}. Drawing a rectangle on top of
	 * it would mean hard-coding another mod's private layout and guessing every frame at whether it
	 * drew anything at all. So the highlight is put on the item instead of on the screen: the copy
	 * handed to that hook carries {@code ENCHANTMENT_GLINT_OVERRIDE} on the stacks that matched, and
	 * whichever mod renders the preview renders the glint with them, wherever it decides to put
	 * them. Nothing here depends on Tweakeroo being installed, or on which version it is.
	 *
	 * <p>The override is written on the misses too, as {@code false}. Inside a preview the player is
	 * scanning for the search result, and an enchanted pickaxe that answered nothing would otherwise
	 * shine exactly as loudly as the diamond they asked for. So while a search is running the glint
	 * means "this matched" and nothing else -- and since the peek is only rewritten when something
	 * in it did match, a box the player is merely looking at keeps its enchantments looking enchanted.
	 *
	 * <p>A copy, never the stored stack: the mini grid, the text tooltip and the profile on disk all
	 * go on showing what is really in the box.
	 */
	public static ItemStack markedForPeek(ItemStack stack, Predicate<ItemStack> matcher) {
		ItemContainerContents contents = contentsOf(stack);

		if (contents == null) {
			return stack;
		}

		// Every slot, empties included and in slot order -- which is what allItemsCopyStream is and
		// nonEmptyItemCopyStream is not -- so the rebuilt component puts each item back where the
		// player saw it rather than sliding them all to the front of the box.
		List<ItemStack> slots = contents.allItemsCopyStream().toList();
		List<ItemStack> marked = new ArrayList<>(slots.size());
		boolean anyMatched = false;

		for (ItemStack inner : slots) {
			if (inner.isEmpty()) {
				marked.add(inner);
				continue;
			}

			// A box inside the box is marked for what is in it: the preview shows one level, so a
			// nested container is the only handle the player has on a match below it.
			boolean matched = matcher.test(inner) || anyMatch(inner, matcher, MAX_DEPTH - 1);

			// Written straight onto inner: the slot stream already handed us a copy, and the stored
			// template it was copied from is untouched by anything done to it here.
			inner.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, matched);
			marked.add(inner);
			anyMatched |= matched;
		}

		// Nothing matched: hand back the original rather than a copy that differs from it only by
		// having quietly switched somebody's enchantment glint off.
		if (!anyMatched) {
			return stack;
		}

		ItemStack out = stack.copy();
		out.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(marked));
		return out;
	}

	/**
	 * The packed contents of {@code stack}, or null when it holds none -- which is the answer for
	 * very nearly every stack in a vault, and the reason this is one map lookup and no allocation.
	 *
	 * <p>{@code ItemContainerContents.EMPTY} is folded into null as well: an empty shulker box is
	 * not a container worth walking into, and every caller would have to spell out the same check.
	 */
	private static ItemContainerContents contentsOf(ItemStack stack) {
		ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
		return contents == null || contents == ItemContainerContents.EMPTY ? null : contents;
	}
}
