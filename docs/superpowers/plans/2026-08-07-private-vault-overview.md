# Private Vault Overview Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Client-side Fabric mod for Minecraft 26.2: a keybound gallery GUI of the player's server-side private vaults — tiles show cached contents (mini item grids), click runs the vault's `/pv` command, contents auto-recapture when the vault closes.

**Architecture:** No custom mixins. Fabric API events do everything: `ClientSendMessageEvents.COMMAND` observes every outgoing command (manual or mod-sent) and arms a capture; `ScreenEvents` binds the next container screen, snapshots slots each tick, commits to the per-server profile on screen close. Profiles are Gson JSON with vault contents as opaque JSON arrays (`ItemStack.OPTIONAL_CODEC` + `RegistryOps`), so file IO is registry-free and unit-testable.

**Tech Stack:** Java 25, Gradle 9.5.1 (wrapper), Loom `net.fabricmc.fabric-loom` 1.17.18, Fabric Loader 0.19.3, Fabric API 0.156.0+26.2, JUnit 5 for pure-JVM tests, Gson (ships with MC).

## Global Constraints

- MC `26.2` is **unobfuscated**; all Minecraft names below are real jar names (Mojang names). There is **no `mappings` line** in build.gradle. Yarn does not exist for 26.2 — if you "remember" a Yarn name, it is wrong.
- Java **25** everywhere: compile target, Gradle JVM. Host JDK is Temurin 25.0.4 (confirmed installed).
- Mod id: `private-vault-overview`. Package: `com.pvo`. Client-only: all code in `src/client/java` except the no-op main entrypoint.
- ARGB colors everywhere (`0xFFRRGGBB`) — plain `0xRRGGBB` renders invisible.
- Open/close screens ONLY via `Minecraft.getInstance().gui.setScreen(...)` — `Minecraft.setScreen` does not exist.
- Screens render by overriding `extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float a)` — there is no `render(...)`.
- `ClientPacketListener.sendCommand(String)` takes the command **without** leading `/`; `ClientSendMessageEvents` delivers it without `/` too.
- Reference docs (read before your task): `docs/superpowers/research/fabric-262-template.md` (scaffold), `docs/superpowers/research/fabric-262-client-apis.md` (every client API signature, with confirmed/inferred labels).
- Names marked **VERIFY** in tasks are inferred (not in research docs) — confirm at compile time; if absent, find the 26.2 equivalent in the same class/package and note the correction in your report.
- Commit after each task; stage only files your task touched.

---

### Task 1: Project scaffold

**Files:**
- Create: `settings.gradle`, `build.gradle`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`, `.gitignore`, `LICENSE` (MIT), `src/main/resources/fabric.mod.json`, `src/main/resources/assets/private-vault-overview/lang/en_us.json`, `src/main/java/com/pvo/PrivateVaultOverview.java`, `src/client/java/com/pvo/client/PvoClient.java`
- Test: none (gate is the build)

**Interfaces:**
- Consumes: nothing
- Produces: compiling project; `PvoClient implements net.fabricmc.api.ClientModInitializer` with empty `onInitializeClient()` — later tasks add registration calls into that method; `PrivateVaultOverview.MOD_ID = "private-vault-overview"`.

All scaffold file contents are in `docs/superpowers/research/fabric-262-template.md` — copy them exactly, with these substitutions: mod id `private-vault-overview`, package `com.pvo` / `com.pvo.client`, `rootProject.name = 'private-vault-overview'`, `maven_group=com.pvo`, loom pinned `1.17.18` (not the floating snapshot), license MIT, author/homepage placeholders fine. Omit the mixin files and the `"mixins"` key in fabric.mod.json entirely (this mod has none). Omit icon.png and the `"icon"` key (add later if wanted). `environment: "*"` stays (main entrypoint is a no-op logger so dedicated servers don't crash on the jar).

- [ ] **Step 1: Write all scaffold files** as above. `en_us.json` starts as:

```json
{
  "key.private-vault-overview.open": "Open Vault Overview",
  "key.category.private-vault-overview.main": "Private Vault Overview"
}
```

- [ ] **Step 2: Get the gradle wrapper jar.** The wrapper needs `gradle/wrapper/gradle-wrapper.jar` + `gradlew`/`gradlew.bat`. Fetch the four wrapper files from the template repo (they are version-agnostic bootstrap):
```powershell
# from repo root
Invoke-WebRequest https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradlew -OutFile gradlew
Invoke-WebRequest https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradlew.bat -OutFile gradlew.bat
Invoke-WebRequest https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradle/wrapper/gradle-wrapper.jar -OutFile gradle/wrapper/gradle-wrapper.jar
Invoke-WebRequest https://raw.githubusercontent.com/FabricMC/fabric-example-mod/26.2/gradle/wrapper/gradle-wrapper.properties -OutFile gradle/wrapper/gradle-wrapper.properties
```

- [ ] **Step 3: Add JUnit to build.gradle** (pure-JVM tests only — they must not touch Minecraft classes):

```gradle
dependencies {
    // ...existing minecraft/loader/fabric-api lines...
    testImplementation platform('org.junit:junit-bom:5.11.3')
    testImplementation 'org.junit.jupiter:junit-jupiter'
    testRuntimeOnly 'org.junit.platform:junit-platform-launcher'
}

