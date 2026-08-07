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

    private static OptionalInt toOpt(OptionalInt o) { return o; }
}
