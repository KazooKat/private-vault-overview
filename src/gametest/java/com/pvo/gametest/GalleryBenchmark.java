package com.pvo.gametest;

import com.mojang.blaze3d.platform.Window;
import com.pvo.client.data.ItemCodecs;
import com.pvo.client.data.ProfileManager;
import com.pvo.client.data.ProfileStore;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;
import com.pvo.client.gui.GalleryScreen;
import com.pvo.client.gui.SearchMatcher;
import com.pvo.client.gui.TileLayout;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Times the gallery's per-frame work on a large profile. Not a test: it asserts nothing and does
 * nothing at all unless the {@code PVO_BENCH} environment variable is set, so an ordinary
 * {@code runClientGameTest} pays for one {@code getenv} and no more.
 *
 * <p>What is timed is {@link GalleryScreen#extractRenderState} alone -- the CPU side of a frame,
 * where everything this mod does per frame happens. The GPU half runs afterwards and is the game's,
 * so it is left out, which also keeps the numbers meaningful under a software renderer.
 *
 * <p>The profile is a storage player's: {@link #VAULTS} double-chest vaults, every slot but a few
 * filled, every sixth slot a full shulker box. One box per vault holds a nautilus shell, so the
 * query {@code "nautilus"} keeps every vault on screen while nearly every cell misses -- the case
 * where a search costs the most, since a missed box is walked all the way through.
 *
 * <p>Run with {@code PVO_BENCH=1 ./gradlew runClientGameTest} and read the {@code BENCH} lines.
 */
public class GalleryBenchmark implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("pvo-bench");

	private static final int VAULTS = 300;
	private static final int SLOTS = 54;
	private static final int BOX_SLOTS = 27;
	private static final int WARMUP_FRAMES = 200;
	private static final int MEASURED_FRAMES = 300;

	private static final Item[] LOOSE = {
		Items.DIAMOND, Items.IRON_INGOT, Items.GOLD_INGOT, Items.EMERALD, Items.REDSTONE, Items.LAPIS_LAZULI,
		Items.OAK_LOG, Items.SPRUCE_PLANKS, Items.STONE, Items.GLASS, Items.TORCH, Items.BREAD,
		Items.ENDER_PEARL, Items.BONE, Items.STRING, Items.GUNPOWDER, Items.SLIME_BALL, Items.ARROW,
	};

	private static final Item[] PACKED = {
		Items.COBBLESTONE, Items.DIRT, Items.SAND, Items.GRAVEL, Items.DEEPSLATE, Items.ANDESITE,
		Items.GRANITE, Items.DIORITE, Items.TUFF, Items.NETHERRACK, Items.BASALT, Items.BLACKSTONE,
	};

	/** Nanoseconds per timed frame, appended on the client thread and read back between phases. */
	private static final List<Long> SAMPLES = new ArrayList<>();

	/**
	 * Nanoseconds from one gallery frame's start to the next: the whole frame, the render pass that
	 * turns the extracted state into draw calls included. A change that makes extraction cheaper by
	 * making drawing dearer shows up here and not in {@link #SAMPLES}.
	 */
	private static final List<Long> FRAMES = new ArrayList<>();

	private static long lastStart;

	/** The previous frame's GUI draw calls and meshed elements, from {@link DrawStats}. */
	private static final List<Integer> DRAWS = new ArrayList<>();
	private static final List<Integer> ELEMENTS = new ArrayList<>();

	/** The gallery itself, with its frame timed. Everything else about it is the shipped screen. */
	private static final class TimedGallery extends GalleryScreen {
		@Override
		public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
			long t0 = System.nanoTime();

			if (lastStart != 0) {
				FRAMES.add(t0 - lastStart);
				DRAWS.add(DrawStats.lastDraws());
				ELEMENTS.add(DrawStats.lastElements());
			}

			lastStart = t0;
			super.extractRenderState(g, mouseX, mouseY, a);
			SAMPLES.add(System.nanoTime() - t0);
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		if (System.getenv("PVO_BENCH") == null) {
			return;
		}

		try (TestSingleplayerContext singleplayer = context.worldBuilder().setUseConsistentSettings(true).create()) {
			singleplayer.getConnection().waitForChunksRender();

			context.runOnClient(client -> client.options.guiScale().set(2));
			context.getInput().resizeWindow(1920, 1080);
			context.waitTicks(5);

			context.runOnClient(GalleryBenchmark::seedProfile);

			context.setScreen(TimedGallery::new);
			context.waitForScreen(TimedGallery.class);
			describeWindow(context);

			// Over a shulker box in the first bookmarked tile, so the hovered tile, its sprites,
			// the tooltip and the peek hook are all part of every frame, as they are while a
			// player is looking at the gallery.
			hoverFirstTile(context);

			measure(context, "idle");

			// The same frame without the sprites outside the hovered tile: what is left is the
			// mod's own work plus the flat quads, so the gap between the two is the sprites' cost.
			context.runOnClient(client -> ProfileManager.current().spritesHoveredOnly = true);
			measure(context, "idle-sprites-hovered");
			context.runOnClient(client -> ProfileManager.current().spritesHoveredOnly = false);

			setQuery(context, "nautilus");
			measure(context, "search-mostly-miss");

			setQuery(context, "cobble");
			measure(context, "search-mostly-inside");

			setQuery(context, "");
			context.runOnClient(client -> {
				ProfileManager.current().setCustomSort(true);
				ProfileManager.current().sortLocked = false;
			});
			measureDrag(context);

			if (System.getenv("PVO_BENCH_SHOTS") != null) {
				captureForComparison(context);
			}

			// Steady frames only: the verdict check and the one-off costs below are skipped.
			if (System.getenv("PVO_BENCH_STEADY") != null) {
				return;
			}

			verifySearchVerdicts(context, "nautilus", "cobble", "  Cobble ", "DIAMOND", "shulker", "trident",
					"spare", "stick", "ely", "gold", "pickaxe", "e");

			// One-off costs last, so a profile of the run can bucket them apart from the steady
			// frames above: the hitches a player feels once, on a save, a join, an open or a key.
			measureSave(context);
			measureJoin(context);
			measureColdOpen(context, "open-right-after-join", 0);
			measureKeystrokes(context, "", "d", "di", "dia", "diam", "dia", "di");

			// "ely" and longer match nothing anywhere, so each of those keystrokes walks every cell
			// of every vault and every box inside them: the worst a search can cost.
			measureKeystrokes(context, "", "e", "el", "ely", "elyt", "elytr", "elytra");

			// What a player usually meets: a gallery opened a little while after joining.
			measureJoinOnce(context);
			measureColdOpen(context, "open-10s-after-join", 200);

			// And the first letters typed into that fresh gallery, which find every vault decoded
			// but nothing yet read for the search.
			measureKeystrokes(context, "fresh ", "e", "el", "ely");
		}
	}

	private static void seedProfile(Minecraft client) {
		Holder<Enchantment> efficiency = client.level.registryAccess()
				.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.EFFICIENCY);

		VaultProfile profile = ProfileManager.current();
		profile.entries.clear();

		for (int v = 0; v < VAULTS; v++) {
			VaultEntry e = profile.createNext();
			e.rows = SLOTS / 9;
			e.bookmarked = v < 12;
			e.contents = ItemCodecs.encodeStacks(vaultContents(v, efficiency));
		}

		LOGGER.info("BENCH seeded {} vaults", profile.entries.size());
	}

	private static List<ItemStack> vaultContents(int v, Holder<Enchantment> efficiency) {
		List<ItemStack> slots = new ArrayList<>(SLOTS);

		for (int s = 0; s < SLOTS; s++) {
			if ((s + v) % 13 == 0) {
				slots.add(ItemStack.EMPTY);
			} else if (s == 6 && v % 5 == 0) {
				slots.add(nestedBox());
			} else if (s % 6 == 0) {
				slots.add(packedBox(v, s, s == 0));
			} else if (s % 11 == 5) {
				ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
				pick.enchant(efficiency, 3);
				slots.add(pick);
			} else {
				slots.add(new ItemStack(LOOSE[(s * 7 + v) % LOOSE.length], 1 + (s * 5 + v) % 64));
			}
		}

		return slots;
	}

	private static ItemStack packedBox(int v, int s, boolean withShell) {
		List<ItemStack> packed = new ArrayList<>(BOX_SLOTS);

		for (int i = 0; i < BOX_SLOTS; i++) {
			packed.add(new ItemStack(PACKED[(i + s + v) % PACKED.length], 64));
		}

		if (withShell) {
			packed.set(BOX_SLOTS - 1, new ItemStack(Items.NAUTILUS_SHELL, 3));
		}

		ItemStack box = new ItemStack(Items.SHULKER_BOX);
		box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(packed));
		return box;
	}

	/**
	 * A box holding a renamed box holding a trident: the trident is the one thing in the profile
	 * only a depth-2 walk finds, and "spare" the one only a packed item's custom name answers.
	 */
	private static ItemStack nestedBox() {
		ItemStack inner = new ItemStack(Items.SHULKER_BOX);
		inner.set(DataComponents.CUSTOM_NAME, Component.literal("Spare Box"));
		inner.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.TRIDENT))));

		ItemStack outer = new ItemStack(Items.SHULKER_BOX);
		outer.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.STICK, 9), inner)));
		return outer;
	}

	private static void describeWindow(ClientGameTestContext context) {
		String described = context.computeOnClient(client -> {
			Window w = client.getWindow();
			int scaledW = w.getGuiScaledWidth();
			int scaledH = w.getGuiScaledHeight();
			int cols = TileLayout.columns(scaledW);
			int rows = (scaledH - 20) / (TileLayout.TILE_H + TileLayout.GAP) + 1;
			return scaledW + "x" + scaledH + " gui, ~" + cols * rows + " tiles in view";
		});
		LOGGER.info("BENCH window {}", described);
	}

	/** Slot 30 of the first bookmarked tile: row 3, column 3, which {@link #vaultContents} packs. */
	private static void hoverFirstTile(ClientGameTestContext context) {
		double[] pixels = context.computeOnClient(client -> {
			Window w = client.getWindow();
			double scale = (double) w.getScreenWidth() / w.getGuiScaledWidth();
			int guiX = TileLayout.GAP + TileLayout.GRID_X + 3 * TileLayout.CELL + TileLayout.CELL / 2;
			int guiY = 20 + TileLayout.SECTION_LABEL_H + TileLayout.GRID_Y + 3 * TileLayout.CELL + TileLayout.CELL / 2;
			return new double[] { guiX * scale, guiY * scale };
		});
		context.getInput().setCursorPos(pixels[0], pixels[1]);
		context.waitTicks(2);
	}

	private static void setQuery(ClientGameTestContext context, String query) {
		context.runOnClient(client -> {
			for (GuiEventListener child : client.gui.screen().children()) {
				if (child instanceof EditBox box) {
					box.setValue(query);
				}
			}
		});
		context.waitTicks(2);
	}

	private static void measure(ClientGameTestContext context, String label) {
		context.waitTicks(WARMUP_FRAMES);
		context.runOnClient(client -> {
			SAMPLES.clear();
			FRAMES.clear();
			DRAWS.clear();
			ELEMENTS.clear();
		});
		context.waitTicks(MEASURED_FRAMES);
		report(context, label);
	}

	/**
	 * A tile held mid-drag: the frames where the insertion bar asks the layout where the cursor would
	 * drop. Pressed on the first bookmarked tile and carried down and right, past the slop circle.
	 */
	private static void measureDrag(ClientGameTestContext context) {
		double[] at = context.computeOnClient(client -> {
			Window w = client.getWindow();
			double scale = (double) w.getScreenWidth() / w.getGuiScaledWidth();
			return new double[] { (TileLayout.GAP + 40) * scale, (20 + TileLayout.SECTION_LABEL_H + 40) * scale, scale };
		});

		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(2);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);

		for (int step = 1; step <= 6; step++) {
			context.getInput().setCursorPos(at[0] + step * 10 * at[2], at[1] + step * 30 * at[2]);
			context.waitTicks(1);
		}

		measure(context, "drag");
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
	}

	/**
	 * Every cell's search verdict as the gallery gives it, against the same verdict worked out the
	 * way the gallery did before its search was cached and indexed: names read off the stack every
	 * time, and boxes walked through fresh copies -- the old code, copied here verbatim. Fails the
	 * run on any difference, since a faster search that answers differently is a broken one.
	 */
	private static void verifySearchVerdicts(ClientGameTestContext context, String... queries) {
		long[] counts = new long[2];

		for (String query : queries) {
			setQuery(context, query);
			context.runOnClient(client -> {
				GalleryScreen screen = (GalleryScreen) client.gui.screen();
				java.lang.reflect.Method cellHit;

				try {
					cellHit = GalleryScreen.class.getDeclaredMethod("cellHit", ItemStack.class);
					cellHit.setAccessible(true);
				} catch (ReflectiveOperationException e) {
					throw new IllegalStateException(e);
				}

				VaultProfile profile = ProfileManager.current();
				List<VaultEntry> all = new ArrayList<>(profile.entries);
				all.add(profile.enderChestEntry());

				for (VaultEntry e : all) {
					for (ItemStack stack : ProfileManager.decodedContents(e)) {
						if (stack.isEmpty()) {
							continue;
						}

						SearchMatcher.Hit expected = SearchMatcher.hit(query,
								() -> referenceMatches(query, stack),
								() -> referenceAnyMatch(stack, inner -> referenceMatches(query, inner), 3));
						Object actual;

						try {
							actual = cellHit.invoke(screen, stack);
						} catch (ReflectiveOperationException ex) {
							throw new IllegalStateException(ex);
						}

						counts[0]++;

						if (actual != expected) {
							counts[1]++;
							LOGGER.error("BENCH verdict mismatch for '{}' on {}: expected {}, got {}",
									query, stack, expected, actual);
						}
					}
				}
			});
		}

		LOGGER.info("BENCH verdicts checked={} mismatches={}", counts[0], counts[1]);

		if (counts[1] > 0) {
			throw new AssertionError(counts[1] + " search verdicts differ from the reference");
		}

		setQuery(context, "");
	}

	/** GalleryScreen.matchesQuery as it was: the registry path and the name, read off the stack. */
	private static boolean referenceMatches(String query, ItemStack stack) {
		return SearchMatcher.matches(query, BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath(),
				stack.getHoverName().getString());
	}

	/** ContainerSearch.anyMatch as it was, walking fresh copies out of each box. */
	private static boolean referenceAnyMatch(ItemStack stack, java.util.function.Predicate<ItemStack> matcher, int depth) {
		if (depth <= 0) {
			return false;
		}

		ItemContainerContents contents = stack.get(DataComponents.CONTAINER);

		if (contents == null || contents == ItemContainerContents.EMPTY) {
			return false;
		}

		return contents.nonEmptyItemCopyStream()
				.anyMatch(inner -> matcher.test(inner) || referenceAnyMatch(inner, matcher, depth - 1));
	}

	/**
	 * Screenshots of the gallery in every drawing state worth comparing, each with a {@code .rects}
	 * file beside it listing the window-pixel rectangles of the tiles on screen. Tile bodies are
	 * opaque, so the pixels inside those rectangles are the gallery's alone; the blurred world
	 * around them is not, and moves between runs. Comparing two runs inside the rectangles is a
	 * pixel-exact test of a drawing change.
	 */
	private static void captureForComparison(ClientGameTestContext context) {
		setQuery(context, "");
		context.runOnClient(client -> {
			ProfileManager.current().setCustomSort(false);
			ProfileManager.current().showStackNumbers = false;
		});
		context.setScreen(TimedGallery::new);
		context.waitForScreen(TimedGallery.class);
		hoverFirstTile(context);

		shot(context, "cmp-idle");

		context.runOnClient(client -> ProfileManager.current().showStackNumbers = true);
		shot(context, "cmp-counts");

		setQuery(context, "cobble");
		shot(context, "cmp-search-inside");

		setQuery(context, "pickaxe");
		shot(context, "cmp-search-direct");
		setQuery(context, "");

		context.runOnClient(client -> ProfileManager.current().spritesHoveredOnly = true);
		shot(context, "cmp-sprites-hovered");
		context.runOnClient(client -> ProfileManager.current().spritesHoveredOnly = false);

		context.runOnClient(client -> ProfileManager.current().flatGrid = true);
		shot(context, "cmp-flat");
		context.runOnClient(client -> ProfileManager.current().flatGrid = false);

		context.runOnClient(client -> ProfileManager.current().tileCell = VaultProfile.TILE_CELL_LARGE);
		shot(context, "cmp-large");
		context.runOnClient(client -> ProfileManager.current().tileCell = VaultProfile.TILE_CELL_SMALL);

		for (int i = 0; i < 200; i++) {
			context.getInput().scroll(-1);
		}

		shot(context, "cmp-bottom");

		for (int i = 0; i < 200; i++) {
			context.getInput().scroll(1);
		}

		context.runOnClient(client -> {
			ProfileManager.current().showStackNumbers = false;
			ProfileManager.current().setCustomSort(true);
			ProfileManager.current().sortLocked = false;
		});
		double[] at = context.computeOnClient(client -> {
			Window w = client.getWindow();
			double scale = (double) w.getScreenWidth() / w.getGuiScaledWidth();
			return new double[] { (TileLayout.GAP + 40) * scale, (20 + TileLayout.SECTION_LABEL_H + 40) * scale, scale };
		});
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(2);
		context.getInput().holdMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);

		for (int step = 1; step <= 6; step++) {
			context.getInput().setCursorPos(at[0] + step * 10 * at[2], at[1] + step * 30 * at[2]);
			context.waitTicks(1);
		}

		shot(context, "cmp-drag");
		// Back where it was picked up, so the release drops it in its own slot.
		context.getInput().setCursorPos(at[0], at[1]);
		context.waitTicks(1);
		context.getInput().releaseMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT);
		context.waitTicks(2);
		context.runOnClient(client -> ProfileManager.current().setCustomSort(false));
		hoverFirstTile(context);
	}

	/** One comparison screenshot and its tile rectangles; see {@link #captureForComparison}. */
	private static void shot(ClientGameTestContext context, String name) {
		context.waitTicks(3);
		java.nio.file.Path png = context.takeScreenshot(
				net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions.of(name).disableCounterPrefix());

		String rects = context.computeOnClient(client -> {
			GalleryScreen screen = (GalleryScreen) client.gui.screen();
			Window w = client.getWindow();
			double scale = (double) w.getScreenWidth() / w.getGuiScaledWidth();
			StringBuilder out = new StringBuilder();

			try {
				java.lang.reflect.Method metrics = GalleryScreen.class.getDeclaredMethod("metrics");
				java.lang.reflect.Method ender = GalleryScreen.class.getDeclaredMethod("enderId");
				java.lang.reflect.Method favs = GalleryScreen.class.getDeclaredMethod("favoriteIds");
				java.lang.reflect.Method norms = GalleryScreen.class.getDeclaredMethod("normalIds");
				java.lang.reflect.Field scroll = GalleryScreen.class.getDeclaredField("scrollY");

				for (java.lang.reflect.AccessibleObject o : List.of(metrics, ender, favs, norms, scroll)) {
					o.setAccessible(true);
				}

				TileLayout.Metrics m = (TileLayout.Metrics) metrics.invoke(null);
				@SuppressWarnings("unchecked")
				List<TileLayout.Placed> placed = m.layout((Integer) ender.invoke(screen),
						(List<Integer>) favs.invoke(screen), (List<Integer>) norms.invoke(screen),
						screen.width, scroll.getInt(screen));

				for (TileLayout.Placed p : placed) {
					TileLayout.Rect r = p.rect();
					// Below the title bar only: the tiles are scissored beneath it.
					int y0 = Math.max(r.y() + 20, 20);
					int y1 = Math.min(r.y() + 20 + r.h(), screen.height);

					if (y1 > y0) {
						out.append((int) Math.round(r.x() * scale)).append(' ')
								.append((int) Math.round(y0 * scale)).append(' ')
								.append((int) Math.round((r.x() + r.w()) * scale)).append(' ')
								.append((int) Math.round(y1 * scale)).append('\n');
					}
				}
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(e);
			}

			return out.toString();
		});

		try {
			java.nio.file.Files.writeString(png.resolveSibling(name + ".rects"), rects);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	/** Repeats of each one-off, so the first (cold JIT) and the settled cost are both visible. */
	private static final int ONE_OFF_REPEATS = 3;

	/**
	 * A save as {@link ProfileManager#saveCurrent} does it, in its two halves: the snapshot taken on
	 * the render thread, and the serialise-and-write that runs on the saver thread. Both are run on
	 * the client thread here, only so they can be timed apart.
	 */
	private static void measureSave(ClientGameTestContext context) {
		context.waitTicks(2);

		for (int i = 0; i < ONE_OFF_REPEATS; i++) {
			context.runOnClient(client -> {
				ProfileManager.flushSaves();
				VaultProfile profile = ProfileManager.current();

				long t0 = System.nanoTime();
				VaultProfile snapshot = profile.snapshot();
				long t1 = System.nanoTime();
				ProfileStore.save(ProfileManager.currentPath(), snapshot);
				long t2 = System.nanoTime();

				once("save-snapshot", t1 - t0);
				once("save-write", t2 - t1);
			});
		}

		// A burst of saves and then a flush, on the render thread: a few stars clicked and then
		// a quit, which waits for every write still queued.
		for (int i = 0; i < ONE_OFF_REPEATS; i++) {
			context.runOnClient(client -> {
				ProfileManager.flushSaves();
				long t0 = System.nanoTime();

				for (int s = 0; s < 5; s++) {
					ProfileManager.saveCurrent();
				}

				ProfileManager.flushSaves();
				once("5-saves-then-flush", System.nanoTime() - t0);
			});
		}

		long bytes = context.computeOnClient(client -> {
			try {
				return java.nio.file.Files.size(ProfileManager.currentPath());
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
		LOGGER.info("BENCH profile file {} bytes", bytes);
	}

	/** The whole of what joining a world does with the profile, on the render thread: flush, read, parse. */
	private static void measureJoin(ClientGameTestContext context) {
		context.setScreen(() -> null);

		for (int i = 0; i < ONE_OFF_REPEATS; i++) {
			context.runOnClient(client -> {
				long t0 = System.nanoTime();
				ProfileManager.onJoin();
				once("join-load", System.nanoTime() - t0);
			});
			context.waitTicks(2);
		}
	}

	private static void measureJoinOnce(ClientGameTestContext context) {
		context.setScreen(() -> null);
		context.runOnClient(client -> ProfileManager.onJoin());
	}

	/**
	 * The first frames of a gallery opened {@code waitTicks} after a join, which left the decode
	 * cache empty: at zero, nothing on screen has been decoded yet.
	 */
	private static void measureColdOpen(ClientGameTestContext context, String label, int waitTicks) {
		if (waitTicks > 0) {
			context.waitTicks(waitTicks);
		}

		context.runOnClient(client -> SAMPLES.clear());
		context.setScreen(TimedGallery::new);
		context.waitForScreen(TimedGallery.class);
		context.waitTicks(3);

		long[] ns = context.computeOnClient(client -> SAMPLES.stream().mapToLong(Long::longValue).toArray());

		if (ns.length > 0) {
			once(label + " 1st", ns[0]);
			once(label + " 2nd", ns.length > 1 ? ns[1] : 0);
		}
	}

	/**
	 * The frame after each change to the search box, typed as a player types: one character at a
	 * time, then backspaced. The first change also decodes every vault that was not on screen yet.
	 */
	private static void measureKeystrokes(ClientGameTestContext context, String label, String... queries) {
		for (String query : queries) {
			context.runOnClient(client -> SAMPLES.clear());
			setQuery(context, query);

			long worst = context.computeOnClient(client ->
					SAMPLES.stream().mapToLong(Long::longValue).max().orElse(0));
			once(label + "keystroke '" + query + "'", worst);
		}

		setQuery(context, "");
	}

	private static void once(String label, long ns) {
		LOGGER.info(String.format("BENCH %-22s once    %.3fms", label, ns / 1e6));
	}

	private static void report(ClientGameTestContext context, String label) {
		long[] ns = context.computeOnClient(client -> SAMPLES.stream().mapToLong(Long::longValue).toArray());
		long[] whole = context.computeOnClient(client -> FRAMES.stream().mapToLong(Long::longValue).toArray());
		line(label, "extract", ns);
		line(label, "frame", whole);

		double[] counts = context.computeOnClient(client -> new double[] {
			DRAWS.stream().mapToInt(Integer::intValue).average().orElse(0),
			ELEMENTS.stream().mapToInt(Integer::intValue).average().orElse(0)
		});
		LOGGER.info(String.format("BENCH %-22s gpu     draws=%.0f elements=%.0f", label, counts[0], counts[1]));
	}

	private static void line(String label, String what, long[] ns) {
		Arrays.sort(ns);

		if (ns.length == 0) {
			LOGGER.info("BENCH {} {}: no frames recorded", label, what);
			return;
		}

		double mean = Arrays.stream(ns).average().orElse(0) / 1e6;
		LOGGER.info(String.format("BENCH %-22s %-7s frames=%d mean=%.3fms p50=%.3fms p90=%.3fms p99=%.3fms",
				label, what, ns.length, mean, ns[ns.length / 2] / 1e6, ns[ns.length * 9 / 10] / 1e6,
				ns[ns.length * 99 / 100] / 1e6));
	}
}
