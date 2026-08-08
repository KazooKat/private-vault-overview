# PVO v1.2 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tweakeroo shulker peek fires from the gallery; ender chest tile merges right-aligned into the ★ Bookmarked row; 24 preset color swatches join the hex field in the editor.

**Architecture:** Three independent slices. (1) is a second tooltip call in `GalleryScreen` exploiting first-call-wins dedup so malilib's mixin fires without changing what is displayed. (2) is pure geometry in `TileLayout.walk` — the ender section folds into the favorites section with a right-aligned pinned tile; no drag/data changes. (3) is a bare-JVM `ColorPalette` constant list plus a swatch grid and click handler in `EditVaultScreen` that funnels through the existing hex-box responder.

**Tech Stack:** Fabric on MC 26.2 (unobfuscated, no mappings), Java 25, JUnit 5 unit tests (`gradlew test`), fabric-client-gametest (`gradlew runClientGameTest`).

## Global Constraints

- MC 26.2 API: `GuiGraphicsExtractor`, `extractRenderState`, event-record input handlers (`MouseButtonEvent`), `minecraft.gui.setScreen`.
- Unit tests must run on a bare JVM — no Minecraft types in `TileLayout`, `ColorParse`, `ColorPalette`.
- ARGB colors always carry `0xFF` alpha; `0` means unset.
- Baseline before any change: run `gradlew test`, record counts (README says 181).
- Commit per task on `feature/v1.2-features`.

---

### Task 1: TileLayout — ender tile merged right-aligned into the bookmarked row

**Files:**
- Modify: `src/client/java/com/pvo/client/gui/TileLayout.java` (walk(), placeRow stays; ENDER_LABEL removed)
- Test: `src/test/java/com/pvo/gui/TileLayoutTest.java` (ender block rewritten)

**Interfaces:**
- Consumes: existing `Metrics.layout/sections/contentHeight(Integer enderId, List<Integer> favoriteIds, List<Integer> normalIds, int viewW, int scrollY)` — signatures unchanged.
- Produces: same signatures; new geometry. `ENDER_LABEL` constant deleted (gametest reference updated in Task 5).

- [ ] **Step 1: Rewrite the ender-section tests to the merged geometry** — replace the five tests under `// ender chest section` with:

