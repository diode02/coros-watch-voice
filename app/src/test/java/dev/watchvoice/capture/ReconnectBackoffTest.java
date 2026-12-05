package dev.watchvoice.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class ReconnectBackoffTest {
    @Test
    public void backoffDoublesAndStaysAtCeiling() {
        ReconnectBackoff retry = new ReconnectBackoff();
        for (int delay : new int[] {2, 4, 8, 16, 32, 60, 60, 60}) {
            assertEquals(delay, retry.nextDelaySeconds());
        }
    }

    @Test
    public void restoredConnectionOrBluetoothResetsDelay() {
        ReconnectBackoff retry = new ReconnectBackoff();
        for (int i = 0; i < 10; i++) retry.nextDelaySeconds();
        retry.reset();
        assertEquals(2, retry.nextDelaySeconds());
        assertEquals(4, retry.nextDelaySeconds());
    }
}
