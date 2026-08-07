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

    /**
     * Exactly one slash is stripped, as normalize does -- the player's chat slash. A second one
     * belongs to the command itself and stays.
     */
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

    /**
     * The editor round trip must not lose a slash. Storage strips exactly one and the display form
     * puts exactly one back, so a command that genuinely begins with a slash survives being opened
     * and closed unchanged. Building the display form by stripping and re-adding instead would
     * flatten "/set stone" to "set stone" every time the editor was opened.
     */
    @Test void displayFormRoundTripsThroughForSending() {
        for (String stored : new String[] {"pv 2", "/set stone", "PV  MyVault"}) {
            assertEquals(stored, CommandMatcher.forSending(CommandMatcher.displayForm(stored)));
        }
    }

    /** What the player types for a WorldEdit-style command, and what that leaves in storage. */
    @Test void doubleSlashCommandsKeepTheirSecondSlash() {
        assertEquals("/set stone", CommandMatcher.forSending("//set stone"));
        assertEquals("//set stone", CommandMatcher.displayForm("/set stone"));
    }

    /** Nothing stored shows the slash the player is about to type after, not an empty field. */
    @Test void displayFormOfNothingIsABareSlash() {
        assertEquals("/", CommandMatcher.displayForm(null));
        assertEquals("/", CommandMatcher.displayForm(""));
        assertEquals("/", CommandMatcher.displayForm("   "));
        // And that bare slash round trips back to nothing, not to a command named "".
        assertEquals("", CommandMatcher.forSending(CommandMatcher.displayForm(null)));
    }

    /**
     * The stored form is the wire form: the gallery sends it verbatim rather than reducing it
     * again, and what it sends still has to arm its own capture when the send event brings it back.
     */
    @Test void theStoredFormIsSentVerbatimAndStillMatches() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.byId(1).command = CommandMatcher.forSending("//set stone");

        assertEquals("/set stone", p.byId(1).command);
        assertEquals(OptionalInt.of(1), CommandMatcher.match(p.byId(1).command, p));
    }

    // ------------------------------------------------------------------ ender chest

    /** The fixed aliases, reduced the way every send is: case, slash and spacing insensitive. */
    @Test void matchWithEnderRecognisesTheFixedAliases() {
        VaultProfile p = new VaultProfile();
        p.createNext();

        assertEquals(OptionalInt.of(VaultProfile.ENDER_ID), CommandMatcher.matchWithEnder("ec", p));
        assertEquals(OptionalInt.of(VaultProfile.ENDER_ID), CommandMatcher.matchWithEnder("/EC", p));
        assertEquals(OptionalInt.of(VaultProfile.ENDER_ID), CommandMatcher.matchWithEnder("  enderchest ", p));
        assertEquals(OptionalInt.of(1), CommandMatcher.matchWithEnder("pv 1", p), "ordinary vaults still match");
        assertTrue(CommandMatcher.matchWithEnder("ec 2", p).isEmpty(), "no prefix matching here either");
    }

    /** Whatever the player configured the tile with opens it too. */
    @Test void matchWithEnderRecognisesTheConfiguredCommand() {
        VaultProfile p = new VaultProfile();
        p.enderChestEntry().command = "pv ender";

        assertEquals(OptionalInt.of(VaultProfile.ENDER_ID), CommandMatcher.matchWithEnder("/PV  Ender", p));
        assertEquals(OptionalInt.of(VaultProfile.ENDER_ID), CommandMatcher.matchWithEnder("ec", p),
                "the fixed aliases stay live alongside it");
    }

    /**
     * A vault the player gave the command "ec" is what "ec" means on that server. The fixed aliases
     * are a convenience for the tile nobody configured, and must not overrule one that was.
     */
    @Test void aConfiguredVaultWinsOverTheEnderAliases() {
        VaultProfile p = new VaultProfile();
        p.createNext().command = "ec";

        assertEquals(OptionalInt.of(1), CommandMatcher.matchWithEnder("ec", p));
    }

    /** Turned off, the tile is not drawn and its commands are not ours to claim. */
    @Test void matchWithEnderIgnoresTheAliasesWhenTheTileIsOff() {
        VaultProfile p = new VaultProfile();
        p.createNext();
        p.showEnderChest = false;
        p.enderChestEntry().command = "pv ender";

        assertTrue(CommandMatcher.matchWithEnder("ec", p).isEmpty());
        assertTrue(CommandMatcher.matchWithEnder("pv ender", p).isEmpty());
        assertEquals(OptionalInt.of(1), CommandMatcher.matchWithEnder("pv 1", p), "ordinary vaults are unaffected");
    }

    /** This runs on every command sent, so it must not leave a tile the player never asked for. */
    @Test void matchWithEnderDoesNotCreateTheEnderChest() {
        VaultProfile p = new VaultProfile();
        CommandMatcher.matchWithEnder("something else", p);
        CommandMatcher.matchWithEnder("ec", p);

        assertNull(p.enderChest);
    }

    /** The ordinary matcher is untouched: it answers for configured entries and nothing else. */
    @Test void matchItselfKnowsNothingOfTheEnderChest() {
        VaultProfile p = new VaultProfile();
        p.enderChestEntry();

        assertTrue(CommandMatcher.match("ec", p).isEmpty());
        assertTrue(CommandMatcher.match("enderchest", p).isEmpty());
    }

    /** The blank guard again: an ender command edited away to nothing must not match a bare slash. */
    @Test void matchWithEnderRefusesBlankSendsAndNoProfile() {
        VaultProfile p = new VaultProfile();
        p.enderChestEntry().command = "  ";

        assertTrue(CommandMatcher.matchWithEnder("/", p).isEmpty());
        assertTrue(CommandMatcher.matchWithEnder("", p).isEmpty());
        assertTrue(CommandMatcher.matchWithEnder(null, p).isEmpty());
        assertTrue(CommandMatcher.matchWithEnder("ec", null).isEmpty(), "no profile, nothing to match");
    }

    private static OptionalInt toOpt(OptionalInt o) { return o; }
}
