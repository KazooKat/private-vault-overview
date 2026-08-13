# Searching inside shulker boxes — Design

One feature, three visible parts. Client-side, no data format change, no new dependency and no
mixin.

## Problem

A shulker box in a vault is a hole in the search. The cell shows a box, the box shows nothing, and
the diamonds the player is hunting are two clicks away inside a vault they would have to open —
which is the exact thing this mod exists to avoid.

## 1. The search descends into packed containers

A packed container carries its contents in `DataComponents.CONTAINER`, which is part of the stack,
so it is captured, encoded, stored and decoded along with everything else already. Nothing new is
asked of the server, and no capture-path change was needed: the gametest's shulker box round-trips
through `ItemStack.OPTIONAL_CODEC` untouched.

`ContainerSearch` (client, Minecraft types) walks that component. It knows nothing about queries —
callers hand it the same per-item predicate the gallery uses on a cell, so an item found inside a
box is judged by the rule that found the ones beside it. Written against the component rather than
against shulker box item ids, so any item that stores contents the ordinary way is searched for
free.

Depth is bounded at 3. A box in a box is not vanilla-obtainable but is one command away, and an
unbounded walk over data a server handed the player is a frame hang waiting to happen.

## 2. The verdict, and where it is decided

`SearchMatcher.Hit` — `DIRECT` / `INSIDE` / `MISS` / `NONE` — with the precedence in
`SearchMatcher.hit(query, self, inside)`, on the bare-JVM side of the line so it is unit tested:

- The item's own match wins. A shulker box of diamonds is `INSIDE` for "diamond" and `DIRECT` for
  "shulker": "the thing you asked for is here" beats "it is in this box".
- Both tests are `BooleanSupplier`s, asked in that order, so the walk into a container never runs
  for a cell the cheap test already answered. The laziness is asserted, not assumed — it runs per
  cell per frame across a full gallery.
- An inactive query is `NONE`, not `MISS`, which is the same pairing `isActive` already carries: a
  query that dims nothing must be exactly a query that matches everything.

`GalleryScreen` draws `DIRECT` in the existing gold and `INSIDE` in aqua (`0xFF55FFFF`). Two colours
because they say different things, and a player scanning a gallery should not have to hover to find
out which they are looking at. The whole block stays behind the existing `searching` gate, so an
empty search box costs nothing at all.

## 3. The Tweakeroo peek

**The constraint.** The preview over a hovered shulker box is drawn by Tweakeroo, from its own
geometry, through the malilib TAIL injection on
`GuiGraphicsExtractor.setTooltipForNextFrame(Font, ItemStack, int, int)` that v1.2 arranged to fire
(see `2026-08-07-pvo-v12-design.md`). Drawing a highlight on top of it would mean hard-coding
another mod's private layout, guessing every frame at whether it drew anything, and re-guessing on
its every release.

**The mechanism.** Put the highlight on the item instead of on the screen. The stack handed to that
hook is a copy whose contents carry `ENCHANTMENT_GLINT_OVERRIDE`: `true` on the matches, `false` on
the rest. Whichever mod renders the preview renders the glint with them, wherever it decides to put
them. Nothing in this mod depends on Tweakeroo being installed or on which version it is, and the
same mark works for any other preview mod that reads the same hook.

- The copy goes only to the hook. The mini grid, the text tooltip and the profile on disk all keep
  using the stored stack, so nothing the mod itself draws or writes is affected.
- `false` on the misses is deliberate: inside a preview the player is scanning for the search
  result, and an enchanted pickaxe that answered nothing would otherwise shine as loudly as the
  diamond they asked for. While a search is running, in a preview, the glint means "matched".
- A box with no match in it is handed the original stack, so an enchanted item in a box the player
  is merely looking at keeps its glint.
- A nested box is marked for what is in it: the preview shows one level, so the box is the only
  handle the player has on a match below it.

## 4. Without a preview mod

An aqua cell that will not say what is in it is barely better than not having looked, and most
players have no Tweakeroo. So the hover tooltip gains a `Matches inside:` heading and the matching
stacks by name and count — five, then an exact total. Built in `countedTooltip`, which already owns
the tooltip the gallery shows, and only while a query is live.

## Testing

- `SearchMatcherTest`: the precedence, the `NONE`/`MISS` split, and both laziness guarantees
  (nothing asked without a query; no walk after a direct hit). 14 tests, bare JVM.
- Gametest: the test container gains a shulker box holding a gold ingot and redstone, items no other
  slot holds. The capture phase asserts the box and its contents land on disk; the search phase
  types "gold" — answered by the container's own golden apple *and* by the ingot inside the box, so
  one query exercises both verdicts — screenshots it as `gallery-search-shulker`, and asserts the
  `INSIDE` verdict and the marked peek stack slot for slot.
- Not covered: what Tweakeroo draws with the marked stack. That half is Tweakeroo's, and is
  confirmed by hand. This mod's half — the stack it hands over — is asserted headlessly, which is
  the payoff of marking the item instead of the screen.

## 26.2 names relied on

Written without a compiler to hand; every one of these is a name to confirm on the first build.

- `DataComponents.CONTAINER` → `ItemContainerContents` (already named in the v1.2 design as what
  Tweakeroo keys its preview off, so this one is on firm ground).
- `ItemContainerContents.stream()` — **every slot, empties included, in slot order**. The marked
  copy is rebuilt from it, so if it turned out to yield only the non-empty stacks the preview would
  show a box's items slid to the front. `nonEmptyItems()` is the fallback for the read-only walks,
  but the rebuild needs the full list.
- `ItemContainerContents.fromItems(List<ItemStack>)`, `ItemContainerContents.EMPTY`.
- `DataComponents.ENCHANTMENT_GLINT_OVERRIDE` (`Boolean`).
