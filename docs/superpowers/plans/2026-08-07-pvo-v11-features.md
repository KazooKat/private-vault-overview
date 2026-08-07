# Private Vault Overview v1.1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Seven v1.1 features per the spec's "v1.1 amendment" section: per-server settings + SettingsScreen, auto-add typed vaults, auto-naming from vault titles, per-vault color coding, stack-count tooltip/numbers, custom drag-sort, and red-shaded NO DATA visuals.

**Architecture:** Purely additive on v1.0.0 (`745cdfb`). New MC-free logic (auto-add parse, sort ordering) follows the established seam: pure classes in `com.pvo.client.data`/`gui` + JUnit; MC-bound wiring in CaptureGlue/screens follows their existing patterns. Profile format stays version 1 — all new fields default via Gson initializers.

**Tech Stack:** unchanged (Fabric MC 26.2, Java 25, JUnit 5, client gametest).

## Global Constraints

- Everything in the v1.0 plan's Global Constraints still binds (Mojang names, ARGB colors, `extractRenderState`, `gui.setScreen`, event-object input, etc.). The codebase itself is now the primary API reference — follow the patterns in `GalleryScreen`/`EditVaultScreen`/`CaptureGlue`/`ProfileManager`; research docs in `docs/superpowers/research/` remain authoritative for API shapes.
- Known house facts (do not re-derive): Loom 1.17.18 test classpath already sees client sources; `BuiltInRegistries` lookups gate on `containsKey`; `setInitialFocus()` must be overridden not called; per-screen ScreenEvents listeners drop on resize (Session pattern in CaptureGlue handles it); stored command = wire form (`forSending` at storage, verbatim at send, `normalize` for matching only); never rewrite `contents` not freshly captured; ProfileStore.load/save throw UncheckedIOException (ProfileManager wraps).
- New profile fields MUST have Gson field initializers so absent keys default correctly (pattern: `VaultProfile.formatVersion`). formatVersion stays 1.
- Suite baseline at branch start: 62 tests, 0 failures. Every task ends with the FULL suite green (`.\gradlew.bat cleanTest test`) + `build` green. Tasks touching client wiring/screens also boot-check `runClient`; Task 7 runs the gametest.
- Commit per task; stage only files touched.

---

### Task 1: Data model + settings fields

**Files:**
- Modify: `src/client/java/com/pvo/client/data/VaultEntry.java`, `src/client/java/com/pvo/client/data/VaultProfile.java`
- Test: `src/test/java/com/pvo/data/ProfileStoreTest.java` (add methods)

**Interfaces:**
- Consumes: existing model.
- Produces: `VaultEntry` += `public int colorArgb = 0;` (0 = unset) and `public int sortIndex = 0;`. `VaultProfile` += `public String commandBase = "pv";`, `public boolean autoNaming = false;`, `public boolean showStackNumbers = false;`, `public boolean customSort = false;`. `VaultProfile.createNext()` sets the new entry's `sortIndex` to (max existing sortIndex)+1 and builds its default command from `commandBase` (not hardcoded "pv"): `command = commandBase + " " + id`.

- [ ] **Step 1: Failing tests** (add to ProfileStoreTest): round-trip preserves all six new fields (set non-defaults, save, load, assert); absent keys in a raw JSON literal default correctly (write `{"formatVersion":1,"entries":[{"id":1}]}`, assert loaded profile has commandBase "pv", autoNaming false, showStackNumbers false, customSort false, entry colorArgb 0, sortIndex 0); `createNext()` on a profile with `commandBase = "vault"` yields command `"vault 3"` (after two creates); `createNext()` sortIndex increments past max.
- [ ] **Step 2: Run, see fail. Step 3: Implement. Step 4: Full suite green (62 → 66+). Step 5: Commit** `feat: v1.1 data model - settings, color, sort index`

---

### Task 2: Auto-add typed vaults

