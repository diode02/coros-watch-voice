package dev.watchvoice.groq;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class GroqAudioFormatTest {
    @Test
    public void selectsSecondChannelAndDownsamplesTo16Khz() throws IOException {
        ByteBuffer stereo = wave(48000, 2, 6);
        for (int i = 0; i < 6; i++) {
            stereo.putShort((short) 100);
            stereo.putShort((short) (i * 3));
        }
        ByteBuffer mono =
                ByteBuffer.wrap(GroqSpeech.monoWav(stereo.array())).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(1, mono.getShort(22));
        assertEquals(16000, mono.getInt(24));
        assertEquals(4, mono.getInt(40));
        assertEquals(3, mono.getShort(44));
        assertEquals(12, mono.getShort(46));
    }

    @Test
    public void rejectsTruncatedAudioAndUnsupportedSampleRate() {
        assertThrows(IOException.class, () -> GroqSpeech.monoWav(new byte[12]));
        assertThrows(IOException.class, () -> GroqSpeech.monoWav(wave(44100, 2, 3).array()));
    }

    private static ByteBuffer wave(int rate, int channels, int frames) {
        int bytes = frames * channels * 2;
        ByteBuffer buffer = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN);
        return buffer.putInt(0x46464952)
                .putInt(36 + bytes)
                .putInt(0x45564157)
                .putInt(0x20746d66)
                .putInt(16)
                .putShort((short) 1)
                .putShort((short) channels)
                .putInt(rate)
                .putInt(rate * channels * 2)
                .putShort((short) (channels * 2))
                .putShort((short) 16)
                .putInt(0x61746164)
                .putInt(bytes);
    }
}
