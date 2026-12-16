package dev.watchvoice.capture;

import org.junit.Test;
import java.time.LocalTime;

public final class CorosDndWireTest {
    @Test public void packetCases() { main(new String[0]); }

    public static void main(String[] args) {
        expect(CorosDndWire.Window.next(LocalTime.of(23, 58)) == null);
        expect(CorosDndWire.Window.next(LocalTime.of(23, 57)).end() == 23 * 60 + 59);
        var window = CorosDndWire.Window.next(LocalTime.of(19, 39));
        expect(window.start() == 19 * 60 + 40 && window.end() == 23 * 60 + 59);
        byte[] enable = CorosDndWire.schedule(window, true), disable = CorosDndWire.schedule(window, false);
        expect((enable[0] & 255) == 0x86 && enable[2] == 1 && disable[2] == 0);
        expect(enable[3] == 19 && enable[4] == 40 && enable[5] == 23 && enable[6] == 59);
        expect((enable[7] & 255) == 142 && (disable[7] & 255) == 141);
        expect(CorosDndWire.ack(new byte[] {(byte) 0x86, 0, 1, 1}));
        expect(!CorosDndWire.ack(new byte[] {(byte) 0x86, 0, 1}));
        expect(CorosDndWire.state(new byte[15]) == null);
        byte[] response = new byte[34];
        response[0] = (byte) 0xa7; response[8] = 13;
        response[4] = 0x40; response[6] = 2; response[33] = 79;
        expect(CorosDndWire.state(response).equals(new CorosDndWire.State(true, true)));
        response[6] = 0;
        expect(CorosDndWire.state(response) == null);
        response[33] = 77;
        expect(CorosDndWire.state(response).equals(new CorosDndWire.State(false, true)));
        System.out.println("COROS DND wire tests passed");
    }
    private static void expect(boolean result) { if (!result) throw new AssertionError(); }
}