**Files:**
- Create: `src/client/java/com/pvo/client/data/AutoAdd.java`
- Modify: `src/client/java/com/pvo/client/capture/CaptureGlue.java`
- Test: `src/test/java/com/pvo/data/AutoAddTest.java`

**Interfaces:**
- Produces: `AutoAdd.parseIndex(String sentCommand, String commandBase) -> OptionalInt` — MC-free: normalize both (reuse `CommandMatcher.normalize` semantics), match `<base> <positive integer>` exactly (no extra args), return the integer. `AutoAdd.createFor(VaultProfile p, int vaultNumber) -> VaultEntry` — creates entry named "Vault N" with command `p.commandBase + " " + N` and next sortIndex; **id is `nextId()` as usual, N only appears in name/command**; if an entry with that normalized command already exists, return it instead (idempotent).
- CaptureGlue COMMAND listener: current behavior when `match` hits; when it misses, `AutoAdd.parseIndex` → on hit, `createFor` + `ProfileManager.saveCurrent()` + arm. (Read the existing listener first; keep it one small block.)

- [ ] **Step 1: Failing tests**: parseIndex hits on "pv 7"/" /PV  7 " with base "pv"; misses on "pv" (no number), "pv 7 extra", "pvx 7", "home 7" with base "pv"; hits "vault 3" with base "vault"; createFor is idempotent (second call returns same entry, entries size unchanged); createFor numbering: on empty profile, "pv 7" creates entry id 1 command "pv 7" name "Vault 7".
- [ ] **Step 2-4: RED → implement → full suite green. Step 5: Wire CaptureGlue** (compile + boot gate). **Step 6: Commit** `feat: auto-add vault tiles from typed commands`

---

### Task 3: Auto-naming + state visuals + color render

**Files:**
- Modify: `src/client/java/com/pvo/client/capture/CaptureGlue.java`, `src/client/java/com/pvo/client/gui/GalleryScreen.java`

**Interfaces:**
- Auto-naming: CaptureGlue's Session captures `screen.getTitle().getString()` at bind time; in `commit()`, if `ProfileManager.current().autoNaming` and the title is non-blank, set `entry.displayName = title.trim()` (cap length ~48).
- State visuals in GalleryScreen: three states — never seen (`rows==0 && contents==null`): tile background `0xFF3A2626`-ish dark red tint, cell fills red-tinted (`0xFF4A2E2E`), watermark text "NO DATA" in `0xFFFF5555`; seen-but-empty (contents present, all stacks empty): render the normal slot grid exactly like a seen vault (which it is), NO watermark, normal colors; seen-with-items: unchanged.
- Color render: when `entry.colorArgb != 0`, tile border uses it (hover still brightens: blend toward white or draw white), header name text uses it; otherwise current grays. Keep ARGB discipline — a stored `0xRRGGBB` without alpha must be OR'd with `0xFF000000` at render (store what the user typed; force opaque on draw).
- Quick-bookmark star on tile: on hover, draw a "★" button immediately LEFT of the existing pencil edit zone (same 12×12 zone size, same hover-only visibility): gold `0xFFFFD700` when `entry.bookmarked`, gray `0xFF999999` when not. `mouseClicked` in that zone toggles `entry.bookmarked` + `ProfileManager.saveCurrent()` and does NOT run the command or open the editor (hit-test the star zone BEFORE the tile-body branch, exactly like the pencil zone). The existing header star badge (shown when bookmarked) moves left or merges with this button so the two stars don't double-draw — implementer's call, note it. Tile re-sections (favorites ↔ normal) on the next frame automatically since layout derives from the profile.

- [ ] **Step 1: Implement** (no unit-testable logic beyond what exists; follow current render code style). **Step 2: Full suite green + build + runClient boot. Step 3: Commit** `feat: auto-naming, red no-data, per-vault colors`

---

### Task 4: Stack counts

**Files:**
- Modify: `src/client/java/com/pvo/client/gui/GalleryScreen.java`