test {
    useJUnitPlatform()
}
```
(JUnit needs `mavenCentral()` visible for regular dependencies — add `mavenCentral()` to the top-level `repositories { }` block.)

- [ ] **Step 4: Run build.** `./gradlew.bat build` (first run downloads Gradle 9.5.1 + MC — minutes). Expected: BUILD SUCCESSFUL, jar in `build/libs/`.
- [ ] **Step 5: Commit.** `git add -A && git commit -m "feat: scaffold Fabric 26.2 project"` (repo root has only docs + scaffold; `.gitignore` must exclude `build/`, `.gradle/`, `run/`).

---

### Task 2: Data model + profile persistence

**Files:**
- Create: `src/client/java/com/pvo/client/data/VaultEntry.java`, `src/client/java/com/pvo/client/data/VaultProfile.java`, `src/client/java/com/pvo/client/data/ProfileStore.java`
- Test: `src/test/java/com/pvo/data/ProfileStoreTest.java`

**Interfaces:**
- Consumes: Gson (`com.google.gson`), java.nio. **No Minecraft classes** — this package must stay MC-free so tests run on plain JVM. (Gson is on the MC classpath at runtime; for tests it resolves via the build's transitive deps — if `test` can't see Gson, add `testImplementation 'com.google.code.gson:gson:2.11.0'`.)
- Produces (later tasks call exactly these):
  - `class VaultEntry { int id; String displayName; String command; String iconItemId; boolean bookmarked; int rows; JsonArray contents; long lastSeen; }` — public mutable fields; `rows == 0 && contents == null` means never seen; `contents` is an opaque JSON array of encoded ItemStacks (length = captured container slot count; usually rows*9 — renderer lays out by `rows` and pads/stops at the array length, e.g. a 5-slot hopper is rows=1 with 5 entries).
  - `class VaultProfile { List<VaultEntry> entries; int nextId(); VaultEntry byId(int id); VaultEntry createNext(); void delete(int id); }` — `createNext()` appends entry with id `nextId()`, name `"Vault N"`, command `"pv N"` (stored WITHOUT slash), icon `"minecraft:chest"`, and returns it. `nextId()` = max(id)+1, start 1, never reuse.
  - `class ProfileStore { static VaultProfile load(Path file); static void save(Path file, VaultProfile p); }` — `load` on missing file returns empty profile; on corrupt JSON renames the file to `<name>.bak` (replace existing bak) and returns empty profile; `save` writes pretty JSON, creating parent dirs. Serialization via Gson `toJsonTree`/`fromJson` on a small DTO or direct field serialization — keep `contents` as `JsonArray` passthrough.

- [ ] **Step 1: Write failing tests** (`src/test/java/com/pvo/data/ProfileStoreTest.java`, plus add `src/test/java` — Gradle picks it up automatically):

```java
package com.pvo.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.pvo.client.data.ProfileStore;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProfileStoreTest {
    @TempDir Path dir;

    @Test void loadMissingFileGivesEmptyProfile() {
        VaultProfile p = ProfileStore.load(dir.resolve("nope.json"));
        assertTrue(p.entries.isEmpty());
    }

    @Test void createNextNumbersFromOneAndNeverReuses() {
        VaultProfile p = new VaultProfile();
        VaultEntry a = p.createNext();
        VaultEntry b = p.createNext();
        assertEquals(1, a.id);
        assertEquals("Vault 1", a.displayName);
        assertEquals("pv 1", a.command);
        assertEquals("minecraft:chest", a.iconItemId);
        assertEquals(2, b.id);
        p.delete(1);
        assertEquals(3, p.createNext().id); // max(id)+1, not gap-fill
    }

    @Test void roundTripPreservesEverything() {
        VaultProfile p = new VaultProfile();
        VaultEntry e = p.createNext();
        e.displayName = "Ores";
        e.bookmarked = true;
        e.rows = 2;
        e.contents = JsonParser.parseString("[{},{\"id\":\"minecraft:stone\",\"count\":3}]").getAsJsonArray();
        e.lastSeen = 12345L;
        Path f = dir.resolve("s.json");
        ProfileStore.save(f, p);
        VaultProfile q = ProfileStore.load(f);
        VaultEntry r = q.byId(1);
        assertEquals("Ores", r.displayName);
        assertTrue(r.bookmarked);
        assertEquals(2, r.rows);
        assertEquals(e.contents, r.contents);
        assertEquals(12345L, r.lastSeen);
        assertNull(q.byId(99));
    }

    @Test void unseenVaultSavesWithNullContents() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        Path f = dir.resolve("s.json");
        ProfileStore.save(f, p);
        VaultEntry r = ProfileStore.load(f).byId(1);
        assertEquals(0, r.rows);
        assertNull(r.contents);
    }

    @Test void corruptFileBackedUpAndFreshProfileReturned() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{not json!!");
        VaultProfile p = ProfileStore.load(f);
        assertTrue(p.entries.isEmpty());
        assertTrue(Files.exists(dir.resolve("s.json.bak")));
    }
}
```

- [ ] **Step 2: Run, verify fail.** `./gradlew.bat test` → FAIL (classes missing).
- [ ] **Step 3: Implement** the three classes per the Produces contract. Sketch:

```java
// VaultEntry: public fields as specified, no-arg ctor.
// VaultProfile:
public class VaultProfile {
    public List<VaultEntry> entries = new ArrayList<>();
    public int nextId() { return entries.stream().mapToInt(e -> e.id).max().orElse(0) + 1; }
    public VaultEntry byId(int id) { return entries.stream().filter(e -> e.id == id).findFirst().orElse(null); }
    public VaultEntry createNext() { /* build entry per contract, add, return */ }
    public void delete(int id) { entries.removeIf(e -> e.id == id); }
}
```
`nextId()` must survive deletion of the max entry: persist a `nextIdFloor` field in the profile JSON that only grows (`nextIdFloor = max(nextIdFloor, createdId + 1)` on each create) so the delete-then-create test passes. `ProfileStore` uses one shared `Gson` with `setPrettyPrinting()`; serialize `VaultProfile` directly (Gson handles `JsonArray` fields natively).

- [ ] **Step 4: Run, verify pass.** `./gradlew.bat test` → all 5 pass. Also `./gradlew.bat build` green.
- [ ] **Step 5: Commit.** `git add src/client/java/com/pvo/client/data src/test && git commit -m "feat: vault profile data model + persistence"`

---

### Task 3: Command normalization + matching

**Files:**
- Create: `src/client/java/com/pvo/client/data/CommandMatcher.java`
- Test: `src/test/java/com/pvo/data/CommandMatcherTest.java`

**Interfaces:**
- Consumes: `VaultEntry`, `VaultProfile` (Task 2). No MC classes.
- Produces:
  - `static String normalize(String raw)` — trim, strip one leading `/`, collapse internal whitespace runs to single spaces, lowercase.
  - `static OptionalInt match(String sentCommand, VaultProfile profile)` — `sentCommand` is as delivered by the send event (no leading slash, unnormalized); returns matching entry id or empty. First match in entry order wins.

- [ ] **Step 1: Write failing tests:**

```java
package com.pvo.data;

