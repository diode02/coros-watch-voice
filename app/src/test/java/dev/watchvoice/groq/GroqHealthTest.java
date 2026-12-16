package dev.watchvoice.groq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public final class GroqHealthTest {
    @Test public void httpErrorsHaveDistinctActionableStates() {
        assertEquals(GroqHealth.CONNECTED, GroqHealth.forHttpStatus(200));
        assertEquals(GroqHealth.REJECTED, GroqHealth.forHttpStatus(401));
        assertEquals(GroqHealth.FORBIDDEN, GroqHealth.forHttpStatus(403));
        assertEquals(GroqHealth.UNREACHABLE, GroqHealth.forHttpStatus(408));
        assertEquals(GroqHealth.RATE_LIMITED, GroqHealth.forHttpStatus(429));
        assertEquals(GroqHealth.UNAVAILABLE, GroqHealth.forHttpStatus(503));
        assertEquals(GroqHealth.REQUEST_FAILED, GroqHealth.forHttpStatus(302));
        assertEquals(GroqHealth.REQUEST_FAILED, GroqHealth.forHttpStatus(400));
    }

    @Test public void onlyActionableProblemsAppearOnMainScreens() {
        assertFalse(GroqHealth.CONNECTED.showWarning());
        assertFalse(GroqHealth.NOT_CHECKED.showWarning());
        assertTrue(GroqHealth.MISSING.showWarning());
        assertTrue(GroqHealth.REJECTED.showWarning());
        assertTrue(GroqHealth.UNREACHABLE.showWarning());
    }
}
