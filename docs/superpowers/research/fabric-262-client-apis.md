# Fabric Client APIs for Minecraft Java 26.2

Research for the Vault GUI client mod. Compiled 2026-08-07.

---

## 0. Mappings, toolchain, and how to read this document

### There are no mappings any more

**CONFIRMED** — [fabric-docs `develop/porting/mappings/index.md`](https://raw.githubusercontent.com/FabricMC/fabric-docs/main/develop/porting/mappings/index.md):

> Minecraft: Java Edition was obfuscated from its release until 1.21.11 [...] Mojang recently released the first release of Minecraft: Java Edition with unobfuscated code, and the Fabric Project made the decision to not keep maintaining third-party mappings from this version onward.
>
> Minecraft 26.1 is unobfuscated and includes parameter names, so there is no need for any obfuscation mappings.

**Every name in this document is a Mojang name, which since 26.1 is simply the real name in the shipped jar.** Yarn is discontinued; `DrawContext`, `ClientPlayerEntity`, `ScreenHandler`, `Identifier`-as-yarn-name etc. are all dead vocabulary. If you find a 26.x tutorial using Yarn names, it is wrong.

This is visible in the template: **CONFIRMED** [fabric-example-mod@26.2 `build.gradle`](https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/build.gradle) has **no `mappings` line at all** in its `dependencies` block — just `minecraft`, `fabric-loader`, `fabric-api`.

### Toolchain

**CONFIRMED** — [fabric-example-mod@26.2 `gradle.properties`](https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradle.properties):

```properties
minecraft_version=26.2
loader_version=0.19.3
loom_version=1.17-SNAPSHOT
fabric_api_version=0.156.0+26.2
```

Java 25 (`options.release = 25`, `sourceCompatibility = VERSION_25`) — **CONFIRMED** from the same `build.gradle`. Note 1.21.x was Java 21; the toolchain must be bumped.

Fabric API's own [`gradle.properties` on branch `26.2`](https://raw.githubusercontent.com/FabricMC/fabric/26.2/gradle.properties) declares `loader_version=0.18.4` as its *minimum*; the example mod pins the newer 0.19.3. Use 0.19.3.

### Source provenance and confidence

Two primary sources are used throughout:

1. **Fabric API, branch `26.2`** — `https://raw.githubusercontent.com/FabricMC/fabric/26.2/<path>`. This is authoritative and compiles against real 26.2. (`gh api repos/FabricMC/fabric --jq .default_branch` → `26.2`.)
2. **Vanilla decompile mirror `Renekovski/26.2-mcp@main`** — `https://raw.githubusercontent.com/Renekovski/26.2-mcp/main/src/net/minecraft/<path>`.

**Caveat you should carry forward:** source (2) is a third-party decompile and its `SharedConstants` marks it as a snapshot within the 26.2 cycle rather than the final release build. Every vanilla signature quoted below was chosen because it is *corroborated by source (1)* — Fabric API's 26.2 mixins and testmods reference the same class and method names. Where a claim rests on the decompile alone it is marked INFERRED. Decompiler output can differ from real source in **parameter names** (irrelevant to compilation and to mixin descriptors) but not in types or descriptors.

**Nothing in this document was compiled.** No Gradle project was built and no client was launched. Treat the whole file as a well-evidenced starting point that a first `gradle build` will validate.

---

## 1. Keybind registration

### The module and package were renamed

**CONFIRMED** — `fabric-key-binding-api-v1` **no longer exists**. It is now `fabric-key-mapping-api-v1` (v2.0.5), and the package moved from `net.fabricmc.fabric.api.client.keybinding.v1` to `net.fabricmc.fabric.api.client.keymapping.v1`. It is not in `deprecated/`, so there is no compatibility shim.

**CONFIRMED** — [`KeyMappingHelper.java`](https://raw.githubusercontent.com/FabricMC/fabric/26.2/fabric-key-mapping-api-v1/src/client/java/net/fabricmc/fabric/api/client/keymapping/v1/KeyMappingHelper.java):

```java
package net.fabricmc.fabric.api.client.keymapping.v1;

public final class KeyMappingHelper {
    public static KeyMapping registerKeyMapping(KeyMapping keyMapping);
    public static InputConstants.Key getBoundKeyOf(KeyMapping keyMapping);
}
```

### Category is now an object, not a String — this is the breaking change

**CONFIRMED** — `net.minecraft.client.KeyMapping` constructors:

```java
public KeyMapping(String name, int keysym, KeyMapping.Category category);
public KeyMapping(String name, InputConstants.Type type, int value, KeyMapping.Category category);
public KeyMapping(String name, InputConstants.Type type, int value, KeyMapping.Category category, int order);
```

There is **no `String category` overload**. `KeyMapping.Category` is a record:

```java
public record Category(Identifier id) {
    public static final KeyMapping.Category MOVEMENT, MISC, MULTIPLAYER, GAMEPLAY,
                                            INVENTORY, CREATIVE, SPECTATOR, DEBUG;
    public static KeyMapping.Category register(final Identifier id);
    public Component label();
}
```

`register(Identifier)` throws `IllegalArgumentException` on a duplicate id — call it exactly once. The lang key for a custom category is `key.category.<namespace>.<path>` (derived from `id.toLanguageKey("key.category")`).

In 1.21.x this parameter was a plain String like `"key.categories.misc"`. **That will not compile in 26.2.**

### Registration must happen during client init

**CONFIRMED** — `KeyMappingRegistryImpl.registerKeyMapping` throws if called late:

```java
if (Minecraft.getInstance().options != null) {
    throw new IllegalStateException("GameOptions has already been initialised");
}
```

So register in `ClientModInitializer.onInitializeClient()`, never lazily.

### Polling — `ClientTickEvents` is unchanged

**CONFIRMED** — [`ClientTickEvents.java`@26.2](https://raw.githubusercontent.com/FabricMC/fabric/26.2/fabric-lifecycle-events-v1/src/client/java/net/fabricmc/fabric/api/client/event/lifecycle/v1/ClientTickEvents.java):

```java
public final class ClientTickEvents {
    public static final Event<StartTick>      START_CLIENT_TICK;
    public static final Event<EndTick>        END_CLIENT_TICK;
    public static final Event<StartLevelTick> START_LEVEL_TICK;
    public static final Event<EndLevelTick>   END_LEVEL_TICK;

    @FunctionalInterface public interface StartTick      { void onStartTick(Minecraft client); }
    @FunctionalInterface public interface EndTick        { void onEndTick(Minecraft client); }
    @FunctionalInterface public interface StartLevelTick { void onStartTick(ClientLevel level); }
    @FunctionalInterface public interface EndLevelTick   { void onEndTick(ClientLevel level); }
}
```

**CONFIRMED** — the press-consuming method is `KeyMapping.consumeClick()` (with `isDown()` for held state). Yarn's `wasPressed()` does not exist. Vanilla's own `Gui.handleKeybinds()` uses the `while (x.consumeClick())` idiom; mirror it.

### Working example

```java
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

public class VaultGuiClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // Register the category ONCE. Lang key: key.category.vaultgui.main
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("vaultgui", "main"));
        // or reuse a vanilla one: KeyMapping.Category.INVENTORY

        KeyMapping openVault = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.vaultgui.open",            // lang key
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            while (openVault.consumeClick()) {
                client.gui.setScreen(new VaultScreen());   // NOT client.setScreen — see §2
            }
        });
    }
}
```

`fabric.mod.json` / build dependencies: `fabric-key-mapping-api-v1`, `fabric-lifecycle-events-v1`.

`InputConstants` is still `com.mojang.blaze3d.platform.InputConstants`, with `Type { KEYSYM, SCANCODE, MOUSE }` and GLFW codes from `org.lwjgl.glfw.GLFW` exactly as before — **CONFIRMED**.

---

## 2. Screen API

### Base class and package — unchanged

**CONFIRMED** — `net.minecraft.client.gui.screens.Screen`:

```java
public abstract class Screen extends AbstractContainerEventHandler implements Renderable
```

### Opening and closing a screen — `Minecraft.setScreen` is GONE

**CONFIRMED** — `Minecraft` has no `public void setScreen(Screen)` in 26.2. Screens moved to the `Gui` object:

```java
// Minecraft.java
public final Gui gui;                                  // public field
public static Minecraft getInstance();
public void setScreenAndShow(final Screen screen);     // forces a frame; used during loading

// Gui.java
public void setScreen(@Nullable Screen screen);
public @Nullable Screen screen();
public ToastManager toastManager();
public ChatListener chatListener();
public final Hud hud;                                  // public field
```

| What you want | 26.2 call |
| --- | --- |
| Open a screen | `Minecraft.getInstance().gui.setScreen(screen)` |
| Close the current screen | `Minecraft.getInstance().gui.setScreen(null)` |
| Read the current screen | `Minecraft.getInstance().gui.screen()` |

`Minecraft.screen` as a public field is **gone** too. Note `Gui` was split: `Gui` now owns screens/toasts/chat, while the actual HUD rendering moved to a new `net.minecraft.client.gui.Hud`, reached via `gui.hud`.

Inside a `Screen`, `this.onClose()` still works and is still gated by `shouldCloseOnEsc()`.

### Overridable methods — the input signatures all changed

**CONFIRMED** — `Screen.java` and [`GuiEventListener.java`](https://raw.githubusercontent.com/Renekovski/26.2-mcp/main/src/net/minecraft/client/gui/components/events/GuiEventListener.java):

```java
// Screen
protected void init();                                  // unchanged — build widgets here
public final void init(final int width, final int height);
public void tick();
public void removed();
public void onClose();
public boolean shouldCloseOnEsc();
public boolean isPauseScreen();

// THE render entry point — no longer render(...)
public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a);

// background, called by the final wrapper before extractRenderState
public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a);
protected void extractMenuBackground(GuiGraphicsExtractor graphics);
public void extractTransparentBackground(GuiGraphicsExtractor graphics);

// widget registration — unchanged
protected <T extends GuiEventListener & Renderable & NarratableEntry> T addRenderableWidget(T widget);
protected <T extends Renderable> T addRenderableOnly(T renderable);

public static List<Component> getTooltipFromItem(Minecraft minecraft, ItemStack itemStack);
```

```java
// GuiEventListener — input is now event objects, not loose ints
default boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick);
default boolean mouseReleased(final MouseButtonEvent event);
default boolean mouseDragged(final MouseButtonEvent event, final double dx, final double dy);
default boolean mouseScrolled(final double x, final double y, final double scrollX, final double scrollY);
default boolean keyPressed(final KeyEvent event);
default boolean keyReleased(final KeyEvent event);
default boolean charTyped(final CharacterEvent event);
default void mouseMoved(final double x, final double y);
default boolean isMouseOver(final double mouseX, final double mouseY);
```

The event records — **CONFIRMED**, `net.minecraft.client.input`:

```java
public record KeyEvent(int key, int scancode, int modifiers) implements InputWithModifiers
public record MouseButtonEvent(double x, double y, MouseButtonInfo buttonInfo) implements InputWithModifiers {
    public int button();       // delegates to buttonInfo().button()
    public int modifiers();
}
```

`Screen.keyPressed` uses `event.isEscape()` and `event.hasShiftDown()` helpers (from `InputWithModifiers`), and compares `event.key()` against raw GLFW codes — so `event.key()` is the old `keyCode`.

Mapping from 1.21.x:

| 1.21.x | 26.2 |
| --- | --- |
| `mouseClicked(double mouseX, double mouseY, int button)` | `mouseClicked(MouseButtonEvent e, boolean doubleClick)` — coords via `e.x()`, `e.y()`, button via `e.button()` |
| `keyPressed(int keyCode, int scanCode, int modifiers)` | `keyPressed(KeyEvent e)` — `e.key()`, `e.scancode()`, `e.modifiers()` |
| `charTyped(char chr, int modifiers)` | `charTyped(CharacterEvent e)` |
| `render(GuiGraphics g, int mouseX, int mouseY, float delta)` | `extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a)` |

Note `mouseClicked` gained a `doubleClick` flag — double-click detection is now handled for you rather than needing manual timing.

**`Renderable` changed too** — **CONFIRMED**, the entire widget contract is now extraction-based:

```java
public interface Renderable {
    void extractRenderState(final GuiGraphicsExtractor graphics, int mouseX, int mouseY, final float a);
}
```

So any custom widget must override `extractRenderState`, not `render`.

### Widgets

**CONFIRMED** — `Button` still uses the builder, unchanged in shape:

```java
public static Button.Builder builder(final Component message, final Button.OnPress onPress);
// Builder: pos(x,y) / width(w) / size(w,h) / bounds(x,y,w,h) / tooltip(Tooltip) / build()
public static final int DEFAULT_WIDTH = 150, DEFAULT_HEIGHT = 20, DEFAULT_SPACING = 8;
```

```java
Button b = Button.builder(Component.literal("Sort"), btn -> sort())
        .bounds(x, y, 60, 20)
        .build();
addRenderableWidget(b);
```

One internal change: `Button.onPress` now overrides `public void onPress(final InputWithModifiers input)` — relevant only if you subclass `AbstractButton` directly.

**CONFIRMED** — `EditBox` constructors:

```java
public EditBox(Font font, int width, int height, Component narration);
public EditBox(Font font, int x, int y, int width, int height, Component narration);
public EditBox(Font font, int x, int y, int width, int height, @Nullable EditBox oldBox, Component narration);
// setValue(String) / getValue() / setResponder(Consumer<String>) / setMaxLength(int)
```

---

## 3. 2D GUI drawing — the big one

### `GuiGraphics` / `DrawContext` is now `GuiGraphicsExtractor`

**CONFIRMED** from four independent angles: the [fabric-docs page](https://raw.githubusercontent.com/FabricMC/fabric-docs/main/develop/rendering/gui-graphics.md), the [docs' compiling reference screen](https://raw.githubusercontent.com/FabricMC/fabric-docs/main/reference/latest/src/client/java/com/example/docs/rendering/DrawContextExampleScreen.java), Fabric API's own 26.2 mixins, and multiple decompiles.

```java
package net.minecraft.client.gui;
public class GuiGraphicsExtractor {
    public GuiGraphicsExtractor(Minecraft minecraft, GuiRenderState guiRenderState, int mouseX, int mouseY);
    private final Matrix3x2fStack pose;
    public Matrix3x2fStack pose();
    public int guiWidth();
    public int guiHeight();
    public void nextStratum();
}
```

**Why the name.** 26.x GUI rendering is no longer immediate-mode. Your code no longer *draws*; it **extracts render state** into a `GuiRenderState`, which is drawn later, after all elements have been collected. This is what lets frame preparation run in parallel with drawing, and it is why raw OpenGL is unsupported (26.2 ships an optional Vulkan backend — you must go through Blaze3D).

The practical consequences:
- Your per-frame method is `extractRenderState`, called once per frame to *describe* the frame.
- Anything order-dependent that used to rely on immediate draw order now relies on **strata** (`nextStratum()`) and on deferred elements (tooltips).
- **`PoseStack` is not used for 2D.** The GUI matrix is a `org.joml.Matrix3x2fStack` — a 2D affine stack.

### Method naming: the `render`/`draw` prefixes were dropped

This is the single most mechanical source of compile errors when porting. **CONFIRMED** from the source:

| 1.21.x (`GuiGraphics`) | 26.2 (`GuiGraphicsExtractor`) |
| --- | --- |
| `renderItem(...)` | `item(...)` |
| `renderFakeItem(...)` | `fakeItem(...)` |
| `renderItemDecorations(...)` | `itemDecorations(...)` |
| `drawString(...)` | `text(...)` |
| `renderTooltip(...)` | `setTooltipForNextFrame(...)` |

`fill`, `fillGradient`, `outline`, `blit`, `blitSprite`, `enableScissor`, `disableScissor`, `horizontalLine`, `verticalLine` kept their names.

### Filled rectangles, outlines, lines

**CONFIRMED** signatures:

```java
public void fill(int x0, int y0, int x1, int y1, int col);
public void fill(RenderPipeline pipeline, int x0, int y0, int x1, int y1, int col);
public void fillGradient(int x0, int y0, int x1, int y1, int col1, int col2);
public void outline(int x, int y, int width, int height, int color);      // x,y,W,H — not x0,y0,x1,y1
public void horizontalLine(int x0, int x1, int y, int col);
public void verticalLine(int x, int y0, int y1, int col);
```

Note `fill` takes corners (`x0,y0,x1,y1`) but `outline` takes position+size (`x,y,width,height`). Easy to mix up.

**Colors are ARGB, not RGB.** Passing `0xFF0000` renders fully transparent because alpha is 0. Use `0xFFFF0000`, or `ARGB.opaque(rgb)` (`net.minecraft.util.ARGB`). This changed in 1.21.6 and still holds.

### Drawing text

**CONFIRMED**:

```java
public void text(Font font, @Nullable String str, int x, int y, int color);
public void text(Font font, @Nullable String str, int x, int y, int color, boolean dropShadow);
public void text(Font font, Component str, int x, int y, int color);
public void text(Font font, Component str, int x, int y, int color, boolean dropShadow);
public void text(Font font, FormattedCharSequence str, int x, int y, int color);
public void text(Font font, FormattedCharSequence str, int x, int y, int color, boolean dropShadow);
```

The font comes from `Minecraft.getInstance().font`, or inside a `Screen` from the inherited `this.font`. Docs example uses `graphics.text(minecraft.font, "Hello, world!", 10, 200, 0xFFFFFFFF, false);`.

### Drawing an ItemStack

**CONFIRMED** — `GuiGraphicsExtractor.java`:

```java
public void item(ItemStack itemStack, int x, int y);
public void item(ItemStack itemStack, int x, int y, int seed);
public void item(LivingEntity owner, ItemStack itemStack, int x, int y, int seed);
public void fakeItem(ItemStack itemStack, int x, int y);           // renders with no owner entity
public void fakeItem(ItemStack itemStack, int x, int y, int seed);
public void itemDecorations(Font font, ItemStack itemStack, int x, int y);
public void itemDecorations(Font font, ItemStack itemStack, int x, int y, @Nullable String countText);
```

An item icon occupies a **16x16** box at `(x, y)`. `item(...)` draws only the model; `itemDecorations(...)` draws the count text, durability bar, and cooldown overlay — call both, in that order, exactly as vanilla slot rendering does.

`item(...)` **no-ops on an empty stack** (`if (!itemStack.isEmpty())`), so you do not need to guard it. `itemDecorations` likewise.

### Scaling an ItemStack below 1.0 — the pattern, and the trap

**CONFIRMED** — the implementation captures a *copy* of the current matrix into the render state:

```java
// GuiGraphicsExtractor.item(...), line ~906
this.guiRenderState.addItem(new GuiItemRenderState(
        new Matrix3x2f(this.pose), itemStackRenderState, x, y, this.scissorStack.peek()));
```

So `pose()` transforms **do** apply to items, and they are snapshotted at call time — later `popMatrix()` cannot undo them. Good.

**The trap:** `x` and `y` are stored alongside the matrix and are transformed by it. **CONFIRMED** in `GuiItemRenderState.calculateBounds`, which computes `new ScreenRectangle(x, y, 16, 16).transformMaxBounds(this.pose)`. That means a `scale(0.75f, 0.75f)` scales the *position* as well as the item — passing your intended screen coordinates directly will land the item at 0.75x those coordinates.

Translate first, then scale, then draw at the origin:

```java
import org.joml.Matrix3x2fStack;

void drawScaledItem(GuiGraphicsExtractor g, ItemStack stack, int x, int y, float scale) {
    Matrix3x2fStack pose = g.pose();
    pose.pushMatrix();
    pose.translate(x, y);        // move to the target position at 1.0 scale
    pose.scale(scale, scale);    // then shrink about that point
    g.item(stack, 0, 0);         // draw at the local origin
    g.itemDecorations(minecraft.font, stack, 0, 0);
    pose.popMatrix();
}
```

`Matrix3x2fStack` methods — **CONFIRMED** by vanilla usage in `GuiGraphicsExtractor.map(...)`:

```java
pose.pushMatrix();
pose.popMatrix();
pose.translate(float x, float y);
pose.scale(float x, float y);
pose.rotate(float radians);      // RADIANS, not degrees — vanilla writes (float)(Math.PI / 180.0) * degrees
```

Two notes:
- `rotate` takes **radians**. The old `PoseStack`/`RenderSystem` idioms that took degrees are gone.
- At 0.75x the item's count text (drawn by `itemDecorations`) also shrinks and will be blurry/hard to read at small scales. If the tiles need legible counts, draw the item scaled and the count text separately at 1.0 scale.

**INFERRED:** that scaled item models rasterize cleanly at 0.75x. Item rendering goes through a model pipeline at GUI scale; non-integer scales can produce shimmer on some GPUs. Verify visually — this is a runtime-only observation.

### Scissor / clipping

**CONFIRMED**:

```java
public void enableScissor(int x0, int y0, int x1, int y1);   // corners
public void disableScissor();
public boolean containsPointInScissor(int x, int y);
```

Scissor regions nest, and **must be balanced** — one `disableScissor()` per `enableScissor(...)`. Implementation detail worth knowing: `enableScissor` transforms the rectangle by the current pose (`new ScreenRectangle(...).transformAxisAligned(this.pose)`), so it respects any active translate/scale. And because the scissor is captured into each item's render state (`this.scissorStack.peek()` above), clipping works correctly for items too.

### Tooltips

**CONFIRMED**:

```java
public void setTooltipForNextFrame(Component component, int x, int y);
public void setTooltipForNextFrame(List<FormattedCharSequence> lines, int x, int y);
public void setTooltipForNextFrame(Font font, ItemStack itemStack, int xo, int yo);   // full vanilla item tooltip
public void setTooltipForNextFrame(Font font, List<Component> texts, Optional<TooltipComponent> image, int xo, int yo);
```

The name is literal: the tooltip is **deferred** to the end of the frame (the class holds a `deferredTooltip` field, flushed by `graphics.extractDeferredElements(...)` in `Screen.extractRenderStateWithTooltipAndSubtitles`). So it correctly draws on top of everything without you managing z-order — but it also means you cannot rely on calling it and seeing it drawn immediately in call order.

For an item tooltip, `setTooltipForNextFrame(font, stack, mouseX, mouseY)` builds the full vanilla tooltip (name, components, advanced info) via `Screen.getTooltipFromItem`.

### Blit (textures)

**CONFIRMED** from the docs' compiling reference:

```java
// whole texture: pipeline, texture, x, y, u, v, width, height, textureWidth, textureHeight
graphics.blit(RenderPipelines.GUI_TEXTURED, texture, 90, 90, 0, 0, 16, 16, 16, 16);

// region: pipeline, texture, x, y, u, v, width, height, regionWidth, regionHeight, textureWidth, textureHeight
graphics.blit(RenderPipelines.GUI_TEXTURED, texture2, 90, 190, u, v, 14, 14, regionWidth, regionHeight, 256, 256);
```

Every `blit` overload now requires an explicit `RenderPipeline` as the first argument — `RenderPipelines.GUI_TEXTURED` for ordinary textures, `RenderPipelines.GUI` for untextured fills. This is the Blaze3D abstraction replacing the old implicit render-layer selection. `blitSprite(...)` overloads take an `Identifier` or a `TextureAtlasSprite` for atlas sprites.

### Minimal screen skeleton for hand-drawn tiles

```java
package com.example.vaultgui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

import java.util.List;

public class VaultScreen extends Screen {
    private static final int TILE = 18;
    private static final float ITEM_SCALE = 0.75f;
    private final List<ItemStack> stacks;

    public VaultScreen(List<ItemStack> stacks) {
        super(Component.literal("Vault"));
        this.stacks = stacks;
    }

    @Override
    protected void init() {
        // addRenderableWidget(Button.builder(...).bounds(...).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a) {
        super.extractRenderState(g, mouseX, mouseY, a);   // draws registered widgets

        int originX = 20, originY = 20, cols = 9;
        Matrix3x2fStack pose = g.pose();

        for (int i = 0; i < stacks.size(); i++) {
            int tx = originX + (i % cols) * TILE;
            int ty = originY + (i / cols) * TILE;

            g.fill(tx, ty, tx + TILE, ty + TILE, 0xFF3A3A3A);          // ARGB!
            g.outline(tx, ty, TILE, TILE, 0xFF7A7A7A);                  // x,y,W,H

            ItemStack stack = stacks.get(i);
            pose.pushMatrix();
            pose.translate(tx + 1, ty + 1);
            pose.scale(ITEM_SCALE, ITEM_SCALE);
            g.item(stack, 0, 0);
            g.itemDecorations(this.font, stack, 0, 0);
            pose.popMatrix();

            if (mouseX >= tx && mouseX < tx + TILE && mouseY >= ty && mouseY < ty + TILE && !stack.isEmpty()) {
                g.setTooltipForNextFrame(this.font, stack, mouseX, mouseY);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        int button = event.button();
        // hit-test tiles here
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
```

---

## 4. Outgoing chat and commands

### Sending

**CONFIRMED** — `net.minecraft.client.multiplayer.ClientPacketListener`:

```java
public void sendChat(final String content);
public void sendCommand(final String command);
public void sendUnattendedCommand(final String command, final @Nullable Screen screenAfterCommand);
```

**The command string must NOT include the leading `/`.** **CONFIRMED** three ways: vanilla `ChatScreen` strips it before calling (`if (msg.startsWith("/")) { ...sendCommand(msg.substring(1)); } else { ...sendChat(msg); }`); `sendCommand` feeds the string straight into Brigadier via `this.commands.parse(command, this.suggestionsProvider)`; and `ClientPacketListener` re-adds `"/"` when copying to clipboard. `ServerboundChatCommandPacket` is a bare `record ServerboundChatCommandPacket(String command)` with no validation, so a stray `/` will not be caught client-side — it will just fail server-side.

Obtaining the listener — **CONFIRMED**, both work and return the same object:

```java
public @Nullable ClientPacketListener Minecraft.getConnection();  // folds in the null-player check
public final ClientPacketListener LocalPlayer.connection;         // public final field
```

**Trap:** `ClientPacketListener` has its *own* `getConnection()` returning the raw netty `net.minecraft.network.Connection` — a different type. Vanilla chains them: `connection.getConnection().isConnected()`.

```java
ClientPacketListener conn = Minecraft.getInstance().getConnection();
if (conn != null) conn.sendCommand("vault open");   // no leading slash
```

New in 26.2 and worth gating on: `Minecraft.getInstance().player.chatAbilities().canSendCommands()` / `.canSendMessages()` (`net.minecraft.client.multiplayer.chat.ChatAbilities`).

### Intercepting

**CONFIRMED** — `fabric-message-api-v1` still exists on the 26.2 branch, and [`ClientSendMessageEvents.java`](https://raw.githubusercontent.com/FabricMC/fabric/26.2/fabric-message-api-v1/src/client/java/net/fabricmc/fabric/api/client/message/v1/ClientSendMessageEvents.java) is **byte-identical to the 1.21.8 version** — a `diff` of the two raw files showed no differences. Any 1.21.x interception code ports over unchanged.

| Field | Interface method |
| --- | --- |
| `ALLOW_CHAT` | `boolean allowSendChatMessage(String message)` |
| `ALLOW_COMMAND` | `boolean allowSendCommandMessage(String command)` |
| `MODIFY_CHAT` | `String modifySendChatMessage(String message)` |
| `MODIFY_COMMAND` | `String modifySendCommandMessage(String command)` |
| `CHAT` | `void onSendChatMessage(String message)` |
| `COMMAND` | `void onSendCommandMessage(String command)` |
| `CHAT_CANCELED` | `void onSendChatMessageCanceled(String message)` |
| `COMMAND_CANCELED` | `void onSendCommandMessageCanceled(String command)` |

**CONFIRMED** — the command events deliver the string **without** the leading slash; the javadoc says so explicitly (`@param command the command that will be sent to the server, without a slash at the beginning.`), and it is structurally guaranteed since the mixin injects at HEAD of `sendCommand`.

**CONFIRMED** — returning `false` from `ALLOW_COMMAND` genuinely cancels the send. Fabric's mixin:

```java
@Mixin(value = ClientPacketListener.class, priority = 800)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void fabric_allowSendCommandMessage(String _command, CallbackInfo ci,
            @Local(argsOnly = true) LocalRef<String> command) {
        if (ClientSendMessageEvents.ALLOW_COMMAND.invoker().allowSendCommandMessage(command.get())) {
            command.set(ClientSendMessageEvents.MODIFY_COMMAND.invoker().modifySendCommandMessage(command.get()));
            ClientSendMessageEvents.COMMAND.invoker().onSendCommandMessage(command.get());
        } else {
            ClientSendMessageEvents.COMMAND_CANCELED.invoker().onSendCommandMessageCanceled(command.get());
            ci.cancel();
        }
    }
}
```

`ci.cancel()` at HEAD means no packet is ever constructed.

```java
ClientSendMessageEvents.ALLOW_COMMAND.register(command -> {
    if (command.equals("vault") || command.startsWith("vault ")) {
        Minecraft.getInstance().gui.setScreen(new VaultScreen(...));
        return false;                       // swallow it
    }
    return true;
});
```

### Two gaps to design around

1. **`sendUnattendedCommand` is NOT hooked by fabric-message-api-v1** — **CONFIRMED by absence**; its mixin only injects into `sendChat` and `sendCommand`. Meanwhile `fabric-command-api-v2`'s own mixin *does* hook `sendUnattendedCommand`. So commands fired from server-driven dialogs bypass `ClientSendMessageEvents` entirely. This looks like an oversight in message-api rather than a deliberate design, and it is worth naming as such: if the mod must catch *every* outgoing command, add your own mixin on `sendUnattendedCommand(Ljava/lang/String;Lnet/minecraft/client/gui/screens/Screen;)V`.

2. **Re-entrancy.** The events fire at HEAD of `sendCommand`, so a mod calling `conn.sendCommand(...)` from inside its own listener will re-trigger itself. Guard with a flag.

Mixin descriptors, if you hook directly:
`sendChat(Ljava/lang/String;)V` · `sendCommand(Ljava/lang/String;)V` · `sendUnattendedCommand(Ljava/lang/String;Lnet/minecraft/client/gui/screens/Screen;)V`

Renames vs 1.21.x: `ClientPlayNetworkHandler` → `ClientPacketListener`; `sendChatMessage` → `sendChat`; `sendChatCommand` → `sendCommand`; `ClientCommandManager` → `ClientCommands`.

---

## 5. Container screens

### Classes

**CONFIRMED** by directory listing plus source reads:

```java
net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<T extends AbstractContainerMenu>
net.minecraft.client.gui.screens.inventory.ContainerScreen extends AbstractContainerScreen<ChestMenu>
net.minecraft.client.gui.screens.inventory.MenuAccess<T>          // declares T getMenu()

net.minecraft.world.inventory.AbstractContainerMenu
net.minecraft.world.inventory.ChestMenu
net.minecraft.world.inventory.Slot
net.minecraft.world.Container
```

There is no `GenericContainerScreen`. `AbstractContainerScreen` exposes `protected final T menu`, `protected @Nullable Slot hoveredSlot`, `leftPos`, `topPos`, `imageWidth`, `imageHeight`, and `public T getMenu()`.

Its render overrides are now `extractBackground(GuiGraphicsExtractor, int, int, float)` and `extractContents(...)` (was `renderBg` / `render`).

### Reading slots

**CONFIRMED** — `AbstractContainerMenu`:

```java
public final NonNullList<Slot> slots = NonNullList.create();   // still named `slots`
public final int containerId;
public Slot getSlot(final int index);
public NonNullList<ItemStack> getItems();                      // allocates a NEW list each call
public ItemStack getCarried();
public int getStateId();
```

```java
// Slot
public final Container container;      // public final — the cleanest discriminator
public int index;                      // menu-wide index
public final int x, y;
public ItemStack getItem();            // -> container.getItem(slot)
public boolean hasItem();
public int getContainerSlot();         // container-local index
```

Prefer iterating `menu.slots` over `getItems()` in a per-frame path — `getItems()` builds a fresh `NonNullList` every call.

**CONFIRMED** — `ChestMenu` lays out container slots first, player inventory after (`quickMoveStack` corroborates with `if (slotIndex < this.containerRows * 9)`):

```java
public Container getContainer();
public int getRowCount();
```

Two ways to separate container slots from player slots:
- Chest-specific: `slot.index < chestMenu.getRowCount() * 9`
- Generic: `slot.container != client.player.getInventory()`

`ItemStack.EMPTY`, `isEmpty()`, `getCount()`, `copy()`, `getHoverName()` all still exist — **CONFIRMED**.

### Detecting open and close

**CONFIRMED** — `fabric-screen-api-v1` (v5.1.0) still exists on the 26.2 branch. Its events were **renamed and retyped** for the extraction overhaul:

```java
public final class ScreenEvents {
    public static final Event<BeforeInit> BEFORE_INIT;
    public static final Event<AfterInit>  AFTER_INIT;

    public static Event<Remove>          remove(Screen screen);
    public static Event<BeforeExtract>   beforeExtract(Screen screen);     // was beforeRender
    public static Event<AfterBackground> afterBackground(Screen screen);
    public static Event<AfterExtract>    afterExtract(Screen screen);      // was afterRender
    public static Event<BeforeTick>      beforeTick(Screen screen);
    public static Event<AfterTick>       afterTick(Screen screen);

    public interface BeforeInit    { void beforeInit(Minecraft client, Screen screen, int scaledWidth, int scaledHeight); }
    public interface AfterInit     { void afterInit (Minecraft client, Screen screen, int scaledWidth, int scaledHeight); }
    public interface Remove        { void onRemove(Screen screen); }
    public interface BeforeExtract { void beforeExtract(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tickProgress); }
    public interface AfterExtract  { void afterExtract (Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tickProgress); }
    public interface AfterBackground { void afterBackground(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tickProgress); }
    public interface BeforeTick    { void beforeTick(Screen screen); }
    public interface AfterTick     { void afterTick(Screen screen); }
}
```

Fabric's mixin moved from `MinecraftMixin` to `GuiMixin` (`@Mixin(Gui.class)`), tracking the `Minecraft` → `Gui` screen migration.

### Two timing gotchas — read these before writing the sync logic

**1. Slots are EMPTY at `AFTER_INIT`.** **CONFIRMED** in `ClientPacketListener`: the screen is created by `handleOpenScreen` (`ClientboundOpenScreenPacket`), while contents arrive in a **separate, later** `ClientboundContainerSetContentPacket` handled by `handleContainerContent`. You must poll (e.g. on `afterTick`) until slots populate; you cannot read them in the init callback.

**2. `addSlotListener` does not work for this on the client.** **CONFIRMED by tracing the call graph**: `AbstractContainerMenu` notifies `containerListeners` only from `broadcastChanges()`, whose only callers are `addSlotListener` itself (a one-shot at registration) and `slotsChanged()`. The client sync path — `initializeContents()` and `setItem()` — writes through `getSlot(i).set(...)` and **never notifies listeners**. So a registered `ContainerListener` gets one callback with the empty state and then silence. This is a pre-existing vanilla asymmetry (listeners are a server-side mechanism), not a 26.2 regression, but it silently makes the obvious approach dead code. Poll on tick.

**3. Read before close, not after.** `AbstractContainerScreen.removed()` calls `this.menu.removed(this.minecraft.player)`, and Fabric's `Remove` event fires after `Screen.removed()`. By the time your remove callback runs, the menu has been torn down — capture the stacks during the last tick, not in the close handler.

```java
ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
    if (!(screen instanceof AbstractContainerScreen<?> containerScreen)) return;
    AbstractContainerMenu menu = containerScreen.getMenu();

    ScreenEvents.remove(screen).register(removed -> {
        // menu is already torn down here — use stacks captured during afterTick
    });

    ScreenEvents.afterTick(screen).register(s -> {
        if (client.player == null) return;
        Container playerInv = client.player.getInventory();
        for (Slot slot : menu.slots) {
            if (slot.container == playerInv) continue;      // skip player inventory
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            // capture stack.copy(), slot.getContainerSlot()
        }
    });
});
```

---

## 6. ItemStack JSON serialization

### The codec list is shorter than in 1.21.x

**CONFIRMED** — the complete set in 26.2 `ItemStack`:

```java
public static final MapCodec<ItemStack> MAP_CODEC;              // now public, built with MapCodec.recursive
public static final Codec<ItemStack> CODEC;                     // rejects empty
public static final Codec<ItemStack> OPTIONAL_CODEC;            // allows empty
public static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> STREAM_CODEC;                    // throws on empty
public static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> OPTIONAL_STREAM_CODEC;
public static final StreamCodec<RegistryFriendlyByteBuf, ItemStack> OPTIONAL_UNTRUSTED_STREAM_CODEC; // new
public static final StreamCodec<RegistryFriendlyByteBuf, List<ItemStack>> OPTIONAL_LIST_STREAM_CODEC;
public static final ItemStack EMPTY;
```

**`SINGLE_ITEM_CODEC`, `SIMPLE_ITEM_CODEC`, `STRICT_CODEC`, and `STRICT_SINGLE_ITEM_CODEC` were REMOVED.** They existed in 1.21.x and will not compile. For strict validation, build it yourself: `ItemStack.CODEC.validate(ItemStack::validateStrict)` — `public static DataResult<ItemStack> validateStrict(ItemStack)` still exists.

Empty-stack behavior — **CONFIRMED** by reading the codec definitions:
- `CODEC` **rejects empty**: the count field is `ExtraCodecs.intRange(1, 99)`, and the id field errors on `minecraft:air`.
- `OPTIONAL_CODEC` **allows empty**: encodes `ItemStack.EMPTY` as `{}` and decodes an empty map back to `EMPTY`.

**If the vault list can contain empty slots, use `ItemStack.OPTIONAL_CODEC`.** It is the only 26.2 JSON codec that survives an empty stack.

The on-disk JSON shape `{"id":…, "count":…, "components":{…}}` is **unchanged** from 1.21.x.

One rename to watch: `ItemStack.getItemHolder()` → `ItemStack.typeHolder()`.

### RegistryOps

**CONFIRMED**:

```java
// net.minecraft.resources.RegistryOps
public static <T> RegistryOps<T> create(DynamicOps<T> parent, HolderLookup.Provider lookupProvider);

// net.minecraft.core.HolderLookup.Provider — the idiomatic form
default <V> RegistryOps<V> createSerializationContext(DynamicOps<V> parent);
```

Client path to the provider — **CONFIRMED**:
- `public @Nullable ClientLevel Minecraft.level` (public field, nullable — null-check it)
- `public RegistryAccess Level.registryAccess()` (`ClientLevel` does not override it)
- `public interface RegistryAccess extends HolderLookup.Provider` — so `RegistryAccess` and `RegistryAccess.Frozen` are **directly assignable** to `HolderLookup.Provider`, no conversion needed.
- Statically more precise alternative: `Minecraft.getInstance().getConnection().registryAccess()` returns `RegistryAccess.Frozen`.

**You must use `RegistryOps`, not bare `JsonOps.INSTANCE`** — registry-backed data components will fail with `"Not a registry ops"`. Vanilla itself always constructs a `RegistryOps` before `ItemStack.CODEC.encodeStart`.

`DataResult` is unchanged: `.getOrThrow()`, `.getOrThrow(Function<String, E>)`, `.isError()`.

```java
private static final Codec<List<ItemStack>> LIST_CODEC = ItemStack.OPTIONAL_CODEC.listOf();

private static RegistryOps<JsonElement> ops() {
    ClientLevel level = Minecraft.getInstance().level;
    if (level == null) throw new IllegalStateException("No client level; registries unavailable");
    return level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
}

public static void save(List<ItemStack> stacks, Path file) throws IOException {
    JsonElement json = LIST_CODEC.encodeStart(ops(), stacks)
            .getOrThrow(msg -> new IllegalStateException("Failed to encode vault: " + msg));
    Files.createDirectories(file.getParent());
    try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
        new GsonBuilder().setPrettyPrinting().create().toJson(json, w);
    }
}

public static List<ItemStack> load(Path file) throws IOException {
    try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
        return LIST_CODEC.parse(ops(), JsonParser.parseReader(r))
                .getOrThrow(msg -> new IllegalStateException("Bad vault file " + file + ": " + msg));
    }
}
```

**Design caveat, not an API fact:** JSON written this way embeds component ids from the running version's registries. A file written on 26.2 will not reliably load on a different MC version — unknown component keys are a hard decode error, not a warning. Write a schema/version field alongside the stack list if the vault file is meant to be long-lived.

---

## 7. Toasts and action-bar messages

### `displayClientMessage` is gone

**CONFIRMED** — it appears nowhere in `Entity`, `Player`, or `LocalPlayer` in 26.2. It was split:

```java
// Player (no-op base), LocalPlayer (real impls)
public void sendSystemMessage(final Component message);    // -> chat
public void sendOverlayMessage(final Component message);   // -> action bar
```

```java
// Hud
public void setOverlayMessage(final Component string, final boolean animate);
```

Three working forms for an action-bar message:

```java
// preferred — mirrors vanilla, also narrates
Minecraft.getInstance().player.sendOverlayMessage(Component.literal("Vault synced"));

// direct, no narration
Minecraft.getInstance().gui.hud.setOverlayMessage(Component.literal("Vault synced"), false);

// narrates, no player needed
Minecraft.getInstance().gui.chatListener().handleOverlay(Component.literal("Vault synced"));
```

`Minecraft.getInstance().gui.setOverlayMessage(...)` does **not** compile — `setOverlayMessage` lives on `Hud`, reached through the `gui.hud` field.

### Toasts

**CONFIRMED** — class names unchanged (`net.minecraft.client.gui.components.toasts.{ToastManager, SystemToast, Toast}`), but **the manager moved**: `Minecraft` has no `getToasts()`. It is now `Minecraft.getInstance().gui.toastManager()`.

```java
// ToastManager
public void addToast(final Toast toast);
public <T extends Toast> @Nullable T getToast(Class<? extends T> clazz, Object token);
public void clear();

// SystemToast
public SystemToast(SystemToast.SystemToastId id, Component title, @Nullable Component message);
public static void add(ToastManager tm, SystemToast.SystemToastId id, Component title, @Nullable Component message);
public static void addOrUpdate(ToastManager tm, SystemToast.SystemToastId id, Component title, @Nullable Component message);
public static void forceHide(ToastManager tm, SystemToast.SystemToastId id);

// SystemToastId — public ctor, so mint your own rather than reusing a vanilla id
public SystemToastId(final long displayTime);   // ms
public SystemToastId();                          // 5000L
```

```java
private static final SystemToast.SystemToastId VAULT_TOAST = new SystemToast.SystemToastId(5000L);

SystemToast.addOrUpdate(
        Minecraft.getInstance().gui.toastManager(),
        VAULT_TOAST,
        Component.literal("Vault"),
        Component.literal("12 items indexed"));
```

If you write a **custom** `Toast`, its contract changed with the render overhaul: `void extractRenderState(GuiGraphicsExtractor graphics, Font font, long fullyVisibleForMs)` replaces `render(GuiGraphics, Font, long)`, alongside `Toast.Visibility getWantedVisibility()` and `void update(ToastManager, long)`. `SystemToast` avoids all of that — prefer it.

---

## 8. Migration summary — 1.21.x to 26.2

### Ecosystem

| 1.21.x | 26.2 |
| --- | --- |
| Yarn or Mojang mappings, `mappings` line in `build.gradle` | **No mappings** — game ships unobfuscated since 26.1 |
| Java 21 | Java 25 |
| Raw OpenGL possible | Blaze3D only (optional Vulkan backend) |

### Renames that will break every file

| 1.21.x | 26.2 |
| --- | --- |
| `net.minecraft.resources.ResourceLocation` | `net.minecraft.resources.Identifier` |
| `ResourceLocationException` | `net.minecraft.IdentifierException` |
| `ResourceKey.location()` | `ResourceKey.identifier()` |
| `GuiGraphics` / yarn `DrawContext` | `net.minecraft.client.gui.GuiGraphicsExtractor` |
| `ClientPlayNetworkHandler` (yarn) | `ClientPacketListener` |
| `fabric-key-binding-api-v1` | `fabric-key-mapping-api-v1` |
| `KeyBindingHelper.registerKeyBinding` | `KeyMappingHelper.registerKeyMapping` |

### Moved off `Minecraft`

| 1.21.x | 26.2 |
| --- | --- |
| `Minecraft.setScreen(s)` | `Minecraft.gui.setScreen(s)` |
| `Minecraft.screen` (field) | `Minecraft.gui.screen()` |
| `Minecraft.getToasts()` | `Minecraft.gui.toastManager()` |
| HUD rendering on `Gui` | split out to `Gui.hud` (`net.minecraft.client.gui.Hud`) |

### Rendering / input

| 1.21.x | 26.2 |
| --- | --- |
| `Screen.render(GuiGraphics, int, int, float)` | `Screen.extractRenderState(GuiGraphicsExtractor, int, int, float)` |
| `Renderable.render(...)` | `Renderable.extractRenderState(...)` |
| `AbstractContainerScreen.renderBg` / `render` | `extractBackground` / `extractContents` |
| `mouseClicked(double, double, int)` | `mouseClicked(MouseButtonEvent, boolean doubleClick)` |
| `keyPressed(int, int, int)` | `keyPressed(KeyEvent)` |
| `charTyped(char, int)` | `charTyped(CharacterEvent)` |
| `PoseStack` for GUI | `org.joml.Matrix3x2fStack`, `pushMatrix`/`popMatrix`, `rotate` in **radians** |
| `renderItem` / `renderFakeItem` / `renderItemDecorations` | `item` / `fakeItem` / `itemDecorations` |
| `drawString` | `text` |
| `renderTooltip` | `setTooltipForNextFrame` (deferred to end of frame) |
| RGB text color | **ARGB** (since 1.21.6) — `0xFF…` or `ARGB.opaque(rgb)` |
| implicit render layer on `blit` | explicit `RenderPipelines.GUI_TEXTURED` / `.GUI` first arg |
| `ScreenEvents.beforeRender` / `afterRender` | `beforeExtract` / `afterExtract` |
| `player.displayClientMessage(c, bool)` | `player.sendOverlayMessage(c)` / `sendSystemMessage(c)` |
| `Toast.render(GuiGraphics, Font, long)` | `Toast.extractRenderState(GuiGraphicsExtractor, Font, long)` |
| `ItemStack.getItemHolder()` | `ItemStack.typeHolder()` |
| `ItemStack.STRICT_CODEC` etc. | removed — `CODEC.validate(ItemStack::validateStrict)` |

### Genuinely unchanged

`ClientTickEvents.END_CLIENT_TICK` · `KeyMapping.consumeClick()` / `isDown()` · `InputConstants.Type.KEYSYM` + GLFW codes · `Component` · `Button.builder(...)` · `EditBox` constructors · `Screen.init()` / `addRenderableWidget` · `AbstractContainerMenu.slots` / `Slot.getItem()` · `ItemStack.EMPTY` / `isEmpty()` / `getCount()` / `copy()` · `RegistryOps.create` · `Level.registryAccess()` · `DataResult.getOrThrow` · the `{id,count,components}` JSON shape · **`ClientSendMessageEvents` (byte-identical to 1.21.8)**

---

## 9. Open items to verify at compile/run time

1. **Nothing here was compiled.** A first `gradle build` is the real gate.
2. **`ToggleKeyMapping`'s last two constructor params** were inferred from a call site, not read from the class. The likeliest wrong claim in the keybind section.
3. **Poll cadence for container slots.** `afterTick` should see the content packet applied (it lands via `PacketUtils.ensureRunningOnSameThread`), but the number of ticks between screen open and populated slots was not measured. Runtime observation required.
4. **Scaled item rasterization at 0.75x** — visual quality is a runtime-only judgment.
5. **Decompile provenance.** Vanilla signatures come from a third-party 26.2-cycle decompile, cross-corroborated by Fabric API's 26.2 branch wherever possible. Types and descriptors should be right; parameter *names* may differ (harmless).
6. **`sendUnattendedCommand` coverage** — if command interception must be exhaustive, write the extra mixin; the Fabric event does not cover it.
