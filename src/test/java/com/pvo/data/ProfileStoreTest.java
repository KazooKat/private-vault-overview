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
import java.util.List;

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
        assertFalse(p.backupFailed, "the backup succeeded, so nothing should claim otherwise");
    }

    /**
     * A backup that could not be made leaves the original where it is -- the load has to say so,
     * because a caller that assumed the file had been moved aside would save an empty profile
     * over the only surviving copy of the player's vaults.
     */
    @Test void failedBackupIsReportedAndLeavesTheOriginalIntact() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{not json!!");

        // A non-empty directory cannot be replaced by a move, so this fails the move the same
        // way a permission problem or a full disk would, without needing either.
        Path bak = dir.resolve("s.json.bak");
        Files.createDirectory(bak);
        Files.writeString(bak.resolve("occupied"), "x");

        VaultProfile p = ProfileStore.load(f);
        assertTrue(p.wasCorrupt);
        assertTrue(p.backupFailed, "a backup that did not happen must be reported");
        assertEquals("{not json!!", Files.readString(f), "the only copy of the profile is gone");
    }

    @Test void corruptLoadIsFlaggedButMissingFileIsNot() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{not json!!");
        assertTrue(ProfileStore.load(f).wasCorrupt);
        assertFalse(ProfileStore.load(dir.resolve("nope.json")).wasCorrupt);
        assertFalse(Files.exists(dir.resolve("nope.json.bak")));
    }

    @Test void emptyFileTreatedAsCorrupt() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "");
        assertTrue(ProfileStore.load(f).wasCorrupt);
        assertTrue(Files.exists(dir.resolve("s.json.bak")));
    }

    @Test void contentsOfWrongJsonTypeTreatedAsCorrupt() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{\"entries\":[{\"id\":1,\"contents\":\"not-an-array\"}]}");
        VaultProfile p = ProfileStore.load(f);
        assertTrue(p.wasCorrupt);
        assertTrue(p.entries.isEmpty());
        assertTrue(Files.exists(dir.resolve("s.json.bak")));
    }

    @Test void backupOverwritesPreviousBackup() throws IOException {
        Path f = dir.resolve("s.json");
        Path bak = dir.resolve("s.json.bak");
        Files.writeString(bak, "older backup");
        Files.writeString(f, "{not json!!");
        ProfileStore.load(f);
        assertEquals("{not json!!", Files.readString(bak));
        assertFalse(Files.exists(f));
    }

    @Test void wasCorruptIsNotPersisted() throws IOException {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.wasCorrupt = true;
        Path f = dir.resolve("s.json");
        ProfileStore.save(f, p);
        assertFalse(Files.readString(f).contains("wasCorrupt"));
        assertFalse(ProfileStore.load(f).wasCorrupt);
    }

    @Test void nextIdSurvivesSaveLoadAfterDeletingHighestVault() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.createNext();
        p.delete(2);
        Path f = dir.resolve("s.json");
        ProfileStore.save(f, p);
        assertEquals(3, ProfileStore.load(f).createNext().id);
    }

    @Test void nullEntriesAreNormalisedRatherThanCrashing() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{\"entries\":null}");
        assertTrue(ProfileStore.load(f).entries.isEmpty());

        Files.writeString(f, "{\"entries\":[null,{\"id\":4}]}");
        VaultProfile p = ProfileStore.load(f);
        assertEquals(1, p.entries.size());
        assertEquals(5, p.nextId());
    }

    /**
     * The format stamp is what a future reader will branch on, so it has to reach disk -- and a
     * profile written before the field existed has to read back as the version it actually is.
     */
    @Test void formatVersionIsWrittenAndAbsenceMeansVersionOne() throws IOException {
        Path f = dir.resolve("s.json");
        VaultProfile p = new VaultProfile();
        p.createNext();
        ProfileStore.save(f, p);

        assertEquals(1, JsonParser.parseString(Files.readString(f)).getAsJsonObject()
                .get("formatVersion").getAsInt());
        assertEquals(1, ProfileStore.load(f).formatVersion);

        Files.writeString(f, "{\"entries\":[{\"id\":1}]}");
        assertEquals(1, ProfileStore.load(f).formatVersion);
    }

    @Test void roundTripPreservesSettingsAndPerVaultColourAndOrder() {
        VaultProfile p = new VaultProfile();
        p.commandBase = "vault";
        p.autoNaming = true;
        p.showStackNumbers = true;
        p.customSort = true;
        p.sortLocked = true;
        p.enchantMarker = false;
        p.spritesHoveredOnly = true;
        p.flatGrid = true;
        VaultEntry e = p.createNext();
        e.colorArgb = 0xFF3366CC;
        e.sortIndex = 7;

        Path f = dir.resolve("s.json");
        ProfileStore.save(f, p);
        VaultProfile q = ProfileStore.load(f);

        assertEquals("vault", q.commandBase);
        assertTrue(q.autoNaming);
        assertTrue(q.showStackNumbers);
        assertTrue(q.customSort);
        assertTrue(q.sortLocked);
        assertFalse(q.enchantMarker);
        assertTrue(q.spritesHoveredOnly);
        assertTrue(q.flatGrid);
        VaultEntry r = q.byId(1);
        assertEquals(0xFF3366CC, r.colorArgb);
        assertEquals(7, r.sortIndex);
    }

    /**
     * A profile written by v1.0 has none of these keys and must still load as a working v1.1
     * profile. Five of the six defaults happen to equal Java's zero-value for their type, so this
     * pins the contract rather than proving the initializers fire; {@code commandBase} is the one
     * that would differ -- absent means "pv", not null -- and it is the one that would build
     * broken commands if it regressed.
     */
    @Test void v11KeysAbsentFromTheFileTakeTheirDefaults() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{\"formatVersion\":1,\"entries\":[{\"id\":1}]}");

        VaultProfile p = ProfileStore.load(f);
        assertEquals("pv", p.commandBase);
        assertFalse(p.autoNaming);
        assertFalse(p.showStackNumbers);
        assertFalse(p.customSort);
        assertFalse(p.sortLocked, "a file from before the lock existed loads unlocked");
        assertTrue(p.enchantMarker, "a file from before the performance screen draws everything");
        assertFalse(p.spritesHoveredOnly);
        assertFalse(p.flatGrid);
        VaultEntry e = p.byId(1);
        assertEquals(0, e.colorArgb, "0 means no colour set, not transparent black");
        assertEquals(0, e.sortIndex);
    }

    @Test void createNextBuildsItsCommandFromTheProfilesCommandBase() {
        VaultProfile p = new VaultProfile();
        p.commandBase = "vault";
        assertEquals("vault 1", p.createNext().command);
        assertEquals("vault 2", p.createNext().command);
        assertEquals("vault 3", p.createNext().command);
    }

    /**
     * A base the player cleared or a hand-edited null must not silently produce " 1" or "null 1":
     * the command is what actually gets sent to the server, so it falls back to the default base.
     */
    @Test void createNextFallsBackToTheDefaultBaseWhenTheStoredOneIsUnusable() {
        VaultProfile blank = new VaultProfile();
        blank.commandBase = "   ";
        assertEquals("pv 1", blank.createNext().command);

        VaultProfile missing = new VaultProfile();
        missing.commandBase = null;
        assertEquals("pv 1", missing.createNext().command);
    }

    /**
     * A field initializer only covers a key that is absent. An explicit null is a value Gson
     * assigns, so the initializer is gone and every reader of {@code commandBase} is looking at
     * null -- which is the whole reason the fallback is a method rather than a load-time repair.
     */
    @Test void anExplicitJsonNullClobbersTheCommandBaseInitializerButNotTheFallback() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{\"entries\":[{\"id\":1}],\"commandBase\":null}");

        VaultProfile p = ProfileStore.load(f);
        assertNull(p.commandBase, "an explicit null overwrites the initializer");
        assertEquals("pv", p.effectiveCommandBase());
    }

    /**
     * Commands are stored in wire form, without the chat slash. A player who types "/pv" into the
     * settings field is giving a perfectly reasonable answer to "what is the command?", so the
     * slash comes off here rather than being written into every vault created afterwards.
     */
    @Test void effectiveCommandBaseStripsTheChatSlashSoNewCommandsStayInWireForm() {
        VaultProfile p = new VaultProfile();
        p.commandBase = "/pv";
        assertEquals("pv", p.effectiveCommandBase());
        assertEquals("pv 1", p.createNext().command);

        p.commandBase = "  /vault  ";
        assertEquals("vault", p.effectiveCommandBase());
        // "vault 1", not "vault 2": the command number is the first one free under the *new* base,
        // and nothing yet commands "vault 1". See createNextSkipsCommandNumbersAlreadyInUse.
        assertEquals("vault 1", p.createNext().command);
    }

    /**
     * Exactly one slash comes off, and it comes off here rather than at storage. The settings
     * screen stores what was typed with only its surrounding space removed, precisely so this
     * reduction runs once: a base reduced on the way in as well would leave a server whose command
     * really is {@code //pv} sending {@code pv}.
     */
    @Test void effectiveCommandBaseStripsOneSlashOnlySoADoubleSlashBaseSurvives() {
        VaultProfile p = new VaultProfile();
        p.commandBase = "//pv";
        assertEquals("/pv", p.effectiveCommandBase());
        assertEquals("/pv 1", p.createNext().command);
    }

    @Test void createNextSortsEachNewVaultPastTheHighestExistingOne() {
        VaultProfile p = new VaultProfile();
        assertEquals(0, p.createNext().sortIndex);
        assertEquals(1, p.createNext().sortIndex);

        p.byId(1).sortIndex = 40;
        assertEquals(41, p.createNext().sortIndex);
    }

    /**
     * The bug this guards: auto-add makes a tile for "pv 2" as entry id 1, and the "+" button then
     * built its command from the id it was given -- id 2, command "pv 2". Two tiles opening the
     * same vault, and only the first one ever matches a send, so the new one was dead the moment
     * it was made. The command number is now the first one nothing else commands.
     */
    @Test void createNextSkipsCommandNumbersAlreadyInUse() {
        VaultProfile p = new VaultProfile();

        // The tile a typed "/pv 2" would leave behind: id 1, commanding vault 2.
        VaultEntry typed = p.createNext();
        typed.command = "pv 2";

        VaultEntry a = p.createNext();
        assertEquals("pv 1", a.command, "1 is free, so the new vault takes it");
        assertEquals("Vault 1", a.displayName);

        VaultEntry b = p.createNext();
        assertEquals("pv 3", b.command, "1 and 2 are both taken now");
        assertEquals("Vault 3", b.displayName);
    }

    /** Nothing is taken on a fresh profile, so the first vault is still vault 1. */
    @Test void createNextStartsAtOneOnAFreshProfile() {
        assertEquals("pv 1", new VaultProfile().createNext().command);
    }

    /**
     * Collisions are judged the way sends are matched -- normalized -- or a tile stored as
     * "/PV  2" would not stop a second tile commanding "pv 2", which is the same command.
     */
    @Test void createNextCollisionCheckIsCaseAndSlashInsensitive() {
        VaultProfile p = new VaultProfile();
        p.createNext().command = "/PV  1";

        assertEquals("pv 2", p.createNext().command);
    }

    /**
     * Ids and command numbers are separate counters. The id keeps its own never-reused sequence;
     * the number only names the vault on the server.
     */
    @Test void createNextDecouplesTheCommandNumberFromTheId() {
        VaultProfile p = new VaultProfile();
        p.createNext().command = "pv 1";
        p.createNext().command = "pv 2";

        VaultEntry third = p.createNext();
        assertEquals(3, third.id);
        assertEquals("pv 3", third.command);

        // Free up vault 1 without freeing id 1: the next vault reuses the number, never the id.
        p.delete(1);
        VaultEntry fourth = p.createNext();
        assertEquals("pv 1", fourth.command);
        assertEquals("Vault 1", fourth.displayName);
        assertEquals(4, fourth.id);
    }

    /** Entries carrying no command at all must not be read as commanding vault 1. */
    @Test void createNextIgnoresEntriesWithNoCommandWhenLookingForAFreeNumber() {
        VaultProfile p = new VaultProfile();
        p.createNext().command = null;
        p.createNext().command = "  ";

        assertEquals("pv 1", p.createNext().command);
    }

    /**
     * The bound on the search. Every number up to the entry count being taken is the worst case,
     * and one past it is free by counting: each taken number costs a distinct entry, so a profile
     * of n entries cannot occupy n + 1 of them.
     */
    @Test void createNextFindsANumberWhenEveryOneUpToTheEntryCountIsTaken() {
        VaultProfile p = new VaultProfile();

        for (int i = 0; i < 5; i++) {
            p.createNext();
        }

        assertEquals("pv 5", p.byId(5).command, "the first five should have taken 1..5");
        assertEquals("pv 6", p.createNext().command);
    }

    /**
     * The other end of that count: a hand-edited file where several entries carry the same command
     * occupies fewer numbers than it has entries, so the low numbers are free rather than skipped.
     */
    @Test void createNextIsNotFooledByDuplicateCommandsAlreadyInTheProfile() {
        VaultProfile p = new VaultProfile();

        for (int i = 0; i < 4; i++) {
            p.createNext().command = "pv 9";
        }

        assertEquals("pv 1", p.createNext().command);
    }

    /** Auto-add is on out of the box, so absence of the key has to mean on, not Java's false. */
    @Test void autoAddDefaultsOnAndSurvivesBeingTurnedOff() throws IOException {
        assertTrue(new VaultProfile().autoAdd);

        Path f = dir.resolve("s.json");
        VaultProfile p = new VaultProfile();
        p.autoAdd = false;
        p.createNext();
        ProfileStore.save(f, p);
        assertFalse(ProfileStore.load(f).autoAdd, "the player turned it off; it has to stay off");

        Files.writeString(f, "{\"formatVersion\":1,\"entries\":[{\"id\":1}]}");
        assertTrue(ProfileStore.load(f).autoAdd, "a v1.0 file has no such key and means on");
    }

    // ------------------------------------------------------------------ ender chest

    /**
     * The pinned tile is made the first time anything asks for it and kept thereafter. Kept, not
     * remade: once the player has renamed it or changed its command, a second call handing back a
     * fresh one would throw that away every time the gallery drew a frame.
     */
    @Test void enderChestEntryIsCreatedOnceAndKeptAfterwards() {
        VaultProfile p = new VaultProfile();
        assertNull(p.enderChest, "nothing has asked for it yet");

        VaultEntry e = p.enderChestEntry();
        assertEquals(VaultProfile.ENDER_ID, e.id);
        assertEquals("Ender Chest", e.displayName);
        assertEquals("ec", e.command);
        assertEquals("minecraft:ender_chest", e.iconItemId);

        e.displayName = "Ender";
        assertSame(e, p.enderChestEntry());
        assertEquals("Ender", p.enderChestEntry().displayName);
    }

    /**
     * The sentinel sits outside the id space {@code nextId} allocates from, and the tile itself
     * sits outside {@code entries} -- so every method that works over that list ignores it without
     * having been told to.
     */
    @Test void theEnderChestIsNotOneOfTheEntries() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.enderChestEntry();

        assertNull(p.byId(VaultProfile.ENDER_ID), "byId works over entries, so it has to miss");
        assertEquals(1, p.entries.size());
        assertEquals(List.of(1), p.orderedIds(false));
        assertEquals(List.of(1), p.orderedIds(true));
        assertEquals(2, p.nextId(), "the sentinel is not a used id");

        p.delete(VaultProfile.ENDER_ID);
        assertNotNull(p.enderChest, "delete works over entries and cannot reach it");
    }

    /** The one lookup that knows about the sentinel -- and only about that one. */
    @Test void byIdOrEnderResolvesTheSentinelAndDefersEverythingElseToById() {
        VaultProfile p = new VaultProfile();
        VaultEntry vault = p.createNext();

        assertSame(p.enderChestEntry(), p.byIdOrEnder(VaultProfile.ENDER_ID));
        assertSame(vault, p.byIdOrEnder(1));
        assertNull(p.byIdOrEnder(99));
    }

    @Test void roundTripPreservesTheEnderChestAndItsToggle() {
        VaultProfile p = new VaultProfile();
        p.showEnderChest = false;
        VaultEntry e = p.enderChestEntry();
        e.displayName = "Ender";
        e.command = "echest";
        e.iconItemId = "minecraft:barrel";
        e.rows = 3;
        e.contents = JsonParser.parseString("[{\"id\":\"minecraft:stone\",\"count\":3}]").getAsJsonArray();
        e.lastSeen = 999L;

        Path f = dir.resolve("s.json");
        ProfileStore.save(f, p);
        VaultProfile q = ProfileStore.load(f);

        assertFalse(q.showEnderChest);
        VaultEntry r = q.enderChestEntry();
        assertEquals(VaultProfile.ENDER_ID, r.id);
        assertEquals("Ender", r.displayName);
        assertEquals("echest", r.command);
        assertEquals("minecraft:barrel", r.iconItemId);
        assertEquals(3, r.rows);
        assertEquals(e.contents, r.contents);
        assertEquals(999L, r.lastSeen);
        assertNull(q.byId(VaultProfile.ENDER_ID), "and it is still not an entry after a load");
    }

    /** A v1.0 file has neither key: the tile is on, and nothing has made it yet. */
    @Test void enderChestKeysAbsentFromTheFileTakeTheirDefaults() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{\"formatVersion\":1,\"entries\":[{\"id\":1}]}");

        VaultProfile p = ProfileStore.load(f);
        assertTrue(p.showEnderChest, "absent means shown, not Java's false");
        assertNull(p.enderChest);
    }

    /**
     * The id is the sentinel every caller keys on -- the editor screen, the decode cache -- so a
     * hand-edited file that dropped it must not come back as a tile claiming id 0.
     */
    @Test void aStoredEnderChestMissingItsIdComesBackCarryingTheSentinel() throws IOException {
        Path f = dir.resolve("s.json");
        Files.writeString(f, "{\"entries\":[],\"enderChest\":{\"displayName\":\"Ender\"}}");

        VaultProfile p = ProfileStore.load(f);
        assertEquals(VaultProfile.ENDER_ID, p.enderChestEntry().id);
        assertEquals("Ender", p.enderChestEntry().displayName, "only the id is repaired");
    }

    // ------------------------------------------------------------------ tile size

    /** A v1.0 file has no such key, and absence has to mean the small tiles it was drawn with. */
    @Test void tileCellRoundTripsAndAbsenceMeansSmall() throws IOException {
        assertEquals(12, new VaultProfile().tileCell);

        Path f = dir.resolve("s.json");
        VaultProfile p = new VaultProfile();
        p.tileCell = 18;
        p.createNext();
        ProfileStore.save(f, p);
        assertEquals(18, ProfileStore.load(f).tileCell, "the player picked large; it has to stay large");

        Files.writeString(f, "{\"formatVersion\":1,\"entries\":[{\"id\":1}]}");
        assertEquals(12, ProfileStore.load(f).tileCell, "a v1.0 file has no such key");
    }

    /**
     * Three pitches are offered and the geometry is derived from whatever this returns, so a
     * hand-edited file must not be able to hand the layout a zero -- which divides by nothing at
     * all -- or a pitch wide enough that a tile no longer fits the window.
     */
    @Test void effectiveTileCellClampsAnythingUnsupportedToSmall() {
        VaultProfile p = new VaultProfile();
        assertEquals(12, p.effectiveTileCell());

        p.tileCell = 15;
        assertEquals(15, p.effectiveTileCell());
        p.tileCell = 18;
        assertEquals(18, p.effectiveTileCell());

        for (int bad : new int[] {0, -18, 13, 11, 16, 64}) {
            p.tileCell = bad;
            assertEquals(12, p.effectiveTileCell(), bad + " is not a size this mod draws");
        }
    }

    /** Small, medium, large, round again -- and anything else rejoins the cycle at small. */
    @Test void tileSizeCyclesThroughTheThreePitches() {
        assertEquals(15, VaultProfile.nextTileCell(12));
        assertEquals(18, VaultProfile.nextTileCell(15));
        assertEquals(12, VaultProfile.nextTileCell(18));
        assertEquals(12, VaultProfile.nextTileCell(99));
    }

    @Test void saveCreatesMissingParentDirectories() {
        Path f = dir.resolve("a/b/c/s.json");
        VaultProfile p = new VaultProfile();
        p.createNext();
        ProfileStore.save(f, p);
        assertEquals("Vault 1", ProfileStore.load(f).byId(1).displayName);
    }
}
