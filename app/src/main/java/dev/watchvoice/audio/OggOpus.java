package dev.watchvoice.audio;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Ogg container for the observed 5 ms, stereo Opus packets. No re-encoding. */
public final class OggOpus implements Closeable {
    private final OutputStream out;
    private int page, serial = (int) System.nanoTime();
    private long granule;
    private byte[] pending;
    private boolean closed;
    private int frames;

    public int frameCount() {
        return frames;
    }

    public OggOpus(File file) throws IOException {
        out = new BufferedOutputStream(new FileOutputStream(file));
        ByteBuffer head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN);
        head.put("OpusHead".getBytes(StandardCharsets.US_ASCII))
                .put((byte) 1)
                .put((byte) 2)
                .putShort((short) 0)
                .putInt(16000)
                .putShort((short) 0)
                .put((byte) 0);
        writePage(head.array(), 2, 0);
        byte[] vendor = "Watch Voice".getBytes(StandardCharsets.UTF_8);
        ByteBuffer tags = ByteBuffer.allocate(16 + vendor.length).order(ByteOrder.LITTLE_ENDIAN);
        tags.put("OpusTags".getBytes(StandardCharsets.US_ASCII))
                .putInt(vendor.length)
                .put(vendor)
                .putInt(0);
        writePage(tags.array(), 0, 0);
    }

    public void add(byte[] packet) throws IOException {
        if (closed || packet.length != 28) throw new IOException("Invalid Opus frame");
        if (pending != null) {
            granule += 240;
            writePage(pending, 0, granule);
        }
        pending = packet.clone();
        frames++;
    }

    private void writePage(byte[] packet, int flags, long gp) throws IOException {
        if (packet.length >= 255) throw new IOException("Packet too large");
        ByteBuffer b = ByteBuffer.allocate(28 + packet.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put("OggS".getBytes(StandardCharsets.US_ASCII))
                .put((byte) 0)
                .put((byte) flags)
                .putLong(gp)
                .putInt(serial)
                .putInt(page++)
                .putInt(0)
                .put((byte) 1)
                .put((byte) packet.length)
                .put(packet);
        byte[] data = b.array();
        int crc = 0;
        for (byte v : data) {
            crc ^= (v & 255) << 24;
            for (int i = 0; i < 8; i++) crc = (crc << 1) ^ ((crc < 0) ? 0x04c11db7 : 0);
        }
        b.putInt(22, crc);
        out.write(data);
    }

    public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            if (pending != null) writePage(pending, 4, granule + 240);
        } finally {
            out.close();
        }
    }
}
