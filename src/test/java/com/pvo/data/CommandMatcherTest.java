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

    @Test void nullAndBlankNormalize() {
        assertEquals("", CommandMatcher.normalize(null));
        assertEquals("", CommandMatcher.normalize("   "));
        assertEquals("", CommandMatcher.normalize("/"));
        assertEquals("pv 2", CommandMatcher.normalize("/ pv   2 "));
        assertEquals("pv 2", CommandMatcher.normalize("\t/PV\t\t2\n"));
        // only ONE leading slash is stripped
        assertEquals("/pv 2", CommandMatcher.normalize("//pv 2"));
    }

    @Test void matchSurvivesNullCommandEntry() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.createNext();
        p.byId(1).command = null;
        // must not NPE, and must still find entry 2 past the null
        assertEquals(OptionalInt.of(2), CommandMatcher.match("pv 2", p));
        // a lone slash / blank must NOT match the null-command entry
        assertTrue(CommandMatcher.match("/", p).isEmpty());
        assertTrue(CommandMatcher.match("", p).isEmpty());
        assertTrue(CommandMatcher.match(null, p).isEmpty());
    }

    @Test void firstMatchInEntryOrderWins() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.createNext();
        p.byId(2).command = "pv 1"; // duplicate of entry 1
        assertEquals(OptionalInt.of(1), CommandMatcher.match("pv 1", p));
    }

    @Test void noPrefixOrSubstringMatching() {
        VaultProfile p = new VaultProfile();
        p.createNext(); // "pv 1"
        assertTrue(CommandMatcher.match("pv", p).isEmpty());
        assertTrue(CommandMatcher.match("pv 1 extra", p).isEmpty());
        assertTrue(CommandMatcher.match("xpv 1", p).isEmpty());
    }

    @Test void nullProfile() {
        assertTrue(CommandMatcher.match("pv 1", null).isEmpty());
    }

    /**
     * The wire form keeps the command the player actually wrote. Lowercasing it -- which
     * {@link CommandMatcher#normalize} does, because comparison must be case insensitive -- would
     * send "pv myvault" for a vault named MyVault, and servers with case sensitive arguments
     * would reject it.
     */
    @Test void forSendingPreservesCase() {
        assertEquals("pv MyVault", CommandMatcher.forSending("pv MyVault"));
        assertEquals("PV MyVault", CommandMatcher.forSending("/PV MyVault"));
    }

    /**
     * Inner spacing is preserved too, and not only for tidiness: a quoted argument may contain
     * runs of spaces that are part of the value, and collapsing them corrupts it.
     */
    @Test void forSendingPreservesInnerSpacing() {
        assertEquals("pv open \"My  Vault\"", CommandMatcher.forSending("pv open \"My  Vault\""));
        assertEquals("pv   2", CommandMatcher.forSending("  pv   2  "));
    }

    /** sendCommand must never receive a slash; exactly one is stripped, as normalize does. */
    @Test void forSendingStripsOneLeadingSlashAndTrims() {
        assertEquals("pv 2", CommandMatcher.forSending("/pv 2"));
        assertEquals("pv 2", CommandMatcher.forSending("  /  pv 2  "));
        assertEquals("/pv 2", CommandMatcher.forSending("//pv 2"));
        assertEquals("pv 2", CommandMatcher.forSending("\t/pv 2\n"));
    }

    /** Commands are user-editable free text and may be absent from the JSON entirely. */
    @Test void forSendingHandlesNullAndBlank() {
        assertEquals("", CommandMatcher.forSending(null));
        assertEquals("", CommandMatcher.forSending("   "));
        assertEquals("", CommandMatcher.forSending("/"));
        assertEquals("", CommandMatcher.forSending("/   "));
    }

    /**
     * The two forms must still agree on what they are talking about: whatever is sent, fed back
     * through normalize, has to match the stored entry -- otherwise the mod's own send would not
     * arm a capture.
     */
    @Test void whatIsSentStillMatchesTheEntryItCameFrom() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.byId(1).command = "/PV  MyVault";

        String wire = CommandMatcher.forSending(p.byId(1).command);
        assertEquals("PV  MyVault", wire);
        assertEquals(OptionalInt.of(1), CommandMatcher.match(wire, p));
    }

    private static OptionalInt toOpt(OptionalInt o) { return o; }
}