```java
/** The pinned tile shares the bookmarked row, flush right; that section owns it now. */
@Test void theEnderTileSharesTheBookmarkedRow() {
    var placed = TileLayout.layout(ENDER, List.of(7), List.of(1, 2), 800, 0);
    assertEquals(List.of(ENDER, 7, 1, 2, -1), placed.stream().map(TileLayout.Placed::entryId).toList());

    var ender = placed.get(0).rect();
    var fav = placed.get(1).rect();
    assertEquals(fav.y(), ender.y(), "same row as the first bookmarked tile");
    assertEquals(800 - TileLayout.GAP - TileLayout.TILE_W, ender.x(), "flush against the right edge");
    assertEquals(TileLayout.GAP, fav.x(), "bookmarks still flow from the left");

    var sections = TileLayout.sections(ENDER, List.of(7), List.of(1, 2), 800, 0);
    assertEquals(List.of(TileLayout.FAVORITES_LABEL, TileLayout.NORMALS_LABEL),
            sections.stream().map(TileLayout.Section::label).toList());
}

/** No bookmarks: the section still shows, holding only the pinned tile. */
@Test void theEnderTileAloneStillGetsTheBookmarkedSection() {
    var placed = TileLayout.layout(ENDER, List.of(), List.of(), 800, 0);
    assertEquals(List.of(ENDER, -1), placed.stream().map(TileLayout.Placed::entryId).toList());
    assertTrue(placed.get(0).rect().y() < placed.get(1).rect().y());

    var sections = TileLayout.sections(ENDER, List.of(), List.of(), 800, 0);
    assertEquals(List.of(TileLayout.FAVORITES_LABEL, TileLayout.NORMALS_LABEL),
            sections.stream().map(TileLayout.Section::label).toList());
}

/** Turned off it takes no room at all: no tile, no heading, no height. */
@Test void noEnderIdMeansNoEnderTileAtAll() {
    var ids = List.of(1, 2);
    assertEquals(List.of(1, 2, -1),
            TileLayout.layout(null, List.of(), ids, 800, 0).stream().map(TileLayout.Placed::entryId).toList());
    assertEquals(List.of(TileLayout.NORMALS_LABEL),
            TileLayout.sections(null, List.of(), ids, 800, 0).stream().map(TileLayout.Section::label).toList());
    assertTrue(TileLayout.contentHeight(ENDER, List.of(), ids, 800)
            > TileLayout.contentHeight(null, List.of(), ids, 800));
}

/** The first row stops a full gap short of the pinned tile; the overflow wraps to a full-width row. */
@Test void bookmarksLeaveTheEnderTileItsRoom() {
    // 800px fits six columns; the pinned tile takes the right edge, so five bookmarks fit beside it.
    var placed = TileLayout.layout(ENDER, List.of(1, 2, 3, 4, 5, 6, 7), List.of(), 800, 0);
    var ender = placed.get(0).rect();

    for (int i = 1; i <= 5; i++) {
        assertEquals(ender.y(), placed.get(i).rect().y(), "bookmark " + i + " on the pinned row");
        assertTrue(placed.get(i).rect().x() + placed.get(i).rect().w() + TileLayout.GAP <= ender.x(),
                "bookmark " + i + " clear of the pinned tile");
    }
    assertTrue(placed.get(6).rect().y() > ender.y(), "the sixth bookmark wraps");
    assertEquals(TileLayout.GAP, placed.get(6).rect().x(), "the second row starts at the left margin");
}

/** A window too narrow to share the row: the pinned tile keeps it, bookmarks start below. */
@Test void aOneColumnWindowGivesTheEnderTileTheWholeRow() {
    var placed = TileLayout.layout(ENDER, List.of(7), List.of(), TileLayout.TILE_W + 2 * TileLayout.GAP, 0);
    assertEquals(TileLayout.GAP, placed.get(0).rect().x(), "clamped to the margin, not off-screen");
    assertTrue(placed.get(1).rect().y() > placed.get(0).rect().y(), "the bookmark drops to the next row");
}

/** The measured height still covers every tile once the pinned one is in the layout. */
@Test void contentHeightCoversTheEnderTileToo() {
    var normals = List.of(1, 2, 3);
    int h = TileLayout.contentHeight(ENDER, List.of(9), normals, 400);
    for (var p : TileLayout.layout(ENDER, List.of(9), normals, 400, 0)) {
        assertTrue(p.rect().y() + p.rect().h() <= h);
    }
}

/** Pinned means placed, not fixed: it scrolls with the rest or it would overdraw them. */
@Test void theEnderTileScrollsWithTheRest() {
    var a = TileLayout.layout(ENDER, List.of(), List.of(1), 400, 0);
    var b = TileLayout.layout(ENDER, List.of(), List.of(1), 400, 30);
    assertEquals(a.get(0).rect().y() - 30, b.get(0).rect().y());
}

/** Sharing a row must not mean sharing pixels, at any bookmark count. */
@Test void theEnderTileOverlapsNothing() {
    for (int favs = 0; favs <= 8; favs++) {
        var ids = IntStream.rangeClosed(1, favs).boxed().toList();
        var placed = TileLayout.layout(ENDER, ids, List.of(90, 91), 800, 0);
        for (int i = 0; i < placed.size(); i++) {
            for (int j = i + 1; j < placed.size(); j++) {
                var a = placed.get(i).rect();
                var b = placed.get(j).rect();
                boolean apart = a.x() + a.w() <= b.x() || b.x() + b.w() <= a.x()
                        || a.y() + a.h() <= b.y() || b.y() + b.h() <= a.y();
                assertTrue(apart, favs + " favs: tiles " + placed.get(i).entryId()
                        + " and " + placed.get(j).entryId() + " overlap");
            }
        }
    }
}
```

Also update `sectionLabelsStayAboveTheirTilesAtEveryPitch` (expects 3 sections → now 2) and
`theEnderSectionSitsAboveEverything`-style references elsewhere in the file.

- [ ] **Step 2: Run to verify the new tests fail** — `gradlew test --tests "com.pvo.gui.TileLayoutTest"`; expect the merged-geometry tests red, e.g. `theEnderTileSharesTheBookmarkedRow` failing on section labels.

- [ ] **Step 3: Implement in `TileLayout.walk`** — remove the ender block, fold into the favorites block:

```java
boolean showFavorites = enderId != null || (favoriteIds != null && !favoriteIds.isEmpty());

if (showFavorites) {
    if (sectionsOut != null) {
        sectionsOut.add(new Section(FAVORITES_LABEL, GAP, y - scrollY));
    }
    y += SECTION_LABEL_H;

    if (enderId != null) {
        int tileW = tileW();
        int enderX = Math.max(GAP, viewW - GAP - tileW);
        if (tilesOut != null) {
            tilesOut.add(new Placed(enderId, new Rect(enderX, y - scrollY, tileW, tileH())));
        }
        // First row: as many bookmarks as fit a full gap short of the pinned tile.
        int cap = Math.max(0, (enderX - tileW - 2 * GAP) / (tileW + GAP) + 1);
        List<Integer> favs = favoriteIds == null ? List.of() : favoriteIds;
        List<Integer> first = favs.subList(0, Math.min(cap, favs.size()));
        List<Integer> rest = favs.subList(first.size(), favs.size());
        placeRow(first, null, cols, y, scrollY, tilesOut);   // never wraps: first.size() <= cap <= cols
        y += tileH() + GAP;                                   // the pinned tile guarantees the row exists
        y = placeRow(rest, null, cols, y, scrollY, tilesOut);
    } else {
        y = placeRow(favoriteIds, null, cols, y, scrollY, tilesOut);
    }
}
```

