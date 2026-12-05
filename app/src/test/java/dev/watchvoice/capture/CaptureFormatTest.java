package dev.watchvoice.capture;

import dev.watchvoice.audio.OggOpus;

import org.junit.Test;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class CaptureFormatTest {
    static void varint(ByteArrayOutputStream b, long n) {
        while (n >= 128) {
            b.write((int) n | 128);
            n >>>= 7;
        }
        b.write((int) n);
    }

    static void field(ByteArrayOutputStream b, int key, long value) {
        varint(b, key << 3);
        varint(b, value);
    }

    static byte[] message(int rate) {
        ByteArrayOutputStream p = new ByteArrayOutputStream();
        field(p, 2, 123);
        field(p, 3, 1);
        field(p, 5, rate);
        field(p, 6, 2);
        field(p, 7, 16);
        field(p, 9, 28);
        varint(p, (10 << 3) | 2);
        varint(p, 168);
        for (int i = 0; i < 168; i++) p.write(i % 28 == 0 ? 0xac : 0);
        byte[] body = p.toByteArray();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.write(0xc2);
        b.write(0);
        b.write(1);
        b.write(body.length);
        b.write(body, 0, body.length);
        b.write(0);
        return b.toByteArray();
    }

    @Test
    public void verifiesExpectedBehavior() throws Exception {
        VoicePacket p = VoicePacket.parse(message(16000));
        if (p.session != 123 || p.sequence != 0 || p.audio.length != 168 || p.frameBytes != 28)
            throw new AssertionError("Parsed values");
        for (byte[] malformed :
                new byte[][] {
                    Arrays.copyOf(message(16000), 10),
                    message(8000),
                    new byte[] {(byte) 0xc2, 0, 1, 1, (byte) 0x80, 0}
                }) {
            try {
                VoicePacket.parse(malformed);
                throw new AssertionError("Accepted malformed input");
            } catch (IllegalArgumentException expected) {
            }
        }
        if (VoicePacket.parse(new byte[] {1, 2, 3, 4, 5}) != null)
            throw new AssertionError("Unrelated traffic");
        File file = File.createTempFile("watch-voice-test-", ".ogg");
        try {
            try (OggOpus w = new OggOpus(file)) {
                w.add(new byte[28]);
                w.add(new byte[28]);
                if (w.frameCount() != 2) throw new AssertionError();
            }
            byte[] b = Files.readAllBytes(file.toPath());
            int pos = 0, pages = 0;
            boolean eos = false;
            while (pos < b.length) {
                if (b[pos] != 'O' || b[pos + 1] != 'g' || b[pos + 2] != 'g' || b[pos + 3] != 'S')
                    throw new AssertionError("Ogg marker");
                int n = b[pos + 26] & 255, body = 0;
                for (int i = 0; i < n; i++) body += b[pos + 27 + i] & 255;
                int len = 27 + n + body, crc = 0;
                for (int j = 0; j < len; j++) {
                    int value = (j >= 22 && j < 26) ? 0 : b[pos + j] & 255;
                    crc ^= value << 24;
                    for (int k = 0; k < 8; k++) crc = (crc << 1) ^ ((crc < 0) ? 0x04c11db7 : 0);
                }
                int expected = 0;
                for (int j = 0; j < 4; j++) expected |= (b[pos + 22 + j] & 255) << (8 * j);
                if (crc != expected) throw new AssertionError("CRC");
                eos = (b[pos + 5] & 4) != 0;
                pos += len;
                pages++;
            }
            if (pages != 4 || !eos) throw new AssertionError("Missing Ogg pages/EOS");
        } finally {
            file.delete();
        }
    }
}
