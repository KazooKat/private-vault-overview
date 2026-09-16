package com.pvo.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonPrimitive;
import com.pvo.client.data.ProfileStore;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The copy a background save serialises. It has to be a real copy of everything that can change
 * under it, and it has to share the one thing that cannot -- the contents arrays -- or a save
 * would cost as much as the write it was moved off the render thread to avoid.
 */
class VaultProfileSnapshotTest {
    @TempDir Path dir;

    private static VaultProfile sample() {
        VaultProfile p = new VaultProfile();
        p.commandBase = "vault";
        p.autoNaming = true;
        p.showStackNumbers = true;
        p.customSort = true;
        p.sortLocked = true;
        p.enchantMarker = false;
        p.spritesHoveredOnly = true;
        p.flatGrid = true;
        p.tileCell = VaultProfile.TILE_CELL_LARGE;
        p.autoAdd = false;
        p.showEnderChest = false;
        p.nextIdFloor = 9;

        VaultEntry e = p.createNext();
        e.displayName = "Gear";
        e.bookmarked = true;
        e.rows = 1;
        e.contents = new JsonArray();
        e.contents.add(new JsonPrimitive("stack"));
        e.lastSeen = 42L;
        e.colorArgb = 0xFF112233;
        e.sortIndex = 5;

        p.enderChestEntry().rows = 3;
        return p;
    }

    /** Written through the real store, so what the file gets is what is checked. */
    @Test void snapshotSavesAsTheOriginalWould() {
        VaultProfile p = sample();
        Path a = dir.resolve("a.json");
        Path b = dir.resolve("b.json");

        ProfileStore.save(a, p);
        ProfileStore.save(b, p.snapshot());

        VaultProfile fromA = ProfileStore.load(a);
        VaultProfile fromB = ProfileStore.load(b);

        assertEquals(fromA.commandBase, fromB.commandBase);
        assertEquals(fromA.sortLocked, fromB.sortLocked);
        assertEquals(fromA.spritesHoveredOnly, fromB.spritesHoveredOnly);
        assertEquals(fromA.flatGrid, fromB.flatGrid);
        assertEquals(fromA.tileCell, fromB.tileCell);
        assertEquals(fromA.nextIdFloor, fromB.nextIdFloor);
        assertEquals(fromA.enderChest.rows, fromB.enderChest.rows);
        assertEquals(1, fromB.entries.size());

        VaultEntry ea = fromA.entries.get(0);
        VaultEntry eb = fromB.entries.get(0);
        assertEquals(ea.displayName, eb.displayName);
        assertEquals(ea.bookmarked, eb.bookmarked);
        assertEquals(ea.contents, eb.contents);
        assertEquals(ea.lastSeen, eb.lastSeen);
        assertEquals(ea.colorArgb, eb.colorArgb);
        assertEquals(ea.sortIndex, eb.sortIndex);
    }

    /** Edits made after the copy -- the whole reason for it -- do not reach it. */
    @Test void snapshotIsIsolatedFromLaterEdits() {
        VaultProfile p = sample();
        VaultProfile s = p.snapshot();

        p.sortLocked = false;
        p.entries.get(0).bookmarked = false;
        p.entries.get(0).contents = new JsonArray();
        p.createNext();
        p.enderChest.rows = 1;

        assertTrue(s.sortLocked);
        assertTrue(s.entries.get(0).bookmarked);
        assertEquals(1, s.entries.get(0).contents.size(), "the old array stays with the snapshot");
        assertEquals(1, s.entries.size());
        assertEquals(3, s.enderChest.rows);
    }

    /** Shared on purpose; see the class comment. */
    @Test void snapshotSharesTheContentsArrays() {
        VaultProfile p = sample();
        VaultProfile s = p.snapshot();
        assertSame(p.entries.get(0).contents, s.entries.get(0).contents);
    }

    @Test void snapshotOfAnEmptyProfileHasNoEnderChest() {
        VaultProfile s = new VaultProfile().snapshot();
        assertNull(s.enderChest);
        assertTrue(s.entries.isEmpty());
    }
}