**Interfaces:**
- Cell tooltip: replace the plain item tooltip with `setTooltipForNextFrame(font, List.of(stack.getHoverName(), Component.literal("Count: " + stack.getCount())), Optional.empty(), x, y)` (research §3 lists this overload). Count line only when count > 0; keep full item tooltip if simpler — but count must be visible either way.
- `showStackNumbers` on: for each non-empty cell with count > 1, draw the count bottom-right of the cell at half scale (translate/scale pattern, white text `0xFFFFFFFF` with shadow), AFTER the item so it draws on top.
- Hold-Left-Shift override: digits also render while Left Shift is held, i.e. the render condition is `profile.showStackNumbers || leftShiftDown`. Detect per frame in `extractRenderState` — specifically LEFT shift (user spec): `InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_SHIFT)` (**VERIFY** the exact `isKeyDown`/window-handle accessor names via javap; `Screen.hasShiftDown()` catches both shifts and is the fallback if the left-only form isn't practical — note which you shipped).

- [ ] **Step 1: Implement. Step 2: Full suite + build + boot. Step 3: Commit** `feat: stack count tooltip and optional cell numbers`

---

### Task 5: SettingsScreen + color field in editor

**Files:**
- Create: `src/client/java/com/pvo/client/gui/SettingsScreen.java`
- Modify: `src/client/java/com/pvo/client/gui/GalleryScreen.java` (gear button), `src/client/java/com/pvo/client/gui/EditVaultScreen.java` (color field)

**Interfaces:**
- `SettingsScreen()` (no args; reads/writes `ProfileManager.current()`): centered column following EditVaultScreen's exact widget patterns — EditBox "Vault command base" (writes `commandBase`, store via `CommandMatcher.forSending` so a typed "/pv" is stored "pv"), four toggle buttons ("Auto-naming: On/Off", "Stack numbers: On/Off", "Custom sort: On/Off", "Auto-add typed vaults: On/Off") flipping their booleans + setMessage — `autoAdd` is a NEW `VaultProfile` field this task adds (`public boolean autoAdd = true;`, default ON, round-trip + absent-key tests like Task 1's), and this task also adds the one-line guard in CaptureGlue's auto-add branch (`profile.autoAdd &&` — Task 2 review carry), Done → `saveCurrent()` + back to GalleryScreen. Esc = Done. Null-profile-path safe (settings write to the in-memory profile regardless; save no-ops when unsaveable — existing behavior).
- Gallery gear: "⚙" text button in the title bar right edge (follow the existing title-bar draw; use `Button.builder` widget, NOT hand hit-testing, since it sits outside the scissored viewport). If ⚙ risks tofu, label it "Settings" — implementer checks a screenshot in Task 7, default to the word if unsure (house precedent: Task 8 chose words over glyphs).
- EditVaultScreen color: EditBox "Color (hex, blank = none)" seeded from `colorArgb == 0 ? "" : String.format("#%06X", colorArgb & 0xFFFFFF)`; responder parses `#RRGGBB`/`RRGGBB` → `colorArgb = 0xFF000000 | rgb` (invalid/blank → 0, never crash); a 12×12 live swatch drawn next to it in `extractRenderState`.

- Duplicate-command guard (Task 2 review carry — auto-add made this reachable): typing `/pv 2` auto-adds a tile commanding `pv 2` (id 1); clicking "+" then creates id 2 whose derived command is ALSO `pv 2` — two tiles, second one permanently dead (first match wins). Fix in `VaultProfile.createNext()`: the command/name number must be the smallest positive integer k such that no existing entry's normalized command equals `normalize(base + " " + k)` (id stays `nextId()`, decoupled). Name becomes "Vault k". Unit tests: fresh profile → "pv 1"; after auto-add of "pv 2", createNext yields command "pv 1" then next "pv 3" (skips 2); collision check uses normalize (case/slash-insensitive).

- [ ] **Step 1: Failing tests for the createNext guard + autoAdd field round-trip. Step 2: RED → implement → green. Step 3: Implement the three screens/fields. Step 4: Full suite + build + runClient boot. Step 5: Commit** `feat: settings screen and vault color picker`

