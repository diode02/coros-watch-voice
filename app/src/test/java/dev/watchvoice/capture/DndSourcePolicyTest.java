package dev.watchvoice.capture;

import static dev.watchvoice.capture.DndSourcePolicy.Decision.*;
import static org.junit.Assert.assertEquals;
import org.junit.Test;

public final class DndSourcePolicyTest {
    @Test public void initialWatchDndDoesNotRequireBothDevicesNormal() {
        var policy = new DndSourcePolicy();
        assertEquals(FOLLOW_WATCH, policy.read(true, false, false, true, false));
        assertEquals(NONE, policy.read(true, true, false, true, false));
    }

    @Test public void initialExternalQuietModeIsNotSentBackToDailyWatch() {
        var policy = new DndSourcePolicy();
        assertEquals(WATCH_DAILY, policy.read(false, true, false, true, false));
        assertEquals(NONE, policy.read(false, true, false, true, false));
        assertEquals(NONE, policy.read(false, false, false, true, false));
        assertEquals(PHONE_REQUEST, policy.read(false, true, false, true, false));
    }

    @Test public void simultaneousChangeUsesWatchAndDoesNotReplacePixelRule() {
        var policy = new DndSourcePolicy();
        assertEquals(WATCH_DAILY, policy.read(false, false, false, true, false));
        assertEquals(KEEP_PHONE_QUIET, policy.read(true, true, false, true, false));
        assertEquals(WATCH_DAILY, policy.read(false, true, false, true, false));
        assertEquals(NONE, policy.read(false, true, false, true, false));
    }

    @Test public void wristspanRuleDoesNotBounceWhenWatchReturnsToDaily() {
        var policy = new DndSourcePolicy();
        assertEquals(FOLLOW_WATCH, policy.read(true, false, false, true, false));
        assertEquals(NONE, policy.read(true, true, false, true, false));
        assertEquals(WATCH_DAILY, policy.read(false, true, false, true, false));
        assertEquals(NONE, policy.read(false, false, false, true, false));
    }

    @Test public void pixelOverrideIsRespectedUntilWatchChangesOrReconnects() {
        var policy = new DndSourcePolicy();
        assertEquals(FOLLOW_WATCH, policy.read(true, false, false, true, false));
        assertEquals(NONE, policy.read(true, true, false, true, false));
        assertEquals(PIXEL_OVERRIDE, policy.read(true, false, false, true, false));
        assertEquals(PIXEL_OVERRIDE, policy.read(true, false, false, true, true));
        policy.reset();
        assertEquals(PIXEL_OVERRIDE, policy.read(true, false, false, true, true));
        assertEquals(WATCH_DAILY, policy.read(false, false, false, true, true));
        assertEquals(FOLLOW_WATCH, policy.read(true, false, false, true, false));
    }

    @Test public void phoneToWatchRequiresExplicitOptIn() {
        var policy = new DndSourcePolicy();
        assertEquals(WATCH_DAILY, policy.read(false, false, false, false, false));
        assertEquals(NONE, policy.read(false, true, false, false, false));
        assertEquals(NONE, policy.read(false, true, false, true, false));
        assertEquals(NONE, policy.read(false, false, false, true, false));
        assertEquals(PHONE_REQUEST, policy.read(false, true, false, true, false));
    }

    @Test public void configuredWatchScheduleIsNeverAWriteTarget() {
        var policy = new DndSourcePolicy();
        assertEquals(EXISTING_SCHEDULE, policy.read(false, false, true, true, false));
        assertEquals(EXISTING_SCHEDULE, policy.read(false, true, true, true, false));
    }
}
