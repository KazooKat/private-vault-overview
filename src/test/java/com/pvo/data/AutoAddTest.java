package com.pvo.data;

import com.pvo.client.data.AutoAdd;
import com.pvo.client.data.CommandMatcher;
import com.pvo.client.data.VaultEntry;
import com.pvo.client.data.VaultProfile;
import org.junit.jupiter.api.Test;

import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class AutoAddTest {
    @Test void parseIndexHitsOnTheBaseFollowedByANumber() {
        assertEquals(OptionalInt.of(7), AutoAdd.parseIndex("pv 7", "pv"));
        assertEquals(OptionalInt.of(1), AutoAdd.parseIndex("pv 1", "pv"));
    }

    /** The send event delivers what the player typed, so case, slash and spacing all vary. */
    @Test void parseIndexNormalizesBothSides() {
        assertEquals(OptionalInt.of(7), AutoAdd.parseIndex(" /PV  7 ", "pv"));
        assertEquals(OptionalInt.of(7), AutoAdd.parseIndex("\t/pv\t\t7\n", "PV"));
        assertEquals(OptionalInt.of(7), AutoAdd.parseIndex("pv 7", "/pv"));
    }

    /**
     * Exact shape only. A prefix match would add a vault for another mod's command, and trailing
     * arguments mean the command does something other than open vault N.
     */
    @Test void parseIndexMissesOnAnythingButBaseThenNumber() {
        assertTrue(AutoAdd.parseIndex("pv", "pv").isEmpty());          // no number
        assertTrue(AutoAdd.parseIndex("pv 7 extra", "pv").isEmpty());  // extra args
        assertTrue(AutoAdd.parseIndex("pvx 7", "pv").isEmpty());       // not the base
        assertTrue(AutoAdd.parseIndex("home 7", "pv").isEmpty());      // someone else's command
        assertTrue(AutoAdd.parseIndex("xpv 7", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("7", "pv").isEmpty());           // number alone
    }

    /**
     * The ender chest's commands are aliases, not vault numbers, so no typed "/ec" can grow an
     * ordinary tile -- not even on a server whose vault command happens to be one of them.
     */
    @Test void enderChestAliasesNeverAutoAdd() {
        assertTrue(AutoAdd.parseIndex("ec", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("enderchest", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("ec", "ec").isEmpty());
        assertTrue(AutoAdd.parseIndex("enderchest", "enderchest").isEmpty());
    }

    @Test void parseIndexUsesTheBaseItIsGiven() {
        assertEquals(OptionalInt.of(3), AutoAdd.parseIndex("vault 3", "vault"));
        assertTrue(AutoAdd.parseIndex("pv 3", "vault").isEmpty());
    }

    /** A base with more than one word still has to match as a whole. */
    @Test void parseIndexHandlesAMultiWordBase() {
        assertEquals(OptionalInt.of(4), AutoAdd.parseIndex("pv open 4", "pv open"));
        assertTrue(AutoAdd.parseIndex("pv 4", "pv open").isEmpty());
    }

    /**
     * The base is free text from the settings screen, so it may contain characters that are regex
     * metacharacters. They must be matched literally, not compiled.
     */
    @Test void parseIndexTreatsTheBaseAsLiteralText() {
        assertEquals(OptionalInt.of(7), AutoAdd.parseIndex("pv+ 7", "pv+"));
        assertTrue(AutoAdd.parseIndex("pvv 7", "pv+").isEmpty());
        assertEquals(OptionalInt.of(2), AutoAdd.parseIndex("p.v 2", "p.v"));
        assertTrue(AutoAdd.parseIndex("pxv 2", "p.v").isEmpty());
    }

    /** Runs on every outgoing command, so nothing here may throw. */
    @Test void parseIndexToleratesNullAndBlank() {
        assertTrue(AutoAdd.parseIndex(null, "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("   ", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("/", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv 7", null).isEmpty());
        assertTrue(AutoAdd.parseIndex("pv 7", "").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv 7", "  ").isEmpty());
        // A blank base must not degenerate into "any bare number is a vault".
        assertTrue(AutoAdd.parseIndex("7", "").isEmpty());
    }

    /** Vault numbers are positive integers; anything else is a different command. */
    @Test void parseIndexRejectsNonPositiveAndNonNumericTails() {
        assertTrue(AutoAdd.parseIndex("pv 0", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv -3", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv 1.5", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv 2a", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv seven", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv +7", "pv").isEmpty());
    }

    /**
     * The created command is rebuilt from the number, so "pv 007" would be stored as "pv 7" -- a
     * different command than the one that was sent. Refusing it keeps the tile's command equal to
     * what the player actually types.
     */
    @Test void parseIndexRejectsLeadingZeros() {
        assertTrue(AutoAdd.parseIndex("pv 007", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv 00", "pv").isEmpty());
    }

    /** A number past int range must come back empty rather than throwing out of the send path. */
    @Test void parseIndexSurvivesANumberTooBigForAnInt() {
        assertTrue(AutoAdd.parseIndex("pv 99999999999999999999", "pv").isEmpty());
        assertTrue(AutoAdd.parseIndex("pv 2147483648", "pv").isEmpty());
    }

    @Test void createForOnAnEmptyProfileBuildsTheTile() {
        VaultProfile p = new VaultProfile();
        VaultEntry e = AutoAdd.createFor(p, 7);

        assertEquals(1, e.id);                  // ids stay sequential; 7 is not an id
        assertEquals("Vault 7", e.displayName);
        assertEquals("pv 7", e.command);
        assertEquals("minecraft:chest", e.iconItemId);
        assertEquals(0, e.sortIndex);           // first entry, same as createNext
        assertEquals(1, p.entries.size());
    }

    /** The vault number names the vault; it is not its id. Ids keep coming from nextId(). */
    @Test void createForKeepsIdsSequentialNotVaultNumbered() {
        VaultProfile p = new VaultProfile();
        p.createNext();                         // id 1, "pv 1"

        VaultEntry e = AutoAdd.createFor(p, 9);
        assertEquals(2, e.id);
        assertEquals("Vault 9", e.displayName);
        assertEquals("pv 9", e.command);
        assertEquals(2, p.entries.size());
    }

    /**
     * Sending the same command twice must not pile up duplicate tiles -- the second send finds the
     * tile the first one made.
     */
    @Test void createForIsIdempotent() {
        VaultProfile p = new VaultProfile();
        VaultEntry first = AutoAdd.createFor(p, 7);
        VaultEntry second = AutoAdd.createFor(p, 7);

        assertSame(first, second);
        assertEquals(1, p.entries.size());
    }

    /** The existing-entry check compares normalized commands, as matching does. */
    @Test void createForFindsAnExistingEntryWithAMessilyStoredCommand() {
        VaultProfile p = new VaultProfile();
        VaultEntry existing = p.createNext();
        existing.command = "/PV  7";
        existing.displayName = "Ores";

        VaultEntry found = AutoAdd.createFor(p, 7);
        assertSame(existing, found);
        assertEquals(1, p.entries.size());
        assertEquals("Ores", found.displayName);   // the player's name survives
        assertEquals("/PV  7", found.command);     // and so does their command
    }

    @Test void createForBuildsTheCommandFromTheProfilesBase() {
        VaultProfile p = new VaultProfile();
        p.commandBase = "vault";

        VaultEntry e = AutoAdd.createFor(p, 3);
        assertEquals("vault 3", e.command);
        assertEquals("Vault 3", e.displayName);
    }

    /** A cleared base falls back the same way createNext does, rather than storing " 3". */
    @Test void createForFallsBackWhenTheBaseIsUnusable() {
        for (String base : new String[] {null, "", "   ", "/"}) {
            VaultProfile p = new VaultProfile();
            p.commandBase = base;
            assertEquals("pv 3", AutoAdd.createFor(p, 3).command);
        }
    }

    /** Order position is appended, exactly as createNext assigns it. */
    @Test void createForAppendsAtTheEndOfTheCustomOrder() {
        VaultProfile p = new VaultProfile();
        p.createNext().sortIndex = 5;

        assertEquals(6, AutoAdd.createFor(p, 4).sortIndex);
        assertEquals(7, AutoAdd.createFor(p, 8).sortIndex);
    }

    /**
     * The invariant the glue depends on: after auto-adding, the very command that triggered it
     * matches the new entry. Without this the next send would auto-add all over again instead of
     * arming a capture on the tile already there.
     */
    @Test void theCommandThatTriggersAnAutoAddMatchesTheEntryItCreates() {
        for (String base : new String[] {"pv", "vault", "PV"}) {
            VaultProfile p = new VaultProfile();
            p.commandBase = base;
            String sent = " /" + base.toUpperCase() + "  12 ";

            int n = AutoAdd.parseIndex(sent, p.effectiveCommandBase()).orElseThrow();
            VaultEntry created = AutoAdd.createFor(p, n);

            assertEquals(OptionalInt.of(created.id), CommandMatcher.match(sent, p));
        }
    }

    /**
     * And the other half of that invariant: a command that already matches an entry is never a
     * candidate for auto-add in the first place, so the glue's two branches cannot both fire.
     */
    /**
     * The end-to-end shape of the duplicate-command bug auto-add made reachable: type "/pv 2", then
     * press "+". Both tiles have to be live, meaning each one's command matches its own tile.
     */
    @Test void aTileAddedAfterAnAutoAddDoesNotInheritTheAutoAddedCommand() {
        VaultProfile p = new VaultProfile();
        VaultEntry autoAdded = AutoAdd.createFor(p, 2);   // id 1, command "pv 2"
        VaultEntry pressedPlus = p.createNext();

        assertNotEquals(CommandMatcher.normalize(autoAdded.command),
                CommandMatcher.normalize(pressedPlus.command),
                "the second tile would be permanently dead: first match wins");
        assertEquals(OptionalInt.of(autoAdded.id), CommandMatcher.match("pv 2", p));
        assertEquals(OptionalInt.of(pressedPlus.id), CommandMatcher.match(pressedPlus.command, p));
    }

    @Test void anAlreadyMatchingCommandResolvesToTheSameTile() {
        VaultProfile p = new VaultProfile();
        VaultEntry made = AutoAdd.createFor(p, 5);

        assertEquals(OptionalInt.of(made.id), CommandMatcher.match("pv 5", p));
        assertSame(made, AutoAdd.createFor(p, 5));
    }
}