---

### Task 6: Custom sorting + drag

**Files:**
- Modify: `src/client/java/com/pvo/client/gui/TileLayout.java` (pure helper), `src/client/java/com/pvo/client/gui/GalleryScreen.java`, `src/client/java/com/pvo/client/data/VaultProfile.java` (order helper)
- Test: `src/test/java/com/pvo/gui/TileLayoutTest.java`, `src/test/java/com/pvo/data/ProfileStoreTest.java` (order helper tests may live here or a new file)

**Interfaces:**
- `VaultProfile.orderedIds(boolean customSort) -> List<Integer>` — MC-free: numeric mode = ids ascending (current behavior); custom = by `sortIndex` ascending, ties by id. `VaultProfile.moveBefore(int draggedId, int targetIdOrMinusOne)` — reassigns `sortIndex` values (simple renumber 0..n-1 after reorder; -1 = move to end). Bookmarked/normal partition happens AFTER ordering, as today.
- `TileLayout.insertionIndex(List<Placed> placed, double mx, double my) -> int` — MC-free: given the currently laid-out tiles of ONE section and a cursor, return the index the dragged tile would drop at (nearest slot by tile-center distance; end if past last). Unit-test it.
- GalleryScreen: sort toggle button in title bar ("Sort: Numeric"/"Sort: Custom", writes `customSort`, saves); when custom mode: `mouseClicked` on a tile body starts a potential drag (record entry + press pos) instead of instantly running the command — command runs on `mouseReleased` iff the cursor never moved >4px (click vs drag discrimination); while dragging, tile renders semi-transparent at cursor (draw last, outside scissor is fine) and a highlight line shows the insertion slot; on release over its own section, `moveBefore` + save. Dragging across sections is a no-op (favorites stay favorites). Numeric mode: exact current click behavior, zero drag code active.

- [ ] **Step 1: Failing tests** for `orderedIds` (numeric, custom, ties), `moveBefore` (start/middle/end/-1, renumber invariant), `insertionIndex` (before first, between, past end). **Step 2-3: RED → implement pure parts → green. Step 4: GalleryScreen wiring. Step 5: Full suite + build + boot. Step 6: Commit** `feat: custom sort mode with drag reorder`

---

### Task 7: Vault item search

**Files:**
- Create: `src/client/java/com/pvo/client/gui/SearchMatcher.java`
- Modify: `src/client/java/com/pvo/client/gui/GalleryScreen.java`
- Test: `src/test/java/com/pvo/gui/SearchMatcherTest.java`

**Interfaces:**
- `SearchMatcher.matches(String query, String idPath, String displayName) -> boolean` — MC-free: blank query → true (everything "matches" = no filtering); else case-insensitive contains on either input (null-safe on all three). Unit-test: blank/null query passes all; "dia" matches idPath "diamond_ore"; matches displayName "Block of Diamond" case-insensitively; "xyz" matches neither; null idPath/displayName tolerated.
- GalleryScreen: `EditBox` search field in the title bar LEFT side (buttons stay right; follow IconPickerScreen's search-box pattern incl. the `setInitialFocus` override caution — but do NOT steal focus on open: gallery's primary interaction stays clicking, so no initial focus on the box). Per frame, when query non-blank: for each rendered mini-cell, `SearchMatcher.matches(query, itemIdPath, stack.getHoverName().getString())` — match → draw a highlight outline over the cell (`0xFFFFD700`); no match → after drawing the item, `fill` the cell with translucent black `0xB0000000` (dims it). Unseen (NO DATA) tiles render as before (nothing to search). Compute the item id path once per cell via the icon-cache pattern (`BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath()`).
- Keybind interplay (critical): when the search box is focused, `keyPressed` must route to the box FIRST and must NOT let the gallery-close keybind fire (grave is a printable char — without this guard typing "`" or the bound key closes the screen). Esc while the box is focused clears/unfocuses the box instead of closing the gallery; Esc with box unfocused closes as today.

