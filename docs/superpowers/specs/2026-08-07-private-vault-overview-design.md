# Private Vault Overview — Design

Date: 2026-08-07
Status: Approved by user (sections 1–3 explicitly; section 4 under "go until implemented")

## Purpose

Client-side Fabric mod for Minecraft Java 26.2. Gives players a gallery GUI of their server-side private vaults (e.g. PlayerVaults-style `/pv N` plugin commands): one tile per vault, showing cached contents once seen, click-to-open, auto-recapture on close.

## Platform

- Mod ID: `private-vault-overview`
- Loader: Fabric, MC 26.2, Fabric API 0.156.0+26.2 (current as of 2026-07-28)
- Java version: whatever MC 26.2 requires (verify at scaffold; likely 21+)
- Mappings/Loom versions: verify against Fabric template generator for 26.2 at scaffold time
- Client-only mod. No server component. Works on any server whose vaults are opened by a chat command.

## Architecture

Approach chosen: vanilla Fabric + Fabric API only (no UI frameworks). Rationale: the hard part (mini item-grid tile rendering) is custom drawing in any approach; frameworks only ease the easy parts and lag ports on 26.2 (render overhaul / Vulkan backend churn).

### Components

- **`PvoClient`** — client entrypoint. Registers keybind (default grave/`~`, rebindable via vanilla Controls), tick handler for capture timeout, screen events, join/disconnect hooks for profile IO.
- **`VaultProfile`** — per-server state. Loaded on world/server join, saved on change and on disconnect. File: `config/private-vault-overview/<sanitized-server-address>.json`; singleplayer: `sp_<world-folder>.json`.
- **`VaultEntry`** — one tile:
  - `id` (int, stable, never reused)
  - `displayName` (string, default `"Vault N"`)
  - `command` (string, default `"/pv N"`)
  - `iconBlockId` (string, default `minecraft:chest`)
  - `bookmarked` (bool)
  - `contents` (rows int + list of serialized ItemStacks) — null until first seen
  - `lastSeen` (epoch millis)
- **`CaptureController`** — links a sent command → next opened container screen → snapshot on close.
- **`GalleryScreen`** — main GUI.
- **`EditVaultScreen`** — per-vault form: name, command, icon picker, bookmark toggle, delete.

ItemStacks serialize via `ItemStack.CODEC` → JSON. Codec needs registry context, so profile IO only happens while in-world. Row count stored from the actually-opened container (plugins vary 1–6 rows).

## Capture flow

Two entry paths, one pipeline:

1. **Tile click**: `GalleryScreen` closes itself → sends `entry.command` as chat command → `CaptureController.expect(entryId)` armed, 100-tick (5 s) timeout.
2. **Manual command**: mixin on the outgoing chat-command path (`ClientPlayNetworkHandler` — exact method name verified on 26.2 mappings at scaffold). Normalize the typed string (trim, strip leading `/`, collapse internal whitespace) and compare to each entry's normalized `command`. On match → `expect(entryId)`.

Pipeline:
- While armed: the next container screen (`HandledScreen` with a container inventory, e.g. generic 9×N) that opens is bound to `entryId`; timeout disarmed.
- On that screen's close (`ScreenEvents.remove` or mixin): read the handler's server-synced slot stacks, snapshot rows + stacks into `VaultEntry.contents`, stamp `lastSeen`, save profile async.
- Timeout with no container opened → disarm silently (server denied / cooldown). No data touched.
- Snapshot happens on **close**, not open — captures state after the player moves items.

Edges:
- Two rapid commands → second `expect` overwrites first (last-wins).
- Server opens an unrelated GUI inside the 5 s window → wrong capture possible; accepted risk, self-corrects on next real open.

## Gallery UI

`GalleryScreen`:
- **Favorites section** on top, only when ≥1 bookmarked: "★ Bookmarked" label + those tiles. Below it, "Vaults" section in numeric id order. Vertical scroll on overflow.
- **Tile** (~120×90 px, respects GUI scale):
  - Header: custom block icon + `displayName` + star badge when bookmarked.
  - Body, seen: mini item grid, actual rows (1–6) × 9, ~12 px cells, item icons drawn scaled; stack-count numbers omitted (too small).
  - Body, never seen: grayed slot grid + diagonal "NO DATA" watermark overlay.
- **Hover**: tile border brightens + slight lift. Hovering an individual mini-cell of a seen tile shows the normal item tooltip.
- **Click** on tile body → run its command (capture flow above).
- **Edit button**: small pencil, top-right of tile, shown on hover → `EditVaultScreen`.
- **"+" tile** always last in main section: dashed border, big plus. Click → create entry (next free id N, name "Vault N", command "/pv N") and open `EditVaultScreen` immediately.
- **`EditVaultScreen`**: name textbox, command textbox, searchable block-icon picker, bookmark toggle, delete (two-click confirm), done → back to gallery.
- Esc or the keybind closes the gallery. Keybind only opens gallery when no other screen is open.

## Persistence

- Per-server profiles keyed by sanitized server address; singleplayer worlds separate. JSON via Gson in `config/private-vault-overview/`.
- Save on: entry create/edit/delete, capture, disconnect. Load on join.

## Error handling

- No container opens after command → capture disarms silently after 5 s.
- Corrupt profile JSON → rename to `.bak`, start fresh, log warning + one in-game toast.
- ItemStack deserialize failure (removed datapack item etc.) → that slot renders as barrier icon with "unknown item" tooltip; rest of vault unaffected.
- Registries unavailable (main menu) → profile IO deferred until in-world.

## Testing

