package dev.watchvoice.capture;

/** Tracks observed edges so a mirrored quiet rule cannot trigger a round trip. */
final class DndSourcePolicy {
    enum Decision {
        FOLLOW_WATCH, KEEP_PHONE_QUIET, WATCH_DAILY, EXISTING_SCHEDULE, PHONE_REQUEST, NONE
    }

    private boolean sampled, watchManual, phoneQuiet;

    void reset() { sampled = false; }

    Decision read(boolean manual, boolean quiet, boolean schedule) {
        boolean first = !sampled;
        boolean watchChanged = sampled && watchManual != manual;
        boolean phoneActivated = sampled && !phoneQuiet && quiet;
        sampled = true;
        watchManual = manual;
        phoneQuiet = quiet;

        // On first contact or a simultaneous change, take the watch as the source.
        if (first || watchChanged) {
            if (manual) return quiet ? Decision.KEEP_PHONE_QUIET : Decision.FOLLOW_WATCH;
            return schedule ? Decision.EXISTING_SCHEDULE : Decision.WATCH_DAILY;
        }
        // External schedules are readable only as enabled/disabled; do not overwrite them.
        if (phoneActivated && !manual) {
            return schedule ? Decision.EXISTING_SCHEDULE : Decision.PHONE_REQUEST;
        }
        return Decision.NONE;
    }
}