- [ ] **Step 1: Failing SearchMatcher tests. Step 2-3: RED → implement → green. Step 4: GalleryScreen wiring. Step 5: Full suite + build + boot. Step 6: Commit** `feat: vault item search with highlight and dim`

---

### Task 8: Gametest extension + README + polish

**Files:**
- Modify: `src/gametest/java/com/pvo/gametest/VaultOverviewClientGameTest.java`, `README.md`, screenshots in `docs/screenshots/`

**Interfaces:** consumes everything.

- [ ] **Step 1: Extend the gametest** (follow its existing phase style) with, minimum: (g) search — type a query in the search bar, screenshot showing highlight + dim, assert typing the bound close key into the box did NOT close the screen; (a) auto-add — send `pv 2` via the connection (no tile exists), assert a "Vault 2" entry appears in the profile and capture binds when the test container opens; (b) settings screen — open via gear button click, toggle stack numbers + custom sort, Done, assert persisted fields; (c) color — set a hex color via EditVaultScreen's field, screenshot the tinted tile; (d) red NO DATA — screenshot; (e) stack numbers on — screenshot showing digits; (f) custom sort persistence — call the same click-path a user would where feasible, else set sortIndex via UI drag if the input API allows drag (mouse press-move-release), else assert `orderedIds` effect through the profile after `moveBefore` triggered by a scripted drag; document exactly which input path was used. Read the new screenshots yourself and report what they show.
- [ ] **Step 2: README** — new "Settings" section (gear, four settings, auto-naming overwrite semantics), auto-add behavior, colors, counts, custom sort, updated screenshots (swap stale ones).
- [ ] **Step 3: Full gate**: `cleanTest test` green, `clean build` green, `runClientGameTest` green. **Step 4: Commit** `feat: v1.1 gametest coverage, readme`

---

### Task 9: Ender chest tile

**Files:**
- Modify: `src/client/java/com/pvo/client/data/VaultProfile.java`, `src/client/java/com/pvo/client/data/CommandMatcher.java` or `AutoAdd.java` (matching), `src/client/java/com/pvo/client/capture/CaptureGlue.java`, `src/client/java/com/pvo/client/gui/GalleryScreen.java`, `src/client/java/com/pvo/client/gui/SettingsScreen.java`
- Test: `src/test/java/com/pvo/data/ProfileStoreTest.java` (+ matching tests wherever the alias logic lands)

