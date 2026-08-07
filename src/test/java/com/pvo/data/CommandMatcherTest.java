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
