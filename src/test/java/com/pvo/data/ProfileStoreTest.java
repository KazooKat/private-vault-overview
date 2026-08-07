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
        assertEquals("vault 2", p.createNext().command);
    }

    @Test void createNextSortsEachNewVaultPastTheHighestExistingOne() {
        VaultProfile p = new VaultProfile();
        assertEquals(0, p.createNext().sortIndex);
        assertEquals(1, p.createNext().sortIndex);

        p.byId(1).sortIndex = 40;
        assertEquals(41, p.createNext().sortIndex);
    }

    @Test void saveCreatesMissingParentDirectories() {
        Path f = dir.resolve("a/b/c/s.json");
        VaultProfile p = new VaultProfile();
        p.createNext();
        ProfileStore.save(f, p);
        assertEquals("Vault 1", ProfileStore.load(f).byId(1).displayName);
    }
}
