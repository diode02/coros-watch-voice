package dev.watchvoice.capture;

/** The single worker uses capped exponential delays after transient link failures. */
final class ReconnectBackoff {
    private static final int FIRST_DELAY_SECONDS = 2;
    private static final int MAX_DELAY_SECONDS = 60;
    private int next = FIRST_DELAY_SECONDS;

    int nextDelaySeconds() {
        int delay = next;
        next = Math.min(next * 2, MAX_DELAY_SECONDS);
        return delay;
    }

    void reset() {
        next = FIRST_DELAY_SECONDS;
    }
}
