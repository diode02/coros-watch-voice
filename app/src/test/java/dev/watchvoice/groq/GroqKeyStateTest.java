package dev.watchvoice.groq;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class GroqKeyStateTest {
    @Test public void absentOrBlankKeyIsMissing() {
        assertEquals(GroqSpeech.KeyState.MISSING, GroqSpeech.storedKeyState(null));
        assertEquals(GroqSpeech.KeyState.MISSING, GroqSpeech.storedKeyState(" \n\t "));
    }
    @Test public void expectedFormatIsConfiguredWithoutNetworkValidation() {
        assertEquals(GroqSpeech.KeyState.CONFIGURED, GroqSpeech.storedKeyState(" gsk_fake-123_abc\n"));
    }
    @Test public void malformedKeyNeedsAttention() {
        assertEquals(GroqSpeech.KeyState.INVALID, GroqSpeech.storedKeyState("gsk_"));
        assertEquals(GroqSpeech.KeyState.INVALID, GroqSpeech.storedKeyState("gsk_invalid key"));
    }
}