- Unit: command normalization/matching; profile serialize→deserialize round-trip (registry-dependent parts behind interfaces or via Fabric loom test env).
- Build gate: `gradle build` green.
- Runtime: `runClient`, singleplayer smoke test — keybind opens gallery, + tile creates vault, edit screen works, NO DATA watermark renders.
- Real `/pv` capture against a live plugin server: **user-verify step** — not reachable from dev environment.

## Post-research amendments (2026-08-07)

Live-source research (docs/superpowers/research/) corrected the design in four ways:

1. **No mixins needed.** `ClientSendMessageEvents.COMMAND` (fabric-message-api-v1, unchanged in 26.2) observes every player/mod-sent command; `ScreenEvents` (fabric-screen-api-v1) covers container open/close. Both capture paths (tile click + manual typing) unify into one listener: tile click just sends the command, the same event arms capture.
2. **Snapshot during ticks, commit on close.** Container slots are empty at screen open (contents arrive in a later packet) and the menu is torn down before the remove event fires. So: poll each screen tick, keep latest snapshot, write it to the profile when the screen is removed. Net behavior matches "snapshot on close".
3. **Mojang names, no mappings.** MC 26.1+ ships unobfuscated; Yarn is discontinued. All API names in the plan are real jar names (`GuiGraphicsExtractor`, `ClientPacketListener.sendCommand` (no leading slash), `Minecraft.getInstance().gui.setScreen`, `KeyMappingHelper`).
4. **Contents stored as opaque JSON.** Profile files hold vault contents as a raw JSON array (encoded via `ItemStack.OPTIONAL_CODEC` + `RegistryOps` while in-world); profile IO itself is registry-free and unit-testable. Decode happens lazily for rendering, cached, in-world only.

## v1.1 amendment (2026-08-07, approved)

Seven additions, user-clarified:

1. **Per-server settings** stored in the profile JSON (additive fields, Gson-initializer defaults, formatVersion stays 1): `commandBase` ("pv"), `autoNaming` (false), `showStackNumbers` (false), `customSort` (false). Gear button in gallery title bar opens a SettingsScreen.
2. **Auto-add**: typed command that matches no tile but parses as `<commandBase> <integer>` (normalized) auto-creates the entry (command "<base> N", name "Vault N"), saves, arms capture.
3. **Auto-naming toggle**: when on, each capture overwrites `displayName` with the vault screen's non-blank title (server custom names win every capture; off = manual names untouched).
4. **Color coding**: `VaultEntry.colorArgb` (0 = unset), hex field `#RRGGBB` + live swatch in EditVaultScreen; tile border + header name tinted (full RGB picker per user choice).
5. **Stack counts**: cell tooltip = item name + "Count: N" line (always); `showStackNumbers` additionally draws half-scale count digits bottom-right of cells.
6. **Custom sorting**: `VaultEntry.sortIndex`; gallery button toggles Numeric (by id) ↔ Custom (by sortIndex); in Custom mode tiles drag-reorder (within their section), order persists.
7. **State visuals**: never-seen = red-shaded (dark-red tile tint, red cells, red NO DATA text); seen-but-empty = normal empty slot grid, no watermark (user chose no label); seen-with-items unchanged.
8. **Hold-Shift counts** (added mid-build): holding Left Shift while the gallery is open shows the per-cell count digits regardless of the `showStackNumbers` setting (counts render when `showStackNumbers || leftShiftHeld`). Release hides them again (unless the setting is on).
9. **Vault item search** (added mid-build): search bar in the gallery title bar. Non-empty query: cells whose item matches (id path OR display name, case-insensitive contains) get a highlight outline; non-matching cells are dimmed with a dark overlay. Empty query = normal render. Typing in the search box must not trigger the gallery-close keybind.
10. **Ender chest tile** (added mid-build): a special pinned tile for the ender chest, rendered first in the gallery (its own "Ender Chest" mini-section above favorites). Stored as a dedicated `VaultProfile.enderChest` entry (NOT in `entries` — exempt from delete/sort/auto-add). Click sends its command (default `ec`, editable); capture arms when the typed/sent command normalizes to `ec`, `enderchest`, or the configured custom command. Settings toggle "Ender chest tile: On/Off" (default On). Same capture/render pipeline as normal vaults.
11. **Tile size setting** (added mid-build): per-server setting "Tile size: Small/Medium/Large" (cycling button in SettingsScreen). Stored as `tileCell` int = mini-cell pixel pitch: 12 (Small, current), 15 (Medium), 18 (Large) — integer pitches only, so cells stay pixel-aligned. All tile geometry derives: TILE_W = 16 + 9*cell, TILE_H = 24 + rows*cell envelope per current layout formulas, item scale = cell/16. Gallery, drag, search highlighting, and zones all follow the derived geometry.
12. **Quick-bookmark on tile** (added mid-build): on tile hover, a star button sits next to the pencil edit button — gold ★ when bookmarked, gray when not; click toggles `bookmarked` + saves (tile moves between sections immediately). EditVaultScreen's toggle stays too.

## Decisions log

- Vanilla Fabric over owo-lib/Cloth Config: port-lag risk on 26.2, no help for tile rendering. (User picked A.)
- Vault list is user-built (start at 0, "+" adds) — no server auto-discovery (fragile parsing).
- Manual `/pv` chat interception included (user chose over click-through-only).
- Per-server profiles (user confirmed).
- Mini 9×6 grid tile render (user confirmed).
- Bookmark = separate favorites section (user chose over pin-in-place / quick keybind).
- Implementation to be executed with Opus agent swarm (user directive, twice).