import com.pvo.client.data.CommandMatcher;
import com.pvo.client.data.VaultProfile;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class CommandMatcherTest {
    @Test void normalizeStripsSlashTrimsCollapsesLowercases() {
        assertEquals("pv 2", CommandMatcher.normalize("  /PV   2  "));
        assertEquals("pv 2", CommandMatcher.normalize("pv 2"));
    }

    @Test void matchFindsEntryByNormalizedEquality() {
        VaultProfile p = new VaultProfile();
        p.createNext();            // id 1, command "pv 1"
        p.createNext();            // id 2, command "pv 2"
        p.byId(2).command = "/PV  2";   // user-edited, messy
        assertEquals(OptionalInt.of(2), toOpt(CommandMatcher.match("pv 2", p)));
        assertEquals(OptionalInt.of(1), toOpt(CommandMatcher.match("PV   1", p)));
        assertTrue(CommandMatcher.match("pv 3", p).isEmpty());
        assertTrue(CommandMatcher.match("pvx 1", p).isEmpty()); // no prefix matching
    }

    private static OptionalInt toOpt(OptionalInt o) { return o; }
}
```

- [ ] **Step 2: Run, verify fail.** `./gradlew.bat test --tests "com.pvo.data.CommandMatcherTest"` → FAIL.
- [ ] **Step 3: Implement** (`normalize`: `raw.trim()`, strip leading `/` if present, `.replaceAll("\\s+", " ")`, `.toLowerCase(Locale.ROOT)`; `match`: normalize input once, loop entries comparing `normalize(e.command)`).
- [ ] **Step 4: Run, verify pass** (run whole `test` task — Task 2 tests must stay green).
- [ ] **Step 5: Commit.** `git commit -m "feat: command normalization and vault matching"`

---

### Task 4: Capture state machine

**Files:**
- Create: `src/client/java/com/pvo/client/capture/CaptureController.java`
- Test: `src/test/java/com/pvo/capture/CaptureControllerTest.java`

**Interfaces:**
- Consumes: nothing (pure state machine; MC glue lives in Task 6). No MC classes.
- Produces:
  - `void arm(int entryId)` — arms capture for entry; re-arming overwrites (last wins) and resets the timer.
  - `void tick()` — call once per client tick; after 100 ticks armed with no bind, disarms silently.
  - `OptionalInt bind()` — called when a container screen opens: if armed, returns the entry id, transitions armed→bound; if not armed, empty. While bound, further `bind()` returns empty (only one capture at a time) and `tick()` does not expire it.
  - `OptionalInt boundEntry()` — current bound entry id or empty.
  - `void release()` — called when the bound screen closes; back to idle.

- [ ] **Step 1: Write failing tests:**

```java
package com.pvo.capture;