Delete `ENDER_LABEL`. Keep `Placed` order ender-first (draw/hit order unchanged).
Note `(enderX - tileW - 2*GAP)` can be negative — Java int division truncates toward zero, so add
the `Math.max(0, …)` around the whole expression **and** guard `cap` computation against
`enderX < tileW + 2*GAP` producing `+1` from a negative division: compute as
`int cap = enderX >= tileW + 2 * GAP ? (enderX - tileW - 2 * GAP) / (tileW + GAP) + 1 : 0;`.

- [ ] **Step 4: Run the full unit suite** — `gradlew test`; expect green, count matches baseline plus new tests.

- [ ] **Step 5: Commit** — `git add src/client/java/com/pvo/client/gui/TileLayout.java src/test/java/com/pvo/gui/TileLayoutTest.java && git commit -m "feat: ender chest tile joins the bookmarked row, right-aligned"`

### Task 2: GalleryScreen — fire the Tweakeroo tooltip hook

**Files:**
- Modify: `src/client/java/com/pvo/client/gui/GalleryScreen.java:556-561`

**Interfaces:**
- Consumes: `GuiGraphicsExtractor.setTooltipForNextFrame(Font, ItemStack, int, int)` (26.2, javap-verified) — first-call-wins dedup.

- [ ] **Step 1: Add the second tooltip call** after the existing lines-overload call:

```java
g.setTooltipForNextFrame(font, countedTooltip(hoveredStack), hoveredStack.getTooltipImage(),
        mouseX, mouseY, hoveredStack.get(DataComponents.TOOLTIP_STYLE));
// A second submission of the same stack, through the overload that takes it whole. The
// tooltip it builds is discarded -- setTooltipForNextFrameInternal keeps the first tooltip
// of the frame, and the counted one above got there first -- but mods hook this overload
// to see the stack itself: malilib injects at its TAIL and hands the stack to Tweakeroo,
// which is what makes its shulker box preview work over these cells. Without such a mod
// the call builds a tooltip nobody shows, once per hovered frame, which is cheap.
g.setTooltipForNextFrame(font, hoveredStack, mouseX, mouseY);
```

- [ ] **Step 2: Compile** — `gradlew compileClientJava` (or full `gradlew build -x test`); expect success.
- [ ] **Step 3: Commit** — `git add src/client/java/com/pvo/client/gui/GalleryScreen.java && git commit -m "feat: fire the ItemStack tooltip overload so Tweakeroo's shulker peek works"`

### Task 3: ColorPalette — 24 preset colors

**Files:**
- Create: `src/client/java/com/pvo/client/data/ColorPalette.java`
- Test: `src/test/java/com/pvo/data/ColorPaletteTest.java`

**Interfaces:**
- Produces: `public static final int[] COLORS` (24 opaque ARGB ints, dye colors first in vanilla order, then the 8 extras). No Minecraft imports.

- [ ] **Step 1: Read the real dye values from the jar** — `javap -c -p -classpath ~/.gradle/caches/fabric-loom/26.2/minecraft-client-only.jar net.minecraft.world.item.DyeColor` and copy the 16 texture-diffuse RGB values from the static initializer into the constant list. Do not trust remembered values.
- [ ] **Step 2: Write the failing test:**

```java
package com.pvo.data;

import com.pvo.client.data.ColorPalette;
import com.pvo.client.data.ColorParse;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ColorPaletteTest {
    @Test void twentyFourDistinctColors() {
        assertEquals(24, ColorPalette.COLORS.length);
        assertEquals(24, Arrays.stream(ColorPalette.COLORS).distinct().count());
    }

    /** Every preset is a colour the rest of the mod can store: opaque, and never the 0 that means unset. */
    @Test void everyPresetIsOpaqueAndSet() {
        for (int c : ColorPalette.COLORS) {
            assertEquals(0xFF000000, c & 0xFF000000, String.format("#%08X not opaque", c));
            assertNotEquals(0, c);
        }
    }

    /** Clicking a swatch writes format(color) into the hex box; the responder parses it back. */
    @Test void everyPresetSurvivesTheHexFieldRoundTrip() {
        for (int c : ColorPalette.COLORS) {
            assertEquals(c, ColorParse.parse(ColorParse.format(c)));
        }
    }
}
```

