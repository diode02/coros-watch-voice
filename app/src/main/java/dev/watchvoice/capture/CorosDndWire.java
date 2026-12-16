package dev.watchvoice.capture;

import java.time.LocalTime;

final class CorosDndWire {
    private static final int LAST_SAME_DAY_MINUTE = 23 * 60 + 59;
    record State(boolean manual, boolean schedule) {}
    record Window(int start, int end) {
        static Window next(LocalTime now) {
            int start = now.getHour() * 60 + now.getMinute() + 1;
            return start < LAST_SAME_DAY_MINUTE ? new Window(start, LAST_SAME_DAY_MINUTE) : null;
        }
    }

    private CorosDndWire() {}
    static byte[] query() { return new byte[] {(byte) 0xa7, 0, 0, 13, 13}; }
    static boolean ack(byte[] data) {
        return data.length == 4 && (data[0] & 255) == 0x86 && data[1] == 0;
    }
    static State state(byte[] data) {
        if (data.length != 34 || (data[0] & 255) != 0xa7
                || data[1] != 0 || data[2] != 0 || data[8] != 13) return null;
        int sum = 0;
        for (int i = 1; i < 33; i++) sum += data[i] & 255;
        if ((sum & 255) != (data[33] & 255)) return null;
        return new State((data[6] & 2) != 0, (data[4] & 64) != 0);
    }
    static byte[] schedule(Window window, boolean enable) {
        int value = enable ? 1 : 0;
        int sh = window.start / 60, sm = window.start % 60;
        int eh = window.end / 60, em = window.end % 60;
        return new byte[] {(byte) 0x86, 0, (byte) value, (byte) sh, (byte) sm,
                (byte) eh, (byte) em, (byte) (value + sh + sm + eh + em)};
    }
}