import com.pvo.client.capture.CaptureController;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CaptureControllerTest {
    @Test void bindOnlyWhenArmed() {
        CaptureController c = new CaptureController();
        assertTrue(c.bind().isEmpty());
        c.arm(3);
        assertEquals(3, c.bind().orElseThrow());
        assertEquals(3, c.boundEntry().orElseThrow());
        assertTrue(c.bind().isEmpty());          // already bound
        c.release();
        assertTrue(c.boundEntry().isEmpty());
        assertTrue(c.bind().isEmpty());          // arm consumed
    }

    @Test void armExpiresAfter100Ticks() {
        CaptureController c = new CaptureController();
        c.arm(1);
        for (int i = 0; i < 99; i++) c.tick();
        assertEquals(1, c.bind().orElseThrow());  // 99 ticks: still armed
        c.release();
        c.arm(1);
        for (int i = 0; i < 100; i++) c.tick();
        assertTrue(c.bind().isEmpty());           // 100 ticks: expired
    }

    @Test void rearmOverwritesAndResetsTimer() {
        CaptureController c = new CaptureController();
        c.arm(1);
        for (int i = 0; i < 60; i++) c.tick();
        c.arm(2);
        for (int i = 0; i < 60; i++) c.tick();    // 60 < 100 since re-arm
        assertEquals(2, c.bind().orElseThrow());
    }

    @Test void boundSurvivesTicks() {
        CaptureController c = new CaptureController();
        c.arm(5);
        c.bind();
        for (int i = 0; i < 500; i++) c.tick();
        assertEquals(5, c.boundEntry().orElseThrow());
    }
}
```

- [ ] **Step 2: Run, verify fail.**
- [ ] **Step 3: Implement** — small enum-state class (`IDLE/ARMED/BOUND`, `int entryId`, `int ticksLeft = 100`).
- [ ] **Step 4: Run full `./gradlew.bat test`, verify all green.**
- [ ] **Step 5: Commit.** `git commit -m "feat: capture state machine"`

---

### Task 5: ItemStack JSON codec helpers

**Files:**
- Create: `src/client/java/com/pvo/client/data/ItemCodecs.java`
- Test: none runnable off-game (needs registries) — gate is compile + Task 9 runtime smoke.

**Interfaces:**
- Consumes: MC classes (this file is NOT test-visible).
- Produces:
  - `static JsonArray encodeStacks(List<ItemStack> stacks)` — via `ItemStack.OPTIONAL_CODEC.listOf()`; throws `IllegalStateException` if no level.
  - `static List<ItemStack> decodeStacks(JsonArray arr)` — lenient: decodes element-by-element; an element that fails decodes to the "unknown item" placeholder `new ItemStack(Items.BARRIER)` renamed via `stack.set(DataComponents.CUSTOM_NAME, Component.literal("Unknown item"))` (**VERIFY**: `DataComponents.CUSTOM_NAME` name in 26.2; fallback: skip rename, plain barrier).
  - `static boolean registriesAvailable()` — `Minecraft.getInstance().level != null`.

- [ ] **Step 1: Implement** per research §6 (`fabric-262-client-apis.md`) — the `ops()` helper verbatim from there (`level.registryAccess().createSerializationContext(JsonOps.INSTANCE)`). For `decodeStacks`, parse per element with `ItemStack.OPTIONAL_CODEC.parse(ops, el)` and use `result.result().orElseGet(barrier placeholder)` so one bad item never fails the vault.
- [ ] **Step 2: Compile.** `./gradlew.bat build` green (this validates the confirmed codec names actually compile).
- [ ] **Step 3: Commit.** `git commit -m "feat: itemstack json codecs"`

---

### Task 6: Client wiring — keybind, profiles lifecycle, capture glue

**Files:**
- Create: `src/client/java/com/pvo/client/data/ProfileManager.java`, `src/client/java/com/pvo/client/capture/CaptureGlue.java`
- Modify: `src/client/java/com/pvo/client/PvoClient.java`

**Interfaces:**
- Consumes: Tasks 2–5 products; `GalleryScreen` does not exist yet — keybind opens it in Task 7; for now the keybind body is `client.player.sendOverlayMessage(Component.literal("PVO: " + ProfileManager.current().entries.size() + " vaults"))` as a wiring probe, replaced in Task 7.
- Produces:
  - `ProfileManager`: `static VaultProfile current()` (never null; empty profile when not in world), `static void saveCurrent()`, `static void markDirtyAndSave()` (alias, both synchronous — files are tiny), `static Path currentPath()`, `static void onJoin()`, `static void onDisconnect()` (save + clear), `static void invalidateDecodeCache(int entryId)` and `static List<ItemStack> decodedContents(VaultEntry e)` (lazy decode via `ItemCodecs`, cached per entry id, empty list when unseen/no registries).
  - `CaptureGlue.register(CaptureController controller)` — wires all Fabric events.
  - `PvoClient.KEY_OPEN` (`KeyMapping`), `PvoClient.CONTROLLER` (`CaptureController` singleton).

- [ ] **Step 1: Implement ProfileManager.** Path resolution: base `FabricLoader.getInstance().getConfigDir().resolve("private-vault-overview")` (**VERIFY**: `net.fabricmc.loader.api.FabricLoader.getConfigDir()` — stable loader API, unlikely changed). Server key: `Minecraft.getInstance().getCurrentServer()` (**VERIFY** exact getter; Mojang name for the ServerData accessor) → its `ip` field; null → singleplayer → `"sp_" + <level/world name>` (**VERIFY**: `client.getSingleplayerServer().getWorldData().getLevelName()`; any stable per-world string is acceptable). Sanitize: `key.replaceAll("[^a-zA-Z0-9._-]", "_") + ".json"`. `onJoin` loads via `ProfileStore.load`; if the load backed up a corrupt file (expose that via a `ProfileStore.LoadResult` or a `wasCorrupt()` flag — keep ProfileStore MC-free), show a one-off toast per research §7: `SystemToast.addOrUpdate(Minecraft.getInstance().gui.toastManager(), PVO_TOAST, Component.literal("Private Vault Overview"), Component.literal("Profile was corrupt - reset (backup saved)"))`. `onDisconnect` saves + nulls. Wire join/disconnect with `ClientPlayConnectionEvents.JOIN` / `DISCONNECT` (`net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents`, fabric-networking-api-v1 — **VERIFY** unchanged in 26.2; fallback: detect `client.level` null↔non-null transitions in `ClientTickEvents.END_CLIENT_TICK`).

- [ ] **Step 2: Implement CaptureGlue** — the heart. Per research §4–§5 (read the "Two timing gotchas" section first):

```java
public final class CaptureGlue {
    public static void register(CaptureController controller) {
        // 1. Arm on ANY outgoing command that matches a vault (manual typing AND our own tile-click sends)
        ClientSendMessageEvents.COMMAND.register(command ->
                CommandMatcher.match(command, ProfileManager.current())
                        .ifPresent(controller::arm));

        // 2. Tick the arm timeout
        ClientTickEvents.END_CLIENT_TICK.register(client -> controller.tick());

        // 3. Bind next container screen; snapshot every screen tick; commit on close
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> cs)) return;
            var bound = controller.bind();
            if (bound.isEmpty()) return;
            int entryId = bound.getAsInt();
            AbstractContainerMenu menu = cs.getMenu();
            List<ItemStack> latest = new ArrayList<>();

            ScreenEvents.afterTick(screen).register(s -> {
                if (client.player == null) return;
                var playerInv = client.player.getInventory();
                List<ItemStack> snap = new ArrayList<>();
                for (Slot slot : menu.slots) {
                    if (slot.container == playerInv) continue;   // container slots only
                    snap.add(slot.getItem().copy());
                }
                if (!snap.isEmpty()) { latest.clear(); latest.addAll(snap); }
            });

            ScreenEvents.remove(screen).register(s -> {
                controller.release();
                if (latest.isEmpty()) return;                    // contents never arrived
                VaultEntry e = ProfileManager.current().byId(entryId);
                if (e == null) return;                           // deleted meanwhile
                if (!ItemCodecs.registriesAvailable()) return;
                e.rows = Math.max(1, (latest.size() + 8) / 9);   // ceil; non-9-multiple containers (hopper) OK
                e.contents = ItemCodecs.encodeStacks(latest);
                e.lastSeen = System.currentTimeMillis();
                ProfileManager.invalidateDecodeCache(entryId);
                ProfileManager.saveCurrent();
            });
        });
    }
}
```
Gotchas encoded above, do not "simplify" them away: slots are empty at AFTER_INIT (contents packet arrives later — hence per-tick snapshot); the menu is torn down before `remove` fires (hence commit from `latest`, not from `menu`); `slot.container != playerInv` is the container/player discriminator.

- [ ] **Step 3: Wire PvoClient.onInitializeClient** per research §1: register category `KeyMapping.Category.register(Identifier.fromNamespaceAndPath("private-vault-overview", "main"))`, keybind `"key.private-vault-overview.open"` with `InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_GRAVE_ACCENT`, then `ClientTickEvents.END_CLIENT_TICK` with `while (KEY_OPEN.consumeClick())` → only when `client.gui.screen() == null` → probe overlay message (replaced by GalleryScreen in Task 7). Also call `CaptureGlue.register(CONTROLLER)` and the ProfileManager join/disconnect wiring.
- [ ] **Step 4: Build + test.** `./gradlew.bat build` green (compiles against all the confirmed event APIs), full test suite still green.
- [ ] **Step 5: Runtime probe.** `./gradlew.bat runClient` — client boots to title screen without crash (registration errors crash at startup, so boot alone validates keybind/category/event registration). Close it. If a display is unavailable, note it and defer to Task 9.
- [ ] **Step 6: Commit.** `git commit -m "feat: client wiring - keybind, profiles, capture glue"`

---

### Task 7: GalleryScreen

**Files:**
- Create: `src/client/java/com/pvo/client/gui/GalleryScreen.java`, `src/client/java/com/pvo/client/gui/TileLayout.java`
- Modify: `src/client/java/com/pvo/client/PvoClient.java` (keybind opens the screen)
- Test: `src/test/java/com/pvo/gui/TileLayoutTest.java`

**Interfaces:**
- Consumes: `ProfileManager.current()`, `ProfileManager.decodedContents(entry)`, `Minecraft.getInstance().getConnection().sendCommand(str)`, `CommandMatcher.normalize`, Task 8's `EditVaultScreen` (does not exist yet — reference it; Task 8 lands before merge; for solo execution order 7→8 compile them together by stubbing `EditVaultScreen` as `class EditVaultScreen extends Screen { public EditVaultScreen(int entryId){super(Component.literal(""));} }` in this task, replaced in Task 8).
- Produces:
  - `class GalleryScreen extends Screen { public GalleryScreen() }` — opened by keybind.
  - `class TileLayout` — pure geometry, MC-free, unit-tested: given viewport width/height, entry list split (favorites vs rest), scroll offset → tile rects + section labels + "+" tile rect + hit-testing. `record Rect(int x, int y, int w, int h) { boolean contains(double mx, double my); }`, `record Placed(int entryId, Rect rect)` (entryId `-1` = the "+" tile), `List<Placed> layout(List<Integer> favoriteIds, List<Integer> normalIds, int viewW, int scrollY)`, `int contentHeight(...)`.

Tile geometry (constants in `TileLayout`): TILE_W=124, TILE_H=96 (header 18 + grid 6*12=72 + padding 6), GAP=8, mini-cell 12px, grid origin inside tile (8, 20). Tiles flow left-to-right, wrap by viewport width, favorites section first with an 18px section label row above each section that has content ("★ Bookmarked" / "Vaults"). "+" tile is last in the normal section.

- [ ] **Step 1: Write failing TileLayout tests:**

```java
package com.pvo.gui;