**Interfaces:**
- `VaultProfile` += `public VaultEntry enderChest = null;` (lazily created) and `public boolean showEnderChest = true;`. Helper `VaultEntry enderChestEntry()` — creates-on-first-access with id `-100` (sentinel outside normal id space; document it), name "Ender Chest", command "ec", icon `minecraft:ender_chest`, and returns it. Persisted as its own JSON key (Gson handles the field automatically); round-trip + absent-key-defaults tests required. The ender entry is exempt from `delete()`, `orderedIds()`, auto-add, and `nextId()` (verify by reading those — they operate on `entries`, which never contains it; assert in a test that `byId(-100)` misses so no code path confuses it).
- Matching: sent command arms the ender capture when `normalize(sent)` equals any of: `normalize(enderChest.command)`, `"ec"`, `"enderchest"`. MC-free (extend the existing matcher surface, e.g. `CommandMatcher.matchWithEnder(sent, profile) -> OptionalInt` returning -100 for ender hits, or an equivalent shape — keep `match` itself untouched for normal entries and test the new path incl. "vault entries win over ender aliases when a user configured a colliding command").
- CaptureGlue: ender hit arms with entryId -100; commit path resolves -100 → `profile.enderChestEntry()` instead of `byId` (one branch; everything else identical — snapshot, rows, lastSeen, decode-cache invalidation keyed by -100 works as-is since the cache is id-keyed).
- GalleryScreen: when `showEnderChest`, an "Ender Chest" section renders ABOVE favorites containing exactly the ender tile (reuse the section-label machinery in TileLayout — pass it as a third id list, or prepend a one-tile section; keep TileLayout MC-free and unit-test the new section's placement). Tile renders/hovers/clicks exactly like a vault tile (click sends `enderChest.command` verbatim; star/pencil zones: pencil opens EditVaultScreen(-100) — EditVaultScreen's `byId` lookup must resolve -100 via `enderChestEntry()` too, with Delete hidden or disabled for it; NO star (bookmarking it is meaningless — it's already pinned; omit the zone).
- SettingsScreen: add toggle "Ender chest tile: On/Off" → `showEnderChest`.

- [ ] **Step 1: Failing tests** (profile round-trip of enderChest + showEnderChest; absent-key defaults; enderChestEntry lazy-create idempotent; alias matching incl. collision precedence; TileLayout ender section placement). **Step 2-3: RED → implement pure parts → green. Step 4: wire glue + screens. Step 5: Full suite + build + boot. Step 6: Commit** `feat: pinned ender chest tile`

---

### Task 10: Tile size setting

**Files:**
- Modify: `src/client/java/com/pvo/client/gui/TileLayout.java`, `src/client/java/com/pvo/client/gui/GalleryScreen.java`, `src/client/java/com/pvo/client/gui/SettingsScreen.java`, `src/client/java/com/pvo/client/data/VaultProfile.java`
- Test: `src/test/java/com/pvo/gui/TileLayoutTest.java`, `src/test/java/com/pvo/data/ProfileStoreTest.java`

**Interfaces:**
- `VaultProfile` += `public int tileCell = 12;` (valid: 12/15/18; absent-key default 12; round-trip test; a helper `int effectiveTileCell()` clamps anything else to 12).
- `TileLayout`: parametrize geometry on the cell pitch. Keep the existing static constants as the 12-px defaults for compatibility, but layout entry points gain a `cell` parameter (or a small `TileLayout.Metrics of(int cell)` value object — implementer's structural call, MC-free either way): `TILE_W = 16 + 9*cell`, tile height/grid origin derive from the SAME formulas currently hardcoded (read them, don't invent: header band and paddings stay fixed-px, only cell-derived spans scale). All existing tests keep passing with cell=12; add tests for 15/18 (wrap, hit, insertionIndex at each pitch).
- GalleryScreen: read `profile.effectiveTileCell()` once per frame; item scale = `cell / 16f`; count-digit and zone geometry that derives from TILE_W/CELL follows automatically — audit any remaining hardcoded 12/124/0.75 literals and route them through the metrics. Star/pencil zones stay 12×12 fixed (targets, not content).
- SettingsScreen: cycling button "Tile size: Small/Medium/Large" (12→15→18→12), writes `tileCell`, relabel via the existing toggle helper pattern.

- [ ] **Step 1: Failing tests** (profile field round-trip/absent/clamp; TileLayout at 15 and 18: wrap width, contentHeight, insertionIndex end-slot). **Step 2-3: RED → implement → green (all existing TileLayout tests must still pass unmodified at cell=12). Step 4: screens wiring. Step 5: Full suite + build + gametest green + visual check at Large via temp phase (read PNG: items crisp at 18px, no overlap). Step 6: Commit** `feat: tile size setting`

---

## Execution notes

- Task 1 first; 2-7 sequential, then 9 (ender chest), then 10 (tile size — parametrizes the geometry everything else draws through, so it goes after all other GalleryScreen work), then 8 (gametest) LAST. Tasks 3/4/5/6/7/9/10 all touch GalleryScreen — never parallelize.
- Task 8 addition for tile size: (i) settings cycle to Large, screenshot the gallery at 18px cells.
- Task 8's gametest additions must also cover the ender tile: (h) ender section renders (screenshot), typed `ec` arms + captures into it, settings toggle hides it.
- GalleryScreen is growing: if any task pushes it past ~600 lines, extract a `TileRenderer` helper rather than inlining more — note it in the report, don't restructure beyond that.
- Release after final review: version bump to 1.1.0 in gradle.properties happens at release time (controller does it), not in a task.