- [ ] **Step 3: Run to verify it fails** — `gradlew test --tests "com.pvo.data.ColorPaletteTest"`; expect compile failure (ColorPalette missing).
- [ ] **Step 4: Implement** `ColorPalette` with the 16 jar-read dye values + gold `0xFFFFAA00`, teal `0xFF008080`, sky `0xFF87CEEB`, lavender `0xFFB57EDC`, mint `0xFF98FF98`, hot pink `0xFFFF69B4`, maroon `0xFF800000`, navy `0xFF000080`.
- [ ] **Step 5: Run the suite** — `gradlew test`; green.
- [ ] **Step 6: Commit** — `git add src/client/java/com/pvo/client/data/ColorPalette.java src/test/java/com/pvo/data/ColorPaletteTest.java && git commit -m "feat: 24-color preset palette"`

### Task 4: EditVaultScreen — swatch grid

**Files:**
- Modify: `src/client/java/com/pvo/client/gui/EditVaultScreen.java`

**Interfaces:**
- Consumes: `ColorPalette.COLORS`, `ColorParse.format(int)`, existing `onColorTyped` responder.

- [ ] **Step 1: Add constants + field** — `SWATCH_PITCH = 16`, `SWATCHES_PER_ROW = 12`, `PALETTE_ROWS = 2`, `PALETTE_H = PALETTE_ROWS * SWATCH_PITCH`; grow `BLOCK_H` (and `ENDER_BLOCK_H` derives) by `PALETTE_H + GAP`; promote the local `colorBox` to a field (null-checked like `nameBox`); record `paletteY` in `init()` between the color row and the icon row (`paletteY = y; y += PALETTE_H + GAP;`).
- [ ] **Step 2: Draw the grid** in `extractRenderState` — for each of the 24: `x = left + (i % 12) * SWATCH_PITCH`, `y = paletteY + (i / 12) * SWATCH_PITCH`, `g.fill(x, y, x + SWATCH, y + SWATCH, color)` + `g.outline(x, y, SWATCH, SWATCH, COL_SWATCH_FRAME)`.
- [ ] **Step 3: Click handler** — override `mouseClicked(MouseButtonEvent event, boolean doubleClick)`: left button inside the grid → index from `(mx - left) / SWATCH_PITCH`, `(my - paletteY) / SWATCH_PITCH` (per-cell: only count hits inside the 12px square, not the 4px gap), then `colorBox.setValue(ColorParse.format(ColorPalette.COLORS[index]))` and return true; otherwise `super`.
- [ ] **Step 4: Compile** — `gradlew build -x test`; success.
- [ ] **Step 5: Commit** — `git add src/client/java/com/pvo/client/gui/EditVaultScreen.java && git commit -m "feat: preset color swatches in the vault editor"`

### Task 5: Gametest — merged ender assertions + swatch click

**Files:**
- Modify: `src/gametest/java/com/pvo/gametest/VaultOverviewClientGameTest.java` (`enderChestTile()`, the edit-screen color flow)

- [ ] **Step 1: Update `enderChestTile()`** — replace the "ender heading above bookmarked heading" assertion with: sections contain no `"Ender Chest"` label; the ender tile's rect is right-aligned (`x + w == screen.width - GAP`) and shares its y with the first bookmarked tile when one exists.
- [ ] **Step 2: Add a swatch click** to the edit-screen flow — open a vault's editor, click swatch index 0, assert the entry's `colorArgb` equals `ColorPalette.COLORS[0]`, screenshot.
- [ ] **Step 3: Run** — `gradlew runClientGameTest`; green.
- [ ] **Step 4: Commit** — `git add src/gametest/java/com/pvo/gametest/VaultOverviewClientGameTest.java && git commit -m "test: gametest coverage for merged ender row and color swatches"`

### Task 6: README + screenshots + final gates

**Files:**
- Modify: `README.md` ("The ender chest" section, "Colors" section)
- Modify: `docs/screenshots/gallery-ender.png` and any shot showing the old pinned section (copy from the Task 5 run's `build/run/clientGameTest/screenshots`)

- [ ] **Step 1: README** — rewrite "The ender chest" positioning paragraph (own section → rightmost slot of the ★ Bookmarked row); add a Colors paragraph for the 24 presets (16 dye colors + 8 extras, click to fill the hex field).
- [ ] **Step 2: Screenshots** — copy the refreshed `gallery-ender` (and edit-screen shot with swatches) from the gametest run into `docs/screenshots/`.
- [ ] **Step 3: Final gates** — `gradlew test` (report counts vs baseline) and `gradlew build`; both green.
- [ ] **Step 4: Commit** — `git add README.md docs/screenshots && git commit -m "docs: v1.2 README and screenshots"`
