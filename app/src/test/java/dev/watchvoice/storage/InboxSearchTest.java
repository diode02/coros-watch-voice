package dev.watchvoice.storage;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public final class InboxSearchTest {
    @Test public void searchMatchesAllWordsInAnyOrderRegardlessOfCaseOrAccents() {
        var match = InboxSearch.forQuery("SABADO   lake");
        assertTrue(match.test("Try the lake loop on Sábado."));
        assertFalse(match.test("Try the lake loop."));
        assertFalse(match.test(""));
    }

    @Test public void blankSearchDoesNotHideAudioOnlyOrShoppingRecordings() {
        var match = InboxSearch.forQuery("   ");
        assertTrue(match.test(""));
        assertTrue(match.test("Add apples to Shopping."));
    }
}