import com.pvo.client.gui.TileLayout;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TileLayoutTest {
    @Test void plusTileAlwaysPresentAndLast() {
        var placed = TileLayout.layout(List.of(), List.of(), 400, 0);
        assertEquals(1, placed.size());
        assertEquals(-1, placed.get(0).entryId());
    }

    @Test void favoritesComeBeforeNormals() {
        var placed = TileLayout.layout(List.of(7), List.of(1, 2), 800, 0);
        assertEquals(List.of(7, 1, 2, -1), placed.stream().map(TileLayout.Placed::entryId).toList());
        // favorite section sits above: its tile y < first normal tile y
        assertTrue(placed.get(0).rect().y() < placed.get(1).rect().y());
    }

    @Test void tilesWrapAtViewportWidth() {
        // viewport fits exactly 2 tiles: 2*124 + gaps
        var placed = TileLayout.layout(List.of(), List.of(1, 2, 3), 124 * 2 + 8 * 3, 0);
        assertEquals(placed.get(0).rect().y(), placed.get(1).rect().y());
        assertTrue(placed.get(2).rect().y() > placed.get(0).rect().y());
    }

    @Test void scrollShiftsEverythingUp() {
        var a = TileLayout.layout(List.of(), List.of(1), 400, 0);
        var b = TileLayout.layout(List.of(), List.of(1), 400, 50);
        assertEquals(a.get(0).rect().y() - 50, b.get(0).rect().y());
    }

    @Test void hitTest() {
        var placed = TileLayout.layout(List.of(), List.of(1), 400, 0);
        var r = placed.get(0).rect();
        assertTrue(r.contains(r.x() + 1, r.y() + 1));
        assertFalse(r.contains(r.x() - 1, r.y()));
    }
}
```

- [ ] **Step 2: Run, verify fail. Step 3: Implement TileLayout. Step 4: Run, verify pass.**
- [ ] **Step 5: Implement GalleryScreen.** Skeleton per research §3 (the "Minimal screen skeleton" block is the template — same imports, same override names). Behavior:
  - `extractRenderState`: `super.extractRenderState(...)` first; compute layout from profile (favorites = bookmarked ids in numeric order, normals = rest); `enableScissor` viewport (below a 20px title bar, full width, down to `height`); per tile:
    - background `fill` `0xFF2B2B2B`, border `outline` `0xFF6B6B6B`; hovered (rect contains mouse): border `0xFFFFFFFF` and background `0xFF3D3D3D`.
    - header: icon item via `g.item(iconStack, x+8, y+2)` at full 16px, name `g.text(font, e.displayName, x+28, y+6, 0xFFE0E0E0)` truncated with `font.plainSubstrByWidth(name, TILE_W - 56)` (**VERIFY** method name; 1.21.x mojmap had `Font.plainSubstrByWidth(String,int)`), star `g.text(font, "★", x + TILE_W - 30, y+6, 0xFFFFD700)` when bookmarked.
    - seen tile: for each of `rows*9` cells at 12px pitch — translate/scale pattern from research §3 "Scaling an ItemStack" verbatim, scale `0.75f` (12/16), `g.item(stack, 0, 0)` only (NO `itemDecorations` — counts unreadable at 12px; instead cell hover tooltip shows count); hovered cell → `g.setTooltipForNextFrame(font, stack, mouseX, mouseY)`.
    - unseen tile: gray cells (`fill` `0xFF383838` per 12px cell with 1px inset), then diagonal watermark: `pose.pushMatrix(); pose.translate(tileCenterX, tileCenterY); pose.rotate((float)Math.toRadians(-20)); g.text(font, "NO DATA", -font.width("NO DATA")/2, -4, 0xFF888888); pose.popMatrix();`.
    - edit affordance: when tile hovered, draw "✎" `g.text` in tile top-right 12×12 zone `0xFFCCCCCC`.
    - "+" tile: dashed-ish border (four `outline`s or corner ticks are fine — visual polish not gated), big `+` centered via `g.text` scaled ×2 (translate/scale pattern).
  - `mouseScrolled`: `scrollY = clamp(scrollY - (int)(scrollYAmount * 20), 0, max(0, contentHeight - viewH))`.
  - `mouseClicked` (per research: `MouseButtonEvent e, boolean doubleClick`; coords `e.x()/e.y()`, `e.button() == 0`): hit-test placed tiles; "+" → create entry via `ProfileManager.current().createNext()`, save, open `EditVaultScreen(newId)`; edit zone → `EditVaultScreen(id)`; tile body → `onClose()` then `var conn = minecraft.getConnection(); if (conn != null) conn.sendCommand(CommandMatcher.normalize(entry.command));` (normalize strips any user-typed leading slash — `sendCommand` must not receive one). Return `true` when handled, else `super`.
  - `isPauseScreen()` → false. Esc closes (default). Keybind key ALSO closes: override `keyPressed(KeyEvent event)` — if `event.key()` equals `PvoClient.KEY_OPEN`'s bound key (`KeyMappingHelper.getBoundKeyOf(PvoClient.KEY_OPEN)` — compare `.getValue()` to `event.key()`, **VERIFY** `InputConstants.Key.getValue()` name) then `onClose(); return true;`.
  - Icon stack: `BuiltInRegistries.ITEM.getValue(Identifier.tryParse(e.iconItemId))` (**VERIFY**: registry lookup method in 26.2 — try `getValue(Identifier)`, fallback `get(...)`; unknown/null id → `Items.CHEST`), cached per entry.
- [ ] **Step 6: Swap keybind probe** in `PvoClient` to `client.gui.setScreen(new GalleryScreen())`.
- [ ] **Step 7: Build + full tests green.** `./gradlew.bat build`
- [ ] **Step 8: Commit.** `git commit -m "feat: gallery screen with vault tiles"`

---

### Task 8: EditVaultScreen

**Files:**
- Create: `src/client/java/com/pvo/client/gui/EditVaultScreen.java`, `src/client/java/com/pvo/client/gui/IconPickerScreen.java`
- Modify: delete the Task-7 stub if present.

**Interfaces:**
- Consumes: `ProfileManager`, `VaultEntry`, widgets per research §2 (`Button.builder(...).bounds(...).build()`, `EditBox(font, x, y, w, h, Component)`), `BuiltInRegistries.ITEM` iteration.
- Produces: `EditVaultScreen(int entryId)` — opened from gallery; `IconPickerScreen(int entryId, Screen back)`.

- [ ] **Step 1: Implement EditVaultScreen.** Centered 200px column in `init()`: title = entry name; `EditBox` "Name" (setValue current, `setResponder` writes `entry.displayName`), `EditBox` "Command" (responder writes `entry.command`; display it WITH leading slash for familiarity — write back via `CommandMatcher.forSending` [Task 7 correction: NEVER `normalize` at storage time — it lowercases and collapses whitespace, corrupting the stored command; `forSending` strips one slash and trims, preserving case and inner spacing]), button "Icon: <id>" → `IconPickerScreen(entryId, this)`, toggle button "Bookmarked: ☐/★" (flips `entry.bookmarked`, updates its own message via `setMessage` — **VERIFY** `AbstractWidget.setMessage(Component)`), button "Delete" (first click → message "Confirm delete?", second click → `ProfileManager.current().delete(entryId); save; back to gallery`), button "Done" → `ProfileManager.saveCurrent(); minecraft.gui.setScreen(new GalleryScreen())`. Esc = Done. Labels via `Component.literal` — no lang round-trip needed for v1 except keybind keys already added.
- [ ] **Step 2: Implement IconPickerScreen.** `EditBox` search on top; below, scissored scrollable grid (18px cells, ~9 wide) of `ItemStack`s from `BuiltInRegistries.ITEM` filtered by id path containing the query (lowercase); click cell → `entry.iconItemId = BuiltInRegistries.ITEM.getKey(item).toString()` (**VERIFY** `getKey` name), save, back to `EditVaultScreen`. Render cells with plain `g.item(stack, x, y)` (16px, no scaling). Cap visible list iteration to what the scissor viewport shows (registry is ~1500 items — iterate all for filter, render only visible rows).
- [ ] **Step 3: Build + tests green. Step 4: Commit.** `git commit -m "feat: edit vault + icon picker screens"`

---

### Task 9: Runtime smoke test + polish

**Files:**
- Modify: whatever the smoke test breaks; `README.md` (create).

**Interfaces:** consumes everything; produces the verified mod.

- [ ] **Step 1: `./gradlew.bat runClient`** — full boot into a singleplayer creative test world (create one, name irrelevant).
- [ ] **Step 2: Smoke checklist** (each item observed, not assumed — screenshot or describe exact on-screen result):
  - Grave/`~` opens gallery; only "+" tile shows. Esc and `~` both close it.
  - "+" creates Vault 1 and lands in EditVaultScreen; rename to "Test", set icon, bookmark it, Done → tile in ★ Bookmarked section, NO DATA watermark.
  - Singleplayer has no `/pv`, so capture is tested with a stand-in: set the vault's command to `seed` (any command that does NOT open a container) → click tile → command sends in chat, nothing captured, tile still NO DATA after 5s (timeout path). Then the container path: place a chest with items next to spawn — capture only arms via a matching sent command, and no singleplayer command opens a chest GUI, so the full capture pipeline is expected to remain unverified here; confirm instead that opening the chest normally does NOT corrupt any tile (bind() empty → no-op path).
  - Profile file exists under `config/private-vault-overview/sp_*.json` after Done; quit world → rejoin → tiles restore.
  - Delete flow: second vault, delete it, gone after rejoin.
- [ ] **Step 3: Fix whatever failed; re-run until checklist passes.** Any **VERIFY**-marked name that didn't compile in Tasks 5–8 gets its correction recorded in the task report and in a `docs/superpowers/research/corrections.md` file.
- [ ] **Step 4: README.md** — what the mod does, the two capture paths, per-server storage location, keybind, build instructions (`gradlew build`), and the honest limitation: real `/pv` capture requires a live plugin server (untested in dev; the event pipeline is the same code path as any command→container sequence).
- [ ] **Step 5: Full gate.** `./gradlew.bat clean build` → BUILD SUCCESSFUL, all tests pass. Record final jar path.
- [ ] **Step 6: Commit.** `git commit -m "feat: runtime smoke fixes, readme"`

---

## Execution notes

- Tasks 2, 3, 4 are independent after Task 1 — parallelizable. Tasks 5–6 depend on 2–4. Task 7 depends on 6 (and stubs 8). Task 8 after 7. Task 9 last.
- The single biggest failure risk: 26.2 API names marked **VERIFY**. The compiler is the arbiter — research docs list the confirmed ones with sources; treat any compile error on a confirmed name as your typo first, an API change second.
- runClient opens a real game window on the user's machine — do not leave it running unattended; close after each smoke pass.
