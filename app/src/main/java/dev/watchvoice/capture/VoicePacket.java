package dev.watchvoice.capture;

import java.util.Arrays;

/** Observed COROS c2 envelope. Rejects incompatible audio formats. Trailer not verified. */
final class VoicePacket {
    public long session;
    public int status, sequence, rate, channels, bits, frameBytes;
    public byte[] audio;

    private static long read(byte[] b, int[] pos, int end) {
        long n = 0;
        for (int shift = 0; shift < 63; shift += 7) {
            if (pos[0] >= end) throw new IllegalArgumentException("Truncated varint");
            int v = b[pos[0]++] & 255;
            n |= (long) (v & 127) << shift;
            if ((v & 128) == 0) return n;
        }
        throw new IllegalArgumentException("Invalid varint");
    }

    public static VoicePacket parse(byte[] b) {
        if (b.length < 5 || (b[0] & 255) != 0xc2 || b[1] != 0 || b[2] != 1) return null;
        if (b.length != (b[3] & 255) + 5)
            throw new IllegalArgumentException("Envelope length mismatch");
        VoicePacket result = new VoicePacket();
        int[] p = {4};
        int end = b.length - 1;
        while (p[0] < end) {
            long tag = read(b, p, end);
            int key = (int) (tag >> 3), wire = (int) (tag & 7);
            if (key == 0) throw new IllegalArgumentException("Invalid protobuf field");
            if (wire == 0) {
                long val = read(b, p, end);
                switch (key) {
                    case 2:
                        result.session = val;
                        break;
                    case 3:
                        result.status = (int) val;
                        break;
                    case 5:
                        result.rate = (int) val;
                        break;
                    case 6:
                        result.channels = (int) val;
                        break;
                    case 7:
                        result.bits = (int) val;
                        break;
                    case 8:
                        result.sequence = (int) val;
                        break;
                    case 9:
                        result.frameBytes = (int) val;
                        break;
                }
            } else if (wire == 2) {
                long len = read(b, p, end);
                if (len < 0 || len > end - p[0])
                    throw new IllegalArgumentException("Truncated field");
                if (key == 10) result.audio = Arrays.copyOfRange(b, p[0], p[0] + (int) len);
                p[0] += (int) len;
            } else throw new IllegalArgumentException("Unsupported protobuf wire type");
        }
        if (result.audio != null
                && (result.rate != 16000
                        || result.channels != 2
                        || result.bits != 16
                        || result.frameBytes != 28
                        || result.audio.length % 28 != 0))
            throw new IllegalArgumentException("Watch audio format changed");
        return result;
    }
}
